"""Transactional, idempotent watch-to-database sync orchestrator."""

from __future__ import annotations

import datetime
import hashlib
import json
import logging
import time
from dataclasses import dataclass, field

from core.analytics.alerts import evaluate_low_battery
from core.analytics.energy_score import compute_energy_score_for_date
from core.ble.transport import WatchTransportProtocol
from core.config import MAX_ACTIVITY_LOOKBACK_DAYS, MAX_BIOMETRIC_LOOKBACK_DAYS
from core.db.repository import WatchRepository
from core.protocol.activity import (
    StepDetailsCollector,
    build_step_details_payload,
    parse_today_totals,
)
from core.protocol.constants import (
    BD_HOURLY_SPO2,
    BD_MANUAL_HR,
    BD_MANUAL_SPO2,
    BD_NAP,
    BD_SLEEP,
    CMD_BATTERY,
    CMD_CAPS_EXT,
    CMD_HR_CONFIG,
    CMD_HR_HISTORY,
    CMD_HRV_CONFIG,
    CMD_HRV_HISTORY,
    CMD_SET_TIME,
    CMD_SPO2_CONFIG,
    CMD_STEP_DETAILS,
    CMD_STRESS_CONFIG,
    CMD_STRESS_HISTORY,
    CMD_TODAY_TOTALS,
)
from core.protocol.heart_rate import (
    HeartRate5mCollector,
    build_hr_history_payload,
    parse_manual_hr_payload,
)
from core.protocol.settings import (
    CONFIG_KEY_HR,
    CONFIG_KEY_HRV,
    CONFIG_KEY_SPO2,
    CONFIG_KEY_STRESS,
    build_hr_config_write,
    build_hrv_config_write,
    build_spo2_config_write,
    build_stress_config_write,
    parse_hr_config,
    parse_hrv_config,
    parse_spo2_config,
    parse_stress_config,
    sensor_configs_match,
)
from core.protocol.sleep import parse_sleep_bigdata
from core.protocol.spo2 import parse_hourly_spo2, parse_manual_spo2
from core.protocol.stress_hrv import Series30mCollector
from core.protocol.system import (
    build_set_time_payload,
    parse_battery_response,
    parse_extended_caps,
    parse_primary_caps,
)
from core.schemas import (
    DeviceAlertDTO,
    DeviceInfoDTO,
    HRConfigDTO,
    WriteStats,
)
from core.sync.timestamps import current_local_context, date_for_day_offset

LOGGER = logging.getLogger(__name__)

ALL_SYNC_DOMAINS = (
    "battery",
    "configs",
    "daily_summary",
    "activity_15m",
    "hr_5m",
    "sleep",
    "spo2",
    "stress",
    "hrv",
)


@dataclass(slots=True)
class SyncResult:
    run_id: int
    device_mac: str
    status: str
    domain_stats: list[WriteStats] = field(default_factory=list)
    errors: dict[str, str] = field(default_factory=dict)
    alerts: list[DeviceAlertDTO] = field(default_factory=list)


class SyncEngine:
    """Orchestrates handshake, clock sync, per-domain BLE pulls, atomic DB commits, and verification."""

    def __init__(
        self,
        repo: WatchRepository,
        device_mac: str,
        user_id: int | None = None,
        assignment_id: int | None = None,
    ) -> None:
        self.repo = repo
        self.device_mac = device_mac
        self.user_id = user_id
        self.assignment_id = assignment_id

    def _resolve_owner(self) -> tuple[int, int | None]:
        """Resolve (user_id, assignment_id) from explicit args, active assignment, or default user."""
        if self.user_id is not None:
            if self.assignment_id is not None:
                return self.user_id, self.assignment_id
            active = self.repo.get_active_assignment(self.device_mac)
            aid = active.assignment_id if (active and active.user_id == self.user_id) else None
            return self.user_id, aid

        active = self.repo.get_active_assignment(self.device_mac)
        if active is not None:
            return active.user_id, active.assignment_id

        default_user = self.repo.get_default_user()
        if default_user is not None:
            return default_user.user_id, None

        raise ValueError(
            f"Watch {self.device_mac} has no active user assignment and no default user exists. "
            "Create a profile and assign this watch first."
        )

    @staticmethod
    def _hash_bytes(chunks: list[bytes]) -> str:
        h = hashlib.sha256()
        for c in chunks:
            h.update(c)
        return h.hexdigest()

    async def handshake(
        self,
        transport: WatchTransportProtocol,
        sync_clock: bool = True,
        now_local: datetime.datetime | None = None,
    ) -> DeviceInfoDTO:
        fw, hw = await transport.read_device_info()
        cap_primary_hex: str | None = None
        cap_extended_hex: str | None = None
        primary_caps = None
        extended_caps = None

        if sync_clock:
            resp_01 = await transport.send_16b_single(
                CMD_SET_TIME, build_set_time_payload(now_local=now_local)
            )
            cap_primary_hex = resp_01[1:15].hex()
            primary_caps = parse_primary_caps(resp_01[1:15])

        resp_3c = await transport.send_16b_single(CMD_CAPS_EXT)
        cap_extended_hex = resp_3c[1:15].hex()
        extended_caps = parse_extended_caps(resp_3c[1:15])

        info = DeviceInfoDTO(
            device_mac=self.device_mac,
            name=transport.device_name,
            os_ble_address=transport.address,
            firmware_rev=fw,
            hardware_rev=hw,
            cap_primary_hex=cap_primary_hex,
            cap_extended_hex=cap_extended_hex,
            primary_caps=primary_caps,
            extended_caps=extended_caps,
        )
        self.repo.upsert_device(info)
        return info

    async def run_sync(
        self,
        transport: WatchTransportProtocol,
        lookback_days: int | None = None,
        domains: tuple[str, ...] | list[str] = ALL_SYNC_DOMAINS,
        save_raw: bool = False,
        compute_energy: bool = True,
        now_local: datetime.datetime | None = None,
    ) -> SyncResult:
        anchor_date, tz_offset_min, _ = current_local_context(now_local)
        owner_user_id, owner_assignment_id = self._resolve_owner()
        self.user_id = owner_user_id
        self.assignment_id = owner_assignment_id

        await self.handshake(transport, sync_clock=True, now_local=now_local)

        run_id = self.repo.start_sync_run(
            device_mac=self.device_mac,
            tz_offset_min=tz_offset_min,
            lookback_days=lookback_days if lookback_days is not None else 0,
            user_id=owner_user_id,
            assignment_id=owner_assignment_id,
        )
        result = SyncResult(run_id=run_id, device_mac=self.device_mac, status="running")
        requested = list(dict.fromkeys(domains))
        touched_dates: set[str] = {anchor_date.isoformat()}

        for domain in requested:
            try:
                if domain == "battery":
                    stats_list, alerts = await self._sync_battery(transport, run_id, save_raw)
                    result.domain_stats.extend(stats_list)
                    result.alerts.extend(alerts)
                elif domain == "configs":
                    stats = await self._sync_configs(transport, run_id, save_raw)
                    result.domain_stats.append(stats)
                elif domain == "daily_summary":
                    stats = await self._sync_daily_summary(transport, run_id, anchor_date, save_raw)
                    result.domain_stats.append(stats)
                elif domain == "activity_15m":
                    stats = await self._sync_activity_15m(
                        transport,
                        run_id,
                        lookback_days,
                        anchor_date,
                        tz_offset_min,
                        save_raw,
                        touched_dates=touched_dates,
                    )
                    result.domain_stats.append(stats)
                elif domain == "hr_5m":
                    stats_list = await self._sync_hr(
                        transport,
                        run_id,
                        lookback_days,
                        anchor_date,
                        tz_offset_min,
                        save_raw,
                        touched_dates=touched_dates,
                    )
                    result.domain_stats.extend(stats_list)
                elif domain == "sleep":
                    stats_list = await self._sync_sleep(
                        transport,
                        run_id,
                        anchor_date,
                        tz_offset_min,
                        save_raw,
                        touched_dates=touched_dates,
                    )
                    result.domain_stats.extend(stats_list)
                elif domain == "spo2":
                    stats_list = await self._sync_spo2(
                        transport,
                        run_id,
                        anchor_date,
                        tz_offset_min,
                        save_raw,
                        touched_dates=touched_dates,
                    )
                    result.domain_stats.extend(stats_list)
                elif domain == "stress":
                    stats = await self._sync_stress(
                        transport,
                        run_id,
                        lookback_days,
                        anchor_date,
                        tz_offset_min,
                        save_raw,
                        touched_dates=touched_dates,
                    )
                    result.domain_stats.append(stats)
                elif domain == "hrv":
                    stats = await self._sync_hrv(
                        transport,
                        run_id,
                        lookback_days,
                        anchor_date,
                        tz_offset_min,
                        save_raw,
                        touched_dates=touched_dates,
                    )
                    result.domain_stats.append(stats)
                else:
                    raise ValueError(f"Unknown sync domain: {domain}")
            except Exception as exc:
                result.errors[domain] = str(exc)
                self.repo.record_domain_log(
                    run_id=run_id,
                    stats=WriteStats(
                        domain=domain,
                        fetched_raw=0,
                        valid_records=0,
                        skipped_invalid=0,
                        inserted=0,
                        updated=0,
                        unchanged=0,
                    ),
                    status="failed",
                    error_message=str(exc),
                )

        if compute_energy and not result.errors.get("hr_5m"):
            try:
                anchor_iso = anchor_date.isoformat()
                energy_dates = set(touched_dates)
                energy_dates.update(
                    self.repo.get_incomplete_energy_dates(owner_user_id, anchor_iso)
                )
                computed_utc = int(now_local.timestamp()) if now_local is not None else None
                e_fetched = e_valid = e_skipped = e_inserted = e_updated = e_unchanged = 0
                for d_iso in sorted(energy_dates):
                    _, day_energy = compute_energy_score_for_date(
                        self.repo, owner_user_id, d_iso, computed_utc=computed_utc
                    )
                    e_fetched += day_energy.fetched_raw
                    e_valid += day_energy.valid_records
                    e_skipped += day_energy.skipped_invalid
                    e_inserted += day_energy.inserted
                    e_updated += day_energy.updated
                    e_unchanged += day_energy.unchanged
                result.domain_stats.append(
                    WriteStats(
                        domain="energy_scores_5m",
                        fetched_raw=e_fetched,
                        valid_records=e_valid,
                        skipped_invalid=e_skipped,
                        inserted=e_inserted,
                        updated=e_updated,
                        unchanged=e_unchanged,
                    )
                )
            except Exception as exc:
                result.errors["energy_scores_5m"] = str(exc)

        if not result.errors:
            result.status = "completed"
            err_msg = None
        elif result.domain_stats:
            result.status = "partial"
            err_msg = "; ".join(f"{k}: {v}" for k, v in result.errors.items())
        else:
            result.status = "failed"
            err_msg = "; ".join(f"{k}: {v}" for k, v in result.errors.items())

        self.repo.finish_sync_run(run_id, status=result.status, error_message=err_msg)
        return result

    async def _sync_battery(
        self,
        transport: WatchTransportProtocol,
        run_id: int,
        save_raw: bool,
    ) -> tuple[list[WriteStats], list[DeviceAlertDTO]]:
        resp = await transport.send_16b_single(CMD_BATTERY)
        sha = self._hash_bytes([resp])
        if save_raw:
            self.repo.save_raw_payload(run_id, "battery", "0x03", resp.hex(), sha)
        reading = parse_battery_response(
            self.device_mac, resp[1:15], recorded_ts_utc=int(time.time())
        )
        stats = self.repo.upsert_battery_readings([reading], run_id=run_id, payload_sha256=sha)
        alerts: list[DeviceAlertDTO] = []
        low_alert = evaluate_low_battery(reading)
        if low_alert is not None:
            self.repo.upsert_alert(low_alert)
            alerts.append(low_alert)
        return [stats], alerts

    async def _sync_configs(
        self,
        transport: WatchTransportProtocol,
        run_id: int,
        save_raw: bool,
    ) -> WriteStats:
        """Read watch sensor configs, reconcile desired settings, and repair drift."""
        raw_chunks: list[bytes] = []
        existing_actual = self.repo.get_device_configs(self.device_mac)
        desired_map = self.repo.get_desired_device_configs(self.device_mac)

        inserted = 0
        updated = 0
        unchanged = 0
        now_utc = int(time.time())

        # 1. Read current actual configs from watch
        resp_hr = await transport.send_16b_single(CMD_HR_CONFIG, bytes([1]))
        resp_spo2 = await transport.send_16b_single(CMD_SPO2_CONFIG, bytes([1]))
        resp_stress = await transport.send_16b_single(CMD_STRESS_CONFIG, bytes([1]))
        resp_hrv = await transport.send_16b_single(CMD_HRV_CONFIG, bytes([1]))
        raw_chunks.extend([resp_hr, resp_spo2, resp_stress, resp_hrv])

        hr_actual = parse_hr_config(resp_hr[1:15])
        spo2_actual = parse_spo2_config(resp_spo2[1:15])
        stress_actual = parse_stress_config(resp_stress[1:15])
        hrv_actual = parse_hrv_config(resp_hrv[1:15])

        actual_entries: list[tuple[str, dict[str, object], str]] = [
            (CONFIG_KEY_HR, hr_actual.model_dump(), hr_actual.raw_hex),
            (CONFIG_KEY_SPO2, spo2_actual.model_dump(), spo2_actual.raw_hex),
            (CONFIG_KEY_STRESS, stress_actual.model_dump(), stress_actual.raw_hex),
            (CONFIG_KEY_HRV, hrv_actual.model_dump(), hrv_actual.raw_hex),
        ]

        # 2. Reconcile each sensor config against desired_device_configs
        final_entries: list[tuple[str, dict[str, object], str]] = []
        for key, actual_dict, raw_hex in actual_entries:
            desired_row = desired_map.get(key)
            was_pushed = False
            if desired_row is not None:
                try:
                    desired_dict = json.loads(desired_row.config_json)
                except json.JSONDecodeError:
                    desired_dict = None

                if isinstance(desired_dict, dict) and not sensor_configs_match(
                    key, desired_dict, actual_dict
                ):
                    LOGGER.info(
                        "Reconciling watch sensor config '%s' (desired != actual); pushing via BLE",
                        key,
                    )
                    if key == CONFIG_KEY_HR:
                        new_hr = HRConfigDTO(
                            enabled=bool(desired_dict.get("enabled", hr_actual.enabled)),
                            interval_min=int(
                                desired_dict.get("interval_min", hr_actual.interval_min)
                            ),
                            min_supported_interval=hr_actual.min_supported_interval,
                            low_hr_threshold=int(
                                desired_dict.get("low_hr_threshold", hr_actual.low_hr_threshold)
                            ),
                            high_hr_threshold=int(
                                desired_dict.get("high_hr_threshold", hr_actual.high_hr_threshold)
                            ),
                            warning_switch=int(
                                desired_dict.get("warning_switch", hr_actual.warning_switch)
                            ),
                        )
                        await transport.send_16b_single(
                            CMD_HR_CONFIG, build_hr_config_write(new_hr)
                        )
                        re_resp = await transport.send_16b_single(CMD_HR_CONFIG, bytes([1]))
                        raw_chunks.append(re_resp)
                        re_parsed = parse_hr_config(re_resp[1:15])
                        actual_dict, raw_hex = re_parsed.model_dump(), re_parsed.raw_hex
                    elif key == CONFIG_KEY_SPO2:
                        await transport.send_16b_single(
                            CMD_SPO2_CONFIG,
                            build_spo2_config_write(bool(desired_dict.get("enabled"))),
                        )
                        re_resp = await transport.send_16b_single(CMD_SPO2_CONFIG, bytes([1]))
                        raw_chunks.append(re_resp)
                        re_spo2 = parse_spo2_config(re_resp[1:15])
                        actual_dict, raw_hex = re_spo2.model_dump(), re_spo2.raw_hex
                    elif key == CONFIG_KEY_STRESS:
                        await transport.send_16b_single(
                            CMD_STRESS_CONFIG,
                            build_stress_config_write(bool(desired_dict.get("enabled"))),
                        )
                        re_resp = await transport.send_16b_single(CMD_STRESS_CONFIG, bytes([1]))
                        raw_chunks.append(re_resp)
                        re_stress = parse_stress_config(re_resp[1:15])
                        actual_dict, raw_hex = re_stress.model_dump(), re_stress.raw_hex
                    elif key == CONFIG_KEY_HRV:
                        await transport.send_16b_single(
                            CMD_HRV_CONFIG,
                            build_hrv_config_write(bool(desired_dict.get("enabled"))),
                        )
                        re_resp = await transport.send_16b_single(CMD_HRV_CONFIG, bytes([1]))
                        raw_chunks.append(re_resp)
                        re_hrv = parse_hrv_config(re_resp[1:15])
                        actual_dict, raw_hex = re_hrv.model_dump(), re_hrv.raw_hex
                    was_pushed = True

                if isinstance(desired_dict, dict) and sensor_configs_match(
                    key, desired_dict, actual_dict
                ):
                    self.repo.mark_desired_config_applied(self.device_mac, key, applied_utc=now_utc)

            prev = existing_actual.get(key)
            new_json = json.dumps(actual_dict, sort_keys=True)
            self.repo.upsert_device_config(
                self.device_mac, key, actual_dict, raw_hex, now_utc=now_utc
            )
            if prev is None:
                inserted += 1
            elif was_pushed or prev.config_json != new_json:
                updated += 1
            else:
                unchanged += 1
            final_entries.append((key, actual_dict, raw_hex))

        sha = self._hash_bytes(raw_chunks)
        if save_raw and raw_chunks:
            self.repo.save_raw_payload(
                run_id,
                "configs",
                "0x16,0x2C,0x36,0x38",
                b"".join(raw_chunks).hex(),
                sha,
            )

        stats = WriteStats(
            domain="configs",
            fetched_raw=len(final_entries),
            valid_records=len(final_entries),
            skipped_invalid=0,
            inserted=inserted,
            updated=updated,
            unchanged=unchanged,
            payload_sha256=sha,
        )
        self.repo.record_domain_log(run_id, stats)
        return stats

    async def _sync_daily_summary(
        self,
        transport: WatchTransportProtocol,
        run_id: int,
        anchor_date: datetime.date,
        save_raw: bool,
    ) -> WriteStats:
        resp = await transport.send_16b_single(CMD_TODAY_TOTALS)
        sha = self._hash_bytes([resp])
        if save_raw:
            self.repo.save_raw_payload(
                run_id, "daily_summary", "0x48", resp.hex(), sha, day_offset=0
            )
        dto = parse_today_totals(self.device_mac, resp[1:15], anchor_date)
        return self.repo.upsert_daily_summary(
            dto, user_id=self.user_id, run_id=run_id, payload_sha256=sha
        )

    @staticmethod
    def _should_stop_auto_walk(
        day_offset: int,
        target_date: datetime.date,
        latest_db_date: datetime.date | None,
        day_stats: WriteStats,
    ) -> bool:
        """Decide when auto incremental sync can stop walking backwards.

        Bridges unworn/empty days until either:
          1. A past day returns data that already exists identically in the DB, OR
          2. We have walked back to/past the latest date stored in the DB and hit an empty day.
        """
        if day_offset < 1:
            return False
        if day_stats.valid_records > 0 and day_stats.inserted == 0 and day_stats.updated == 0:
            return True
        if (
            latest_db_date is not None
            and target_date <= latest_db_date
            and day_stats.valid_records == 0
        ):
            return True
        return False

    async def _sync_activity_15m(
        self,
        transport: WatchTransportProtocol,
        run_id: int,
        lookback_days: int | None,
        anchor_date: datetime.date,
        tz_offset_min: int,
        save_raw: bool,
        touched_dates: set[str] | None = None,
    ) -> WriteStats:
        auto_mode = lookback_days is None
        max_days = (
            MAX_ACTIVITY_LOOKBACK_DAYS
            if auto_mode
            else min(MAX_ACTIVITY_LOOKBACK_DAYS, lookback_days)
        )
        latest_db_date = (
            self.repo.get_latest_local_date("activity_15m", self.device_mac, user_id=self.user_id)
            if auto_mode
            else None
        )
        raw_chunks: list[bytes] = []
        total_fetched = total_valid = total_skipped = 0
        total_inserted = total_updated = total_unchanged = 0

        for day_offset in range(max_days):
            target_date = date_for_day_offset(anchor_date, day_offset)
            collector = StepDetailsCollector(self.device_mac, tz_offset_min)
            pkts = await transport.send_16b_multi(
                CMD_STEP_DETAILS, build_step_details_payload(day_offset), collector.feed
            )
            raw_chunks.extend(pkts)
            if save_raw and pkts:
                self.repo.save_raw_payload(
                    run_id,
                    "activity_15m",
                    "0x43",
                    b"".join(pkts).hex(),
                    self._hash_bytes(pkts),
                    day_offset=day_offset,
                )
            day_stats = self.repo.upsert_activity_15m(
                collector.records,
                fetched_raw=collector.fetched_raw,
                skipped_invalid=collector.skipped_invalid,
                user_id=self.user_id,
            )
            if touched_dates is not None and (day_stats.inserted > 0 or day_stats.updated > 0):
                touched_dates.update(r.local_date for r in collector.records)
            total_fetched += day_stats.fetched_raw
            total_valid += day_stats.valid_records
            total_skipped += day_stats.skipped_invalid
            total_inserted += day_stats.inserted
            total_updated += day_stats.updated
            total_unchanged += day_stats.unchanged

            if auto_mode and self._should_stop_auto_walk(
                day_offset, target_date, latest_db_date, day_stats
            ):
                break

        agg = WriteStats(
            domain="activity_15m",
            fetched_raw=total_fetched,
            valid_records=total_valid,
            skipped_invalid=total_skipped,
            inserted=total_inserted,
            updated=total_updated,
            unchanged=total_unchanged,
            payload_sha256=self._hash_bytes(raw_chunks),
        )
        self.repo.record_domain_log(run_id, agg)
        return agg

    async def _sync_hr(
        self,
        transport: WatchTransportProtocol,
        run_id: int,
        lookback_days: int | None,
        anchor_date: datetime.date,
        tz_offset_min: int,
        save_raw: bool,
        touched_dates: set[str] | None = None,
    ) -> list[WriteStats]:
        auto_mode = lookback_days is None
        max_days = (
            MAX_BIOMETRIC_LOOKBACK_DAYS
            if auto_mode
            else min(MAX_ACTIVITY_LOOKBACK_DAYS, lookback_days)
        )
        latest_db_date = (
            self.repo.get_latest_local_date("hr_5m", self.device_mac, user_id=self.user_id)
            if auto_mode
            else None
        )
        raw_chunks: list[bytes] = []
        total_fetched = total_valid = total_skipped = 0
        total_inserted = total_updated = total_unchanged = 0

        for day_offset in range(max_days):
            target_date = date_for_day_offset(anchor_date, day_offset)
            collector = HeartRate5mCollector(
                self.device_mac, target_date, day_offset, tz_offset_min
            )
            pkts = await transport.send_16b_multi(
                CMD_HR_HISTORY, build_hr_history_payload(target_date, tz_offset_min), collector.feed
            )
            raw_chunks.extend(pkts)
            if save_raw and pkts:
                self.repo.save_raw_payload(
                    run_id,
                    "hr_5m",
                    "0x15",
                    b"".join(pkts).hex(),
                    self._hash_bytes(pkts),
                    day_offset=day_offset,
                )
            valid, f_raw, skip = collector.finalize()
            day_stats = self.repo.upsert_heart_rate_5m(
                valid, fetched_raw=f_raw, skipped_invalid=skip, user_id=self.user_id
            )
            if touched_dates is not None and (day_stats.inserted > 0 or day_stats.updated > 0):
                touched_dates.add(target_date.isoformat())
            total_fetched += day_stats.fetched_raw
            total_valid += day_stats.valid_records
            total_skipped += day_stats.skipped_invalid
            total_inserted += day_stats.inserted
            total_updated += day_stats.updated
            total_unchanged += day_stats.unchanged

            if auto_mode and self._should_stop_auto_walk(
                day_offset, target_date, latest_db_date, day_stats
            ):
                break

        hr_agg = WriteStats(
            domain="hr_5m",
            fetched_raw=total_fetched,
            valid_records=total_valid,
            skipped_invalid=total_skipped,
            inserted=total_inserted,
            updated=total_updated,
            unchanged=total_unchanged,
            payload_sha256=self._hash_bytes(raw_chunks),
        )
        self.repo.record_domain_log(run_id, hr_agg)
        stats_list = [hr_agg]

        # Best-effort manual HR history (BigData 0x28)
        try:
            frame = await transport.send_bigdata(BD_MANUAL_HR, bytes([0xFF]))
            sha = self._hash_bytes([frame.raw_frame])
            if save_raw:
                self.repo.save_raw_payload(run_id, "manual_hr", "0x28", frame.raw_frame.hex(), sha)
            pts, f_raw, skip = parse_manual_hr_payload(
                self.device_mac, frame.payload, anchor_date, tz_offset_min
            )
            if f_raw > 0:
                stats_list.append(
                    self.repo.upsert_point_measurements(
                        pts,
                        fetched_raw=f_raw,
                        skipped_invalid=skip,
                        user_id=self.user_id,
                        domain="manual_hr",
                        run_id=run_id,
                        payload_sha256=sha,
                    )
                )
        except Exception:
            pass

        return stats_list

    async def _sync_sleep(
        self,
        transport: WatchTransportProtocol,
        run_id: int,
        anchor_date: datetime.date,
        tz_offset_min: int,
        save_raw: bool,
        touched_dates: set[str] | None = None,
    ) -> list[WriteStats]:
        stats_list: list[WriteStats] = []
        frame = await transport.send_bigdata(BD_SLEEP, bytes([0xFF, 0x01]))
        sha = self._hash_bytes([frame.raw_frame])
        if save_raw:
            self.repo.save_raw_payload(run_id, "sleep", "0x27", frame.raw_frame.hex(), sha)
        sessions, f_raw, skip = parse_sleep_bigdata(
            self.device_mac, frame.payload, anchor_date, tz_offset_min, is_nap=False
        )
        sleep_stats = self.repo.upsert_sleep_sessions(
            sessions,
            fetched_raw=f_raw,
            skipped_invalid=skip,
            user_id=self.user_id,
            domain="sleep",
            run_id=run_id,
            payload_sha256=sha,
        )
        if touched_dates is not None and (sleep_stats.inserted > 0 or sleep_stats.updated > 0):
            touched_dates.update(s.local_date for s in sessions)
        stats_list.append(sleep_stats)

        # Best-effort naps (BigData 0x3E)
        try:
            nap_frame = await transport.send_bigdata(BD_NAP, bytes([0xFF, 0x01]))
            nap_sha = self._hash_bytes([nap_frame.raw_frame])
            if save_raw:
                self.repo.save_raw_payload(
                    run_id, "naps", "0x3E", nap_frame.raw_frame.hex(), nap_sha
                )
            naps, n_raw, n_skip = parse_sleep_bigdata(
                self.device_mac, nap_frame.payload, anchor_date, tz_offset_min, is_nap=True
            )
            if n_raw > 0:
                nap_stats = self.repo.upsert_sleep_sessions(
                    naps,
                    fetched_raw=n_raw,
                    skipped_invalid=n_skip,
                    user_id=self.user_id,
                    domain="naps",
                    run_id=run_id,
                    payload_sha256=nap_sha,
                )
                if touched_dates is not None and (nap_stats.inserted > 0 or nap_stats.updated > 0):
                    touched_dates.update(s.local_date for s in naps)
                stats_list.append(nap_stats)
        except Exception:
            pass

        return stats_list

    async def _sync_spo2(
        self,
        transport: WatchTransportProtocol,
        run_id: int,
        anchor_date: datetime.date,
        tz_offset_min: int,
        save_raw: bool,
        touched_dates: set[str] | None = None,
    ) -> list[WriteStats]:
        frame = await transport.send_bigdata(BD_HOURLY_SPO2, bytes([0xFF]))
        sha = self._hash_bytes([frame.raw_frame])
        if save_raw:
            self.repo.save_raw_payload(run_id, "spo2_hourly", "0x2A", frame.raw_frame.hex(), sha)
        recs, f_raw, skip = parse_hourly_spo2(
            self.device_mac, frame.payload, anchor_date, tz_offset_min
        )
        spo2_stats = self.repo.upsert_spo2_hourly(
            recs,
            fetched_raw=f_raw,
            skipped_invalid=skip,
            user_id=self.user_id,
            run_id=run_id,
            payload_sha256=sha,
        )
        if touched_dates is not None and (spo2_stats.inserted > 0 or spo2_stats.updated > 0):
            touched_dates.update(r.local_date for r in recs)
        stats_list = [spo2_stats]

        try:
            m_frame = await transport.send_bigdata(BD_MANUAL_SPO2, bytes([0xFF]))
            m_sha = self._hash_bytes([m_frame.raw_frame])
            if save_raw:
                self.repo.save_raw_payload(
                    run_id, "manual_spo2", "0x49", m_frame.raw_frame.hex(), m_sha
                )
            pts, m_raw, m_skip = parse_manual_spo2(
                self.device_mac, m_frame.payload, anchor_date, tz_offset_min
            )
            if m_raw > 0:
                stats_list.append(
                    self.repo.upsert_point_measurements(
                        pts,
                        fetched_raw=m_raw,
                        skipped_invalid=m_skip,
                        user_id=self.user_id,
                        domain="manual_spo2",
                        run_id=run_id,
                        payload_sha256=m_sha,
                    )
                )
        except Exception:
            pass

        return stats_list

    async def _sync_stress(
        self,
        transport: WatchTransportProtocol,
        run_id: int,
        lookback_days: int | None,
        anchor_date: datetime.date,
        tz_offset_min: int,
        save_raw: bool,
        touched_dates: set[str] | None = None,
    ) -> WriteStats:
        auto_mode = lookback_days is None
        max_days = (
            MAX_BIOMETRIC_LOOKBACK_DAYS
            if auto_mode
            else min(MAX_ACTIVITY_LOOKBACK_DAYS, lookback_days)
        )
        latest_db_date = (
            self.repo.get_latest_local_date("stress_30m", self.device_mac, user_id=self.user_id)
            if auto_mode
            else None
        )
        raw_chunks: list[bytes] = []
        total_fetched = total_valid = total_skipped = 0
        total_inserted = total_updated = total_unchanged = 0

        for day_offset in range(max_days):
            target_date = date_for_day_offset(anchor_date, day_offset)
            collector = Series30mCollector(day_offset)
            pkts = await transport.send_16b_multi(
                CMD_STRESS_HISTORY, bytes([day_offset]), collector.feed
            )
            raw_chunks.extend(pkts)
            if save_raw and pkts:
                self.repo.save_raw_payload(
                    run_id,
                    "stress_30m",
                    "0x37",
                    b"".join(pkts).hex(),
                    self._hash_bytes(pkts),
                    day_offset=day_offset,
                )
            recs, f_raw, skip = collector.to_stress_records(
                self.device_mac, anchor_date, tz_offset_min
            )
            day_stats = self.repo.upsert_stress_30m(
                recs, fetched_raw=f_raw, skipped_invalid=skip, user_id=self.user_id
            )
            if touched_dates is not None and (day_stats.inserted > 0 or day_stats.updated > 0):
                touched_dates.add(target_date.isoformat())
            total_fetched += day_stats.fetched_raw
            total_valid += day_stats.valid_records
            total_skipped += day_stats.skipped_invalid
            total_inserted += day_stats.inserted
            total_updated += day_stats.updated
            total_unchanged += day_stats.unchanged

            if auto_mode and self._should_stop_auto_walk(
                day_offset, target_date, latest_db_date, day_stats
            ):
                break

        agg = WriteStats(
            domain="stress_30m",
            fetched_raw=total_fetched,
            valid_records=total_valid,
            skipped_invalid=total_skipped,
            inserted=total_inserted,
            updated=total_updated,
            unchanged=total_unchanged,
            payload_sha256=self._hash_bytes(raw_chunks),
        )
        self.repo.record_domain_log(run_id, agg)
        return agg

    async def _sync_hrv(
        self,
        transport: WatchTransportProtocol,
        run_id: int,
        lookback_days: int | None,
        anchor_date: datetime.date,
        tz_offset_min: int,
        save_raw: bool,
        touched_dates: set[str] | None = None,
    ) -> WriteStats:
        auto_mode = lookback_days is None
        max_days = (
            MAX_BIOMETRIC_LOOKBACK_DAYS
            if auto_mode
            else min(MAX_ACTIVITY_LOOKBACK_DAYS, lookback_days)
        )
        latest_db_date = (
            self.repo.get_latest_local_date("hrv_30m", self.device_mac, user_id=self.user_id)
            if auto_mode
            else None
        )
        raw_chunks: list[bytes] = []
        total_fetched = total_valid = total_skipped = 0
        total_inserted = total_updated = total_unchanged = 0

        for day_offset in range(max_days):
            target_date = date_for_day_offset(anchor_date, day_offset)
            collector = Series30mCollector(day_offset)
            pkts = await transport.send_16b_multi(
                CMD_HRV_HISTORY, bytes([day_offset]), collector.feed
            )
            raw_chunks.extend(pkts)
            if save_raw and pkts:
                self.repo.save_raw_payload(
                    run_id,
                    "hrv_30m",
                    "0x39",
                    b"".join(pkts).hex(),
                    self._hash_bytes(pkts),
                    day_offset=day_offset,
                )
            recs, f_raw, skip = collector.to_hrv_records(
                self.device_mac, anchor_date, tz_offset_min
            )
            day_stats = self.repo.upsert_hrv_30m(
                recs, fetched_raw=f_raw, skipped_invalid=skip, user_id=self.user_id
            )
            if touched_dates is not None and (day_stats.inserted > 0 or day_stats.updated > 0):
                touched_dates.add(target_date.isoformat())
            total_fetched += day_stats.fetched_raw
            total_valid += day_stats.valid_records
            total_skipped += day_stats.skipped_invalid
            total_inserted += day_stats.inserted
            total_updated += day_stats.updated
            total_unchanged += day_stats.unchanged

            if auto_mode and self._should_stop_auto_walk(
                day_offset, target_date, latest_db_date, day_stats
            ):
                break

        agg = WriteStats(
            domain="hrv_30m",
            fetched_raw=total_fetched,
            valid_records=total_valid,
            skipped_invalid=total_skipped,
            inserted=total_inserted,
            updated=total_updated,
            unchanged=total_unchanged,
            payload_sha256=self._hash_bytes(raw_chunks),
        )
        self.repo.record_domain_log(run_id, agg)
        return agg

"""Transactional, idempotent watch-to-database sync orchestrator."""

from __future__ import annotations

import datetime
import hashlib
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
    CMD_HR_HISTORY,
    CMD_SET_TIME,
    CMD_STEP_DETAILS,
    CMD_STRESS_HISTORY,
    CMD_TODAY_TOTALS,
    CMD_HRV_HISTORY,
)
from core.protocol.heart_rate import (
    HeartRate5mCollector,
    build_hr_history_payload,
    parse_manual_hr_payload,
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
    Activity15mDTO,
    DeviceAlertDTO,
    DeviceInfoDTO,
    HeartRate5mDTO,
    HRV30mDTO,
    Stress30mDTO,
    WriteStats,
)
from core.sync.timestamps import current_local_context, date_for_day_offset

ALL_SYNC_DOMAINS = (
    "battery",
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

    def __init__(self, repo: WatchRepository, device_mac: str) -> None:
        self.repo = repo
        self.device_mac = device_mac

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
        await self.handshake(transport, sync_clock=True, now_local=now_local)

        run_id = self.repo.start_sync_run(
            device_mac=self.device_mac,
            tz_offset_min=tz_offset_min,
            lookback_days=lookback_days if lookback_days is not None else 0,
        )
        result = SyncResult(run_id=run_id, device_mac=self.device_mac, status="running")
        requested = list(dict.fromkeys(domains))

        for domain in requested:
            try:
                if domain == "battery":
                    stats_list, alerts = await self._sync_battery(transport, run_id, save_raw)
                    result.domain_stats.extend(stats_list)
                    result.alerts.extend(alerts)
                elif domain == "daily_summary":
                    stats = await self._sync_daily_summary(transport, run_id, anchor_date, save_raw)
                    result.domain_stats.append(stats)
                elif domain == "activity_15m":
                    stats = await self._sync_activity_15m(
                        transport, run_id, lookback_days, anchor_date, tz_offset_min, save_raw
                    )
                    result.domain_stats.append(stats)
                elif domain == "hr_5m":
                    stats_list = await self._sync_hr(
                        transport, run_id, lookback_days, anchor_date, tz_offset_min, save_raw
                    )
                    result.domain_stats.extend(stats_list)
                elif domain == "sleep":
                    stats_list = await self._sync_sleep(
                        transport, run_id, anchor_date, tz_offset_min, save_raw
                    )
                    result.domain_stats.extend(stats_list)
                elif domain == "spo2":
                    stats_list = await self._sync_spo2(
                        transport, run_id, anchor_date, tz_offset_min, save_raw
                    )
                    result.domain_stats.extend(stats_list)
                elif domain == "stress":
                    stats = await self._sync_stress(
                        transport, run_id, lookback_days, anchor_date, tz_offset_min, save_raw
                    )
                    result.domain_stats.append(stats)
                elif domain == "hrv":
                    stats = await self._sync_hrv(
                        transport, run_id, lookback_days, anchor_date, tz_offset_min, save_raw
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
                _, energy_stats = compute_energy_score_for_date(
                    self.repo, self.device_mac, anchor_date.isoformat()
                )
                result.domain_stats.append(energy_stats)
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
        return self.repo.upsert_daily_summary(dto, run_id=run_id, payload_sha256=sha)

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
    ) -> WriteStats:
        auto_mode = lookback_days is None
        max_days = (
            MAX_ACTIVITY_LOOKBACK_DAYS
            if auto_mode
            else min(MAX_ACTIVITY_LOOKBACK_DAYS, lookback_days)
        )
        latest_db_date = (
            self.repo.get_latest_local_date("activity_15m", self.device_mac) if auto_mode else None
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
            )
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
    ) -> list[WriteStats]:
        auto_mode = lookback_days is None
        max_days = (
            MAX_BIOMETRIC_LOOKBACK_DAYS
            if auto_mode
            else min(MAX_ACTIVITY_LOOKBACK_DAYS, lookback_days)
        )
        latest_db_date = (
            self.repo.get_latest_local_date("hr_5m", self.device_mac) if auto_mode else None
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
                valid, fetched_raw=f_raw, skipped_invalid=skip
            )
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
    ) -> list[WriteStats]:
        stats_list: list[WriteStats] = []
        frame = await transport.send_bigdata(BD_SLEEP, bytes([0xFF, 0x01]))
        sha = self._hash_bytes([frame.raw_frame])
        if save_raw:
            self.repo.save_raw_payload(run_id, "sleep", "0x27", frame.raw_frame.hex(), sha)
        sessions, f_raw, skip = parse_sleep_bigdata(
            self.device_mac, frame.payload, anchor_date, tz_offset_min, is_nap=False
        )
        stats_list.append(
            self.repo.upsert_sleep_sessions(
                sessions,
                fetched_raw=f_raw,
                skipped_invalid=skip,
                domain="sleep",
                run_id=run_id,
                payload_sha256=sha,
            )
        )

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
                stats_list.append(
                    self.repo.upsert_sleep_sessions(
                        naps,
                        fetched_raw=n_raw,
                        skipped_invalid=n_skip,
                        domain="naps",
                        run_id=run_id,
                        payload_sha256=nap_sha,
                    )
                )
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
    ) -> list[WriteStats]:
        frame = await transport.send_bigdata(BD_HOURLY_SPO2, bytes([0xFF]))
        sha = self._hash_bytes([frame.raw_frame])
        if save_raw:
            self.repo.save_raw_payload(run_id, "spo2_hourly", "0x2A", frame.raw_frame.hex(), sha)
        recs, f_raw, skip = parse_hourly_spo2(
            self.device_mac, frame.payload, anchor_date, tz_offset_min
        )
        stats_list = [
            self.repo.upsert_spo2_hourly(
                recs, fetched_raw=f_raw, skipped_invalid=skip, run_id=run_id, payload_sha256=sha
            )
        ]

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
    ) -> WriteStats:
        auto_mode = lookback_days is None
        max_days = (
            MAX_BIOMETRIC_LOOKBACK_DAYS
            if auto_mode
            else min(MAX_ACTIVITY_LOOKBACK_DAYS, lookback_days)
        )
        latest_db_date = (
            self.repo.get_latest_local_date("stress_30m", self.device_mac) if auto_mode else None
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
            day_stats = self.repo.upsert_stress_30m(recs, fetched_raw=f_raw, skipped_invalid=skip)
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
    ) -> WriteStats:
        auto_mode = lookback_days is None
        max_days = (
            MAX_BIOMETRIC_LOOKBACK_DAYS
            if auto_mode
            else min(MAX_ACTIVITY_LOOKBACK_DAYS, lookback_days)
        )
        latest_db_date = (
            self.repo.get_latest_local_date("hrv_30m", self.device_mac) if auto_mode else None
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
            day_stats = self.repo.upsert_hrv_30m(recs, fetched_raw=f_raw, skipped_invalid=skip)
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

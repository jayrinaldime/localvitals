"""Async BLE GATT client with single-flight locking, dual-channel notify, and retries."""

from __future__ import annotations

import asyncio
from typing import Any, Callable, Protocol

from bleak import BleakClient
from bleak.backends.device import BLEDevice

from core.ble.discovery import discover_watch, resolve_ble_adapter
from core.ble.framer import (
    BigDataFrame,
    BigDataReassembler,
    ProtocolFrameError,
    build_16b_cmd,
    build_bigdata_cmd,
    chunk_bytes,
    verify_16b_packet,
)
from core.config import (
    DEFAULT_BIGDATA_TIMEOUT,
    DEFAULT_BLE_ADAPTER,
    DEFAULT_DEVICE_MAC,
    DEFAULT_DEVICE_NAME,
    DEFAULT_MAX_RETRIES,
    DEFAULT_RESPONSE_TIMEOUT,
    DEFAULT_SCAN_TIMEOUT,
)
from core.protocol.constants import (
    BIGDATA_NOTIFY_UUID,
    BIGDATA_WRITE_UUID,
    CMD_PUSH_73,
    CMD_PUSH_78,
    DIS_FW_REV_UUID,
    DIS_HW_REV_UUID,
    UART_NOTIFY_UUID,
    UART_WRITE_UUID,
)


class WatchCommandError(RuntimeError):
    """Raised when the watch replies with error bit 0x80 set or rejects a command."""


class WatchTransportProtocol(Protocol):
    """Abstract transport interface so SyncEngine can be tested with a mock transport."""

    @property
    def address(self) -> str: ...

    @property
    def device_name(self) -> str | None: ...

    async def read_device_info(self) -> tuple[str | None, str | None]: ...

    async def send_16b_fire_and_forget(self, cmd_id: int, payload: bytes = b"") -> bytes: ...

    async def send_16b_single(
        self, cmd_id: int, payload: bytes = b"", timeout: float = DEFAULT_RESPONSE_TIMEOUT
    ) -> bytes: ...

    async def send_16b_multi(
        self,
        cmd_id: int,
        payload: bytes,
        on_packet: Callable[[bytes], bool],
        timeout: float = DEFAULT_RESPONSE_TIMEOUT,
    ) -> list[bytes]: ...

    async def send_bigdata(
        self, cmd_id: int, payload: bytes = b"", timeout: float = DEFAULT_BIGDATA_TIMEOUT
    ) -> BigDataFrame: ...


class WatchBLEClient:
    """Managed async context manager for HK13_XXXX GATT communication."""

    def __init__(
        self,
        device_name: str = DEFAULT_DEVICE_NAME,
        device_mac: str = DEFAULT_DEVICE_MAC,
        os_address: str | None = None,
        cached_address: str | None = None,
        adapter: str | None = DEFAULT_BLE_ADAPTER,
        scan_timeout: float = DEFAULT_SCAN_TIMEOUT,
        direct_connect_timeout: float = 10.0,
        max_retries: int = DEFAULT_MAX_RETRIES,
        on_push: Callable[[bytes], None] | None = None,
        raw_logger: Callable[[str, bytes], None] | None = None,
    ) -> None:
        self._device_name = device_name
        self._device_mac = device_mac
        self._os_address = os_address
        self._cached_address = cached_address
        self._adapter = adapter
        self._scan_timeout = scan_timeout
        self._direct_connect_timeout = direct_connect_timeout
        self._max_retries = max_retries
        self._on_push = on_push
        self._raw_logger = raw_logger

        self._client: BleakClient | None = None
        self._target: BLEDevice | str | None = None
        self._cmd_lock = asyncio.Lock()

        # Active 16B waiter state
        self._active_16b_cmd: int | None = None
        self._active_16b_cb: Callable[[bytes], None] | None = None

        # Active BigData waiter state
        self._bd_reassembler: BigDataReassembler | None = None
        self._bd_future: asyncio.Future[BigDataFrame] | None = None

    @property
    def address(self) -> str:
        if self._client is not None:
            return str(self._client.address)
        return self._os_address or self._device_mac

    @property
    def device_name(self) -> str | None:
        if isinstance(self._target, BLEDevice) and self._target.name:
            return self._target.name
        return self._device_name

    def _log_raw(self, direction: str, data: bytes) -> None:
        if self._raw_logger is not None:
            self._raw_logger(direction, data)

    def _handle_uart_notify(self, _sender: int, data_ba: bytearray) -> None:
        data = bytes(data_ba)
        self._log_raw("RX_16B", data)
        if not verify_16b_packet(data):
            return
        cmd_id = data[0] & 0x7F
        if cmd_id in (CMD_PUSH_73, CMD_PUSH_78):
            if self._on_push is not None:
                self._on_push(data)
            return
        if self._active_16b_cb is not None and (
            self._active_16b_cmd is None or cmd_id == self._active_16b_cmd
        ):
            self._active_16b_cb(data)

    def _handle_bigdata_notify(self, _sender: int, chunk_ba: bytearray) -> None:
        chunk = bytes(chunk_ba)
        self._log_raw("RX_BD", chunk)
        if self._bd_reassembler is None or self._bd_future is None or self._bd_future.done():
            return
        try:
            frame = self._bd_reassembler.feed(chunk)
        except ProtocolFrameError as exc:
            self._bd_future.set_exception(exc)
            return
        if frame is not None:
            self._bd_future.set_result(frame)

    async def __aenter__(self) -> "WatchBLEClient":
        resolved_adapter = await resolve_ble_adapter(self._adapter)
        adapter_kwargs: dict[str, Any] = (
            {"adapter": resolved_adapter} if resolved_adapter is not None else {}
        )

        gatt_connect_timeout = max(self._direct_connect_timeout, 20.0)

        if self._os_address:
            self._target = self._os_address
            self._client = BleakClient(
                self._target, timeout=gatt_connect_timeout, **adapter_kwargs
            )
            await self._client.__aenter__()
        else:
            connected = False
            if self._cached_address:
                try:
                    candidate = BleakClient(
                        self._cached_address,
                        timeout=gatt_connect_timeout,
                        **adapter_kwargs,
                    )
                    await candidate.__aenter__()
                    self._target = self._cached_address
                    self._client = candidate
                    connected = True
                except Exception:
                    # Cached address not reachable; fall back to full BLE scan
                    self._client = None

            if not connected:
                last_exc: Exception | None = None
                for attempt in range(2):
                    dev = await discover_watch(
                        self._device_name,
                        self._device_mac,
                        self._scan_timeout,
                        adapter=resolved_adapter,
                    )
                    if dev is None:
                        raise RuntimeError(
                            f"Watch '{self._device_name}' ({self._device_mac}) not found within "
                            f"{self._scan_timeout:.0f}s. Ensure the watch is disconnected from your phone "
                            f"so it resumes BLE advertising."
                        )
                    self._target = dev
                    candidate = BleakClient(
                        self._target, timeout=gatt_connect_timeout, **adapter_kwargs
                    )
                    try:
                        await candidate.__aenter__()
                        self._client = candidate
                        connected = True
                        break
                    except Exception as exc:
                        last_exc = exc
                        self._client = None
                        if attempt == 0:
                            await asyncio.sleep(1.0)
                if not connected and last_exc is not None:
                    raise last_exc

        await asyncio.sleep(0.5)
        await self._client.start_notify(UART_NOTIFY_UUID, self._handle_uart_notify)
        try:
            await self._client.start_notify(BIGDATA_NOTIFY_UUID, self._handle_bigdata_notify)
        except Exception:
            # Some environments may defer BigData until needed, but HK13 exposes it.
            pass
        return self

    async def __aexit__(self, exc_type, exc, tb) -> None:
        if self._client is not None:
            for uuid in (BIGDATA_NOTIFY_UUID, UART_NOTIFY_UUID):
                try:
                    await self._client.stop_notify(uuid)
                except Exception:
                    pass
            await self._client.__aexit__(exc_type, exc, tb)
            self._client = None

    def _require_client(self) -> BleakClient:
        if self._client is None:
            raise RuntimeError("WatchBLEClient is not connected")
        return self._client

    async def read_device_info(self) -> tuple[str | None, str | None]:
        client = self._require_client()
        fw: str | None = None
        hw: str | None = None
        for uuid, target in ((DIS_FW_REV_UUID, "fw"), (DIS_HW_REV_UUID, "hw")):
            try:
                raw = await client.read_gatt_char(uuid)
                text = raw.decode("utf-8", errors="replace").strip("\x00 \r\n")
                if target == "fw":
                    fw = text
                else:
                    hw = text
            except Exception:
                pass
        return fw, hw

    async def send_16b_fire_and_forget(self, cmd_id: int, payload: bytes = b"") -> bytes:
        client = self._require_client()
        pkt = build_16b_cmd(cmd_id, payload)
        async with self._cmd_lock:
            self._log_raw("TX_16B", pkt)
            await client.write_gatt_char(UART_WRITE_UUID, pkt, response=True)
            await asyncio.sleep(0.3)
        return pkt

    async def send_16b_single(
        self,
        cmd_id: int,
        payload: bytes = b"",
        timeout: float = DEFAULT_RESPONSE_TIMEOUT,
    ) -> bytes:
        client = self._require_client()
        pkt = build_16b_cmd(cmd_id, payload)
        last_exc: Exception | None = None

        for attempt in range(1, self._max_retries + 1):
            async with self._cmd_lock:
                fut: asyncio.Future[bytes] = asyncio.get_running_loop().create_future()

                def cb(data: bytes) -> None:
                    if fut.done():
                        return
                    if data[0] & 0x80:
                        fut.set_exception(
                            WatchCommandError(
                                f"Watch returned error for 0x{cmd_id:02X}: {data.hex(' ')}"
                            )
                        )
                    else:
                        fut.set_result(data)

                self._active_16b_cmd = cmd_id & 0x7F
                self._active_16b_cb = cb
                try:
                    self._log_raw("TX_16B", pkt)
                    await client.write_gatt_char(UART_WRITE_UUID, pkt, response=True)
                    return await asyncio.wait_for(fut, timeout=timeout)
                except WatchCommandError:
                    raise
                except (asyncio.TimeoutError, Exception) as exc:
                    last_exc = exc
                finally:
                    self._active_16b_cmd = None
                    self._active_16b_cb = None
            if attempt < self._max_retries:
                await asyncio.sleep(0.4 * attempt)

        raise RuntimeError(
            f"Command 0x{cmd_id:02X} failed after {self._max_retries} attempts: {last_exc}"
        )

    async def send_16b_multi(
        self,
        cmd_id: int,
        payload: bytes,
        on_packet: Callable[[bytes], bool],
        timeout: float = DEFAULT_RESPONSE_TIMEOUT,
    ) -> list[bytes]:
        client = self._require_client()
        pkt = build_16b_cmd(cmd_id, payload)
        collected: list[bytes] = []

        async with self._cmd_lock:
            done_event = asyncio.Event()
            err_holder: list[Exception] = []

            def cb(data: bytes) -> None:
                if done_event.is_set():
                    return
                if data[0] & 0x80:
                    err_holder.append(
                        WatchCommandError(
                            f"Watch returned error for 0x{cmd_id:02X}: {data.hex(' ')}"
                        )
                    )
                    done_event.set()
                    return
                collected.append(data)
                try:
                    if not on_packet(data[1:15]):
                        done_event.set()
                except Exception as exc:
                    err_holder.append(exc)
                    done_event.set()

            self._active_16b_cmd = cmd_id & 0x7F
            self._active_16b_cb = cb
            try:
                self._log_raw("TX_16B", pkt)
                await client.write_gatt_char(UART_WRITE_UUID, pkt, response=True)
                await asyncio.wait_for(done_event.wait(), timeout=timeout)
            finally:
                self._active_16b_cmd = None
                self._active_16b_cb = None

        if err_holder:
            raise err_holder[0]
        return collected

    async def send_bigdata(
        self,
        cmd_id: int,
        payload: bytes = b"",
        timeout: float = DEFAULT_BIGDATA_TIMEOUT,
    ) -> BigDataFrame:
        client = self._require_client()
        frame_bytes = build_bigdata_cmd(cmd_id, payload)
        chunks = chunk_bytes(frame_bytes, getattr(client, "mtu_size", 23))
        last_exc: Exception | None = None

        for attempt in range(1, self._max_retries + 1):
            async with self._cmd_lock:
                self._bd_reassembler = BigDataReassembler(expected_cmd=cmd_id)
                self._bd_future = asyncio.get_running_loop().create_future()
                try:
                    self._log_raw("TX_BD", frame_bytes)
                    for chunk in chunks:
                        await client.write_gatt_char(BIGDATA_WRITE_UUID, chunk, response=True)
                    return await asyncio.wait_for(self._bd_future, timeout=timeout)
                except (asyncio.TimeoutError, ProtocolFrameError, Exception) as exc:
                    last_exc = exc
                finally:
                    self._bd_reassembler = None
                    self._bd_future = None
            if attempt < self._max_retries:
                await asyncio.sleep(0.5 * attempt)

        raise RuntimeError(
            f"BigData 0x{cmd_id:02X} failed after {self._max_retries} attempts: {last_exc}"
        )

    async def stream_16b(
        self,
        start_cmd: int,
        start_payload: bytes,
        stop_cmd: int,
        stop_payload: bytes,
        duration_sec: float,
        on_packet: Callable[[bytes], None],
        stop_early: asyncio.Event | None = None,
    ) -> None:
        """Stream live 16-byte notifications for up to duration_sec and always send stop_cmd."""
        client = self._require_client()
        start_pkt = build_16b_cmd(start_cmd, start_payload)
        stop_pkt = build_16b_cmd(stop_cmd, stop_payload)

        async with self._cmd_lock:
            self._active_16b_cmd = None
            self._active_16b_cb = on_packet
            try:
                self._log_raw("TX_16B", start_pkt)
                await client.write_gatt_char(UART_WRITE_UUID, start_pkt, response=True)
                if stop_early is not None:
                    try:
                        await asyncio.wait_for(stop_early.wait(), timeout=duration_sec)
                    except asyncio.TimeoutError:
                        pass
                else:
                    await asyncio.sleep(duration_sec)
            finally:
                try:
                    self._log_raw("TX_16B", stop_pkt)
                    await client.write_gatt_char(UART_WRITE_UUID, stop_pkt, response=True)
                    await asyncio.sleep(0.5)
                finally:
                    self._active_16b_cmd = None
                    self._active_16b_cb = None

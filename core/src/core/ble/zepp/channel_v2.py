"""ZeppOS Channel V2 framing, MTU chunking, ACK handling, AuthModule2, and EchoModule."""

from __future__ import annotations

import asyncio
import logging
import struct
from collections.abc import Callable
from dataclasses import dataclass, field
from typing import Protocol, runtime_checkable

from core.ble.zepp.constants import (
    CHAR_CHV2_NOTIFY,
    CHAR_CHV2_WRITE,
    CHV2_ACK_STATUS_OK,
    CHV2_FLAG_ENCRYPTED,
    CHV2_FLAG_FIRST,
    CHV2_FLAG_LAST,
    CHV2_FLAG_REQ_ACK,
    CHV2_FRAME_ACK,
    CHV2_FRAME_DATA,
    DEFAULT_ENCRYPTED_MODULES,
    MOD_AUTH2,
    MOD_ECHO,
)
from core.ble.zepp.crypto_b163 import (
    ZeppSessionCrypto,
    build_auth_challenge_payload,
    compute_b163_shared_secret,
    derive_session_crypto,
    generate_b163_keypair,
    o4g_decrypt,
    o4g_encrypt,
)

LOGGER = logging.getLogger(__name__)


class ZeppProtocolError(RuntimeError):
    """Raised on Channel V2 framing, authentication, or module protocol errors."""


@runtime_checkable
class ZeppGattTransportProtocol(Protocol):
    """Abstract GATT transport shared between live Bleak connections and Virtual Twins."""

    @property
    def address(self) -> str: ...

    @property
    def device_name(self) -> str: ...

    @property
    def mtu(self) -> int: ...

    async def start_notify(self, char_uuid: str, callback: Callable[[bytes], None]) -> None: ...

    async def stop_notify(self, char_uuid: str) -> None: ...

    async def write_gatt_char(
        self, char_uuid: str, data: bytes, *, response: bool = False
    ) -> None: ...

    async def read_gatt_char(self, char_uuid: str) -> bytes: ...


def build_channel_v2_packets(
    *,
    module_id: int,
    sess_id: int,
    wire_payload: bytes,
    orig_len: int,
    encrypted: bool = False,
    req_ack: bool = True,
    mtu: int = 244,
) -> list[bytes]:
    """Chunk a Channel V2 module payload into 1+ ATT packets (first=11B hdr, cont=5B hdr)."""
    effective_mtu = max(20, mtu)
    first_cap = max(1, effective_mtu - 11)
    cont_cap = max(1, effective_mtu - 5)

    packets: list[bytes] = []
    offset = 0
    pkt_idx = 0
    total = len(wire_payload)

    while True:
        is_first = pkt_idx == 0
        cap = first_cap if is_first else cont_cap
        chunk = wire_payload[offset : offset + cap]
        offset += len(chunk)
        is_last = offset >= total

        flags = 0
        if is_first:
            flags |= CHV2_FLAG_FIRST
        if is_last:
            flags |= CHV2_FLAG_LAST
        if req_ack:
            flags |= CHV2_FLAG_REQ_ACK
        if encrypted:
            flags |= CHV2_FLAG_ENCRYPTED

        if is_first:
            hdr = struct.pack(
                "<BBBBBIH",
                CHV2_FRAME_DATA,
                flags,
                0x00,
                sess_id & 0xFF,
                pkt_idx & 0xFF,
                orig_len,
                module_id & 0xFFFF,
            )
        else:
            hdr = struct.pack(
                "<BBBBB",
                CHV2_FRAME_DATA,
                flags,
                0x00,
                sess_id & 0xFF,
                pkt_idx & 0xFF,
            )
        packets.append(hdr + chunk)
        pkt_idx += 1
        if is_last:
            break

    return packets


def build_ack_frame(rx_sess_id: int, rx_pkt_idx: int, status: int = CHV2_ACK_STATUS_OK) -> bytes:
    """Build a 5-byte Channel V2 ACK frame."""
    return bytes([CHV2_FRAME_ACK, 0x00, rx_sess_id & 0xFF, status & 0xFF, rx_pkt_idx & 0xFF])


@dataclass(slots=True)
class _RxAssembly:
    sess_id: int
    module_id: int
    orig_len: int
    encrypted: bool
    buf: bytearray = field(default_factory=bytearray)


@dataclass(frozen=True, slots=True)
class ChannelV2Message:
    module_id: int
    sess_id: int
    payload: bytes
    encrypted: bool


class ChannelV2Client:
    """Manages ZeppOS Channel V2 framing, ACKs, encryption, AuthModule2, and EchoModule."""

    def __init__(self, transport: ZeppGattTransportProtocol) -> None:
        self._transport = transport
        self._sess_counter = 0
        self._crypto: ZeppSessionCrypto | None = None
        self._encrypted_modules: set[int] = set(DEFAULT_ENCRYPTED_MODULES)
        self._rx_assemblies: dict[int, _RxAssembly] = {}
        self._rx_queue: asyncio.Queue[ChannelV2Message] = asyncio.Queue()
        self._ack_events: dict[tuple[int, int], asyncio.Event] = {}
        self._pending_acks: list[bytes] = []
        self._ack_task: asyncio.Task[None] | None = None
        self._started = False

    @property
    def transport(self) -> ZeppGattTransportProtocol:
        return self._transport

    @property
    def session_crypto(self) -> ZeppSessionCrypto | None:
        return self._crypto

    @property
    def encrypted_modules(self) -> frozenset[int]:
        return frozenset(self._encrypted_modules)

    def _next_sess_id(self) -> int:
        self._sess_counter = (self._sess_counter % 255) + 1
        return self._sess_counter

    async def start(self) -> None:
        if self._started:
            return
        await self._transport.start_notify(CHAR_CHV2_WRITE, self._on_ch16_notify)
        await self._transport.start_notify(CHAR_CHV2_NOTIFY, self._on_ch17_notify)
        self._started = True

    async def stop(self) -> None:
        if not self._started:
            return
        if self._ack_task is not None and not self._ack_task.done():
            self._ack_task.cancel()
        try:
            await self._transport.stop_notify(CHAR_CHV2_NOTIFY)
        finally:
            await self._transport.stop_notify(CHAR_CHV2_WRITE)
            self._started = False

    def _on_ch16_notify(self, data: bytes) -> None:
        """Handle incoming ACK frames on 00000016."""
        if len(data) >= 5 and data[0] == CHV2_FRAME_ACK:
            rx_sess = data[2]
            rx_pkt = data[4]
            ev = self._ack_events.get((rx_sess, rx_pkt))
            if ev is not None:
                ev.set()

    def _schedule_ack(self, rx_sess_id: int, rx_pkt_idx: int) -> None:
        ack = build_ack_frame(rx_sess_id, rx_pkt_idx)
        loop = asyncio.get_running_loop()
        loop.create_task(self._transport.write_gatt_char(CHAR_CHV2_NOTIFY, ack, response=False))

    def _on_ch17_notify(self, data: bytes) -> None:
        """Reassemble incoming Channel V2 frames on 00000017 and ACK REQ_ACK frames."""
        if len(data) < 5 or data[0] != CHV2_FRAME_DATA:
            return
        flags = data[1]
        rx_sess = data[3]
        rx_pkt = data[4]

        if flags & CHV2_FLAG_REQ_ACK:
            self._schedule_ack(rx_sess, rx_pkt)

        if flags & CHV2_FLAG_FIRST:
            if len(data) < 11:
                return
            orig_len, module_id = struct.unpack("<IH", data[5:11])
            asm = _RxAssembly(
                sess_id=rx_sess,
                module_id=module_id,
                orig_len=orig_len,
                encrypted=bool(flags & CHV2_FLAG_ENCRYPTED),
            )
            asm.buf.extend(data[11:])
            self._rx_assemblies[rx_sess] = asm
        else:
            asm_opt = self._rx_assemblies.get(rx_sess)
            if asm_opt is None:
                return
            asm = asm_opt
            asm.buf.extend(data[5:])

        if flags & CHV2_FLAG_LAST:
            self._rx_assemblies.pop(rx_sess, None)
            raw = bytes(asm.buf)
            if asm.encrypted:
                if self._crypto is None:
                    LOGGER.warning(
                        "Received encrypted Channel V2 frame for mod %d before auth", asm.module_id
                    )
                    return
                payload = o4g_decrypt(self._crypto, asm.sess_id, asm.orig_len, raw)
            else:
                payload = raw[: asm.orig_len] if asm.orig_len <= len(raw) else raw
            self._rx_queue.put_nowait(
                ChannelV2Message(
                    module_id=asm.module_id,
                    sess_id=asm.sess_id,
                    payload=payload,
                    encrypted=asm.encrypted,
                )
            )

    async def send_module(
        self,
        module_id: int,
        payload: bytes,
        *,
        encrypted: bool | None = None,
        req_ack: bool = True,
        ack_timeout: float = 3.0,
    ) -> int:
        """Send a framed module message over 00000016, encrypting if required."""
        sess_id = self._next_sess_id()
        use_enc = (module_id in self._encrypted_modules) if encrypted is None else encrypted
        if use_enc:
            if self._crypto is None:
                raise ZeppProtocolError(f"Module {module_id} requires encryption before auth")
            wire = o4g_encrypt(self._crypto, sess_id, payload)
        else:
            wire = payload

        packets = build_channel_v2_packets(
            module_id=module_id,
            sess_id=sess_id,
            wire_payload=wire,
            orig_len=len(payload),
            encrypted=use_enc,
            req_ack=req_ack,
            mtu=self._transport.mtu,
        )
        for pkt_idx, pkt in enumerate(packets):
            ev: asyncio.Event | None = None
            if req_ack:
                ev = asyncio.Event()
                self._ack_events[(sess_id, pkt_idx)] = ev
            try:
                await self._transport.write_gatt_char(CHAR_CHV2_WRITE, pkt, response=False)
                if ev is not None:
                    await asyncio.wait_for(ev.wait(), timeout=ack_timeout)
            finally:
                if req_ack:
                    self._ack_events.pop((sess_id, pkt_idx), None)
        return sess_id

    async def wait_for_response(
        self,
        expected_module_id: int,
        *,
        prefix: bytes | None = None,
        timeout: float = 10.0,
    ) -> ChannelV2Message:
        """Wait for a Channel V2 message matching module_id (and optional payload prefix)."""
        deadline = asyncio.get_running_loop().time() + timeout
        while True:
            remaining = deadline - asyncio.get_running_loop().time()
            if remaining <= 0:
                raise TimeoutError(
                    f"Timed out waiting for Channel V2 response from mod {expected_module_id}"
                )
            msg = await asyncio.wait_for(self._rx_queue.get(), timeout=remaining)
            if msg.module_id != expected_module_id:
                LOGGER.debug(
                    "Ignoring unsolicited Channel V2 frame from mod %d (waiting for %d)",
                    msg.module_id,
                    expected_module_id,
                )
                continue
            if prefix is not None and not msg.payload.startswith(prefix):
                LOGGER.debug(
                    "Ignoring non-matching mod %d payload %s (expected prefix %s)",
                    msg.module_id,
                    msg.payload[:8].hex(),
                    prefix.hex(),
                )
                continue
            return msg

    async def request(
        self,
        module_id: int,
        payload: bytes,
        *,
        expected_prefix: bytes | None = None,
        encrypted: bool | None = None,
        timeout: float = 10.0,
    ) -> bytes:
        """Send a request to `module_id` and return the matching response payload."""
        await self.send_module(module_id, payload, encrypted=encrypted)
        msg = await self.wait_for_response(module_id, prefix=expected_prefix, timeout=timeout)
        return msg.payload

    async def authenticate(
        self,
        auth_key: bytes,
        *,
        client_priv_24: bytes | None = None,
        timeout: float = 10.0,
    ) -> ZeppSessionCrypto:
        """Execute AuthModule2 (Mod 130) Phase 2 B-163 ECDH + AES-128-ECB handshake."""
        if len(auth_key) != 16:
            raise ZeppProtocolError(f"authKey must be 16 bytes, got {len(auth_key)}")

        # Step 1: Query auth info
        await self.request(MOD_AUTH2, b"\x00", encrypted=False, timeout=timeout)

        # Step 2: Ephemeral NIST B-163 ECDH
        priv_24, pub_48 = generate_b163_keypair(client_priv_24)
        ecdh_resp = await self.request(
            MOD_AUTH2,
            b"\x04\x02\x00\x02" + pub_48,
            expected_prefix=b"\x10\x04",
            encrypted=False,
            timeout=timeout,
        )
        if len(ecdh_resp) < 3 + 16 + 48 or ecdh_resp[2] != 0x01:
            raise ZeppProtocolError(
                f"AuthModule2 ECDH failed: status=0x{ecdh_resp[2]:02x} len={len(ecdh_resp)}"
            )
        random_16 = ecdh_resp[3:19]
        strap_pub_48 = ecdh_resp[19:67]

        shared_24 = compute_b163_shared_secret(priv_24, strap_pub_48)
        crypto = derive_session_crypto(shared_24, auth_key)

        # Step 3: Challenge verification
        challenge_cmd = build_auth_challenge_payload(auth_key, crypto.session_key, random_16)
        chal_resp = await self.request(
            MOD_AUTH2,
            challenge_cmd,
            expected_prefix=b"\x10\x05",
            encrypted=False,
            timeout=timeout,
        )
        if len(chal_resp) < 3 or chal_resp[2] != 0x01:
            status = chal_resp[2] if len(chal_resp) >= 3 else -1
            raise ZeppProtocolError(f"AuthModule2 challenge rejected (status={status})")

        self._crypto = crypto
        return crypto

    async def discover_encrypted_modules(self, *, timeout: float = 5.0) -> frozenset[int]:
        """Query EchoModule (Mod 0, cmd 0x03) to discover which modules require o4g encryption."""
        try:
            resp = await self.request(MOD_ECHO, b"\x03", encrypted=False, timeout=timeout)
        except Exception:
            LOGGER.debug("EchoModule 0x03 unavailable; keeping default encrypted module set")
            return self.encrypted_modules

        # Response format: [0x04, status, count, mod_id_u16_le...] or raw u16 list
        if len(resp) >= 3 and resp[0] == 0x04 and resp[1] == 0x01:
            count = resp[2]
            parsed: set[int] = set()
            for i in range(count):
                off = 3 + i * 2
                if off + 2 <= len(resp):
                    parsed.add(struct.unpack_from("<H", resp, off)[0])
            if parsed:
                self._encrypted_modules = parsed
        return self.encrypted_modules

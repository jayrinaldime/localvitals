"""Amazfit Helio Strap (stuttgartw) ZeppOS Channel V2 / GDSP local BLE driver."""

from core.ble.zepp.channel_v2 import (
    ChannelV2Client,
    ChannelV2Message,
    ZeppGattTransportProtocol,
    ZeppProtocolError,
    build_ack_frame,
    build_channel_v2_packets,
)
from core.ble.zepp.constants import (
    DRIVER_ID_ZEPP_HELIO_STRAP,
    HELIO_STRAP_CONFIG_SCHEMA,
    ZEPP_SECRET_PREFIX,
)
from core.ble.zepp.crypto_b163 import (
    ZeppCryptoError,
    ZeppSessionCrypto,
    build_auth_challenge_payload,
    compute_b163_shared_secret,
    derive_session_crypto,
    generate_b163_keypair,
    o4g_decrypt,
    o4g_encrypt,
)
from core.ble.zepp.driver import (
    BleakZeppTransport,
    ZeppHelioStrapDriver,
    convert_sleep_0x48_to_sessions,
    rollup_activity_0x01_to_activity_15m,
    rollup_activity_0x01_to_hr_5m,
    rollup_hrv_0x49_to_30m,
    rollup_spo2_0x25_to_hourly,
    rollup_stress_0x13_to_30m,
)
from core.ble.zepp.gdsp import GdspClient, GdspHeader, GdspSegment

__all__ = [
    "BleakZeppTransport",
    "ChannelV2Client",
    "ChannelV2Message",
    "DRIVER_ID_ZEPP_HELIO_STRAP",
    "GdspClient",
    "GdspHeader",
    "GdspSegment",
    "HELIO_STRAP_CONFIG_SCHEMA",
    "ZEPP_SECRET_PREFIX",
    "ZeppCryptoError",
    "ZeppGattTransportProtocol",
    "ZeppHelioStrapDriver",
    "ZeppProtocolError",
    "ZeppSessionCrypto",
    "build_ack_frame",
    "build_auth_challenge_payload",
    "build_channel_v2_packets",
    "compute_b163_shared_secret",
    "convert_sleep_0x48_to_sessions",
    "derive_session_crypto",
    "generate_b163_keypair",
    "o4g_decrypt",
    "o4g_encrypt",
    "rollup_activity_0x01_to_activity_15m",
    "rollup_activity_0x01_to_hr_5m",
    "rollup_hrv_0x49_to_30m",
    "rollup_spo2_0x25_to_hourly",
    "rollup_stress_0x13_to_30m",
]

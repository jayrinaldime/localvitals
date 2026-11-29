"""Notification push (`0x72`) packet builders for QCWireless / Oudmon watches."""

from __future__ import annotations

CMD_NOTIFICATION_PUSH = 0x72
DEFAULT_NOTIFY_TYPE = 0x05  # Generic app notification type on QCWireless/Oudmon watches


def build_notification_packets(message: str, msg_type: int = DEFAULT_NOTIFY_TYPE) -> list[bytes]:
    """Build 0x72 notification payloads (`[msg_type, total_pkts, pkt_idx, utf8[:11]]`).

    Matches decompiled `V6/n.java` constructor `n(int total, int idx, byte type, byte[] chunk)`.
    """
    encoded = (message.strip() or "Alert").encode("utf-8")
    # Limit to at most 4 packets (~44 bytes) — HK13_XXXX is screenless and only needs the buzz.
    encoded = encoded[:44]
    chunks = [encoded[i : i + 11] for i in range(0, len(encoded), 11)] or [b"Alert"]
    total = len(chunks)
    return [
        bytes([msg_type & 0xFF, total & 0xFF, idx & 0xFF]) + chunk
        for idx, chunk in enumerate(chunks)
    ]

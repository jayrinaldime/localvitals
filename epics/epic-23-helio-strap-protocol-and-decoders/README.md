# Epic 23: Amazfit Helio Strap — Protocol Investigation, Decoders &amp; Clean-Room Spec

**Status:** `Completed`

## Goal
Close every remaining wire-level unknown for the **Amazfit Helio Strap** (`stuttgartw`) before writing production driver code—decoding the remaining overnight/daily GDSP binary streams and on-strap control writes against the decompiled Zepp APK + one live overnight wear capture, publishing an anonymized clean-room protocol spec (`docs/amazfit_helio_strap_spec.md`), and capturing anonymized golden test fixtures so Epics 24–27 can be refined and verified without hardware.

> **Roadmap Spec:** [`roadmap/ble_amazfit_helio_strap.md`](../../roadmap/ble_amazfit_helio_strap.md)  
> **Scope:** `docs/amazfit_helio_strap_spec.md` · `core/tests/fixtures/zepp/` · `epics/epic-24..27/` refinements (no production runtime changes yet).  
> **Privacy Rule (`AGENTS.md` Rule 7):** Strictly scrub all real MAC addresses, serial numbers, Zepp User IDs, and 16-byte `authKey`s from all specs, fixtures, and artifacts.

---

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 23.1<br/>Overnight &amp; Remaining<br/>GDSP Binary Decoders"] --> S3["Story 23.3<br/>Clean-Room Spec, Golden<br/>Fixtures &amp; Plan Refinement"]
    S2["Story 23.2<br/>Control Writes, Pagination<br/>&amp; BLE Adv Cadence"] --> S3
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 23.1](./story-23.1-overnight-and-remaining-gdsp-decoders.md) | Investigation / `docs/` | Overnight &amp; Remaining GDSP Binary Stream Decoders (`0x48`, `0x13`, `0x49`/`0x4E`, `0x38`, `0x26`/`0x4A`, `0x3A`, `0x0D`, `0x11`, `0x06`/`0x3B`, Mod `73`) | `[x]` Completed |
| [Story 23.2](./story-23.2-control-writes-pagination-and-adv-cadence.md) | Investigation / `docs/` | Control Write Formats (`0x2A2B`, Mod `10`/`15`/`23`), GDSP Multi-Segment Pagination &amp; Idle BLE Advertising Cadence | `[x]` Completed |
| [Story 23.3](./story-23.3-clean-room-spec-and-golden-fixtures.md) | `docs/`, `core/tests/fixtures/` | Clean-Room `docs/amazfit_helio_strap_spec.md`, Anonymized Golden Fixtures &amp; Epics 24–27 Refinement | `[x]` Completed |

---

## Verification &amp; Completion Gate
- All 10 Phase 0 investigation items verified against decompiled Zepp APK and live strap dumps (including 1 overnight wear cycle).
- `docs/amazfit_helio_strap_spec.md` and `core/tests/fixtures/zepp/` pass a strict privacy grep check (zero real MAC/key/serial/UID leaks).
- Epics 24–27 updated with any newly discovered wire/schema nuances before starting Epic 24.

# Body Scale Metrics: Plain-Language Explainers & Simplification

**Status:** Planned  
**Scope:** `android_app` (`BodyScaleSheets.kt`), `web_dashboard` (`BodyScaleModals.tsx`)

---

## Problem Statement

While the **All Metrics** and **Scale Weigh-In** views expose rich body-composition data from the Omron smart scale, several terms and derived indices feel overly technical for everyday reading without inline context:

1. **FFMI & FMI:** Users see `FFMI` (Fat-Free Mass Index) and `FMI` (Fat Mass Index) as bare acronyms with numbers, with no explanation of what they mean or what a healthy range looks like.
2. **Fat Terminology Overlap (`Body Fat`, `Subcutaneous Fat`, `Visceral Fat`):** Seeing `Body Fat`, `Subcutaneous Fat`, and `Visceral Fat` in the same **All Metrics** view is confusing without a short explanation of how they relate (`Body Fat` = total fat; `Subcutaneous Fat` = under-the-skin fat, also broken down segmentally; `Visceral Fat` = deep fat around organs).
3. **Technical Tone:** In general, the **All Metrics** / body-weight detail view leans technical and would benefit from plain-language labels, subtle helper subtitles, or tap-to-explain info popovers.

---

## Proposed Future Enhancements

- **Inline Plain-Language Subtitles / Info Popovers (`?`):**
  - Tap-to-open info modal or expandable helper text on technical metrics (`FFMI`, `FMI`, `Subcutaneous Fat`, `Visceral Fat`, `BMR`, `Muscle / Fat`).
  - Example plain-language copy:
    - **FFMI (Fat-Free Mass Index):** Lean mass adjusted for height (`lean kg / m²`) — shows how much muscle/lean tissue you carry for your height.
    - **FMI (Fat Mass Index):** Fat mass adjusted for height (`fat kg / m²`) — isolates body fat independently of muscle mass.
    - **Body Fat:** Total body fat percentage (under-the-skin + internal fat).
    - **Subcutaneous Fat:** Fat stored just under the skin (measured whole-body and by Arms / Trunk / Legs).
    - **Visceral Fat:** Deep fat stored around internal organs (scale level `1–30`, `1–9.5` normal).
- **Optional "Simple vs Detailed" or Progressive Disclosure:**
  - Keep the top summary clean and approachable while letting users tap any metric card for its formula, meaning, and healthy reference range.

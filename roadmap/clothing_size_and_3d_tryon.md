# Feature: Clothing Size Fit Advisor & 3D Garment Try-On

> **Status:** Planned (depends on [`ble_body_tape_measure.md`](./done/ble_body_tape_measure.md) / `body_measurements` & [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md))  
> **Target Components:** `core/` (fit engine + size-chart schemas) + `web_dashboard/` (Three.js garment overlay, fit heatmap & URL/screenshot ingestion) + optional `android_app/` + offline Blender (`bpy`) asset pipeline + optional Google Colab GPU workbench  
> **Related Roadmap:** [`ble_body_tape_measure.md`](./done/ble_body_tape_measure.md) · [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) · [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md)  
> **Investigation:** [`docs/clothing_3d_pipeline_investigation.md`](../docs/clothing_3d_pipeline_investigation.md)

---

## Problem Statement

Online clothing stores (e.g., Amazon, Zara, and other retailers) use inconsistent sizing (`S` / `M` / `L` / `XL` / `3XL`), frequently mix **body measurements** with **garment measurements**, and often lock size charts inside JavaScript modals or product images. Even when you already have exact full-body circumferences logged via [`ble_body_tape_measure.md`](./done/ble_body_tape_measure.md) and a metrically accurate 3D avatar in [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md), manually converting units, checking ease/stretch, and picturing how a garment will fit is tedious and error-prone.

---

## Goal

Turn a product URL, pasted size chart, or screenshot into:
1. A **metric size recommendation** (`S`–`3XL`) with per-zone fit notes (*tight*, *ideal*, *loose*) computed locally against your `body_measurements`.
2. An **interactive 3D garment preview & fit-tension heatmap** rendered directly on your `hm08` 3D body avatar in `web_dashboard/` using Blender-authored parametric `.glb` templates.

---

## Planned Architecture

```
[1. Ingestion: Chrome MCP / Paste / Screenshot]
       │  (DOM HTML table, size-chart image, product photo)
       ▼
[2. Vision-LLM Extractor]
       │  Outputs strict JSON:
       │  • SizeChart (S..3XL -> chest/waist/hips/shoulders/sleeve/length in cm)
       │  • GarmentSpec (category, cut, neckline, sleeves, fabric stretch, color/texture)
       ▼
[3. Local Metric Fit Engine (core/)]
       │  Compares user's body_measurements + fit preference vs. SizeChart
       │  Outputs recommended size + per-zone ease deltas (cm)
       ▼
[4. 3D Garment Overlay & Fit Heatmap (web_dashboard/ Three.js)]
       │  Drives Blender-authored parametric .glb shape keys at 60 fps
       │  Toggles Natural View vs. Red/Green/Blue Fit Tension Heatmap
       ▼
[5. Optional Google Colab GPU Workbench]
          Batch Blender Cycles OptiX QA renders + optional anonymous 2D VTON / HQ drape
```

---

## Planned Capabilities

1. **Multi-Input Product & Size-Chart Ingestion (`web_dashboard/` & Chrome MCP):**
   - **Real-Browser Capture (Chrome DevTools MCP):** Open or inspect an active Chrome tab on JS-heavy retail pages (Amazon, Zara, etc.) to extract HTML size-chart tables directly from the DOM or capture targeted screenshots of image-only size charts and product photos. Any login or anti-bot/CAPTCHA challenge is handled directly by the user in the visible browser window.
   - **Always-Available Fallbacks:** Support pasting raw size-chart text/HTML or uploading/sharing screenshots of the size chart and product image so blocked sites still work reliably.

2. **Vision-LLM Size Chart & Garment Spec Extraction:**
   - Use a Vision LLM (rather than brittle raw OCR) to parse both table structure and product imagery into a validated Pydantic v2 schema:
     - **Size Chart:** Normalize all sizes (`XXS`–`4XL`, numeric waist/chest sizes) to canonical `cm` per landmark (`chest`, `waist`, `hips`, `shoulder_width`, `sleeve_length`, `inseam`, `garment_length`).
     - **Measurement Type Flag:** Distinguish *body-measurement* charts ("fits a 96–101 cm chest") from *garment-measurement* charts ("laid-flat chest = 54 cm").
     - **Garment Spec:** Category (`tshirt`, `button_shirt`, `hoodie`, `jacket`, `trousers`, `shorts`, `dress`), cut (`slim`, `regular`, `oversized`, `cropped`), neckline/collar, sleeve/hem length, fabric stretch class (`rigid`, `low_stretch`, `medium_stretch`, `high_stretch`), dominant color(s), and optional cropped front graphic/fabric swatch.

3. **Local Metric Size & Fit Recommendation Engine (`core/`):**
   - Compare the user's latest `body_measurements` (from [`ble_body_tape_measure.md`](./done/ble_body_tape_measure.md)) against every size in the parsed chart, factoring in body-vs-garment conversion, fabric stretch allowance, and user fit preference (`slim` / `regular` / `relaxed`).
   - Output:
     - Best overall size (e.g., **M**), plus split-fit warnings when torso and waist/hips diverge (e.g., *"M fits chest; waist will be loose"* or *"L needed for shoulders; M fits waist"*).
     - Per-zone ease deltas in `cm` / `in`.
   - Optionally persist saved/evaluated garments in SQLite (`clothing_fit_checks`) so you can compare past purchases and actual fit feedback over time.

4. **Blender-Authored Parametric `.glb` Garment Library (Offline `bpy` Pipeline):**
   - Use Gemini + Blender Python (`bpy`) at **build time** (with the MakeHuman `hm08` mesh as the reference mannequin) to generate a clean, UV-mapped library of base garment `.glb` templates (`tshirt`, `button_shirt`, `hoodie`, `jacket`, `trousers`, `shorts`, `dress`).
   - Author **Blender Shape Keys** (morph targets) on each template for `chest`, `waist`, `hips`, `shoulder_width`, `sleeve_length`, and `hem_length` so Three.js can morph any template to match a specific size chart without running Blender per URL.

5. **Real-Time 3D Garment Overlay & Fit Tension Heatmap (`web_dashboard/`):**
   - Load the matching parametric `.glb` template onto the user's `hm08` 3D body in Three.js and drive its shape keys to the selected size (`S` / `M` / `L` / `XL` / `3XL`).
   - Apply extracted garment color and optional cropped texture/print onto the template's UV map.
   - Support two instant viewing modes:
     - **Natural View:** Clean studio preview of proportion, sleeve length, and hem length on your body.
     - **Fit Tension Heatmap:** Color-code mesh zones against your actual body surface—**Red/Orange** (*tight / pulling*), **Green** (*ideal ease*), **Blue** (*loose / baggy*).

6. **Optional Google Colab GPU Workbench:**
   - Use Google Colab's GPU allocation strictly for **heavy offline or on-demand GPU tasks**, never as an always-on server or for basic OCR:
     - **Cycles OptiX GPU QA:** Render 360° multi-angle verification sheets when authoring/updating Blender garment templates.
     - **On-Demand Photorealistic Try-On / HQ Drape:** Run GPU-accelerated 2D Virtual Try-On (VTON) or high-resolution drape previews using an **anonymous clay mannequin render/mesh** + public product photo.

---

## Privacy & Local-First Boundaries

- **Personal data stays local:** `body_measurements`, `body_weight_logs`, `body_height_logs`, progress photos, and your 3D avatar remain strictly on your local hardware (`core/` + `web_dashboard/`).
- **Minimal external payload:** Only public product images/size-chart snippets are sent to the Vision LLM (or run against a self-hosted local vision model). Any optional Colab GPU job receives only anonymous mannequin geometry/renders with zero personal identifiers.

---

## Open Design Questions

- **Garment Template Coverage:** Start with the highest-value upper/lower basics (`tshirt`, `button_shirt`, `hoodie`, `trousers`) aligned to `hm08` A-pose before expanding to dresses/outerwear.
- **Lay-Flat vs. Circumference Conversion:** Define conservative default ease tables per garment category and fabric stretch (and allow user calibration from 1–2 known well-fitting garments).
- **Lightweight Cloth Simulation in Browser:** Evaluate whether landmark radial clamping + tension heatmap is sufficient for v1, or if a minimal JS/WASM XPBD pass adds meaningful visual clarity without hurting 60 fps responsiveness.

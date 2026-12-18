# Feature: 3D Interactive Body Measurement Visualization

> **Status:** Prototype (standalone web prototype on branch `prototype/body-3d-visualization`; not yet integrated into `main` / `web_dashboard/`)  
> **Target Components:** `web_dashboard/` (primary) + `core/` (shared body measurements & profile data) + optional `android_app/`  
> **Related Roadmap:** [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`ble_body_tape_measure.md`](./done/ble_body_tape_measure.md) · [`ble_body_weight_scale.md`](./done/ble_body_weight_scale.md) · [`done/gym_workout_tracking.md`](./done/gym_workout_tracking.md) · [`android_mobile_app.md`](./done/android_mobile_app.md)

---

## Problem Statement

Raw circumference numbers and 2D trend charts make it hard to intuitively perceive overall body proportions, silhouette, and physique changes over time. Seeing your logged measurements mapped onto an interactive 3D human figure—capable of moving and striking poses—turns abstract numbers into a clear visual picture of body shape and progress.

---

## Goal

Build a local-first, interactive **3D human body figure** in `web_dashboard` driven by logged body measurements (`body_measurements`, plus the already-implemented `body_weight_logs`, `body_height_logs`, and profile `sex`/`birth_year` fields from `D-019`) that can be freely rotated, posed, and animated to inspect body shape and track visual changes over time.

---

## Planned Capabilities

1. **Metrically Accurate & Anatomically Realistic Body Shaping:**
   - Render a rigged, anatomically proportioned 3D human avatar in the browser (e.g., Three.js / React Three Fiber with locally bundled assets—100% offline, zero external CDNs).
   - **True-to-measurement accuracy:** Every logged dimension (height, weight, body fat %, neck, shoulders, chest, waist, hips, left/right biceps, forearms, thighs, calves) must correspond to the actual real-world scale and virtual tape-measure circumference on the 3D mesh (targeting tight perimeter accuracy, e.g., within `±0.5 cm`), rather than rough visual approximations.
   - **Realistic human-body growth (not naïve uniform scaling):** When a measurement increases or decreases—for example, a larger waistline—the figure should expand the way a real human body does:
     - **Directional anatomical expansion:** Waist growth expands primarily forward (abdomen) and laterally (flanks/obliques) with natural soft-tissue falloff into the ribcage and hips, rather than inflating uniformly backward through the spine like a cylinder.
     - **Region-appropriate tissue distribution:** Chest, shoulders, arms, hips/glutes, thighs, and calves deform according to realistic human anatomy (and body fat % / weight context when provided), keeping joint areas and skeletal proportions natural across a wide range of body sizes.
   - **Anthropometric inference for unmeasured zones:** When only a subset of measurements is logged, infer unmeasured regions from real human anthropometric correlations (height + weight + logged circumferences) so overall proportions remain realistic.
2. **Free Camera Controls & View Presets:**
   - Smooth 360° orbit, pan, and zoom so you can inspect proportions from every angle.
   - One-click camera presets (Front, Side, Back, Three-Quarter, Upper Body, Lower Body) plus optional slow turntable auto-rotation.
3. **Poses & Animated Movement:**
   - Selectable **static poses** to evaluate silhouette and proportions clearly (e.g., Neutral / A-Pose, Relaxed Standing, Athletic Stance, Side Profile, Front Double Biceps / Flexed, Hands-on-Hips).
   - Smooth **motion playback & pose transitions** (e.g., gentle weight shift, slow turn, walking-in-place, or smooth interpolation between poses) so body shape can be inspected dynamically rather than only as a static mannequin.
4. **Visual Before & After Comparison (Motivation & Accountability):**
   - Select any **Start Date → End Date** (with quick presets like *Past 30 Days*, *Past 90 Days*, *Past Year*, or custom dates) to make real-world body changes unmistakable—both to celebrate progress and to clearly see unwanted gain.
   - **Multiple comparison views** (all synchronized in camera angle and pose):
     - **Side-by-Side:** Start Date figure next to End Date figure, orbiting and posing in lockstep.
     - **Ghost Silhouette Overlay:** Translucent "Before" shell overlaid directly on the "After" body so added or lost volume (e.g., a `+4 in` waist gain or `-2 in` waist loss) stands out immediately in 3D space.
     - **Animated Morph / Timeline Scrubber:** Smoothly play or scrub from Start Date to End Date to watch the body physically transform across logged dates.
     - **Delta Heatmap & 3D Callouts:** Color-coded surface/ring highlights and concise on-body callout badges paired with a plain-language summary card (e.g., *"Past 30 days: Weight +3.5 kg · Waist +4.0 in"*) so every changed region is immediately clear at a glance.
5. **Local Body Progress Photo Uploads & Comparison:**
   - Upload dated progress photos (e.g., Front, Side, Back, or custom poses) directly from `web_dashboard/` or `android_app/`, stored **100% locally** on your own server/disk (zero cloud storage) with date, pose tag, and optional note metadata in the shared database (`core/`).
   - **Before & After Photo Views:** Compare Start Date vs. End Date photos side-by-side or with an interactive split-slider / opacity blend, synchronized alongside the 3D body comparison and measurement deltas for the same date range.
   - **Photo-Assisted 3D Reference (and Future Local CV Fit):** Optionally place a front/side progress photo behind the 3D figure as a translucent alignment backdrop to visually verify body proportions—with a future stretch option for fully local, on-device/on-server silhouette-assisted 3D fitting from front + side photos.
   - **Local Storage Hygiene:** Store image files in a dedicated local data folder (gitignored), strip unnecessary EXIF/GPS metadata on ingest, and offer an optional UI privacy blur toggle when viewing the dashboard around others.
6. **Local-First & Privacy-Preserving:**
   - All 3D rendering, shape fitting, and progress photo storage run strictly on your own hardware (`web_dashboard` / self-hosted server / `android_app`)—no body metrics, photos, or renders ever leave your private network.

---

## Standalone Prototype (`prototype/body-3d-visualization` Branch)

A standalone, zero-backend React + Vite + TypeScript + Three.js prototype has been built on branch **`prototype/body-3d-visualization`** (`body_3d_prototype/`, intentionally kept off `main` until integration into `web_dashboard/`):

- **Male & Female Base Models:** Local CC0 1.0 MakeHuman `hm08` mesh with universal Male & Female macrodetails packed into a `633 KB` binary (`body_mesh.bin` + `body_meta.json`), stationary A-pose, 100% offline.
- **Height & Proportions:** Height (`cm`) with 2.0 m reference ruler, leg-to-torso ratio (inseam), knee height (shin ratio), arm length, and cheek/face fullness (`%`).
- **Metric Deformation & Virtual Tape Solver (`±0.1 cm`):** Per-part sliders & inputs for head (forehead), neck, shoulders width, chest/bust, waist, hips, left/right biceps, forearms, thighs, and calves (with optional L/R linking), directional anatomical growth (forward/lateral waist with anchored spine), and live 3D convex-hull tape-measure rings.
- **Privacy Clothing & Browser Persistence:** Matte black fitted athletic briefs (Male) and briefs + sports bra (Female) rendered as a multi-material mesh group, plus per-gender `localStorage` persistence for measurements, proportions, and 3D camera perspective.

---

## Open Design Questions

- **Anatomical Shape Model & Rigging Pipeline:** Evaluate real-scan-trained statistical/parametric human body models (e.g., **STAR** / **ANNY** / **SMPL-family** or **MakeHuman/MPFB2** anthropometric PCA + directional anatomical morphs) vs. custom blendshapes, factoring in licensing, realistic wide-range waist/torso deformation, skeletal rigging quality, and local bundle size.
- **Exact Virtual Tape-Measure Solver:** Decide whether to run a lightweight optimization pass (either in Python in `core/`/`web_dashboard/` or WASM/JS in the browser) that fits shape parameters so actual mesh cross-section perimeters (convex-hull / tape-measure loops at each landmark) match the user's logged `cm` values accurately, plus caching fitted meshes/parameters per measurement entry.
- **Progress Photo Storage (`core/` & `web_dashboard/`):** Store original/resized photos on the local filesystem (e.g., `data/progress_photos/<YYYY-MM-DD>/`) referenced by a `body_progress_photos` DB table (`taken_date`, `angle`, `file_path`, `note`), keeping SQLite lean and fast while supporting automatic thumbnail generation and optional backup encryption.
- **Visual Style & Lighting:** Choose a clean, non-uncanny default aesthetic (e.g., neutral matte clay / studio mannequin shader with subtle rim lighting and optional contour/wireframe toggle) so body shape reads clearly.
- **Mobile Access (`android_app/`):** Reuse the responsive `web_dashboard` 3D viewport via WebView or provide a lightweight mobile viewer alongside quick measurement entry and camera capture for progress photos.

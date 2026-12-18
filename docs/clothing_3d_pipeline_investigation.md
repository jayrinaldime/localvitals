# Clothing Size Parsing & Blender 3D Garment Pipeline Investigation

> **Date:** 2026-12-06  
> **Related Roadmap:** [`roadmap/clothing_size_and_3d_tryon.md`](../roadmap/clothing_size_and_3d_tryon.md) · [`roadmap/body_measurement_3d_visualization.md`](../roadmap/body_measurement_3d_visualization.md) · [`roadmap/ble_body_tape_measure.md`](../roadmap/done/ble_body_tape_measure.md)  
> **POC Script:** [`scripts/blender_garment_poc/build_garment_glb.py`](../scripts/blender_garment_poc/build_garment_glb.py) · [`scripts/blender_garment_poc/README.md`](../scripts/blender_garment_poc/README.md)  
> **Ingestion Skill:** [`.agents/skills/clothing-product-inspector/SKILL.md`](../.agents/skills/clothing-product-inspector/SKILL.md)  
> **3D Prototype Integration:** Branch `prototype/body-3d-visualization` (`body_3d_prototype/src/body/garmentFit.ts`, `BodyViewport.tsx`, `App.tsx`)

---

## 1. Key Findings from Retail Page Testing

Testing real retail listings (`B0HDQ7H9DL`, `B0CN9QC2LP`, `B0DY2Y7499`, `B0FKGRVXW6`) via Chrome DevTools MCP revealed three practical constraints:

1. **Size charts are rarely HTML tables:** Many listings omit HTML size-guide modals and instead place the dimension diagram inside the **product image gallery** (e.g., 4th–7th image) or the **A+ manufacturer description** (`#aplus`).
2. **Garment flat-lay vs. body measurements:** Listings commonly publish finished garment flat-lay dimensions (e.g., `2×` flat chest width, dropped-shoulder widths, ±1–3 cm manual tolerance) rather than body measurements.
3. **Real-browser DOM/screenshot + Vision LLM beats raw OCR:** Using a real Chrome session (Chrome DevTools MCP) handles JS-rendered modals cleanly, while a Vision LLM parses multi-column size-chart images into normalized `cm` JSON (`metadata.json`) far more reliably than raw OCR.

---

## 2. Step 4: Headless Blender `.glb` Garment Asset Generation

We built and verified a headless **Blender 4.2.3 LTS** (`bpy`) pipeline running inside a disposable `debian:bookworm-slim` Docker container on a self-hosted Linux server.

### 2.1 Exact `hm08` Joint & Coordinate Alignment
- `HM08_REF` in [`build_garment_glb.py`](../scripts/blender_garment_poc/build_garment_glb.py) reads the exact `hm08` male landmarks from `body_meta.json` on `prototype/body-3d-visualization`:
  - **Articulated 2-segment arms (`shoulder → elbow → hand`):** `hm08` forearms bend forward (`z = +0.208 m` at the hand). Using a single straight arm vector caused sleeves to miss the forearms; building `sr_in → sr_cap → sr_mid (elbow) → sr_cuff (hand)` with `p_cap` tucked slightly inward at the shoulder seam eliminates shoulder steps and aligns cuffs to the wrists.
  - **Outward leg stance (`upper-leg → knee → ankle`):** `hm08` legs angle outward from `x = ±0.109 m` (hip) → `±0.151 m` (knee) → `±0.194 m` (ankle). Using those exact joint centers prevents straight-tube thigh/calf clipping.
- `to_blender()` converts Three.js Y-up meters to Blender Z-up meters so glTF exports land directly on the 3D human body mesh.

### 2.2 Parametric `bmesh` Geometry & Shape Keys
- **Circumference-to-radii conversion:** `circum_to_radii()` converts `metadata.json` dimensions (`chest_cm`, `waist_cm`, `hips_cm`, `thigh_width_cm`) into elliptical `(rx, rz)` radii in meters.
- **Pants/jeans (`build_pants_garment`):** Bridges waist → hips, then splits a 20-vertex hip ring across a 3-vertex crotch seam (`v_cb`, `v_cm`, `v_cf`) into two aligned 14-vertex leg loops (mirroring left-leg vertex order to prevent twists or crotch gaps).
- **Shape keys (`add_torso_shape_keys`):** Adds `Basis`, `chest_expand`, `waist_expand`, and `hem_length` morph targets exported with `export_apply=False` so Three.js can morph garments live via `morphTargetInfluences`.
- **Modifiers:** Subdivision Surface (`levels=1`, `render_levels=2`) and Solidify (`3 mm` fabric thickness).
- **Multi-size batch generation:** Running `build_garment_glb.py` in a loop across all sizes in `metadata.json` generates per-size `.glb` assets (`M`–`3XL` for jackets, `W28L32`–`W36L32` for jeans) in ~2–4 seconds per size.

### 2.3 Front+Back Photo Atlas & UV Projection
- **Background infill (`_load_cleaned_rgba`):** Using Blender's bundled `numpy`, near-white background pixels (`RGB > 0.76`, low saturation, dilated by 3 px to remove edge halos) are replaced with a tiled interior fabric patch so white margins and inner-leg gaps never bleed onto the 3D mesh.
- **Front+Back 2:1 Atlas (`_build_atlas_image`):** Combines the cleaned front photo (left half `u ∈ [0, 0.5]`) and cleaned back photo or fabric swatch (right half `u ∈ [0.5, 1.0]`) into a single packed `GarmentAtlas` texture wired to `Principled BSDF` **Base Color** + **Bump** (`Strength=0.20`).
- **Region-aware UVs (`project_garment_uvs`):**
  - **Jacket:** Torso front faces map onto the chest/placket region of `angle_1.jpg` (capturing pockets and snap buttons), back faces onto `angle_2.jpg`, and A-pose sleeves onto a clean vertical corduroy swatch rotated along the arm axis.
  - **Jeans:** Waist/hips map across `main.jpg` (capturing pockets, rivets, and fly), while each leg below the crotch maps to its own leg bounding box (`[0.21, 0.38]` and `[0.61, 0.78]`) to avoid inner-leg background gaps.

---

## 3. Step 5: Three.js Multi-Size Overlay, `.mhclo` Proxy Binding & Fit Heatmap (`prototype/body-3d-visualization`)

Implemented and verified in Chrome on `prototype/body-3d-visualization`:

1. **Multi-Size Switcher & Race-Free Loading (`App.tsx`, `BodyViewport.tsx`):**
   - Separate `jacketGroup` / `jeansGroup` scene containers, cached `GLTFLoader` instances, and in-flight load deduplication allow instant switching between `Off`, `M`–`3XL`, and `W28L32`–`W36L32` alongside a live footer fit-delta readout.
2. **`.mhclo`-Style `hm08` Surface Proxy Binding (`garmentFit.ts`):**
   - Each garment vertex is bound on first load to its **4 nearest `hm08` skin vertices** (using a `0.08 m` spatial hash on `basePositions`) and stores its full 3D offset vector `baseDelta = g - anchor`.
   - When the body deforms, preserving `baseDelta` keeps full 3D sleeve/pant volume (avoiding cylindrical collapse) while moving vertices in lockstep with `hm08`.
3. **Stretch-Limited Ease Offset & Honest "Won't Fit" Rule:**
   - **Loose / Ideal (`ease >= 0`):** Expands outward along the body normal proportionally to positive ease.
   - **Tight within fabric stretch (`-maxStretchCm <= ease < 0`):** Clamps cleanly at `+2.5 mm` skin clearance.
   - **Exceeds fabric stretch (`ease < -maxStretchCm`):** Allows intentional skin poke-through (`-8 mm`) so rigid garments that cannot close in real life never fake a visual fit.
4. **Fit Heatmap Toggle:**
   - Switches garment vertex colors to **Bright Red** (*Won't Fit*), **Orange** (*Tight*), **Green** (*Ideal*), or **Blue** (*Loose*).

---

## 4. Lessons Learned for Production Pipeline

1. **Automated Fabric Swatch & Segmentation:** Hardcoded UV crop boxes proved the concept, but production should use a Vision LLM or segmentation mask (`rembg` / SAM) on `main.jpg` to extract background-free front/back masks and an uncreased fabric tile automatically.
2. **Dockerized Headless Blender:** Running Blender 4.2.3 LTS in a minimal `debian:bookworm-slim` container (`libx11-6`, `libxi6`, `libxxf86vm1`, `libxfixes3`, `libxrender1`, `libgl1`, `libglib2.0-0`, `libsm6`, `libxext6`, `libxkbcommon0`) keeps the host clean and generates all 13 `.glb` files in ~35 seconds on CPU.

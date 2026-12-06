"""
Blender (bpy) Proof-of-Concept: Parametric .glb Garment Generator

Builds a parametric, shape-keyed 3D garment mesh (.glb) aligned to the
MakeHuman hm08 coordinate space (1 unit = 1 meter, Y-up in glTF output)
from a parsed product metadata.json (e.g. data/clothing_products/B0FKGRVXW6/metadata.json).

Usage (headless Blender 4.x, e.g. in Google Colab or Docker):
    blender --background --python build_garment_glb.py -- \
        --metadata data/clothing_products/B0FKGRVXW6/metadata.json \
        --size XL \
        --out B0FKGRVXW6_XL.glb \
        --preview B0FKGRVXW6_XL_preview.png
"""

from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Vector

# MakeHuman hm08 male base reference landmarks (meters, Three.js Y-up).
# In Blender's Z-up world, (x, y, z)_threejs -> (x, -z, y)_blender;
# Blender's glTF exporter automatically converts back to Y-up.
HM08_REF = {
    "neck_y": 1.484,
    "shoulder_y": 1.379,
    "shoulder_half_x": 0.186,
    "chest_y": 1.277,
    "waist_y": 1.081,
    "hips_y": 0.924,
    "shoulder_pos": (0.186, 1.379, 0.018),
    "elbow_pos": (0.352, 1.190, 0.016),
    "hand_pos": (0.487, 1.061, 0.208),
    "thigh_pos": (0.112, 0.820, 0.002),
    "knee_pos": (0.151, 0.505, 0.027),
    "ankle_pos": (0.194, 0.085, 0.016),
}


def to_blender(x: float, y_up: float, z_fwd: float) -> Vector:
    """Convert Three.js Y-up meters to Blender Z-up meters."""
    return Vector((x, -z_fwd, y_up))


def clear_scene() -> None:
    bpy.ops.wm.read_factory_settings(use_empty=True)


def add_ring(
    bm: bmesh.types.BMesh,
    center_three: tuple[float, float, float],
    rx: float,
    rz: float,
    segments: int = 24,
    normal_dir: tuple[float, float, float] = (0.0, 1.0, 0.0),
    start_angle: float = 0.0,
) -> list[bmesh.types.BMVert]:
    """Create a closed elliptical loop of vertices in Three.js space."""
    cx, cy, cz = center_three
    n = Vector(normal_dir).normalized()
    ref = Vector((0.0, 0.0, 1.0)) if abs(n.y) > 0.9 else Vector((0.0, 1.0, 0.0))
    u = ref.cross(n).normalized()
    v = n.cross(u).normalized()

    verts: list[bmesh.types.BMVert] = []
    for i in range(segments):
        ang = start_angle + (2.0 * math.pi * i) / segments
        p_three = Vector((cx, cy, cz)) + u * (rx * math.cos(ang)) + v * (rz * math.sin(ang))
        verts.append(bm.verts.new(to_blender(p_three.x, p_three.y, p_three.z)))
    return verts


def bridge_rings(
    bm: bmesh.types.BMesh,
    ring_a: list[bmesh.types.BMVert],
    ring_b: list[bmesh.types.BMVert],
) -> None:
    n = len(ring_a)
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((ring_a[i], ring_a[j], ring_b[j], ring_b[i]))


def circum_to_radii(circum_cm: float, aspect: float = 1.38) -> tuple[float, float]:
    """Convert circumference (cm) to (rx, rz) meters for an elliptical torso/limb."""
    c_m = circum_cm / 100.0
    rz = c_m / (math.pi * (aspect + 1.0))
    rx = aspect * rz
    return rx, rz


def build_upper_garment(size_data: dict) -> bpy.types.Object:
    """Build a parametric torso + collar + shoulder-seated sleeves mesh with shape keys."""
    chest_cm = float(
        size_data.get("chest_cm") or size_data.get("chest_circumference_approx_cm") or 116.0
    )
    garment_len_cm = float(size_data.get("garment_length_cm") or 72.0)
    shoulder_cm = float(size_data.get("shoulder_width_cm") or 50.0)
    sleeve_cm = float(size_data.get("sleeve_length_cm") or 62.0)

    top_y = HM08_REF["neck_y"] - 0.02
    hem_y = top_y - (garment_len_cm / 100.0)
    chest_y = HM08_REF["chest_y"]
    waist_y = HM08_REF["waist_y"]

    chest_rx, chest_rz = circum_to_radii(chest_cm, aspect=1.35)
    waist_rx, waist_rz = chest_rx * 0.96, chest_rz * 0.96
    hem_rx, hem_rz = chest_rx * 0.98, chest_rz * 0.98
    sh_rx = max(chest_rx * 0.92, (shoulder_cm / 100.0) * 0.5)
    sh_rz = chest_rz * 0.85

    bm = bmesh.new()
    segs = 28

    # Torso rings (hem -> waist -> chest -> upper_chest -> shoulder -> neck -> collar)
    r_hem = add_ring(bm, (0.0, hem_y, -0.01), hem_rx, hem_rz, segs)
    r_waist = add_ring(bm, (0.0, waist_y, -0.02), waist_rx, waist_rz, segs)
    r_chest = add_ring(bm, (0.0, chest_y, -0.02), chest_rx, chest_rz, segs)
    r_sh = add_ring(bm, (0.0, HM08_REF["shoulder_y"], 0.01), sh_rx, sh_rz, segs)
    r_neck = add_ring(bm, (0.0, top_y, 0.015), 0.095, 0.085, segs)
    r_collar = add_ring(bm, (0.0, top_y + 0.045, 0.015), 0.105, 0.095, segs)

    bridge_rings(bm, r_hem, r_waist)
    bridge_rings(bm, r_waist, r_chest)
    bridge_rings(bm, r_chest, r_sh)
    bridge_rings(bm, r_sh, r_neck)
    bridge_rings(bm, r_neck, r_collar)

    # Left & Right 2-segment articulated sleeves following hm08 shoulder -> elbow -> hand
    sl_scale = (sleeve_cm / 100.0) / 0.56
    for side in (-1.0, 1.0):
        p_sh = Vector((side * HM08_REF["shoulder_pos"][0], HM08_REF["shoulder_pos"][1], HM08_REF["shoulder_pos"][2]))
        p_el = Vector((side * HM08_REF["elbow_pos"][0], HM08_REF["elbow_pos"][1], HM08_REF["elbow_pos"][2]))
        p_hd = Vector((side * HM08_REF["hand_pos"][0], HM08_REF["hand_pos"][1], HM08_REF["hand_pos"][2]))
        d1 = (p_el - p_sh).normalized()
        d2 = (p_hd - p_el).normalized()
        p_in = Vector((side * sh_rx * 0.62, HM08_REF["shoulder_y"] - 0.045, 0.012))
        p_cap = p_sh + Vector((side * -0.012, -0.022, 0.0))
        p_elbow = p_sh + (p_el - p_sh) * sl_scale
        p_cuff = p_elbow + (p_hd - p_el) * (0.82 * sl_scale)
        s_segs = 18
        sr_in = add_ring(bm, tuple(p_in), 0.068, 0.068, s_segs, normal_dir=tuple(d1))
        sr_cap = add_ring(bm, tuple(p_cap), 0.078, 0.076, s_segs, normal_dir=tuple(d1))
        sr_mid = add_ring(bm, tuple(p_elbow), 0.074, 0.074, s_segs, normal_dir=tuple((d1 + d2).normalized()))
        sr_cuff = add_ring(bm, tuple(p_cuff), 0.062, 0.062, s_segs, normal_dir=tuple(d2))
        bridge_rings(bm, sr_in, sr_cap)
        bridge_rings(bm, sr_cap, sr_mid)
        bridge_rings(bm, sr_mid, sr_cuff)

    mesh = bpy.data.meshes.new("GarmentUpperMesh")
    bm.to_mesh(mesh)
    bm.free()

    obj = bpy.data.objects.new("GarmentUpper", mesh)
    bpy.context.collection.objects.link(obj)
    add_torso_shape_keys(obj, chest_y=chest_y, waist_y=waist_y, hem_y=hem_y)
    return obj


def build_pants_garment(size_data: dict) -> bpy.types.Object:
    """Build a continuous, stitched parametric trousers/jeans mesh with no crotch gap."""
    waist_cm = float(size_data.get("waist_cm") or 84.0)
    hips_cm = float(size_data.get("hips_cm") or 106.0)
    inseam_cm = float(size_data.get("inseam_cm") or 79.0)
    thigh_cm = float(size_data.get("thigh_width_cm") or 61.0)
    hem_w_cm = float(size_data.get("hem_width_cm") or 20.5)

    waist_y = HM08_REF["waist_y"] - 0.03
    hips_y = HM08_REF["hips_y"]
    crotch_y = hips_y - 0.075
    ankle_y = max(0.06, crotch_y - (inseam_cm / 100.0))
    knee_y = (crotch_y + ankle_y) * 0.52

    w_rx, w_rz = circum_to_radii(waist_cm, aspect=1.30)
    h_rx, h_rz = circum_to_radii(hips_cm, aspect=1.32)
    t_rx, t_rz = circum_to_radii(thigh_cm, aspect=1.05)
    cuff_rx, cuff_rz = circum_to_radii(hem_w_cm * 2.0, aspect=1.02)

    bm = bmesh.new()
    # 20 segments starting at pi/2: i=0 is back (-Z), i=5 is right (+X), i=10 is front (+Z), i=15 is left (-X)
    segs = 20
    r_waist = add_ring(bm, (0.0, waist_y, -0.01), w_rx, w_rz, segs, start_angle=math.pi / 2.0)
    r_hips = add_ring(bm, (0.0, hips_y, 0.0), h_rx, h_rz, segs, start_angle=math.pi / 2.0)
    bridge_rings(bm, r_hips, r_waist)

    # 3-vertex crotch seam bridging front-center (10) and back-center (0)
    v_cb = bm.verts.new(to_blender(0.0, crotch_y, -0.025))
    v_cm = bm.verts.new(to_blender(0.0, crotch_y, 0.0))
    v_cf = bm.verts.new(to_blender(0.0, crotch_y, 0.025))

    # Both loops have 14 verts: back(-Z) -> outer(+X or -X) -> front(+Z) -> inner crotch(cf, cm, cb)
    hip_loop_r = [r_hips[i] for i in range(0, 11)] + [v_cf, v_cm, v_cb]
    hip_loop_l = [r_hips[0]] + [r_hips[i] for i in range(19, 9, -1)] + [v_cf, v_cm, v_cb]

    leg_segs = 14
    for side, hip_loop in ((1.0, hip_loop_r), (-1.0, hip_loop_l)):
        tx = side * HM08_REF["thigh_pos"][0]
        kx = side * HM08_REF["knee_pos"][0]
        ax = side * HM08_REF["ankle_pos"][0]
        r_thigh = add_ring(
            bm, (tx, crotch_y - 0.03, HM08_REF["thigh_pos"][2]), t_rx, t_rz, leg_segs, start_angle=math.pi / 2.0
        )
        r_knee = add_ring(
            bm,
            (kx, HM08_REF["knee_pos"][1], HM08_REF["knee_pos"][2]),
            t_rx * 0.80,
            t_rz * 0.80,
            leg_segs,
            start_angle=math.pi / 2.0,
        )
        r_hem = add_ring(
            bm, (ax, ankle_y, HM08_REF["ankle_pos"][2]), cuff_rx, cuff_rz, leg_segs, start_angle=math.pi / 2.0
        )
        # Mirror thigh/knee/hem vertex order on left leg so outer->front->inner matches hip_loop_l
        if side < 0:
            r_thigh = [r_thigh[0]] + list(reversed(r_thigh[1:]))
            r_knee = [r_knee[0]] + list(reversed(r_knee[1:]))
            r_hem = [r_hem[0]] + list(reversed(r_hem[1:]))
        bridge_rings(bm, r_hem, r_knee)
        bridge_rings(bm, r_knee, r_thigh)
        bridge_rings(bm, r_thigh, hip_loop)

    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)

    mesh = bpy.data.meshes.new("GarmentPantsMesh")
    bm.to_mesh(mesh)
    bm.free()

    obj = bpy.data.objects.new("GarmentPants", mesh)
    bpy.context.collection.objects.link(obj)
    return obj


def add_torso_shape_keys(
    obj: bpy.types.Object, chest_y: float, waist_y: float, hem_y: float
) -> None:
    """Add parametric shape keys (morph targets) for Three.js live fitting."""
    obj.shape_key_add(name="Basis", from_mix=False)

    for key_name, target_y, axis_scale in (
        ("chest_expand", chest_y, (0.18, 0.18, 0.0)),
        ("waist_expand", waist_y, (0.18, 0.18, 0.0)),
        ("hem_length", hem_y, (0.0, 0.0, -0.10)),
    ):
        sk = obj.shape_key_add(name=key_name, from_mix=False)
        for idx, v in enumerate(obj.data.vertices):
            dist = abs(v.co.z - target_y)
            weight = max(0.0, 1.0 - dist / 0.18)
            sk.data[idx].co = Vector(
                (
                    v.co.x * (1.0 + axis_scale[0] * weight),
                    v.co.y * (1.0 + axis_scale[1] * weight),
                    v.co.z + axis_scale[2] * weight,
                )
            )


def _load_cleaned_rgba(img_path: Path, is_pants: bool) -> np.ndarray:
    """Load an image as (H, W, 4) float32 and replace near-white background with fabric."""
    img = bpy.data.images.load(str(img_path))
    w, h = img.size
    arr = np.array(img.pixels[:], dtype=np.float32).reshape((h, w, 4))
    bpy.data.images.remove(img)

    rgb = arr[:, :, :3]
    is_bg = (rgb.min(axis=2) > 0.76) & ((rgb.max(axis=2) - rgb.min(axis=2)) < 0.12)
    # Dilate mask by 3px to remove anti-aliased edge halos around inner thighs/hems
    mask = is_bg.copy()
    for dy, dx in ((-2, 0), (2, 0), (0, -2), (0, 2), (-1, -1), (1, 1), (-1, 1), (1, -1)):
        mask |= np.roll(np.roll(is_bg, dy, axis=0), dx, axis=1)

    # Sample a pure fabric patch to infill any masked background pixels
    if is_pants:
        patch = arr[int(h * 0.42) : int(h * 0.56), int(w * 0.62) : int(w * 0.72), :3]
    else:
        patch = arr[int(h * 0.35) : int(h * 0.52), int(w * 0.62) : int(w * 0.72), :3]
    if patch.size == 0:
        patch = rgb[~mask]
    ph, pw = patch.shape[0], patch.shape[1]
    tiled = np.tile(patch, (h // ph + 1, w // pw + 1, 1))[:h, :w, :]

    out = arr.copy()
    out[mask, :3] = tiled[mask]
    out[:, :, 3] = 1.0
    return out


def _build_atlas_image(front_path: Path, back_path: Path | None, is_pants: bool) -> bpy.types.Image:
    """Create a 2:1 (left=front, right=back/fabric) packed Blender image."""
    front = _load_cleaned_rgba(front_path, is_pants=is_pants)
    fh, fw = front.shape[:2]

    if back_path and back_path.exists():
        back_raw = _load_cleaned_rgba(back_path, is_pants=is_pants)
        # Nearest-neighbor resize if dimensions differ
        bh, bw = back_raw.shape[:2]
        if (bh, bw) != (fh, fw):
            yi = (np.linspace(0, bh - 1, fh)).astype(int)
            xi = (np.linspace(0, bw - 1, fw)).astype(int)
            back = back_raw[np.ix_(yi, xi)]
        else:
            back = back_raw
    else:
        # Pure tiled fabric swatch for back faces
        patch = front[int(fh * 0.38) : int(fh * 0.55), int(fw * 0.62) : int(fw * 0.72), :]
        ph, pw = patch.shape[:2]
        back = np.tile(patch, (fh // ph + 1, fw // pw + 1, 1))[:fh, :fw, :]

    atlas = np.concatenate([front, back], axis=1)
    atlas_img = bpy.data.images.new("GarmentAtlas", width=fw * 2, height=fh, alpha=True)
    atlas_img.pixels.foreach_set(atlas.ravel())
    atlas_img.pack()
    return atlas_img


def project_garment_uvs(obj: bpy.types.Object, is_pants: bool) -> None:
    """Project front faces onto left atlas half [0..0.5] and back/sleeves onto right [0.5..1.0]."""
    mesh = obj.data
    if not mesh.uv_layers:
        mesh.uv_layers.new(name="UVMap")
    uv_layer = mesh.uv_layers.active.data

    xs = [v.co.x for v in mesh.vertices]
    zs = [v.co.z for v in mesh.vertices]
    min_x, max_x = min(xs), max(xs)
    min_z, max_z = min(zs), max(zs)
    span_x = max(max_x - min_x, 1e-5)
    span_z = max(max_z - min_z, 1e-5)

    # Bounding boxes inside each half-atlas (0..1 local -> mapped to 0..0.5 or 0.5..1.0)
    if is_pants:
        crotch_split_z = HM08_REF["hips_y"] - 0.06
        l_xs = [v.co.x for v in mesh.vertices if v.co.x < 0 and v.co.z < crotch_split_z]
        r_xs = [v.co.x for v in mesh.vertices if v.co.x >= 0 and v.co.z < crotch_split_z]
        l_min_x, l_max_x = (min(l_xs), max(l_xs)) if l_xs else (-0.20, -0.02)
        r_min_x, r_max_x = (min(r_xs), max(r_xs)) if r_xs else (0.02, 0.20)
        l_span = max(l_max_x - l_min_x, 1e-5)
        r_span = max(r_max_x - r_min_x, 1e-5)

        fu0, fu1, fv0, fv1 = 0.20, 0.80, 0.11, 0.90
        bu0, bu1, bv0, bv1 = 0.62, 0.70, 0.42, 0.56
        for poly in mesh.polygons:
            is_front = poly.normal.y <= 0.05
            in_leg = poly.center.z < crotch_split_z
            is_left_leg = poly.center.x < 0.0
            for loop_idx in poly.loop_indices:
                v_idx = mesh.loops[loop_idx].vertex_index
                co = mesh.vertices[v_idx].co
                nz = (co.z - min_z) / span_z
                if is_front:
                    if in_leg:
                        if is_left_leg:
                            lx = min(1.0, max(0.0, (co.x - l_min_x) / l_span))
                            u_local = 0.21 + lx * (0.38 - 0.21)
                        else:
                            lx = min(1.0, max(0.0, (co.x - r_min_x) / r_span))
                            u_local = 0.61 + lx * (0.78 - 0.61)
                    else:
                        nx = (co.x - min_x) / span_x
                        u_local = fu0 + nx * (fu1 - fu0)
                    u = u_local * 0.5
                    v = fv0 + nz * (fv1 - fv0)
                else:
                    nx = (co.x - min_x) / span_x
                    u = 0.5 + (bu0 + (1.0 - nx) * (bu1 - bu0)) * 0.5
                    v = bv0 + nz * (bv1 - bv0)
                uv_layer[loop_idx].uv = (u, v)
    else:
        # Separate torso from A-pose sleeves so chest pockets stay on the chest
        # and sleeve corduroy ribs align cleanly along the arm axis
        torso_half_x = 0.23
        t_xs = [v.co.x for v in mesh.vertices if abs(v.co.x) <= torso_half_x]
        t_min_x, t_max_x = (min(t_xs), max(t_xs)) if t_xs else (-torso_half_x, torso_half_x)
        t_span_x = max(t_max_x - t_min_x, 1e-5)

        sh_origin_r = Vector((0.15, 0.0, HM08_REF["shoulder_y"] - 0.04))
        sh_origin_l = Vector((-0.15, 0.0, HM08_REF["shoulder_y"] - 0.04))
        arm_vec_r = Vector((0.35, 0.0, -0.35)).normalized()
        arm_vec_l = Vector((-0.35, 0.0, -0.35)).normalized()

        fu0, fu1, fv0, fv1 = 0.24, 0.76, 0.06, 0.86
        bu0, bu1, bv0, bv1 = 0.20, 0.80, 0.06, 0.92
        for poly in mesh.polygons:
            is_front = poly.normal.y <= 0.05
            is_sleeve = abs(poly.center.x) > torso_half_x
            for loop_idx in poly.loop_indices:
                v_idx = mesh.loops[loop_idx].vertex_index
                co = mesh.vertices[v_idx].co
                nz = (co.z - min_z) / span_z
                if is_sleeve:
                    if co.x >= 0:
                        rel = co - sh_origin_r
                        along = max(0.0, min(1.0, rel.dot(arm_vec_r) / 0.65))
                    else:
                        rel = co - sh_origin_l
                        along = max(0.0, min(1.0, rel.dot(arm_vec_l) / 0.65))
                    perp = max(-1.0, min(1.0, rel.y / 0.12)) * 0.5 + 0.5
                    # Map to clean flat-lit vertical corduroy swatch on front half (below left pocket)
                    u = (0.31 + along * 0.06) * 0.5
                    v = 0.34 + perp * 0.08
                elif is_front:
                    nx = min(1.0, max(0.0, (co.x - t_min_x) / t_span_x))
                    u = (fu0 + nx * (fu1 - fu0)) * 0.5
                    v = fv0 + nz * (fv1 - fv0)
                else:
                    nx = min(1.0, max(0.0, (co.x - t_min_x) / t_span_x))
                    u = 0.5 + (bu0 + (1.0 - nx) * (bu1 - bu0)) * 0.5
                    v = bv0 + nz * (bv1 - bv0)
                uv_layer[loop_idx].uv = (u, v)

    for poly in mesh.polygons:
        poly.use_smooth = True


def apply_material(obj: bpy.types.Object, meta: dict, meta_dir: Path, is_pants: bool) -> None:
    mat = bpy.data.materials.new(name="GarmentMaterial")
    mat.use_nodes = True
    nodes = mat.node_tree.nodes
    links = mat.node_tree.links
    bsdf = nodes.get("Principled BSDF")

    # Prefer straight-on front view (angle_1.jpg for jacket) if present
    front_img = (
        meta_dir / "angle_1.jpg"
        if (not is_pants and (meta_dir / "angle_1.jpg").exists())
        else meta_dir / "main.jpg"
    )
    back_img = meta_dir / "angle_2.jpg" if (not is_pants and (meta_dir / "angle_2.jpg").exists()) else None

    if bsdf and front_img.exists():
        project_garment_uvs(obj, is_pants=is_pants)
        atlas_img = _build_atlas_image(front_img, back_img, is_pants=is_pants)
        tex_node = nodes.new(type="ShaderNodeTexImage")
        tex_node.image = atlas_img
        tex_node.extension = "EXTEND"
        links.new(tex_node.outputs["Color"], bsdf.inputs["Base Color"])

        bump = nodes.new(type="ShaderNodeBump")
        bump.inputs["Strength"].default_value = 0.20
        bump.inputs["Distance"].default_value = 0.004
        links.new(tex_node.outputs["Color"], bump.inputs["Height"])
        links.new(bump.outputs["Normal"], bsdf.inputs["Normal"])
        bsdf.inputs["Roughness"].default_value = 0.88
    elif bsdf:
        colors_str = " ".join(meta.get("colors", [])).lower()
        if "braun" in colors_str or "brown" in colors_str:
            rgba = (0.32, 0.18, 0.11, 1.0)
        elif "indigo" in colors_str or "rinse" in colors_str:
            rgba = (0.08, 0.13, 0.26, 1.0)
        elif "beige" in colors_str or "grege" in colors_str:
            rgba = (0.76, 0.72, 0.66, 1.0)
        else:
            rgba = (0.25, 0.28, 0.32, 1.0)
        bsdf.inputs["Base Color"].default_value = rgba
        bsdf.inputs["Roughness"].default_value = 0.85

    obj.data.materials.append(mat)


def add_modifiers(obj: bpy.types.Object) -> None:
    sub = obj.modifiers.new(name="Subsurf", type="SUBSURF")
    sub.levels = 1
    sub.render_levels = 2
    sol = obj.modifiers.new(name="Solidify", type="SOLIDIFY")
    sol.thickness = 0.003
    sol.offset = 1.0


def render_preview(out_png: Path, cam_z: float = 1.05) -> None:
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 32
    scene.render.resolution_x = 800
    scene.render.resolution_y = 800
    scene.render.filepath = str(out_png)

    try:
        prefs = bpy.context.preferences.addons["cycles"].preferences
        for dev_type in ("OPTIX", "CUDA"):
            try:
                prefs.compute_device_type = dev_type
                prefs.get_devices()
                if prefs.devices:
                    for d in prefs.devices:
                        d.use = True
                    scene.cycles.device = "GPU"
                    break
            except Exception:
                continue
    except Exception:
        pass

    cam_data = bpy.data.cameras.new("Cam")
    cam = bpy.data.objects.new("Cam", cam_data)
    bpy.context.collection.objects.link(cam)
    cam.location = (0.0, -2.2, cam_z)
    cam.rotation_euler = (math.radians(88.0), 0.0, 0.0)
    scene.camera = cam

    light_data = bpy.data.lights.new("KeyLight", type="AREA")
    light_data.energy = 180.0
    light = bpy.data.objects.new("KeyLight", light_data)
    bpy.context.collection.objects.link(light)
    light.location = (1.5, -2.0, 2.2)

    bpy.ops.render.render(write_still=True)


def main() -> None:
    argv = sys.argv[sys.argv.index("--") + 1 :] if "--" in sys.argv else []
    parser = argparse.ArgumentParser()
    parser.add_argument("--metadata", required=True, type=Path)
    parser.add_argument("--size", required=True)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--preview", type=Path, default=None)
    args = parser.parse_args(argv)

    meta = json.loads(args.metadata.read_text(encoding="utf-8"))
    size_chart = meta.get("size_chart", {})
    if args.size not in size_chart:
        raise SystemExit(f"Size {args.size!r} not in {list(size_chart.keys())}")

    clear_scene()
    cat = (meta.get("category") or "").lower()
    is_pants = any(k in cat for k in ("jean", "pant", "trouser", "short"))
    if is_pants:
        obj = build_pants_garment(size_chart[args.size])
    else:
        obj = build_upper_garment(size_chart[args.size])

    apply_material(obj, meta, args.metadata.parent, is_pants=is_pants)
    add_modifiers(obj)

    bpy.ops.export_scene.gltf(
        filepath=str(args.out),
        export_format="GLB",
        export_apply=False,
    )
    print(f"Exported parametric garment GLB -> {args.out}")

    if args.preview:
        render_preview(args.preview, cam_z=0.58 if is_pants else 1.12)
        print(f"Rendered Cycles preview -> {args.preview}")


if __name__ == "__main__":
    main()

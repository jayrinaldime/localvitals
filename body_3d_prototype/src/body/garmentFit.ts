import * as THREE from "three";
import type { BodyMeasurements } from "./types";

export interface GarmentSizeSpec {
  chest?: number;
  waist?: number;
  hips?: number;
  thigh?: number;
  maxStretchCm: number;
  minEaseCm: number;
}

interface ProxyBinding {
  indices: Uint32Array; // 4 body vertex indices per garment vertex
  weights: Float32Array; // 4 barycentric-like IDW weights
  normals: Float32Array; // base outward normal (3 floats per garment vertex)
  baseDelta: Float32Array; // full 3D offset (gx - px, gy - py, gz - pz) to preserve cylindrical volume
  baseClearance: Float32Array; // initial distance along body normal (meters)
  origPositions: Float32Array;
}

const bindingCache = new WeakMap<THREE.BufferGeometry, ProxyBinding>();

/** Compute per-vertex normals for the skin-only triangle range. */
function computeBodyNormals(
  positions: Float32Array,
  indices: Uint32Array,
  skinIndexCount: number,
): Float32Array {
  const normals = new Float32Array(positions.length);
  for (let i = 0; i < skinIndexCount; i += 3) {
    const a = indices[i] * 3;
    const b = indices[i + 1] * 3;
    const c = indices[i + 2] * 3;
    const abx = positions[b] - positions[a];
    const aby = positions[b + 1] - positions[a + 1];
    const abz = positions[b + 2] - positions[a + 2];
    const acx = positions[c] - positions[a];
    const acy = positions[c + 1] - positions[a + 1];
    const acz = positions[c + 2] - positions[a + 2];
    const nx = aby * acz - abz * acy;
    const ny = abz * acx - abx * acz;
    const nz = abx * acy - aby * acx;
    normals[a] += nx;
    normals[a + 1] += ny;
    normals[a + 2] += nz;
    normals[b] += nx;
    normals[b + 1] += ny;
    normals[b + 2] += nz;
    normals[c] += nx;
    normals[c + 1] += ny;
    normals[c + 2] += nz;
  }
  for (let i = 0; i < normals.length; i += 3) {
    const l = Math.hypot(normals[i], normals[i + 1], normals[i + 2]) || 1;
    normals[i] /= l;
    normals[i + 1] /= l;
    normals[i + 2] /= l;
  }
  return normals;
}

/** Build a .mhclo-style 4-nearest-vertex proxy binding against the hm08 base skin mesh. */
function getOrBuildBinding(
  garmentGeo: THREE.BufferGeometry,
  bodyBasePositions: Float32Array,
  bodyNormals: Float32Array,
  skinVertices: Uint32Array,
  initialOffset: { x: number; y: number; z: number },
): ProxyBinding {
  const existing = bindingCache.get(garmentGeo);
  if (existing) return existing;

  const posAttr = garmentGeo.getAttribute("position") as THREE.BufferAttribute;
  const origPositions = new Float32Array(posAttr.array as Float32Array);
  const gCount = posAttr.count;

  // Spatial hash on body skin vertices (cell = 0.08m) for fast lookup
  const cell = 0.08;
  const grid = new Map<string, number[]>();
  for (let k = 0; k < skinVertices.length; k++) {
    const vi = skinVertices[k];
    const bx = bodyBasePositions[vi * 3];
    const by = bodyBasePositions[vi * 3 + 1];
    const bz = bodyBasePositions[vi * 3 + 2];
    const key = `${Math.floor(bx / cell)},${Math.floor(by / cell)},${Math.floor(bz / cell)}`;
    let list = grid.get(key);
    if (!list) {
      list = [];
      grid.set(key, list);
    }
    list.push(vi);
  }

  const indices = new Uint32Array(gCount * 4);
  const weights = new Float32Array(gCount * 4);
  const normals = new Float32Array(gCount * 3);
  const baseDelta = new Float32Array(gCount * 3);
  const baseClearance = new Float32Array(gCount);

  for (let gi = 0; gi < gCount; gi++) {
    const gx = origPositions[gi * 3] + initialOffset.x;
    const gy = origPositions[gi * 3 + 1] + initialOffset.y;
    const gz = origPositions[gi * 3 + 2] + initialOffset.z;

    const cx = Math.floor(gx / cell);
    const cy = Math.floor(gy / cell);
    const cz = Math.floor(gz / cell);

    // Gather candidates in 3x3x3 neighborhood (expand to 5x5x5 if sparse)
    const candidates: number[] = [];
    for (let radius = 1; radius <= 2 && candidates.length < 8; radius++) {
      candidates.length = 0;
      for (let dx = -radius; dx <= radius; dx++) {
        for (let dy = -radius; dy <= radius; dy++) {
          for (let dz = -radius; dz <= radius; dz++) {
            const list = grid.get(`${cx + dx},${cy + dy},${cz + dz}`);
            if (list) candidates.push(...list);
          }
        }
      }
    }

    // Pick 4 nearest skin vertices
    const bestIdx = [0, 0, 0, 0];
    const bestD2 = [Infinity, Infinity, Infinity, Infinity];
    const pool = candidates.length >= 4 ? candidates : Array.from(skinVertices);

    for (let p = 0; p < pool.length; p++) {
      const vi = pool[p];
      const dx = gx - bodyBasePositions[vi * 3];
      const dy = gy - bodyBasePositions[vi * 3 + 1];
      const dz = gz - bodyBasePositions[vi * 3 + 2];
      const d2 = dx * dx + dy * dy + dz * dz;
      if (d2 < bestD2[3]) {
        bestD2[3] = d2;
        bestIdx[3] = vi;
        for (let s = 2; s >= 0; s--) {
          if (bestD2[s + 1] < bestD2[s]) {
            const td = bestD2[s];
            const ti = bestIdx[s];
            bestD2[s] = bestD2[s + 1];
            bestIdx[s] = bestIdx[s + 1];
            bestD2[s + 1] = td;
            bestIdx[s + 1] = ti;
          }
        }
      }
    }

    let wSum = 0;
    const rawW = [0, 0, 0, 0];
    for (let k = 0; k < 4; k++) {
      rawW[k] = 1.0 / (Math.sqrt(bestD2[k]) + 0.008);
      wSum += rawW[k];
    }

    let px = 0;
    let py = 0;
    let pz = 0;
    let nx = 0;
    let ny = 0;
    let nz = 0;
    for (let k = 0; k < 4; k++) {
      const w = rawW[k] / wSum;
      const vi = bestIdx[k];
      indices[gi * 4 + k] = vi;
      weights[gi * 4 + k] = w;
      px += bodyBasePositions[vi * 3] * w;
      py += bodyBasePositions[vi * 3 + 1] * w;
      pz += bodyBasePositions[vi * 3 + 2] * w;
      nx += bodyNormals[vi * 3] * w;
      ny += bodyNormals[vi * 3 + 1] * w;
      nz += bodyNormals[vi * 3 + 2] * w;
    }

    const nl = Math.hypot(nx, ny, nz) || 1;
    nx /= nl;
    ny /= nl;
    nz /= nl;
    normals[gi * 3] = nx;
    normals[gi * 3 + 1] = ny;
    normals[gi * 3 + 2] = nz;

    const dx = gx - px;
    const dy = gy - py;
    const dz = gz - pz;
    baseDelta[gi * 3] = dx;
    baseDelta[gi * 3 + 1] = dy;
    baseDelta[gi * 3 + 2] = dz;
    baseClearance[gi] = dx * nx + dy * ny + dz * nz;
  }

  const binding: ProxyBinding = { indices, weights, normals, baseDelta, baseClearance, origPositions };
  bindingCache.set(garmentGeo, binding);
  return binding;
}

/** Map local ease (cm) to an RGB fit-heatmap color. */
function easeToColor(easeCm: number, spec: GarmentSizeSpec): [number, number, number] {
  if (easeCm < -spec.maxStretchCm) {
    // Exceeds fabric stretch -> Won't Fit (Bright Red)
    return [0.94, 0.27, 0.27];
  }
  if (easeCm < spec.minEaseCm) {
    // Within stretch but tighter than ideal -> Tight / Pulling (Orange)
    return [0.98, 0.45, 0.09];
  }
  if (easeCm <= 12.0) {
    // Ideal ease -> Good Fit (Green)
    return [0.13, 0.77, 0.37];
  }
  // Baggy / Oversized (Blue)
  return [0.23, 0.51, 0.96];
}

/** Estimate local ease (cm) at a given body Y height (meters) for jacket or jeans. */
function estimateLocalEaseCm(
  yMeters: number,
  heightScale: number,
  measured: BodyMeasurements,
  spec: GarmentSizeSpec,
  isJeans: boolean,
): number {
  const chestY = 1.28 * heightScale;
  const waistY = 1.08 * heightScale;
  const hipsY = 0.92 * heightScale;

  if (isJeans) {
    const waistEase = (spec.waist ?? measured.waist) - measured.waist;
    const hipsEase = (spec.hips ?? measured.hips) - measured.hips;
    const thighEase = (spec.thigh ?? measured.leftThigh) - measured.leftThigh;
    if (yMeters >= waistY) return waistEase;
    if (yMeters >= hipsY) {
      const t = (yMeters - hipsY) / Math.max(waistY - hipsY, 0.05);
      return hipsEase + t * (waistEase - hipsEase);
    }
    const t = Math.max(0, Math.min(1, (yMeters - (hipsY - 0.22)) / 0.22));
    return thighEase + t * (hipsEase - thighEase);
  }

  // Jacket: chest ease around upper torso, blending toward hips/waist ease
  const chestEase = (spec.chest ?? measured.chest) - measured.chest;
  const waistEase = (spec.chest ?? measured.chest) * 0.94 - measured.waist;
  if (yMeters >= chestY) return chestEase;
  const t = Math.max(0, Math.min(1, (yMeters - waistY) / Math.max(chestY - waistY, 0.05)));
  return waistEase + t * (chestEase - waistEase);
}

/**
 * Deform a garment Object3D onto the current hm08 body mesh using .mhclo proxy weights,
 * radial ease offset + stretch-limited collision clamp, and optional Fit Heatmap vertex colors.
 */
export function fitGarmentToBody(
  garmentObj: THREE.Object3D,
  bodyBasePositions: Float32Array,
  bodyDeformedPositions: Float32Array,
  bodyIndices: Uint32Array,
  skinIndexCount: number,
  measured: BodyMeasurements,
  spec: GarmentSizeSpec,
  isJeans: boolean,
  heatmapEnabled: boolean,
): void {
  const skinSet = new Set<number>();
  for (let i = 0; i < skinIndexCount; i++) {
    skinSet.add(bodyIndices[i]);
  }
  const skinVertices = Uint32Array.from(skinSet);
  const baseNormals = computeBodyNormals(bodyBasePositions, bodyIndices, skinIndexCount);
  const defNormals = computeBodyNormals(bodyDeformedPositions, bodyIndices, skinIndexCount);
  const heightScale = measured.height / 173.04;
  const initialOffset = isJeans ? { x: 0, y: 0, z: 0.035 } : { x: 0, y: 0, z: 0.045 };

  // Reset root transform because proxy binding places vertices directly in world/body space
  garmentObj.position.set(0, 0, 0);
  garmentObj.scale.set(1, 1, 1);

  garmentObj.traverse((child) => {
    if (!(child as THREE.Mesh).isMesh) return;
    const mesh = child as THREE.Mesh;
    const geo = mesh.geometry;
    const binding = getOrBuildBinding(geo, bodyBasePositions, baseNormals, skinVertices, initialOffset);

    const posAttr = geo.getAttribute("position") as THREE.BufferAttribute;
    const gCount = posAttr.count;
    let colorAttr = geo.getAttribute("color") as THREE.BufferAttribute | undefined;
    if (!colorAttr) {
      colorAttr = new THREE.BufferAttribute(new Float32Array(gCount * 3), 3);
      geo.setAttribute("color", colorAttr);
    }

    const outPos = posAttr.array as Float32Array;
    const outCol = colorAttr.array as Float32Array;

    for (let gi = 0; gi < gCount; gi++) {
      let px = 0;
      let py = 0;
      let pz = 0;
      let nx = 0;
      let ny = 0;
      let nz = 0;
      for (let k = 0; k < 4; k++) {
        const vi = binding.indices[gi * 4 + k];
        const w = binding.weights[gi * 4 + k];
        px += bodyDeformedPositions[vi * 3] * w;
        py += bodyDeformedPositions[vi * 3 + 1] * w;
        pz += bodyDeformedPositions[vi * 3 + 2] * w;
        nx += defNormals[vi * 3] * w;
        ny += defNormals[vi * 3 + 1] * w;
        nz += defNormals[vi * 3 + 2] * w;
      }
      const nl = Math.hypot(nx, ny, nz) || 1;
      nx /= nl;
      ny /= nl;
      nz /= nl;

      const easeCm = estimateLocalEaseCm(py, heightScale, measured, spec, isJeans);
      const easeRadiusM = easeCm / (2 * Math.PI * 100);

      let extraNormalOffset = 0;
      if (easeCm >= 0) {
        // Loose/ideal: expand outward from baseline shape by positive ease delta
        extraNormalOffset = Math.min(0.04, easeRadiusM * 0.35);
      } else if (easeCm >= -spec.maxStretchCm) {
        // Tight within stretch: clamp only if garment would dip below +2.5mm skin clearance
        const curClearance = binding.baseClearance[gi];
        extraNormalOffset = curClearance < 0.0025 ? 0.0025 - curClearance : 0;
      } else {
        // Beyond real fabric stretch ("Won't Fit"): allow skin poke-through
        extraNormalOffset = -0.01;
      }

      outPos[gi * 3] = px + binding.baseDelta[gi * 3] + nx * extraNormalOffset;
      outPos[gi * 3 + 1] = py + binding.baseDelta[gi * 3 + 1] + ny * extraNormalOffset;
      outPos[gi * 3 + 2] = pz + binding.baseDelta[gi * 3 + 2] + nz * extraNormalOffset;

      const [r, g, b] = easeToColor(easeCm, spec);
      outCol[gi * 3] = r;
      outCol[gi * 3 + 1] = g;
      outCol[gi * 3 + 2] = b;
    }

    posAttr.needsUpdate = true;
    colorAttr.needsUpdate = true;
    geo.computeVertexNormals();
    geo.computeBoundingSphere();

    const mat = mesh.material as THREE.MeshStandardMaterial;
    if (mat) {
      mat.vertexColors = heatmapEnabled;
      // Disable texture map when showing Fit Heatmap so colors read clearly
      if (heatmapEnabled) {
        if (mat.map && !mat.userData.origMap) mat.userData.origMap = mat.map;
        mat.map = null;
      } else if (mat.userData.origMap) {
        mat.map = mat.userData.origMap;
      }
      mat.needsUpdate = true;
    }
  });
}

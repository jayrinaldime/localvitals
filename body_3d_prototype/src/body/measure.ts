export type Vec3 = [number, number, number];

export function sub3(a: Vec3, b: Vec3): Vec3 {
  return [a[0] - b[0], a[1] - b[1], a[2] - b[2]];
}

export function add3(a: Vec3, b: Vec3): Vec3 {
  return [a[0] + b[0], a[1] + b[1], a[2] + b[2]];
}

export function scale3(a: Vec3, s: number): Vec3 {
  return [a[0] * s, a[1] * s, a[2] * s];
}

export function dot3(a: Vec3, b: Vec3): number {
  return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
}

export function cross3(a: Vec3, b: Vec3): Vec3 {
  return [
    a[1] * b[2] - a[2] * b[1],
    a[2] * b[0] - a[0] * b[2],
    a[0] * b[1] - a[1] * b[0],
  ];
}

export function len3(a: Vec3): number {
  return Math.hypot(a[0], a[1], a[2]);
}

export function norm3(a: Vec3): Vec3 {
  const l = len3(a);
  return l > 1e-9 ? [a[0] / l, a[1] / l, a[2] / l] : [0, 1, 0];
}

/** Build an orthonormal basis (u, v) perpendicular to unit normal n. */
export function planeBasis(n: Vec3): [Vec3, Vec3] {
  const ref: Vec3 = Math.abs(n[1]) < 0.9 ? [0, 1, 0] : [1, 0, 0];
  const u = norm3(cross3(ref, n));
  const v = norm3(cross3(n, u));
  return [u, v];
}

interface Pt2 {
  x: number;
  y: number;
  p3: Vec3;
}

/** Andrew's monotone chain 2D convex hull — models a physical taut tailor's tape measure. */
function convexHull2D(pts: Pt2[]): Pt2[] {
  if (pts.length <= 2) return pts;
  const sorted = pts.slice().sort((a, b) => (a.x !== b.x ? a.x - b.x : a.y - b.y));
  const cross = (o: Pt2, a: Pt2, b: Pt2) =>
    (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x);

  const lower: Pt2[] = [];
  for (const p of sorted) {
    while (lower.length >= 2 && cross(lower[lower.length - 2], lower[lower.length - 1], p) <= 0) {
      lower.pop();
    }
    lower.push(p);
  }
  const upper: Pt2[] = [];
  for (let i = sorted.length - 1; i >= 0; i--) {
    const p = sorted[i];
    while (upper.length >= 2 && cross(upper[upper.length - 2], upper[upper.length - 1], p) <= 0) {
      upper.pop();
    }
    upper.push(p);
  }
  lower.pop();
  upper.pop();
  return lower.concat(upper);
}

export interface SliceMeasurement {
  circumferenceCm: number;
  ringPoints: Vec3[];
}

/**
 * Intersect triangles whose vertices pass `mask` with plane (origin, normal),
 * then compute the 2D convex hull perimeter (virtual tape measure) in cm.
 */
export function measurePlaneCircumference(
  positions: Float32Array,
  indices: Uint32Array,
  mask: Uint8Array,
  origin: Vec3,
  normal: Vec3,
  maxRadiusM?: number,
): SliceMeasurement {
  const n = norm3(normal);
  const [u, v] = planeBasis(n);
  const pts: Pt2[] = [];
  const ox = origin[0];
  const oy = origin[1];
  const oz = origin[2];
  const nx = n[0];
  const ny = n[1];
  const nz = n[2];
  const maxR2 = maxRadiusM !== undefined ? maxRadiusM * maxRadiusM : Infinity;

  for (let i = 0; i < indices.length; i += 3) {
    const i0 = indices[i];
    const i1 = indices[i + 1];
    const i2 = indices[i + 2];
    if (!mask[i0] && !mask[i1] && !mask[i2]) continue;

    const x0 = positions[i0 * 3];
    const y0 = positions[i0 * 3 + 1];
    const z0 = positions[i0 * 3 + 2];
    const d0 = (x0 - ox) * nx + (y0 - oy) * ny + (z0 - oz) * nz;

    const x1 = positions[i1 * 3];
    const y1 = positions[i1 * 3 + 1];
    const z1 = positions[i1 * 3 + 2];
    const d1 = (x1 - ox) * nx + (y1 - oy) * ny + (z1 - oz) * nz;

    const x2 = positions[i2 * 3];
    const y2 = positions[i2 * 3 + 1];
    const z2 = positions[i2 * 3 + 2];
    const d2 = (x2 - ox) * nx + (y2 - oy) * ny + (z2 - oz) * nz;

    // Fast reject: all on same side of plane
    if ((d0 > 0 && d1 > 0 && d2 > 0) || (d0 < 0 && d1 < 0 && d2 < 0)) continue;

    const tryEdge = (
      ax: number,
      ay: number,
      az: number,
      da: number,
      bx: number,
      by: number,
      bz: number,
      db: number,
    ) => {
      if ((da >= 0 && db < 0) || (da < 0 && db >= 0)) {
        const t = da / (da - db);
        const px = ax + t * (bx - ax);
        const py = ay + t * (by - ay);
        const pz = az + t * (bz - az);
        const rx = px - ox;
        const ry = py - oy;
        const rz = pz - oz;
        if (rx * rx + ry * ry + rz * rz <= maxR2) {
          pts.push({
            x: rx * u[0] + ry * u[1] + rz * u[2],
            y: rx * v[0] + ry * v[1] + rz * v[2],
            p3: [px, py, pz],
          });
        }
      }
    };

    tryEdge(x0, y0, z0, d0, x1, y1, z1, d1);
    tryEdge(x1, y1, z1, d1, x2, y2, z2, d2);
    tryEdge(x2, y2, z2, d2, x0, y0, z0, d0);
  }

  if (pts.length < 3) {
    return { circumferenceCm: 0, ringPoints: [] };
  }

  const hull = convexHull2D(pts);
  let perimM = 0;
  const ringPoints: Vec3[] = [];
  for (let i = 0; i < hull.length; i++) {
    const a = hull[i];
    const b = hull[(i + 1) % hull.length];
    perimM += Math.hypot(b.x - a.x, b.y - a.y);
    ringPoints.push(a.p3);
  }

  return {
    circumferenceCm: perimM * 100,
    ringPoints,
  };
}

/** Measure horizontal outer-deltoid shoulder breadth in cm. */
export function measureShoulderWidth(
  positions: Float32Array,
  shoulderY: number,
  bandHalfM = 0.035,
): { widthCm: number; spanPoints: Vec3[] } {
  let minX = Infinity;
  let maxX = -Infinity;
  let minPt: Vec3 = [0, shoulderY, 0];
  let maxPt: Vec3 = [0, shoulderY, 0];

  for (let i = 0; i < positions.length; i += 3) {
    const y = positions[i + 1];
    if (Math.abs(y - shoulderY) <= bandHalfM) {
      const x = positions[i];
      if (x < minX) {
        minX = x;
        minPt = [x, y, positions[i + 2]];
      }
      if (x > maxX) {
        maxX = x;
        maxPt = [x, y, positions[i + 2]];
      }
    }
  }

  if (!Number.isFinite(minX) || !Number.isFinite(maxX)) {
    return { widthCm: 0, spanPoints: [] };
  }

  return {
    widthCm: (maxX - minX) * 100,
    spanPoints: [minPt, maxPt],
  };
}

import {
  type Vec3,
  dot3,
  len3,
  measurePlaneCircumference,
  measureShoulderWidth,
  norm3,
  sub3,
} from "./measure";
import {
  type BodyMeasurements,
  type BodyProportions,
  DEFAULT_PROPORTIONS,
  type Gender,
  type GenderMeta,
  type SolveResult,
  type TapeRing,
} from "./types";

function clamp(v: number, lo: number, hi: number): number {
  return v < lo ? lo : v > hi ? hi : v;
}

function smoothstep(edge0: number, edge1: number, x: number): number {
  const t = clamp((x - edge0) / (edge1 - edge0), 0, 1);
  return t * t * (3 - 2 * t);
}

function gaussian(x: number, center: number, sigma: number): number {
  const d = (x - center) / sigma;
  return Math.exp(-0.5 * d * d);
}

interface LimbSegment {
  a: Vec3;
  b: Vec3;
  dir: Vec3;
  length: number;
}

function makeSegment(a: Vec3, b: Vec3): LimbSegment {
  const diff = sub3(b, a);
  const length = len3(diff);
  return { a, b, dir: norm3(diff), length };
}

interface InternalParams {
  heightScale: number;
  legLengthPct: number;
  kneeHeightPct: number;
  armLengthPct: number;
  cheekFullnessPct: number;
  head: number;
  neck: number;
  shoulders: number;
  chest: number;
  waist: number;
  hips: number;
  leftBicep: number;
  rightBicep: number;
  leftForearm: number;
  rightForearm: number;
  leftThigh: number;
  rightThigh: number;
  leftCalf: number;
  rightCalf: number;
}

function zeroParams(): InternalParams {
  return {
    heightScale: 1,
    legLengthPct: 100,
    kneeHeightPct: 100,
    armLengthPct: 100,
    cheekFullnessPct: 100,
    head: 0,
    neck: 0,
    shoulders: 0,
    chest: 0,
    waist: 0,
    hips: 0,
    leftBicep: 0,
    rightBicep: 0,
    leftForearm: 0,
    rightForearm: 0,
    leftThigh: 0,
    rightThigh: 0,
    leftCalf: 0,
    rightCalf: 0,
  };
}

interface VerticalWarp {
  baseH: number;
  yAnkle: number;
  yKnee: number;
  yPelvis: number;
  yNeck: number;
  tAnkle: number;
  tKnee: number;
  tPelvis: number;
  tNeck: number;
  tTop: number;
}

function evalWarpY(w: VerticalWarp, y: number): number {
  if (y <= w.yAnkle) {
    return (y / w.yAnkle) * w.tAnkle;
  }
  if (y <= w.yKnee) {
    return w.tAnkle + ((y - w.yAnkle) / (w.yKnee - w.yAnkle)) * (w.tKnee - w.tAnkle);
  }
  if (y <= w.yPelvis) {
    return w.tKnee + ((y - w.yKnee) / (w.yPelvis - w.yKnee)) * (w.tPelvis - w.tKnee);
  }
  if (y <= w.yNeck) {
    return w.tPelvis + ((y - w.yPelvis) / (w.yNeck - w.yPelvis)) * (w.tNeck - w.tPelvis);
  }
  return w.tNeck + ((y - w.yNeck) / (w.baseH - w.yNeck)) * (w.tTop - w.tNeck);
}

/**
 * Parametric anatomical body deformer + exact virtual tape-measure solver.
 *
 * Supports Male & Female CC0 MakeHuman base meshes, height + limb/segment proportions
 * (leg length, knee height, arm length), directional anatomical girth growth, and
 * iterative tape-measure solving to match entered cm measurements.
 */
export class BodyDeformer {
  readonly basePositions: Float32Array;
  readonly deformedPositions: Float32Array;
  readonly indices: Uint32Array;
  /** Reordered indices: [skin triangles..., cloth triangles...] for multi-material rendering */
  readonly renderIndices: Uint32Array;
  readonly skinIndexCount: number;
  readonly clothIndexCount: number;
  readonly gender: Gender;
  readonly meta: GenderMeta;
  readonly baseMeasurements: BodyMeasurements;

  // Landmark Y heights (in base mesh meters)
  private readonly baseHeightM: number;
  private readonly yAnkle: number;
  private readonly yKnee: number;
  private readonly yHead: number;
  private readonly yForehead: number;
  private readonly zHead: number;
  private readonly yNeck: number;
  private readonly yShoulder: number;
  private readonly yChest: number;
  private readonly yWaist: number;
  private readonly yHips: number;
  private readonly yPelvis: number;
  private readonly yCrotch: number;
  private readonly zTorsoCenter: number;

  // Limb bone segments in base mesh meters
  private readonly lUpperArm: LimbSegment;
  private readonly rUpperArm: LimbSegment;
  private readonly lForearm: LimbSegment;
  private readonly rForearm: LimbSegment;
  private readonly lThigh: LimbSegment;
  private readonly rThigh: LimbSegment;
  private readonly lCalf: LimbSegment;
  private readonly rCalf: LimbSegment;

  // Precomputed smooth weights per vertex
  private readonly wArmFactorL: Float32Array;
  private readonly wArmFactorR: Float32Array;
  private readonly armUpperT: Float32Array;
  private readonly armForeT: Float32Array;
  private readonly wHead: Float32Array;
  private readonly wCheeks: Float32Array;
  private readonly wNeck: Float32Array;
  private readonly wShoulderShiftL: Float32Array;
  private readonly wShoulderShiftR: Float32Array;
  private readonly wChest: Float32Array;
  private readonly wWaist: Float32Array;
  private readonly wHips: Float32Array;
  private readonly wBicepL: Float32Array;
  private readonly wBicepR: Float32Array;
  private readonly wForearmL: Float32Array;
  private readonly wForearmR: Float32Array;
  private readonly wThighL: Float32Array;
  private readonly wThighR: Float32Array;
  private readonly wCalfL: Float32Array;
  private readonly wCalfR: Float32Array;

  // Precomputed radial offsets from each limb bone centerline
  private readonly armBicepRadial: Float32Array;
  private readonly armForearmRadial: Float32Array;
  private readonly legThighRadial: Float32Array;
  private readonly legCalfRadial: Float32Array;

  // Binary masks for virtual tape-measure slicing
  private readonly maskTorso: Uint8Array;
  private readonly maskHead: Uint8Array;
  private readonly maskNeck: Uint8Array;
  private readonly maskArmL: Uint8Array;
  private readonly maskArmR: Uint8Array;
  private readonly maskLegL: Uint8Array;
  private readonly maskLegR: Uint8Array;

  private lastParams: InternalParams = zeroParams();

  constructor(basePositions: Float32Array, indices: Uint32Array, meta: GenderMeta, gender: Gender) {
    this.basePositions = new Float32Array(basePositions);
    this.deformedPositions = new Float32Array(basePositions);
    this.indices = indices;
    this.meta = meta;
    this.gender = gender;

    const j = meta.joints;
    this.baseHeightM = meta.baseHeightCm / 100;
    this.yAnkle = j["l-ankle"][1];
    this.yKnee = j["l-knee"][1];
    this.yPelvis = j["pelvis"][1];
    this.yHead = j["head"][1];
    this.zHead = j["head"][2];
    this.yForehead = this.yHead + (this.baseHeightM - this.yHead) * 0.42;
    this.yNeck = j["neck"][1];
    this.yShoulder = j["l-shoulder"][1];
    this.yChest = j["spine-1"][1] - 0.015;
    this.yWaist = j["spine-3"][1] + 0.025;
    this.yHips = j["pelvis"][1] - 0.025;
    this.yCrotch = j["l-upper-leg"][1] - 0.085;
    this.zTorsoCenter = j["spine-3"][2];

    this.lUpperArm = makeSegment(j["l-shoulder"], j["l-elbow"]);
    this.rUpperArm = makeSegment(j["r-shoulder"], j["r-elbow"]);
    this.lForearm = makeSegment(j["l-elbow"], j["l-hand"]);
    this.rForearm = makeSegment(j["r-elbow"], j["r-hand"]);
    this.lThigh = makeSegment(j["l-upper-leg"], j["l-knee"]);
    this.rThigh = makeSegment(j["r-upper-leg"], j["r-knee"]);
    this.lCalf = makeSegment(j["l-knee"], j["l-ankle"]);
    this.rCalf = makeSegment(j["r-knee"], j["r-ankle"]);

    const n = basePositions.length / 3;
    this.wArmFactorL = new Float32Array(n);
    this.wArmFactorR = new Float32Array(n);
    this.armUpperT = new Float32Array(n);
    this.armForeT = new Float32Array(n);
    this.wHead = new Float32Array(n);
    this.wCheeks = new Float32Array(n);
    this.wNeck = new Float32Array(n);
    this.wShoulderShiftL = new Float32Array(n);
    this.wShoulderShiftR = new Float32Array(n);
    this.wChest = new Float32Array(n);
    this.wWaist = new Float32Array(n);
    this.wHips = new Float32Array(n);
    this.wBicepL = new Float32Array(n);
    this.wBicepR = new Float32Array(n);
    this.wForearmL = new Float32Array(n);
    this.wForearmR = new Float32Array(n);
    this.wThighL = new Float32Array(n);
    this.wThighR = new Float32Array(n);
    this.wCalfL = new Float32Array(n);
    this.wCalfR = new Float32Array(n);

    this.armBicepRadial = new Float32Array(n * 3);
    this.armForearmRadial = new Float32Array(n * 3);
    this.legThighRadial = new Float32Array(n * 3);
    this.legCalfRadial = new Float32Array(n * 3);

    this.maskTorso = new Uint8Array(n);
    this.maskHead = new Uint8Array(n);
    this.maskNeck = new Uint8Array(n);
    this.maskArmL = new Uint8Array(n);
    this.maskArmR = new Uint8Array(n);
    this.maskLegL = new Uint8Array(n);
    this.maskLegR = new Uint8Array(n);

    this.precomputeWeights();

    const { renderIndices, skinIndexCount, clothIndexCount } = this.buildClothingGroups();
    this.renderIndices = renderIndices;
    this.skinIndexCount = skinIndexCount;
    this.clothIndexCount = clothIndexCount;

    const baseResult = this.measureCurrent(zeroParams());
    this.baseMeasurements = baseResult.measured;
  }

  /**
   * Partition triangles into skin (group 0) and black privacy clothing (group 1)
   * using base-mesh anatomical coordinates so clothing deforms seamlessly with zero z-fighting.
   * - Male: matte black fitted athletic boxer briefs
   * - Female: matte black athletic boyshorts + sports bra with straps
   */
  private buildClothingGroups(): {
    renderIndices: Uint32Array;
    skinIndexCount: number;
    clothIndexCount: number;
  } {
    const pos = this.basePositions;
    const idx = this.indices;
    const j = this.meta.joints;
    const ySpine1 = j["spine-1"][1];
    const ySpine2 = j["spine-2"][1];

    const skin: number[] = [];
    const cloth: number[] = [];

    for (let i = 0; i < idx.length; i += 3) {
      const i0 = idx[i];
      const i1 = idx[i + 1];
      const i2 = idx[i + 2];

      // Never paint arm/hand triangles
      const armMax = Math.max(
        this.wArmFactorL[i0],
        this.wArmFactorR[i0],
        this.wArmFactorL[i1],
        this.wArmFactorR[i1],
        this.wArmFactorL[i2],
        this.wArmFactorR[i2],
      );
      if (armMax > 0.25) {
        skin.push(i0, i1, i2);
        continue;
      }

      const cx = (pos[i0 * 3] + pos[i1 * 3] + pos[i2 * 3]) / 3;
      const cy = (pos[i0 * 3 + 1] + pos[i1 * 3 + 1] + pos[i2 * 3 + 1]) / 3;
      const cz = (pos[i0 * 3 + 2] + pos[i1 * 3 + 2] + pos[i2 * 3 + 2]) / 3;
      const ax = Math.abs(cx);

      let isCloth = false;

      // 1. Underwear / athletic briefs (both Male & Female)
      const briefsTop = this.yPelvis + 0.05;
      const briefsBottom = this.gender === "male" ? this.yCrotch - 0.065 : this.yCrotch - 0.04;
      if (cy <= briefsTop && cy >= briefsBottom) {
        isCloth = true;
      }

      // 2. Sports bra + shoulder straps (Female)
      if (!isCloth && this.gender === "female") {
        const braBottom = ySpine2 + 0.015;
        const braTopFront = ySpine1 + 0.012 + Math.min(0.032, ax * 0.22);
        const braTopBack = ySpine1 + 0.01;
        const braTop = cz >= this.zTorsoCenter ? braTopFront : braTopBack;

        // Main chest/bust + back band
        if (cy >= braBottom && cy <= braTop) {
          isCloth = true;
        }
        // Shoulder straps connecting front & back band over trapezius
        if (
          cy > braTop - 0.01 &&
          cy <= this.yShoulder + 0.07 &&
          ax >= 0.058 &&
          ax <= 0.095
        ) {
          isCloth = true;
        }
      }

      if (isCloth) {
        cloth.push(i0, i1, i2);
      } else {
        skin.push(i0, i1, i2);
      }
    }

    const renderIndices = new Uint32Array(skin.length + cloth.length);
    renderIndices.set(skin, 0);
    renderIndices.set(cloth, skin.length);
    return {
      renderIndices,
      skinIndexCount: skin.length,
      clothIndexCount: cloth.length,
    };
  }

  private buildWarp(p: InternalParams): VerticalWarp {
    const hS = p.heightScale;
    const tTop = this.baseHeightM * hS;
    const tAnkle = this.yAnkle * hS;
    const headH = (this.baseHeightM - this.yNeck) * hS;
    const tNeck = tTop - headH;

    // Shift pelvis/hip height according to legLengthPct while keeping total height exact
    const basePelvisScaled = this.yPelvis * hS;
    const tPelvis = clamp(
      basePelvisScaled * (p.legLengthPct / 100),
      tAnkle + 0.34 * tTop,
      tNeck - 0.24 * tTop,
    );

    // Shift knee height between ankle and pelvis according to kneeHeightPct
    const baseKneeFrac = (this.yKnee - this.yAnkle) / (this.yPelvis - this.yAnkle);
    const kneeFrac = clamp(baseKneeFrac * (p.kneeHeightPct / 100), 0.30, 0.68);
    const tKnee = tAnkle + kneeFrac * (tPelvis - tAnkle);

    return {
      baseH: this.baseHeightM,
      yAnkle: this.yAnkle,
      yKnee: this.yKnee,
      yPelvis: this.yPelvis,
      yNeck: this.yNeck,
      tAnkle,
      tKnee,
      tPelvis,
      tNeck,
      tTop,
    };
  }

  private projectOnSegment(p: Vec3, seg: LimbSegment): { t: number; radial: Vec3; dist: number } {
    const rel = sub3(p, seg.a);
    const proj = dot3(rel, seg.dir);
    const t = proj / seg.length;
    const cx = seg.a[0] + seg.dir[0] * proj;
    const cy = seg.a[1] + seg.dir[1] * proj;
    const cz = seg.a[2] + seg.dir[2] * proj;
    const radial: Vec3 = [p[0] - cx, p[1] - cy, p[2] - cz];
    return { t, radial, dist: len3(radial) };
  }

  private precomputeWeights(): void {
    const pos = this.basePositions;
    const n = pos.length / 3;
    const shoulderX = this.meta.joints["l-shoulder"][0];

    for (let i = 0; i < n; i++) {
      const x = pos[i * 3];
      const y = pos[i * 3 + 1];
      const z = pos[i * 3 + 2];
      const p: Vec3 = [x, y, z];

      // --- 1. Arm vs Torso segmentation ---
      const lUpper = this.projectOnSegment(p, this.lUpperArm);
      const rUpper = this.projectOnSegment(p, this.rUpperArm);
      const lFore = this.projectOnSegment(p, this.lForearm);
      const rFore = this.projectOnSegment(p, this.rForearm);

      const isArmL =
        x > 0.08 &&
        y > this.yCrotch - 0.08 &&
        y < this.yNeck + 0.08 &&
        (x > shoulderX + 0.06 ||
          (lUpper.t > -0.15 && lUpper.t < 1.15 && lUpper.dist < 0.145));

      const isArmR =
        x < -0.08 &&
        y > this.yCrotch - 0.08 &&
        y < this.yNeck + 0.08 &&
        (x < -(shoulderX + 0.06) ||
          (rUpper.t > -0.15 && rUpper.t < 1.15 && rUpper.dist < 0.145));

      const armFactorL = isArmL
        ? smoothstep(shoulderX - 0.035, shoulderX + 0.035, x)
        : 0;
      const armFactorR = isArmR
        ? smoothstep(shoulderX - 0.035, shoulderX + 0.035, -x)
        : 0;
      const torsoMaskVal = 1 - Math.max(armFactorL, armFactorR);

      this.wArmFactorL[i] = armFactorL;
      this.wArmFactorR[i] = armFactorR;

      if (armFactorL > 0.5) this.maskArmL[i] = 1;
      if (armFactorR > 0.5) this.maskArmR[i] = 1;
      if (torsoMaskVal > 0.5 && y > this.yCrotch - 0.05 && y < this.yNeck + 0.04) {
        this.maskTorso[i] = 1;
      }

      // --- 2. Head, Cheeks & Neck ---
      if (y > this.yNeck + 0.01 && Math.abs(x) < 0.16) {
        this.wHead[i] = smoothstep(this.yNeck + 0.015, this.yHead - 0.01, y);
        if (y > this.yHead) this.maskHead[i] = 1;

        // Cheeks & lower jaw fullness (peaks at cheek/buccal zone, keeps nose/lips/ears crisp)
        const cheekY = gaussian(y, this.yHead - 0.012, 0.032) * smoothstep(this.yNeck + 0.02, this.yHead - 0.04, y);
        const cheekFront = smoothstep(this.zHead - 0.02, this.zHead + 0.03, z);
        const cheekSides = smoothstep(0.016, 0.042, Math.abs(x)) * smoothstep(0.095, 0.068, Math.abs(x));
        this.wCheeks[i] = cheekY * cheekFront * cheekSides;
      }
      if (y > this.yShoulder + 0.01 && y < this.yNeck + 0.07 && Math.abs(x) < 0.12) {
        this.wNeck[i] = gaussian(y, this.yNeck + 0.005, 0.038) * smoothstep(0.11, 0.07, Math.abs(x));
        if (Math.abs(y - this.yNeck) < 0.05) this.maskNeck[i] = 1;
      }

      // --- 3. Shoulder width shift ---
      const upperBand =
        smoothstep(this.yWaist + 0.04, this.yChest + 0.04, y) *
        smoothstep(this.yNeck + 0.06, this.yShoulder + 0.03, y);
      if (x > 0) {
        const lateralRamp = smoothstep(0.03, shoulderX, x);
        this.wShoulderShiftL[i] = Math.max(upperBand * lateralRamp, armFactorL);
      } else {
        const lateralRamp = smoothstep(0.03, shoulderX, -x);
        this.wShoulderShiftR[i] = Math.max(upperBand * lateralRamp, armFactorR);
      }

      // --- 4. Torso regions (Chest, Waist, Hips) ---
      if (torsoMaskVal > 0.001) {
        const chestEnv =
          gaussian(y, this.yChest, 0.088) *
          smoothstep(this.yWaist - 0.02, this.yWaist + 0.08, y) *
          smoothstep(this.yNeck + 0.03, this.yShoulder + 0.01, y);
        this.wChest[i] = torsoMaskVal * chestEnv;

        const waistEnv =
          gaussian(y, this.yWaist, 0.092) *
          smoothstep(this.yCrotch - 0.02, this.yHips + 0.03, y) *
          smoothstep(this.yShoulder - 0.02, this.yChest - 0.02, y);
        this.wWaist[i] = torsoMaskVal * waistEnv;

        const hipEnv =
          gaussian(y, this.yHips, 0.095) *
          smoothstep(this.yCrotch - 0.14, this.yCrotch - 0.01, y) *
          smoothstep(this.yChest - 0.05, this.yWaist + 0.02, y);
        this.wHips[i] = torsoMaskVal * hipEnv;
      }

      // --- 5. Arms (Left/Right Bicep & Forearm + axial t for arm length) ---
      if (armFactorL > 0.001) {
        this.armUpperT[i] = clamp(lUpper.t, 0, 1);
        this.armForeT[i] = lUpper.t > 0.82 ? clamp(lFore.t, 0, 1) : 0;

        const wb =
          armFactorL *
          gaussian(lUpper.t, 0.48, 0.30) *
          smoothstep(-0.08, 0.14, lUpper.t) *
          smoothstep(1.08, 0.86, lUpper.t);
        this.wBicepL[i] = wb;
        this.armBicepRadial[i * 3] = lUpper.radial[0];
        this.armBicepRadial[i * 3 + 1] = lUpper.radial[1];
        this.armBicepRadial[i * 3 + 2] = lUpper.radial[2];

        const wf =
          armFactorL *
          gaussian(lFore.t, 0.34, 0.32) *
          smoothstep(-0.08, 0.10, lFore.t) *
          smoothstep(1.02, 0.78, lFore.t);
        this.wForearmL[i] = wf;
        this.armForearmRadial[i * 3] = lFore.radial[0];
        this.armForearmRadial[i * 3 + 1] = lFore.radial[1];
        this.armForearmRadial[i * 3 + 2] = lFore.radial[2];
      }

      if (armFactorR > 0.001) {
        this.armUpperT[i] = clamp(rUpper.t, 0, 1);
        this.armForeT[i] = rUpper.t > 0.82 ? clamp(rFore.t, 0, 1) : 0;

        const wb =
          armFactorR *
          gaussian(rUpper.t, 0.48, 0.30) *
          smoothstep(-0.08, 0.14, rUpper.t) *
          smoothstep(1.08, 0.86, rUpper.t);
        this.wBicepR[i] = wb;
        this.armBicepRadial[i * 3] = rUpper.radial[0];
        this.armBicepRadial[i * 3 + 1] = rUpper.radial[1];
        this.armBicepRadial[i * 3 + 2] = rUpper.radial[2];

        const wf =
          armFactorR *
          gaussian(rFore.t, 0.34, 0.32) *
          smoothstep(-0.08, 0.10, rFore.t) *
          smoothstep(1.02, 0.78, rFore.t);
        this.wForearmR[i] = wf;
        this.armForearmRadial[i * 3] = rFore.radial[0];
        this.armForearmRadial[i * 3 + 1] = rFore.radial[1];
        this.armForearmRadial[i * 3 + 2] = rFore.radial[2];
      }

      // --- 6. Legs (Left/Right Thigh & Calf) — strictly exclude arm/hand vertices ---
      if (y < this.yHips + 0.06 && armFactorL < 0.01 && armFactorR < 0.01) {
        const sideL = smoothstep(-0.012, 0.012, x);
        const sideR = 1 - sideL;

        if (x > 0.005 && y < this.yCrotch + 0.06) this.maskLegL[i] = 1;
        if (x < -0.005 && y < this.yCrotch + 0.06) this.maskLegR[i] = 1;

        const lt = this.projectOnSegment(p, this.lThigh);
        const rt = this.projectOnSegment(p, this.rThigh);
        const lc = this.projectOnSegment(p, this.lCalf);
        const rc = this.projectOnSegment(p, this.rCalf);

        if (sideL > 0.001) {
          const wt =
            sideL *
            gaussian(lt.t, 0.40, 0.30) *
            smoothstep(-0.05, 0.15, lt.t) *
            smoothstep(1.02, 0.82, lt.t);
          this.wThighL[i] = wt;
          this.legThighRadial[i * 3] = lt.radial[0];
          this.legThighRadial[i * 3 + 1] = lt.radial[1];
          this.legThighRadial[i * 3 + 2] = lt.radial[2];

          const wc =
            sideL *
            gaussian(lc.t, 0.36, 0.28) *
            smoothstep(-0.04, 0.12, lc.t) *
            smoothstep(0.98, 0.78, lc.t);
          this.wCalfL[i] = wc;
          this.legCalfRadial[i * 3] = lc.radial[0];
          this.legCalfRadial[i * 3 + 1] = lc.radial[1];
          this.legCalfRadial[i * 3 + 2] = lc.radial[2];
        }

        if (sideR > 0.001) {
          const wt =
            sideR *
            gaussian(rt.t, 0.40, 0.30) *
            smoothstep(-0.05, 0.15, rt.t) *
            smoothstep(1.02, 0.82, rt.t);
          this.wThighR[i] = wt;
          this.legThighRadial[i * 3] = rt.radial[0];
          this.legThighRadial[i * 3 + 1] = rt.radial[1];
          this.legThighRadial[i * 3 + 2] = rt.radial[2];

          const wc =
            sideR *
            gaussian(rc.t, 0.36, 0.28) *
            smoothstep(-0.04, 0.12, rc.t) *
            smoothstep(0.98, 0.78, rc.t);
          this.wCalfR[i] = wc;
          this.legCalfRadial[i * 3] = rc.radial[0];
          this.legCalfRadial[i * 3 + 1] = rc.radial[1];
          this.legCalfRadial[i * 3 + 2] = rc.radial[2];
        }
      }
    }
  }

  private applyParams(p: InternalParams): void {
    const src = this.basePositions;
    const dst = this.deformedPositions;
    const n = src.length / 3;
    const zC = this.zTorsoCenter;
    const neckZ = this.meta.joints["neck"][2];
    const shoulderShiftM = p.shoulders * 0.18;
    const armDelta = p.armLengthPct / 100 - 1;
    const cheekDelta = (p.cheekFullnessPct - 100) / 100;
    const warp = this.buildWarp(p);

    // Arms hang from shoulder Y; keep arm vertical geometry natural relative to warped shoulder Y
    const shoulderBaseY = this.yShoulder;
    const shoulderWarpedY = evalWarpY(warp, shoulderBaseY);

    for (let i = 0; i < n; i++) {
      const idx = i * 3;
      const bx = src[idx];
      const by = src[idx + 1];
      const bz = src[idx + 2];

      let dx = 0;
      let dy = 0;
      let dz = 0;

      // 1. Head (uniform radial scaling around head pivot, preserving facial proportions) & Cheeks
      const whd = this.wHead[i];
      if (whd > 0 && p.head !== 0) {
        const s = whd * p.head;
        dx += bx * s;
        dy += (by - this.yHead) * s * 0.65;
        dz += (bz - this.zHead) * s;
      }
      const wck = this.wCheeks[i];
      if (wck > 0 && cheekDelta !== 0) {
        const s = wck * cheekDelta * 0.32;
        dx += bx * s * 1.15;
        dz += Math.max(0, bz - this.zHead) * s * 0.7;
      }

      // 1b. Neck
      const wn = this.wNeck[i];
      if (wn > 0 && p.neck !== 0) {
        const s = wn * p.neck;
        dx += bx * s;
        dz += (bz - neckZ) * s;
      }

      // 2. Chest (forward pecs/bust + lateral ribcage + moderate upper back)
      const wch = this.wChest[i];
      if (wch > 0 && p.chest !== 0) {
        const dzRel = bz - zC;
        const zMult = dzRel >= 0 ? 1.18 : 0.52;
        dx += bx * wch * p.chest * 0.92;
        dz += dzRel * wch * p.chest * zMult;
      }

      // 3. Waist (forward belly + lateral flanks, lumbar spine anchored)
      const ww = this.wWaist[i];
      if (ww > 0 && p.waist !== 0) {
        const dzRel = bz - zC;
        const zMult = dzRel >= 0 ? 1.55 : 0.16;
        dx += bx * ww * p.waist * 0.92;
        dz += dzRel * ww * p.waist * zMult;
      }

      // 4. Hips / Glutes (strong posterior glutes + lateral hips + moderate anterior)
      const wh = this.wHips[i];
      if (wh > 0 && p.hips !== 0) {
        const dzRel = bz - zC;
        const zMult = dzRel < 0 ? 1.38 : 0.58;
        dx += bx * wh * p.hips * 1.05;
        dz += dzRel * wh * p.hips * zMult;
      }

      // 5. Shoulders width shift
      if (p.shoulders !== 0) {
        const wsl = this.wShoulderShiftL[i];
        if (wsl > 0) dx += wsl * shoulderShiftM;
        const wsr = this.wShoulderShiftR[i];
        if (wsr > 0) dx -= wsr * shoulderShiftM;
      }

      // 6. Arm length stretch along upper-arm + forearm bone vectors
      const afL = this.wArmFactorL[i];
      const afR = this.wArmFactorR[i];
      if (armDelta !== 0) {
        if (afL > 0) {
          const uDist = this.armUpperT[i] * this.lUpperArm.length * armDelta * afL;
          const fDist = this.armForeT[i] * this.lForearm.length * armDelta * afL;
          dx += this.lUpperArm.dir[0] * uDist + this.lForearm.dir[0] * fDist;
          dy += this.lUpperArm.dir[1] * uDist + this.lForearm.dir[1] * fDist;
          dz += this.lUpperArm.dir[2] * uDist + this.lForearm.dir[2] * fDist;
        }
        if (afR > 0) {
          const uDist = this.armUpperT[i] * this.rUpperArm.length * armDelta * afR;
          const fDist = this.armForeT[i] * this.rForearm.length * armDelta * afR;
          dx += this.rUpperArm.dir[0] * uDist + this.rForearm.dir[0] * fDist;
          dy += this.rUpperArm.dir[1] * uDist + this.rForearm.dir[1] * fDist;
          dz += this.rUpperArm.dir[2] * uDist + this.rForearm.dir[2] * fDist;
        }
      }

      // 7. Left/Right Bicep
      const wbl = this.wBicepL[i];
      if (wbl > 0 && p.leftBicep !== 0) {
        const s = wbl * p.leftBicep;
        dx += this.armBicepRadial[idx] * s;
        dy += this.armBicepRadial[idx + 1] * s;
        dz += this.armBicepRadial[idx + 2] * s;
      }
      const wbr = this.wBicepR[i];
      if (wbr > 0 && p.rightBicep !== 0) {
        const s = wbr * p.rightBicep;
        dx += this.armBicepRadial[idx] * s;
        dy += this.armBicepRadial[idx + 1] * s;
        dz += this.armBicepRadial[idx + 2] * s;
      }

      // 8. Left/Right Forearm
      const wfl = this.wForearmL[i];
      if (wfl > 0 && p.leftForearm !== 0) {
        const s = wfl * p.leftForearm;
        dx += this.armForearmRadial[idx] * s;
        dy += this.armForearmRadial[idx + 1] * s;
        dz += this.armForearmRadial[idx + 2] * s;
      }
      const wfr = this.wForearmR[i];
      if (wfr > 0 && p.rightForearm !== 0) {
        const s = wfr * p.rightForearm;
        dx += this.armForearmRadial[idx] * s;
        dy += this.armForearmRadial[idx + 1] * s;
        dz += this.armForearmRadial[idx + 2] * s;
      }

      // 9. Left/Right Thigh
      const wtl = this.wThighL[i];
      if (wtl > 0 && p.leftThigh !== 0) {
        const rx = this.legThighRadial[idx];
        const xMult = rx < 0 && p.leftThigh > 0 ? 0.55 : 1.05;
        const s = wtl * p.leftThigh;
        dx += rx * s * xMult;
        dy += this.legThighRadial[idx + 1] * s;
        dz += this.legThighRadial[idx + 2] * s * 1.1;
      }
      const wtr = this.wThighR[i];
      if (wtr > 0 && p.rightThigh !== 0) {
        const rx = this.legThighRadial[idx];
        const xMult = rx > 0 && p.rightThigh > 0 ? 0.55 : 1.05;
        const s = wtr * p.rightThigh;
        dx += rx * s * xMult;
        dy += this.legThighRadial[idx + 1] * s;
        dz += this.legThighRadial[idx + 2] * s * 1.1;
      }

      // 10. Left/Right Calf
      const wcl = this.wCalfL[i];
      if (wcl > 0 && p.leftCalf !== 0) {
        const rz = this.legCalfRadial[idx + 2];
        const zMult = rz < 0 ? 1.25 : 0.85;
        const s = wcl * p.leftCalf;
        dx += this.legCalfRadial[idx] * s;
        dy += this.legCalfRadial[idx + 1] * s;
        dz += rz * s * zMult;
      }
      const wcr = this.wCalfR[i];
      if (wcr > 0 && p.rightCalf !== 0) {
        const rz = this.legCalfRadial[idx + 2];
        const zMult = rz < 0 ? 1.25 : 0.85;
        const s = wcr * p.rightCalf;
        dx += this.legCalfRadial[idx] * s;
        dy += this.legCalfRadial[idx + 1] * s;
        dz += rz * s * zMult;
      }

      // Vertical position: torso/legs follow piecewise proportion warp;
      // arms follow shoulder anchor + natural heightScale so arm length is controlled cleanly by armLengthPct!
      const armBlend = Math.max(afL, afR);
      const bodyY = evalWarpY(warp, by) + dy * p.heightScale;
      const armY = shoulderWarpedY + (by - shoulderBaseY + dy) * p.heightScale;
      const finalY = bodyY * (1 - armBlend) + armY * armBlend;

      dst[idx] = bx + dx;
      dst[idx + 1] = finalY;
      dst[idx + 2] = bz + dz;
    }
  }

  private measureCurrent(p: InternalParams): {
    measured: BodyMeasurements;
    rings: TapeRing[];
  } {
    const pos = this.deformedPositions;
    const idx = this.indices;
    const hS = p.heightScale;
    const shShift = p.shoulders * 0.18;
    const armScale = p.armLengthPct / 100;
    const warp = this.buildWarp(p);

    // Height
    let minY = Infinity;
    let maxY = -Infinity;
    for (let i = 1; i < pos.length; i += 3) {
      if (pos[i] < minY) minY = pos[i];
      if (pos[i] > maxY) maxY = pos[i];
    }
    const heightCm = (maxY - minY) * 100;

    // Warped torso landmark Ys
    const yForeheadW = evalWarpY(warp, this.yForehead) + (this.yForehead - this.yHead) * p.head * 0.65 * hS;
    const yNeckW = evalWarpY(warp, this.yNeck);
    const yShoulderW = evalWarpY(warp, this.yShoulder);
    const yChestW = evalWarpY(warp, this.yChest);
    const yWaistW = evalWarpY(warp, this.yWaist);
    const yHipsW = evalWarpY(warp, this.yHips);

    const head = measurePlaneCircumference(pos, idx, this.maskHead, [0, yForeheadW, this.zHead], [0, 1, 0], 0.25);
    const neck = measurePlaneCircumference(pos, idx, this.maskNeck, [0, yNeckW, 0], [0, 1, 0], 0.18);
    const chest = measurePlaneCircumference(pos, idx, this.maskTorso, [0, yChestW, 0], [0, 1, 0], 0.48);
    const waist = measurePlaneCircumference(pos, idx, this.maskTorso, [0, yWaistW, 0], [0, 1, 0], 0.48);
    const hips = measurePlaneCircumference(pos, idx, this.maskTorso, [0, yHipsW, 0], [0, 1, 0], 0.48);
    const shoulders = measureShoulderWidth(pos, yShoulderW, 0.035 * hS);

    // Warped arm segment helper
    const armPoint = (seg: LimbSegment, t: number, sideSign: number, isForearm: boolean): Vec3 => {
      const upper = sideSign > 0 ? this.lUpperArm : this.rUpperArm;
      const baseX = seg.a[0] + (seg.b[0] - seg.a[0]) * t;
      const baseY = seg.a[1] + (seg.b[1] - seg.a[1]) * t;
      const baseZ = seg.a[2] + (seg.b[2] - seg.a[2]) * t;
      const uStretch = (isForearm ? upper.length : upper.length * t) * (armScale - 1);
      const fStretch = isForearm ? seg.length * t * (armScale - 1) : 0;
      const sx = baseX + sideSign * shShift + upper.dir[0] * uStretch + (isForearm ? seg.dir[0] * fStretch : 0);
      const syRaw = baseY + upper.dir[1] * uStretch + (isForearm ? seg.dir[1] * fStretch : 0);
      const sy = yShoulderW + (syRaw - this.yShoulder) * hS;
      const sz = baseZ + upper.dir[2] * uStretch + (isForearm ? seg.dir[2] * fStretch : 0);
      return [sx, sy, sz];
    };

    const armNormal = (seg: LimbSegment): Vec3 => norm3([seg.dir[0], seg.dir[1] * hS, seg.dir[2]]);

    // Warped leg segment helper
    const legPoint = (seg: LimbSegment, t: number): Vec3 => [
      seg.a[0] + (seg.b[0] - seg.a[0]) * t,
      evalWarpY(warp, seg.a[1] + (seg.b[1] - seg.a[1]) * t),
      seg.a[2] + (seg.b[2] - seg.a[2]) * t,
    ];
    const legNormal = (seg: LimbSegment): Vec3 => {
      const aW: Vec3 = [seg.a[0], evalWarpY(warp, seg.a[1]), seg.a[2]];
      const bW: Vec3 = [seg.b[0], evalWarpY(warp, seg.b[1]), seg.b[2]];
      return norm3(sub3(bW, aW));
    };

    const lBicep = measurePlaneCircumference(pos, idx, this.maskArmL, armPoint(this.lUpperArm, 0.5, 1, false), armNormal(this.lUpperArm), 0.19);
    const rBicep = measurePlaneCircumference(pos, idx, this.maskArmR, armPoint(this.rUpperArm, 0.5, -1, false), armNormal(this.rUpperArm), 0.19);
    const lForearm = measurePlaneCircumference(pos, idx, this.maskArmL, armPoint(this.lForearm, 0.34, 1, true), armNormal(this.lForearm), 0.16);
    const rForearm = measurePlaneCircumference(pos, idx, this.maskArmR, armPoint(this.rForearm, 0.34, -1, true), armNormal(this.rForearm), 0.16);

    const lThigh = measurePlaneCircumference(pos, idx, this.maskLegL, legPoint(this.lThigh, 0.38), legNormal(this.lThigh), 0.26);
    const rThigh = measurePlaneCircumference(pos, idx, this.maskLegR, legPoint(this.rThigh, 0.38), legNormal(this.rThigh), 0.26);
    const lCalf = measurePlaneCircumference(pos, idx, this.maskLegL, legPoint(this.lCalf, 0.36), legNormal(this.lCalf), 0.21);
    const rCalf = measurePlaneCircumference(pos, idx, this.maskLegR, legPoint(this.rCalf, 0.36), legNormal(this.rCalf), 0.21);

    const round1 = (v: number) => Math.round(v * 10) / 10;

    const measured: BodyMeasurements = {
      height: round1(heightCm),
      head: round1(head.circumferenceCm),
      neck: round1(neck.circumferenceCm),
      shoulders: round1(shoulders.widthCm),
      chest: round1(chest.circumferenceCm),
      waist: round1(waist.circumferenceCm),
      hips: round1(hips.circumferenceCm),
      leftBicep: round1(lBicep.circumferenceCm),
      rightBicep: round1(rBicep.circumferenceCm),
      leftForearm: round1(lForearm.circumferenceCm),
      rightForearm: round1(rForearm.circumferenceCm),
      leftThigh: round1(lThigh.circumferenceCm),
      rightThigh: round1(rThigh.circumferenceCm),
      leftCalf: round1(lCalf.circumferenceCm),
      rightCalf: round1(rCalf.circumferenceCm),
    };

    const rings: TapeRing[] = [
      { part: "head", points: head.ringPoints, closed: true, measuredCm: measured.head },
      { part: "neck", points: neck.ringPoints, closed: true, measuredCm: measured.neck },
      { part: "shoulders", points: shoulders.spanPoints, closed: false, measuredCm: measured.shoulders },
      { part: "chest", points: chest.ringPoints, closed: true, measuredCm: measured.chest },
      { part: "waist", points: waist.ringPoints, closed: true, measuredCm: measured.waist },
      { part: "hips", points: hips.ringPoints, closed: true, measuredCm: measured.hips },
      { part: "leftBicep", points: lBicep.ringPoints, closed: true, measuredCm: measured.leftBicep },
      { part: "rightBicep", points: rBicep.ringPoints, closed: true, measuredCm: measured.rightBicep },
      { part: "leftForearm", points: lForearm.ringPoints, closed: true, measuredCm: measured.leftForearm },
      { part: "rightForearm", points: rForearm.ringPoints, closed: true, measuredCm: measured.rightForearm },
      { part: "leftThigh", points: lThigh.ringPoints, closed: true, measuredCm: measured.leftThigh },
      { part: "rightThigh", points: rThigh.ringPoints, closed: true, measuredCm: measured.rightThigh },
      { part: "leftCalf", points: lCalf.ringPoints, closed: true, measuredCm: measured.leftCalf },
      { part: "rightCalf", points: rCalf.ringPoints, closed: true, measuredCm: measured.rightCalf },
    ];

    return { measured, rings };
  }

  solve(targets: BodyMeasurements, proportions: BodyProportions = DEFAULT_PROPORTIONS): SolveResult {
    const t0 = performance.now();
    const p: InternalParams = {
      ...this.lastParams,
      heightScale: clamp(targets.height / this.meta.baseHeightCm, 0.72, 1.4),
      legLengthPct: proportions.legLengthPct,
      kneeHeightPct: proportions.kneeHeightPct,
      armLengthPct: proportions.armLengthPct,
      cheekFullnessPct: proportions.cheekFullnessPct,
    };

    const maxIter = 8;
    let iter = 0;
    let latest = this.measureCurrent(p);

    for (iter = 1; iter <= maxIter; iter++) {
      this.applyParams(p);
      latest = this.measureCurrent(p);
      const m = latest.measured;

      const update = (curParam: number, target: number, actual: number, gain: number, lo: number, hi: number) => {
        if (actual <= 0.1) return curParam;
        const errRatio = (target - actual) / actual;
        return clamp(curParam + errRatio * gain, lo, hi);
      };

      const maxErr = Math.max(
        Math.abs(targets.head - m.head),
        Math.abs(targets.neck - m.neck),
        Math.abs(targets.shoulders - m.shoulders),
        Math.abs(targets.chest - m.chest),
        Math.abs(targets.waist - m.waist),
        Math.abs(targets.hips - m.hips),
        Math.abs(targets.leftBicep - m.leftBicep),
        Math.abs(targets.rightBicep - m.rightBicep),
        Math.abs(targets.leftForearm - m.leftForearm),
        Math.abs(targets.rightForearm - m.rightForearm),
        Math.abs(targets.leftThigh - m.leftThigh),
        Math.abs(targets.rightThigh - m.rightThigh),
        Math.abs(targets.leftCalf - m.leftCalf),
        Math.abs(targets.rightCalf - m.rightCalf),
      );

      if (maxErr <= 0.15) break;

      const d = 0.78;
      p.head = update(p.head, targets.head, m.head, 0.85, -0.30, 0.45);
      p.neck = update(p.neck, targets.neck, m.neck, d, -0.55, 1.25);
      p.shoulders = update(p.shoulders, targets.shoulders, m.shoulders, 0.95, -0.6, 0.95);
      p.chest = update(p.chest, targets.chest, m.chest, d, -0.5, 1.4);
      p.waist = update(p.waist, targets.waist, m.waist, d, -0.5, 1.65);
      p.hips = update(p.hips, targets.hips, m.hips, d, -0.5, 1.4);
      p.leftBicep = update(p.leftBicep, targets.leftBicep, m.leftBicep, d, -0.55, 1.55);
      p.rightBicep = update(p.rightBicep, targets.rightBicep, m.rightBicep, d, -0.55, 1.55);
      p.leftForearm = update(p.leftForearm, targets.leftForearm, m.leftForearm, d, -0.55, 1.55);
      p.rightForearm = update(p.rightForearm, targets.rightForearm, m.rightForearm, d, -0.55, 1.55);
      p.leftThigh = update(p.leftThigh, targets.leftThigh, m.leftThigh, d, -0.55, 1.5);
      p.rightThigh = update(p.rightThigh, targets.rightThigh, m.rightThigh, d, -0.55, 1.5);
      p.leftCalf = update(p.leftCalf, targets.leftCalf, m.leftCalf, d, -0.55, 1.5);
      p.rightCalf = update(p.rightCalf, targets.rightCalf, m.rightCalf, d, -0.55, 1.5);
    }

    this.applyParams(p);
    latest = this.measureCurrent(p);
    this.lastParams = p;

    return {
      measured: latest.measured,
      rings: latest.rings,
      iterations: iter,
      solveMs: Math.round((performance.now() - t0) * 10) / 10,
    };
  }
}

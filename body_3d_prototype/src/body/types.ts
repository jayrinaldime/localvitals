export type Gender = "male" | "female";

export type BodyPartKey =
  | "height"
  | "head"
  | "neck"
  | "shoulders"
  | "chest"
  | "waist"
  | "hips"
  | "leftBicep"
  | "rightBicep"
  | "leftForearm"
  | "rightForearm"
  | "leftThigh"
  | "rightThigh"
  | "leftCalf"
  | "rightCalf";

export type ProportionKey = "legLengthPct" | "kneeHeightPct" | "armLengthPct" | "cheekFullnessPct";

export type BodyMeasurements = Record<BodyPartKey, number>;

export interface BodyProportions {
  /** Leg-to-torso length ratio (100 = neutral, <100 = shorter legs / longer torso, >100 = longer legs) */
  legLengthPct: number;
  /** Knee position / lower-leg ratio (100 = neutral, <100 = lower knees / shorter shins, >100 = higher knees) */
  kneeHeightPct: number;
  /** Arm length ratio (100 = neutral, <100 = shorter arms, >100 = longer arms) */
  armLengthPct: number;
  /** Cheek & lower-jaw fullness (100 = neutral, <100 = slimmer face, >100 = fuller cheeks) */
  cheekFullnessPct: number;
}

export const DEFAULT_PROPORTIONS: BodyProportions = {
  legLengthPct: 100,
  kneeHeightPct: 100,
  armLengthPct: 100,
  cheekFullnessPct: 100,
};

export interface CameraState {
  position: [number, number, number];
  target: [number, number, number];
}

export interface GenderMeta {
  baseHeightCm: number;
  joints: Record<string, [number, number, number]>;
}

export interface BodyMeta {
  source: string;
  vertexCount: number;
  indexCount: number;
  genders: Record<Gender, GenderMeta>;
}

export interface TapeRing {
  part: BodyPartKey;
  /** Closed 3D loop (or 2-point span for shoulders) in meters */
  points: [number, number, number][];
  closed: boolean;
  measuredCm: number;
}

export interface SolveResult {
  measured: BodyMeasurements;
  rings: TapeRing[];
  iterations: number;
  solveMs: number;
}

export interface MeasurementSpec {
  key: BodyPartKey;
  label: string;
  group: "Overall" | "Head" | "Torso" | "Arms" | "Legs";
  min: number;
  max: number;
  step: number;
  unit: "cm";
  color: string;
  pairedWith?: BodyPartKey;
}

export interface ProportionSpec {
  key: ProportionKey;
  label: string;
  lowLabel: string;
  highLabel: string;
  min: number;
  max: number;
  step: number;
}

export const PROPORTION_SPECS: ProportionSpec[] = [
  {
    key: "legLengthPct",
    label: "Leg Length (Inseam)",
    lowLabel: "Short legs",
    highLabel: "Long legs",
    min: 82,
    max: 118,
    step: 1,
  },
  {
    key: "kneeHeightPct",
    label: "Knee Height (Shin Ratio)",
    lowLabel: "Low knees",
    highLabel: "High knees",
    min: 82,
    max: 118,
    step: 1,
  },
  {
    key: "armLengthPct",
    label: "Arm Length",
    lowLabel: "Short arms",
    highLabel: "Long arms",
    min: 80,
    max: 122,
    step: 1,
  },
  {
    key: "cheekFullnessPct",
    label: "Cheek / Face Fullness",
    lowLabel: "Slimmer face",
    highLabel: "Fuller cheeks",
    min: 70,
    max: 145,
    step: 1,
  },
];

export const MEASUREMENT_SPECS: MeasurementSpec[] = [
  { key: "height", label: "Height", group: "Overall", min: 145, max: 205, step: 0.5, unit: "cm", color: "#94a3b8" },
  { key: "head", label: "Head (Forehead)", group: "Head", min: 46, max: 68, step: 0.5, unit: "cm", color: "#fde047" },
  { key: "neck", label: "Neck", group: "Head", min: 26, max: 52, step: 0.5, unit: "cm", color: "#38bdf8" },
  { key: "shoulders", label: "Shoulders (Width)", group: "Torso", min: 32, max: 68, step: 0.5, unit: "cm", color: "#818cf8" },
  { key: "chest", label: "Chest / Bust", group: "Torso", min: 70, max: 145, step: 0.5, unit: "cm", color: "#a78bfa" },
  { key: "waist", label: "Waist", group: "Torso", min: 52, max: 145, step: 0.5, unit: "cm", color: "#fb7185" },
  { key: "hips", label: "Hips", group: "Torso", min: 75, max: 145, step: 0.5, unit: "cm", color: "#f59e0b" },
  { key: "leftBicep", label: "Left Bicep", group: "Arms", min: 18, max: 55, step: 0.5, unit: "cm", color: "#34d399", pairedWith: "rightBicep" },
  { key: "rightBicep", label: "Right Bicep", group: "Arms", min: 18, max: 55, step: 0.5, unit: "cm", color: "#10b981", pairedWith: "leftBicep" },
  { key: "leftForearm", label: "Left Forearm", group: "Arms", min: 16, max: 42, step: 0.5, unit: "cm", color: "#2dd4bf", pairedWith: "rightForearm" },
  { key: "rightForearm", label: "Right Forearm", group: "Arms", min: 16, max: 42, step: 0.5, unit: "cm", color: "#14b8a6", pairedWith: "leftForearm" },
  { key: "leftThigh", label: "Left Thigh", group: "Legs", min: 36, max: 85, step: 0.5, unit: "cm", color: "#60a5fa", pairedWith: "rightThigh" },
  { key: "rightThigh", label: "Right Thigh", group: "Legs", min: 36, max: 85, step: 0.5, unit: "cm", color: "#3b82f6", pairedWith: "leftThigh" },
  { key: "leftCalf", label: "Left Calf", group: "Legs", min: 24, max: 55, step: 0.5, unit: "cm", color: "#c084fc", pairedWith: "rightCalf" },
  { key: "rightCalf", label: "Right Calf", group: "Legs", min: 24, max: 55, step: 0.5, unit: "cm", color: "#a855f7", pairedWith: "leftCalf" },
];

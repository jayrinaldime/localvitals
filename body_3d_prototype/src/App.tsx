import { useEffect, useMemo, useRef, useState } from "react";
import { BodyDeformer } from "./body/deformer";
import type { GarmentSizeSpec } from "./body/garmentFit";
import {
  type BodyMeasurements,
  type BodyMeta,
  type BodyPartKey,
  type BodyProportions,
  type CameraState,
  DEFAULT_PROPORTIONS,
  type Gender,
  MEASUREMENT_SPECS,
  PROPORTION_SPECS,
  type ProportionKey,
  type SolveResult,
} from "./body/types";
import { BodyViewport, type CameraPreset } from "./components/BodyViewport";

interface LoadedModels {
  meta: BodyMeta;
  indices: Uint32Array;
  deformers: Record<Gender, BodyDeformer>;
}

interface GenderProfile {
  measurements: BodyMeasurements;
  proportions: BodyProportions;
  camera?: CameraState;
}

interface PersistedState {
  gender: Gender;
  profiles: Partial<Record<Gender, GenderProfile>>;
  linkLR?: boolean;
  showRings?: boolean;
}

const STORAGE_KEY = "body_3d_prototype_state_v1";

function loadPersistedState(): PersistedState | null {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<PersistedState>;
    if (!parsed || typeof parsed !== "object") return null;
    return {
      gender: parsed.gender === "female" ? "female" : "male",
      profiles: parsed.profiles && typeof parsed.profiles === "object" ? parsed.profiles : {},
      linkLR: typeof parsed.linkLR === "boolean" ? parsed.linkLR : undefined,
      showRings: typeof parsed.showRings === "boolean" ? parsed.showRings : undefined,
    };
  } catch {
    return null;
  }
}

function savePersistedState(state: PersistedState): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
  } catch {
    // Ignore storage quota or private-mode errors
  }
}

function isValidCamera(c: unknown): c is CameraState {
  if (!c || typeof c !== "object") return false;
  const obj = c as Partial<CameraState>;
  return (
    Array.isArray(obj.position) &&
    obj.position.length === 3 &&
    obj.position.every((n) => typeof n === "number" && Number.isFinite(n)) &&
    Array.isArray(obj.target) &&
    obj.target.length === 3 &&
    obj.target.every((n) => typeof n === "number" && Number.isFinite(n))
  );
}

function mergeProfile(
  saved: Partial<GenderProfile> | undefined,
  baseMeasurements: BodyMeasurements,
): GenderProfile {
  return {
    measurements: {
      ...baseMeasurements,
      ...(saved?.measurements ?? {}),
    },
    proportions: {
      ...DEFAULT_PROPORTIONS,
      ...(saved?.proportions ?? {}),
    },
    camera: isValidCamera(saved?.camera) ? saved.camera : undefined,
  };
}

interface PresetDef {
  name: string;
  apply: (base: BodyMeasurements) => {
    measurements: BodyMeasurements;
    proportions: BodyProportions;
  };
}

const PRESETS: PresetDef[] = [
  {
    name: "Baseline",
    apply: (b) => ({ measurements: { ...b }, proportions: { ...DEFAULT_PROPORTIONS } }),
  },
  {
    name: "Athletic",
    apply: (b) => ({
      measurements: {
        ...b,
        shoulders: Math.round((b.shoulders + 4.5) * 2) / 2,
        chest: Math.round((b.chest + 8) * 2) / 2,
        waist: Math.round((b.waist - 4) * 2) / 2,
        leftBicep: Math.round((b.leftBicep + 6) * 2) / 2,
        rightBicep: Math.round((b.rightBicep + 6) * 2) / 2,
        leftForearm: Math.round((b.leftForearm + 3) * 2) / 2,
        rightForearm: Math.round((b.rightForearm + 3) * 2) / 2,
        leftThigh: Math.round((b.leftThigh + 5) * 2) / 2,
        rightThigh: Math.round((b.rightThigh + 5) * 2) / 2,
        leftCalf: Math.round((b.leftCalf + 3) * 2) / 2,
        rightCalf: Math.round((b.rightCalf + 3) * 2) / 2,
      },
      proportions: { ...DEFAULT_PROPORTIONS },
    }),
  },
  {
    name: "Larger Waist",
    apply: (b) => ({
      measurements: {
        ...b,
        chest: Math.round((b.chest + 12) * 2) / 2,
        waist: Math.round((b.waist + 28) * 2) / 2,
        hips: Math.round((b.hips + 14) * 2) / 2,
        neck: Math.round((b.neck + 3) * 2) / 2,
        leftThigh: Math.round((b.leftThigh + 6) * 2) / 2,
        rightThigh: Math.round((b.rightThigh + 6) * 2) / 2,
      },
      proportions: { ...DEFAULT_PROPORTIONS, cheekFullnessPct: 120 },
    }),
  },
  {
    name: "Tall & Long Limbs",
    apply: (b) => ({
      measurements: {
        ...b,
        height: 192,
      },
      proportions: {
        ...DEFAULT_PROPORTIONS,
        legLengthPct: 112,
        kneeHeightPct: 108,
        armLengthPct: 114,
      },
    }),
  },
  {
    name: "Short Legs / Low Knees",
    apply: (b) => ({
      measurements: {
        ...b,
        height: 162,
      },
      proportions: {
        ...DEFAULT_PROPORTIONS,
        legLengthPct: 86,
        kneeHeightPct: 86,
        armLengthPct: 108,
      },
    }),
  },
];

export function App() {
  const [models, setModels] = useState<LoadedModels | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [gender, setGender] = useState<Gender>("male");
  const [profiles, setProfiles] = useState<Record<Gender, GenderProfile> | null>(null);
  const [linkLR, setLinkLR] = useState(true);
  const [showRings, setShowRings] = useState(true);
  const [wireframe, setWireframe] = useState(false);
  const [jacketSize, setJacketSize] = useState<string>("XL");
  const [jeansSize, setJeansSize] = useState<string>("W32L32");
  const [garmentXray, setGarmentXray] = useState(false);
  const [fitHeatmap, setFitHeatmap] = useState(false);

  const JACKET_SIZES: Record<string, { chest: number; shoulder: number; length: number } & GarmentSizeSpec> = {
    M: { chest: 112, shoulder: 47.2, length: 68, maxStretchCm: 1.0, minEaseCm: 4.0 },
    L: { chest: 116, shoulder: 48.4, length: 70, maxStretchCm: 1.0, minEaseCm: 4.0 },
    XL: { chest: 120, shoulder: 49.6, length: 72, maxStretchCm: 1.0, minEaseCm: 4.0 },
    "2XL": { chest: 124, shoulder: 50.8, length: 74, maxStretchCm: 1.0, minEaseCm: 4.0 },
    "3XL": { chest: 128, shoulder: 52.0, length: 76, maxStretchCm: 1.0, minEaseCm: 4.0 },
  };
  const JEANS_SIZES: Record<string, { waist: number; hips: number; thigh: number } & GarmentSizeSpec> = {
    W28L32: { waist: 72, hips: 98, thigh: 57, maxStretchCm: 1.5, minEaseCm: 2.0 },
    W29L32: { waist: 76, hips: 100, thigh: 58, maxStretchCm: 1.5, minEaseCm: 2.0 },
    W30L32: { waist: 78, hips: 102, thigh: 59, maxStretchCm: 1.5, minEaseCm: 2.0 },
    W31L32: { waist: 80, hips: 104, thigh: 60, maxStretchCm: 1.5, minEaseCm: 2.0 },
    W32L32: { waist: 84, hips: 106, thigh: 61, maxStretchCm: 1.5, minEaseCm: 2.0 },
    W33L32: { waist: 86, hips: 108, thigh: 62, maxStretchCm: 1.5, minEaseCm: 2.0 },
    W34L32: { waist: 88, hips: 110, thigh: 64, maxStretchCm: 1.5, minEaseCm: 2.0 },
    W36L32: { waist: 92, hips: 114, thigh: 66, maxStretchCm: 1.5, minEaseCm: 2.0 },
  };
  const [activePart, setActivePart] = useState<BodyPartKey | null>(null);
  const [cameraPreset, setCameraPreset] = useState<{ preset: CameraPreset; seq: number }>({
    preset: "threeQuarter",
    seq: 0,
  });

  const targets = profiles ? profiles[gender].measurements : null;
  const proportions = profiles ? profiles[gender].proportions : DEFAULT_PROPORTIONS;
  const cameraState = profiles ? (profiles[gender].camera ?? null) : null;

  // Version counter so React passes a fresh Float32Array ref when mesh mutates
  const [solveResult, setSolveResult] = useState<SolveResult | null>(null);
  const [renderPositions, setRenderPositions] = useState<Float32Array | null>(null);
  const loadedRef = useRef(false);

  // Load binary Male & Female CC0 meshes once and hydrate per-gender profiles from localStorage
  useEffect(() => {
    if (loadedRef.current) return;
    loadedRef.current = true;

    async function load() {
      try {
        const [metaRes, binRes] = await Promise.all([
          fetch("/models/body_meta.json"),
          fetch("/models/body_mesh.bin"),
        ]);
        if (!metaRes.ok || !binRes.ok) {
          throw new Error(`Failed to fetch mesh assets (${metaRes.status}, ${binRes.status})`);
        }
        const meta: BodyMeta = await metaRes.json();
        const buf = await binRes.arrayBuffer();

        const floatsPerGender = meta.vertexCount * 3;
        const bytesPerGender = floatsPerGender * 4;
        const malePositions = new Float32Array(buf, 0, floatsPerGender);
        const femalePositions = new Float32Array(buf, bytesPerGender, floatsPerGender);
        const indices = new Uint32Array(buf, bytesPerGender * 2, meta.indexCount);

        const maleDeformer = new BodyDeformer(malePositions, indices, meta.genders.male, "male");
        const femaleDeformer = new BodyDeformer(femalePositions, indices, meta.genders.female, "female");

        const loaded: LoadedModels = {
          meta,
          indices,
          deformers: { male: maleDeformer, female: femaleDeformer },
        };

        const saved = loadPersistedState();
        const initialGender: Gender = saved?.gender ?? "male";
        const initialProfiles: Record<Gender, GenderProfile> = {
          male: mergeProfile(saved?.profiles.male, maleDeformer.baseMeasurements),
          female: mergeProfile(saved?.profiles.female, femaleDeformer.baseMeasurements),
        };

        if (saved?.linkLR !== undefined) setLinkLR(saved.linkLR);
        if (saved?.showRings !== undefined) setShowRings(saved.showRings);
        setGender(initialGender);
        setProfiles(initialProfiles);
        setModels(loaded);
      } catch (err) {
        setLoadError(err instanceof Error ? err.message : String(err));
      }
    }
    void load();
  }, []);

  // Persist per-gender profiles and UI preferences to browser localStorage
  useEffect(() => {
    if (!profiles) return;
    savePersistedState({ gender, profiles, linkLR, showRings });
  }, [gender, profiles, linkLR, showRings]);

  const activeDeformer = useMemo(
    () => (models ? models.deformers[gender] : null),
    [models, gender],
  );

  // Run the deformation + circumference solver whenever gender, targets, or proportions change
  useEffect(() => {
    if (!activeDeformer || !targets) return;
    const res = activeDeformer.solve(targets, proportions);
    setSolveResult(res);
    setRenderPositions(new Float32Array(activeDeformer.deformedPositions));
  }, [activeDeformer, targets, proportions]);

  const handleGenderChange = (next: Gender) => {
    if (!models || next === gender) return;
    setGender(next);
  };

  const handleMeasurementChange = (key: BodyPartKey, value: number) => {
    setProfiles((prev) => {
      if (!prev) return prev;
      const cur = prev[gender];
      const nextMeasurements = { ...cur.measurements, [key]: value };
      if (linkLR) {
        const spec = MEASUREMENT_SPECS.find((s) => s.key === key);
        if (spec?.pairedWith) {
          nextMeasurements[spec.pairedWith] = value;
        }
      }
      return {
        ...prev,
        [gender]: {
          ...cur,
          measurements: nextMeasurements,
        },
      };
    });
  };

  const handleProportionChange = (key: ProportionKey, value: number) => {
    setProfiles((prev) => {
      if (!prev) return prev;
      const cur = prev[gender];
      return {
        ...prev,
        [gender]: {
          ...cur,
          proportions: { ...cur.proportions, [key]: value },
        },
      };
    });
  };

  const handleCameraChange = (nextCamera: CameraState) => {
    setProfiles((prev) => {
      if (!prev) return prev;
      return {
        ...prev,
        [gender]: {
          ...prev[gender],
          camera: nextCamera,
        },
      };
    });
  };

  const triggerCamera = (preset: CameraPreset) => {
    setCameraPreset((prev) => ({ preset, seq: prev.seq + 1 }));
  };

  const groupedSpecs = useMemo(() => {
    const groups: Array<{ title: string; items: typeof MEASUREMENT_SPECS }> = [
      { title: "Head & Neck", items: MEASUREMENT_SPECS.filter((s) => s.group === "Head") },
      { title: "Torso", items: MEASUREMENT_SPECS.filter((s) => s.group === "Torso") },
      { title: "Arms", items: MEASUREMENT_SPECS.filter((s) => s.group === "Arms") },
      { title: "Legs", items: MEASUREMENT_SPECS.filter((s) => s.group === "Legs") },
    ];
    return groups;
  }, []);

  const heightSpec = MEASUREMENT_SPECS[0];

  return (
    <div className="app-layout">
      <aside className="sidebar">
        <div className="sidebar-header">
          <h1>3D Body Prototype</h1>
          <p className="subtitle">Standalone parametric visualizer · no backend</p>
        </div>

        {/* Male / Female Toggle */}
        <section className="panel-section">
          <div className="section-title">Body Model</div>
          <div className="segmented-control">
            <button
              type="button"
              className={gender === "male" ? "seg-btn active" : "seg-btn"}
              onClick={() => handleGenderChange("male")}
            >
              Male
            </button>
            <button
              type="button"
              className={gender === "female" ? "seg-btn active" : "seg-btn"}
              onClick={() => handleGenderChange("female")}
            >
              Female
            </button>
          </div>
        </section>

        {/* Quick Presets */}
        {activeDeformer && (
          <section className="panel-section">
            <div className="section-title">Quick Test Presets</div>
            <div className="preset-grid">
              {PRESETS.map((preset) => (
                <button
                  key={preset.name}
                  type="button"
                  className="preset-btn"
                  onClick={() => {
                    const out = preset.apply(activeDeformer.baseMeasurements);
                    setProfiles((prev) =>
                      prev
                        ? {
                            ...prev,
                            [gender]: {
                              ...prev[gender],
                              measurements: out.measurements,
                              proportions: out.proportions,
                            },
                          }
                        : prev,
                    );
                  }}
                >
                  {preset.name}
                </button>
              ))}
            </div>
          </section>
        )}

        {/* Height & Proportions */}
        {targets && (
          <section className="panel-section">
            <div className="section-title">Height &amp; Proportions</div>

            <div className="control-row">
              <div className="control-label-row">
                <label htmlFor="input-height">{heightSpec.label}</label>
                <div className="control-readout">
                  <input
                    id="input-height"
                    type="number"
                    className="num-input"
                    min={heightSpec.min}
                    max={heightSpec.max}
                    step={heightSpec.step}
                    value={targets.height}
                    onChange={(e) => {
                      const v = Number(e.target.value);
                      if (Number.isFinite(v)) handleMeasurementChange("height", v);
                    }}
                  />
                  <span className="unit">cm</span>
                </div>
              </div>
              <input
                type="range"
                min={heightSpec.min}
                max={heightSpec.max}
                step={heightSpec.step}
                value={targets.height}
                onChange={(e) => handleMeasurementChange("height", Number(e.target.value))}
              />
            </div>

            {PROPORTION_SPECS.map((ps) => (
              <div key={ps.key} className="control-row">
                <div className="control-label-row">
                  <label htmlFor={`prop-${ps.key}`}>{ps.label}</label>
                  <span className="prop-value">{proportions[ps.key]}%</span>
                </div>
                <input
                  id={`prop-${ps.key}`}
                  type="range"
                  min={ps.min}
                  max={ps.max}
                  step={ps.step}
                  value={proportions[ps.key]}
                  onChange={(e) => handleProportionChange(ps.key, Number(e.target.value))}
                />
                <div className="prop-hints">
                  <span>{ps.lowLabel}</span>
                  <span>{ps.highLabel}</span>
                </div>
              </div>
            ))}
          </section>
        )}

        {/* Circumferences / Widths */}
        {targets && (
          <section className="panel-section">
            <div className="section-title-row">
              <span className="section-title">Body Measurements (cm)</span>
              <label className="checkbox-inline">
                <input
                  type="checkbox"
                  checked={linkLR}
                  onChange={(e) => setLinkLR(e.target.checked)}
                />
                Link L/R
              </label>
            </div>

            {groupedSpecs.map((group) => (
              <div key={group.title} className="metric-group">
                <div className="group-heading">{group.title}</div>
                {group.items.map((spec) => {
                  const targetVal = targets[spec.key];
                  const actualVal = solveResult?.measured[spec.key];
                  return (
                    <div
                      key={spec.key}
                      className={`control-row ${activePart === spec.key ? "is-active" : ""}`}
                      onMouseEnter={() => setActivePart(spec.key)}
                      onMouseLeave={() => setActivePart(null)}
                    >
                      <div className="control-label-row">
                        <label htmlFor={`input-${spec.key}`} className="metric-label">
                          <span className="dot" style={{ backgroundColor: spec.color }} />
                          {spec.label}
                        </label>
                        <div className="control-readout">
                          <input
                            id={`input-${spec.key}`}
                            type="number"
                            className="num-input"
                            min={spec.min}
                            max={spec.max}
                            step={spec.step}
                            value={targetVal}
                            onFocus={() => setActivePart(spec.key)}
                            onBlur={() => setActivePart(null)}
                            onChange={(e) => {
                              const v = Number(e.target.value);
                              if (Number.isFinite(v)) handleMeasurementChange(spec.key, v);
                            }}
                          />
                          <span className="unit">cm</span>
                        </div>
                      </div>
                      <input
                        type="range"
                        min={spec.min}
                        max={spec.max}
                        step={spec.step}
                        value={targetVal}
                        onPointerDown={() => setActivePart(spec.key)}
                        onPointerUp={() => setActivePart(null)}
                        onChange={(e) => handleMeasurementChange(spec.key, Number(e.target.value))}
                      />
                      {actualVal !== undefined && (
                        <div className="actual-readout">
                          Mesh tape: <strong>{actualVal.toFixed(1)} cm</strong>
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            ))}
          </section>
        )}
      </aside>

      <main className="viewport-area">
        <div className="viewport-toolbar">
          <div className="toolbar-group">
            <button type="button" onClick={() => triggerCamera("front")}>Front</button>
            <button type="button" onClick={() => triggerCamera("threeQuarter")}>3/4</button>
            <button type="button" onClick={() => triggerCamera("side")}>Side</button>
            <button type="button" onClick={() => triggerCamera("back")}>Back</button>
          </div>
          <div className="toolbar-group">
            <label className="toolbar-toggle">
              <input
                type="checkbox"
                checked={showRings}
                onChange={(e) => setShowRings(e.target.checked)}
              />
              Tape Rings
            </label>
            <label className="toolbar-toggle">
              <input
                type="checkbox"
                checked={wireframe}
                onChange={(e) => setWireframe(e.target.checked)}
              />
              Wireframe
            </label>
            <label className="toolbar-toggle">
              Jacket:
              <select
                value={jacketSize}
                onChange={(e) => setJacketSize(e.target.value)}
                style={{
                  marginLeft: 4,
                  background: "#1e293b",
                  color: "#e2e8f0",
                  border: "1px solid #334155",
                  borderRadius: 4,
                  padding: "2px 6px",
                }}
              >
                <option value="">Off</option>
                {Object.keys(JACKET_SIZES).map((s) => (
                  <option key={s} value={s}>
                    {s}
                  </option>
                ))}
              </select>
            </label>
            <label className="toolbar-toggle">
              Jeans:
              <select
                value={jeansSize}
                onChange={(e) => setJeansSize(e.target.value)}
                style={{
                  marginLeft: 4,
                  background: "#1e293b",
                  color: "#e2e8f0",
                  border: "1px solid #334155",
                  borderRadius: 4,
                  padding: "2px 6px",
                }}
              >
                <option value="">Off</option>
                {Object.keys(JEANS_SIZES).map((s) => (
                  <option key={s} value={s}>
                    {s}
                  </option>
                ))}
              </select>
            </label>
            <label className="toolbar-toggle">
              <input
                type="checkbox"
                checked={garmentXray}
                onChange={(e) => setGarmentXray(e.target.checked)}
              />
              X-Ray Fit
            </label>
            <label className="toolbar-toggle">
              <input
                type="checkbox"
                checked={fitHeatmap}
                onChange={(e) => setFitHeatmap(e.target.checked)}
              />
              Fit Heatmap
            </label>
          </div>
        </div>

        {loadError && <div className="status-banner error">Error: {loadError}</div>}
        {!models && !loadError && <div className="status-banner">Loading 3D human mesh...</div>}

        <BodyViewport
          basePositions={activeDeformer?.basePositions ?? null}
          positions={renderPositions}
          indices={activeDeformer?.renderIndices ?? null}
          skinIndexCount={activeDeformer?.skinIndexCount ?? 0}
          clothIndexCount={activeDeformer?.clothIndexCount ?? 0}
          measured={solveResult?.measured ?? null}
          rings={solveResult?.rings ?? []}
          activePart={activePart}
          showRings={showRings}
          wireframe={wireframe}
          jacketSize={jacketSize || null}
          jacketSpec={jacketSize ? (JACKET_SIZES[jacketSize] ?? null) : null}
          jeansSize={jeansSize || null}
          jeansSpec={jeansSize ? (JEANS_SIZES[jeansSize] ?? null) : null}
          garmentXray={garmentXray}
          fitHeatmap={fitHeatmap}
          cameraPreset={cameraPreset}
          cameraState={cameraState}
          onCameraChange={handleCameraChange}
          heightCm={targets?.height ?? 170}
        />

        {solveResult && (
          <div className="viewport-footer">
            <span>
              {jacketSize && JACKET_SIZES[jacketSize]
                ? `Jacket ${jacketSize} Chest: ${(JACKET_SIZES[jacketSize].chest - solveResult.measured.chest).toFixed(1)} cm`
                : "Drag to orbit"}
              {" · "}
              {jeansSize && JEANS_SIZES[jeansSize]
                ? `Jeans ${jeansSize} Waist: ${(JEANS_SIZES[jeansSize].waist - solveResult.measured.waist).toFixed(1)} cm, Thigh: ${(JEANS_SIZES[jeansSize].thigh - solveResult.measured.leftThigh).toFixed(1)} cm`
                : "Scroll to zoom"}
            </span>
            <span>
              {gender === "male" ? "Male" : "Female"} · {solveResult.measured.height.toFixed(1)} cm · Solved in {solveResult.solveMs} ms ({solveResult.iterations} iters)
            </span>
          </div>
        )}
      </main>
    </div>
  );
}

import { useEffect, useRef } from "react";
import * as THREE from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";
import { GLTFLoader } from "three/examples/jsm/loaders/GLTFLoader.js";
import { type GarmentSizeSpec, fitGarmentToBody } from "../body/garmentFit";
import {
  type BodyMeasurements,
  type BodyPartKey,
  type CameraState,
  MEASUREMENT_SPECS,
  type TapeRing,
} from "../body/types";

export type CameraPreset = "front" | "side" | "back" | "threeQuarter";

interface BodyViewportProps {
  basePositions: Float32Array | null;
  positions: Float32Array | null;
  indices: Uint32Array | null;
  skinIndexCount: number;
  clothIndexCount: number;
  measured: BodyMeasurements | null;
  rings: TapeRing[];
  activePart: BodyPartKey | null;
  showRings: boolean;
  wireframe: boolean;
  jacketSize: string | null;
  jacketSpec: GarmentSizeSpec | null;
  jeansSize: string | null;
  jeansSpec: GarmentSizeSpec | null;
  garmentXray: boolean;
  fitHeatmap: boolean;
  cameraPreset: { preset: CameraPreset; seq: number };
  cameraState: CameraState | null;
  onCameraChange: (state: CameraState) => void;
  heightCm: number;
}

const PART_COLOR = new Map<BodyPartKey, string>(
  MEASUREMENT_SPECS.map((s) => [s.key, s.color]),
);

export function BodyViewport({
  basePositions,
  positions,
  indices,
  skinIndexCount,
  clothIndexCount,
  measured,
  rings,
  activePart,
  showRings,
  wireframe,
  jacketSize,
  jacketSpec,
  jeansSize,
  jeansSpec,
  garmentXray,
  fitHeatmap,
  cameraPreset,
  cameraState,
  onCameraChange,
  heightCm,
}: BodyViewportProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const meshRef = useRef<THREE.Mesh | null>(null);
  const materialsRef = useRef<THREE.MeshStandardMaterial[]>([]);
  const ringsGroupRef = useRef<THREE.Group | null>(null);
  const jacketGroupRef = useRef<THREE.Group | null>(null);
  const jeansGroupRef = useRef<THREE.Group | null>(null);
  const jacketCacheRef = useRef<Map<string, THREE.Object3D>>(new Map());
  const jeansCacheRef = useRef<Map<string, THREE.Object3D>>(new Map());
  const loadingRef = useRef<Set<string>>(new Set());
  const cameraRef = useRef<THREE.PerspectiveCamera | null>(null);
  const controlsRef = useRef<OrbitControls | null>(null);
  const onCameraChangeRef = useRef(onCameraChange);
  onCameraChangeRef.current = onCameraChange;
  const heightCmRef = useRef(heightCm);
  heightCmRef.current = heightCm;
  const latestSizesRef = useRef({ jacketSize, jeansSize });
  latestSizesRef.current = { jacketSize, jeansSize };
  const lastAppliedCamRef = useRef<string>("");

  // Initialize Three.js scene once
  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;

    const scene = new THREE.Scene();
    scene.background = new THREE.Color("#0e131d");

    const width = container.clientWidth || 800;
    const height = container.clientHeight || 600;

    const camera = new THREE.PerspectiveCamera(36, width / height, 0.05, 50);
    camera.position.set(0.7, 1.05, 2.55);
    cameraRef.current = camera;

    const renderer = new THREE.WebGLRenderer({ antialias: true });
    renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    renderer.setSize(width, height);
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.08;
    container.appendChild(renderer.domElement);

    const controls = new OrbitControls(camera, renderer.domElement);
    controls.enableDamping = true;
    controls.dampingFactor = 0.08;
    controls.target.set(0, 0.9, 0);
    controls.minDistance = 0.7;
    controls.maxDistance = 6.0;
    controls.maxPolarAngle = Math.PI * 0.54;
    controls.update();
    controlsRef.current = controls;

    const emitCamera = () => {
      const round4 = (v: number) => Math.round(v * 10000) / 10000;
      const next: CameraState = {
        position: [round4(camera.position.x), round4(camera.position.y), round4(camera.position.z)],
        target: [round4(controls.target.x), round4(controls.target.y), round4(controls.target.z)],
      };
      lastAppliedCamRef.current = JSON.stringify(next);
      onCameraChangeRef.current(next);
    };
    controls.addEventListener("end", emitCamera);

    // 3-point studio lighting + hemisphere ambient for crisp anatomical contour reading
    const hemi = new THREE.HemisphereLight("#dce8ff", "#1e293b", 0.65);
    scene.add(hemi);

    const keyLight = new THREE.DirectionalLight("#fff6eb", 1.75);
    keyLight.position.set(2.2, 3.2, 2.8);
    scene.add(keyLight);

    const fillLight = new THREE.DirectionalLight("#93c5fd", 0.7);
    fillLight.position.set(-2.5, 1.8, 1.5);
    scene.add(fillLight);

    const rimLight = new THREE.DirectionalLight("#c4b5fd", 0.9);
    rimLight.position.set(0.2, 2.4, -2.8);
    scene.add(rimLight);

    // Floor reference grid + subtle pedestal disc + 2.0m height ruler pole on the side
    const grid = new THREE.GridHelper(3.2, 16, "#334155", "#1e293b");
    scene.add(grid);

    const rulerGroup = new THREE.Group();
    const rulerX = -0.82;
    const poleMat = new THREE.LineBasicMaterial({ color: "#475569" });
    const poleGeo = new THREE.BufferGeometry().setFromPoints([
      new THREE.Vector3(rulerX, 0, -0.15),
      new THREE.Vector3(rulerX, 2.1, -0.15),
    ]);
    rulerGroup.add(new THREE.Line(poleGeo, poleMat));
    for (let cm = 0; cm <= 200; cm += 10) {
      const y = cm / 100;
      const tickLen = cm % 50 === 0 ? 0.09 : 0.04;
      const tickMat = new THREE.LineBasicMaterial({
        color: cm % 50 === 0 ? "#94a3b8" : "#334155",
      });
      const tickGeo = new THREE.BufferGeometry().setFromPoints([
        new THREE.Vector3(rulerX, y, -0.15),
        new THREE.Vector3(rulerX + tickLen, y, -0.15),
      ]);
      rulerGroup.add(new THREE.Line(tickGeo, tickMat));
    }
    scene.add(rulerGroup);

    // Body mesh with 2 material groups: 0 = matte clay skin, 1 = matte black privacy cloth
    const geometry = new THREE.BufferGeometry();
    const skinMaterial = new THREE.MeshStandardMaterial({
      color: "#cbd5e1",
      roughness: 0.56,
      metalness: 0.04,
      wireframe: false,
    });
    const clothMaterial = new THREE.MeshStandardMaterial({
      color: "#111318",
      roughness: 0.85,
      metalness: 0.02,
      wireframe: false,
    });
    materialsRef.current = [skinMaterial, clothMaterial];

    const mesh = new THREE.Mesh(geometry, [skinMaterial, clothMaterial]);
    meshRef.current = mesh;
    scene.add(mesh);

    // Virtual tape-measure rings group
    const ringsGroup = new THREE.Group();
    ringsGroupRef.current = ringsGroup;
    scene.add(ringsGroup);

    const jacketGroup = new THREE.Group();
    jacketGroupRef.current = jacketGroup;
    scene.add(jacketGroup);

    const jeansGroup = new THREE.Group();
    jeansGroupRef.current = jeansGroup;
    scene.add(jeansGroup);

    const onResize = () => {
      const w = container.clientWidth;
      const h = container.clientHeight;
      if (w > 0 && h > 0) {
        camera.aspect = w / h;
        camera.updateProjectionMatrix();
        renderer.setSize(w, h);
      }
    };
    const resizeObserver = new ResizeObserver(onResize);
    resizeObserver.observe(container);

    let rafId = 0;
    const animate = () => {
      rafId = requestAnimationFrame(animate);
      controls.update();
      renderer.render(scene, camera);
    };
    animate();

    return () => {
      cancelAnimationFrame(rafId);
      resizeObserver.disconnect();
      controls.removeEventListener("end", emitCamera);
      controls.dispose();
      geometry.dispose();
      for (const m of materialsRef.current) m.dispose();
      jacketGroup.clear();
      jeansGroup.clear();
      jacketCacheRef.current.clear();
      jeansCacheRef.current.clear();
      loadingRef.current.clear();
      renderer.dispose();
      if (renderer.domElement.parentNode === container) {
        container.removeChild(renderer.domElement);
      }
    };
  }, []);

  // Update body geometry & skin/cloth material groups when deformed positions or gender change
  useEffect(() => {
    const mesh = meshRef.current;
    if (!mesh || !positions || !indices) return;

    const geo = mesh.geometry;
    const posAttr = geo.getAttribute("position") as THREE.BufferAttribute | undefined;
    if (!posAttr || posAttr.array.length !== positions.length) {
      geo.setAttribute("position", new THREE.BufferAttribute(new Float32Array(positions), 3));
    } else {
      (posAttr.array as Float32Array).set(positions);
      posAttr.needsUpdate = true;
    }

    geo.setIndex(new THREE.BufferAttribute(indices, 1));
    geo.clearGroups();
    geo.addGroup(0, skinIndexCount, 0);
    if (clothIndexCount > 0) {
      geo.addGroup(skinIndexCount, clothIndexCount, 1);
    }

    geo.computeVertexNormals();
    geo.computeBoundingSphere();
  }, [positions, indices, skinIndexCount, clothIndexCount]);

  // Update wireframe toggle
  useEffect(() => {
    for (const m of materialsRef.current) {
      m.wireframe = wireframe;
    }
  }, [wireframe]);

  // Update virtual tape-measure rings
  useEffect(() => {
    const group = ringsGroupRef.current;
    if (!group) return;

    while (group.children.length > 0) {
      const child = group.children.pop();
      if (child instanceof THREE.Line) {
        child.geometry.dispose();
        (child.material as THREE.Material).dispose();
      }
    }

    if (!showRings) return;

    for (const ring of rings) {
      if (ring.points.length < 2) continue;
      const isHighlighted = activePart === ring.part;
      const color = PART_COLOR.get(ring.part) ?? "#38bdf8";

      // Offset slightly outward (2mm) from ring centroid so the tape never z-fights with skin
      let cx = 0;
      let cy = 0;
      let cz = 0;
      for (const p of ring.points) {
        cx += p[0];
        cy += p[1];
        cz += p[2];
      }
      cx /= ring.points.length;
      cy /= ring.points.length;
      cz /= ring.points.length;

      const vecs = ring.points.map((p) => {
        const dx = p[0] - cx;
        const dy = p[1] - cy;
        const dz = p[2] - cz;
        const l = Math.hypot(dx, dy, dz) || 1;
        const pad = ring.closed ? 0.0025 : 0;
        return new THREE.Vector3(p[0] + (dx / l) * pad, p[1] + (dy / l) * pad, p[2] + (dz / l) * pad);
      });
      if (ring.closed && vecs.length > 2) {
        vecs.push(vecs[0].clone());
      }

      const geo = new THREE.BufferGeometry().setFromPoints(vecs);
      const mat = new THREE.LineBasicMaterial({
        color: isHighlighted ? "#ffffff" : color,
        transparent: true,
        opacity: activePart ? (isHighlighted ? 1.0 : 0.28) : 0.78,
        depthTest: !isHighlighted,
      });
      const line = new THREE.Line(geo, mat);
      line.renderOrder = isHighlighted ? 10 : 2;
      group.add(line);
    }
  }, [rings, activePart, showRings]);

  // Dynamically load/switch garment sizes, bind to hm08 proxy, & apply X-ray / Fit Heatmap
  useEffect(() => {
    const applyGarmentStyle = (obj: THREE.Object3D, isJeans: boolean) => {
      const spec = isJeans ? jeansSpec : jacketSpec;
      if (basePositions && positions && indices && skinIndexCount > 0 && measured && spec) {
        fitGarmentToBody(
          obj,
          basePositions,
          positions,
          indices,
          skinIndexCount,
          measured,
          spec,
          isJeans,
          fitHeatmap,
        );
      } else {
        const hScale = heightCm / 173.04;
        if (isJeans) {
          obj.position.set(0, (hScale - 1) * 1.05, 0.035);
          obj.scale.set(1.14, 1.0, 1.1);
        } else {
          obj.position.set(0, (hScale - 1) * 1.44, 0.045);
        }
      }
      obj.traverse((child) => {
        if ((child as THREE.Mesh).isMesh) {
          const m = (child as THREE.Mesh).material as THREE.MeshStandardMaterial;
          if (m) {
            m.transparent = garmentXray;
            m.opacity = garmentXray ? 0.62 : 1.0;
            m.depthWrite = !garmentXray;
            m.needsUpdate = true;
          }
        }
      });
    };

    const syncGarment = (
      size: string | null,
      prefix: string,
      targetGroup: THREE.Group | null,
      cache: Map<string, THREE.Object3D>,
      isJeans: boolean,
    ) => {
      if (!targetGroup) return;
      targetGroup.clear();
      if (!size) return;

      const cached = cache.get(size);
      if (cached) {
        applyGarmentStyle(cached, isJeans);
        targetGroup.add(cached);
        return;
      }

      const key = `${prefix}:${size}`;
      if (loadingRef.current.has(key)) return;
      loadingRef.current.add(key);

      const loader = new GLTFLoader();
      loader.load(
        `/models/garments/${prefix}_${size}.glb`,
        (gltf) => {
          loadingRef.current.delete(key);
          cache.set(size, gltf.scene);
          const currentSize = isJeans
            ? latestSizesRef.current.jeansSize
            : latestSizesRef.current.jacketSize;
          if (currentSize === size) {
            targetGroup.clear();
            applyGarmentStyle(gltf.scene, isJeans);
            targetGroup.add(gltf.scene);
          }
        },
        undefined,
        () => {
          loadingRef.current.delete(key);
        },
      );
    };

    syncGarment(jacketSize, "B0FKGRVXW6", jacketGroupRef.current, jacketCacheRef.current, false);
    syncGarment(jeansSize, "B0DY2Y7499", jeansGroupRef.current, jeansCacheRef.current, true);
  }, [
    basePositions,
    positions,
    indices,
    skinIndexCount,
    measured,
    jacketSize,
    jacketSpec,
    jeansSize,
    jeansSpec,
    garmentXray,
    fitHeatmap,
    heightCm,
  ]);

  // Restore saved camera state when switching gender or loading from localStorage
  useEffect(() => {
    const camera = cameraRef.current;
    const controls = controlsRef.current;
    if (!camera || !controls || !cameraState) return;

    const key = JSON.stringify(cameraState);
    if (key === lastAppliedCamRef.current) return;
    lastAppliedCamRef.current = key;

    camera.position.set(cameraState.position[0], cameraState.position[1], cameraState.position[2]);
    controls.target.set(cameraState.target[0], cameraState.target[1], cameraState.target[2]);
    controls.update();
  }, [cameraState]);

  // Camera presets (only when user explicitly clicks a preset button)
  useEffect(() => {
    if (cameraPreset.seq === 0) return;
    const camera = cameraRef.current;
    const controls = controlsRef.current;
    if (!camera || !controls) return;

    const hCm = heightCmRef.current;
    const midY = (hCm / 100) * 0.52;
    const dist = Math.max(2.35, (hCm / 100) * 1.52);
    controls.target.set(0, midY, 0);

    switch (cameraPreset.preset) {
      case "front":
        camera.position.set(0, midY + 0.08, dist);
        break;
      case "side":
        camera.position.set(dist, midY + 0.08, 0);
        break;
      case "back":
        camera.position.set(0, midY + 0.08, -dist);
        break;
      case "threeQuarter":
        camera.position.set(dist * 0.55, midY + 0.14, dist * 0.85);
        break;
    }
    controls.update();

    const round4 = (v: number) => Math.round(v * 10000) / 10000;
    const next: CameraState = {
      position: [round4(camera.position.x), round4(camera.position.y), round4(camera.position.z)],
      target: [round4(controls.target.x), round4(controls.target.y), round4(controls.target.z)],
    };
    lastAppliedCamRef.current = JSON.stringify(next);
    onCameraChangeRef.current(next);
  }, [cameraPreset]);

  return <div ref={containerRef} className="viewport-canvas" />;
}

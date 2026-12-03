# 3D Body Measurement Prototype

Standalone, frontend-only 3D web application (React + TypeScript + Vite + Three.js) for visualizing how body measurements and limb proportions change a 3D human figure in real time — with no backend and no integration into `web_dashboard/`.

## Features
- **Male & Female 3D Base Models:** Built from the CC0 1.0 Public Domain MakeHuman `hm08` base mesh and universal male/female macrodetails (`public/models/body_mesh.bin` + `body_meta.json`).
- **Height & Body Proportions:** Adjust total height (`cm`), leg-to-torso length ratio (inseam), knee height / shin ratio, and arm length.
- **Per-Part Metric Deformation (`±0.1 cm` solver):** Adjust neck, shoulders width, chest/bust, waist, hips, left/right biceps, forearms, thighs, and calves (with optional L/R linking). Waist growth expands anatomically forward (abdomen) and laterally (flanks) while keeping the spine anchored.
- **Virtual Tape-Measure Rings:** Live 3D convex-hull tape loops rendered directly on the mesh at each measurement plane, plus camera presets (Front, 3/4, Side, Back) and wireframe toggle.

## Run Locally
```bash
cd body_3d_prototype
bun install
bun run dev
```
Open `http://127.0.0.1:5174/` in your browser.

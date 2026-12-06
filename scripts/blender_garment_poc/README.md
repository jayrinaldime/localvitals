# Blender Parametric `.glb` Garment POC

Proof-of-concept for **Step 4** of [`roadmap/clothing_size_and_3d_tryon.md`](../../roadmap/clothing_size_and_3d_tryon.md): generates a parametric, shape-keyed `.glb` garment mesh aligned to the MakeHuman `hm08` avatar coordinates (`body_3d_prototype`) from a parsed `metadata.json`.

## Run in Google Colab (GPU)

1. Open a Colab notebook with a GPU runtime (T4 / L4 / A100).
2. Upload `build_garment_glb.py` and one of your parsed `metadata.json` files (e.g., `data/clothing_products/B0FKGRVXW6/metadata.json`).
3. Run:

```bash
# Install Blender 4.2.3 Linux (headless)
wget -q https://download.blender.org/release/Blender4.2/blender-4.2.3-linux-x64.tar.xz
tar -xf blender-4.2.3-linux-x64.tar.xz

# Generate parametric XL jacket .glb + Cycles GPU preview
./blender-4.2.3-linux-x64/blender --background --python build_garment_glb.py -- \
  --metadata metadata.json \
  --size XL \
  --out B0FKGRVXW6_XL.glb \
  --preview B0FKGRVXW6_XL_preview.png
```

4. Download `B0FKGRVXW6_XL.glb` and drop it into Three.js (`GLTFLoader`) alongside the `hm08` body mesh—the exported `.glb` includes `chest_expand`, `waist_expand`, and `hem_length` shape keys (`morphTargetInfluences`).

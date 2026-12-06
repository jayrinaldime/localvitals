---
name: clothing-product-inspector
description: >-
  Inspects an online clothing product URL using Chrome DevTools MCP (or browser subagent),
  extracts the full size-chart dimensions (HTML modal or gallery/A+ images), downloads
  product images locally into data/clothing_products/<id>/, and saves a metadata.json
  manifest for the 3D garment pipeline. Use whenever the user shares a clothing product URL
  to check fit/sizing or prepare assets for 3D try-on.
---

# Clothing Product Inspector

Follow every step below before reporting completion. **Do NOT return a generic listing summary without dimensions and downloaded product images.**

> **Execution Note:** The built-in `browser` subagent has no shell/filesystem tools. Either use Chrome DevTools MCP + `run_command` directly, define a subagent with `EnableMCPTools=true` and `EnableWriteTools=true`, or have `browser` return the exact image URLs and size chart and then download them yourself via `run_command`.

## 1. Browse & Respect Anti-Bot Gates
- Open the product URL using Chrome DevTools MCP (`new_page` / `navigate_page`).
- If a CAPTCHA or anti-bot gate appears, **stop immediately** and ask the user to solve it in the visible browser window. Never attempt to bypass CAPTCHAs.

## 2. Hunt for Size Chart & Garment Dimensions (Mandatory)
Retailers hide dimensions in different places. Check **all** of the following until found:
1. **Size Chart Link / Modal:** Look for `"Size Chart"`, `"Size Guide"`, `"サイズ表"`, or `"サイズガイド"` near the size selector and click it.
2. **Product Image Gallery:** Click through **all** gallery thumbnails (often the 5th–8th image is a dimension diagram/table). Take a screenshot or inspect the high-res image if needed.
3. **A+ / Product Description Section:** Scroll down to the manufacturer/A+ description (`#aplus` / product description) where size tables or dimension infographics frequently live.

Extract every available size (`S`, `M`, `L`, `XL`, `2XL`, `3XL`, `4XL`, etc.) and all dimensions (`chest`, `waist`, `hips`, `shoulder_width`, `sleeve_length`, `garment_length`, `inseam`) with units (`cm` / `in`), and note whether the chart lists **garment flat-lay** or **body** measurements.

## 3. Download Product Images Locally (Mandatory)
- Pick a clean folder ID: `data/clothing_products/<product-id-or-slug>/` (e.g., Amazon ASIN like `B0HDQ7H9DL`).
- Run `mkdir -p data/clothing_products/<id>` and download via `curl -sL`:
  - `main.<ext>` — main product image
  - `model_<n>.<ext>` / `angle_<n>.<ext>` — front/side/back or detail product shots (for 3D texture/reference)
  - `size_chart.<ext>` — size-chart image (if the size chart was an image)
- Verify the downloaded files are non-empty (`ls -lh data/clothing_products/<id>`).

## 4. Save `metadata.json`
Write `data/clothing_products/<id>/metadata.json` containing:
- `source_url`, `product_id`, `title`, `brand`, `category`
- `material`, `cut_style`, `neckline`, `sleeve_type`, `colors`, `sizes`
- `measurement_type` (`"garment_flat_lay"` or `"body"`) and `size_chart` (keyed by size with `cm` values)
- `images` (source URLs + local filenames)

## 5. Required Output Checklist
Your final reply MUST include:
1. Local folder path & verified downloaded image filenames.
2. Product spec (category, material, cut, neckline, sleeves, colors).
3. Complete size-chart dimension table (or, if genuinely absent after checking modal + all gallery images + A+ section, explicitly state each place checked).

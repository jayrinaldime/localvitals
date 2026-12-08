# Android: Snap & Log Later (Meal Photo Inbox)

> **Status:** Planned  
> **Target Surface:** `android_app` (Diet tab, Share-sheet / Gallery picker, CameraX) · `web_dashboard` (optional sync)

---

## Problem

When you're in a hurry and just want to eat, waiting on VLM food estimation, portion edits, and meal confirmation adds friction. Users often snap a quick photo with their phone's camera (or want a 1-tap in-app snap) and prefer to sort out the calories and macros later when they have time.

---

## Planned Solution

Add a **Pending Meal Photo Inbox ("Snap & Log Later")** to the Diet workflow:

1. **Zero-Friction Capture & Import:**
   - **Quick Snap in App:** 1-tap camera capture that saves the photo locally with the current timestamp and closes immediately—no waiting for AI/network.
   - **Gallery / Android Share Sheet:** Pick an existing photo from the phone gallery or share a photo directly from the system Camera/Photos app into LocalVitals (`ACTION_SEND`).
   - **Timestamp & GPS Location Tagging:** Read EXIF `DateTimeOriginal` and GPS coordinates when importing a gallery photo—or capture the device's current location (with user permission) on in-app quick snap—so each pending photo shows **when and where** it was taken (e.g., restaurant name / neighborhood via reverse geocoding or saved place label). Knowing where you ate makes it much easier to recall the restaurant menu when sorting out meals later.
2. **Pending Queue ("Sort Out Later"):**
   - Pending photos appear in a compact **"Pending Meals (N)"** card/drawer on the Diet tab with thumbnail, capture time, and optional meal slot tag.
   - Works offline; photos stay queued locally in Room until resolved.
3. **Batch Review & VLM Estimation:**
   - When ready, tap any pending photo to run VLM photo estimation (or manually enter/pick from 1-Tap Food Library), adjust portions, and confirm into `meal_entries` at the original capture timestamp.
   - Swipe/dismiss if a photo was a duplicate or no longer needed.
4. **Visual Meal Photo History (Attach Photo to Logged Meals):**
   - Keep the photo attached to the confirmed `meal_entry` (and allow attaching a photo directly to any logged meal—even without VLM—just to visualize what you ate).
   - Display a clean food thumbnail on the meal card inside each slot (Breakfast, Lunch, Dinner, Snack) with tap-to-zoom, turning the Diet tab into a visual food diary.

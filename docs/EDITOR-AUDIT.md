# Editor audit

What the editor has today, what is broken or half-done, and what a good phone
gallery editor has that this one does not. Names in the first column are the
labels the UI actually shows.

Judged for a phone gallery on a 4 GB device where the owner pays for nothing:
a gap only counts if it changes what a normal person can do with their photos.

| Tool (as the UI names it) | What it has today | Broken or half-done | What leading editors have that this lacks | Worth it on a 4 GB phone? |
| --- | --- | --- | --- | --- |
| **Light** | Four scrubbers: Light, Contrast, Colour, Warmth. Reset, undo, redo. | The scrubbers are hard to grab: small thumb, drag only lands on the thumb, and the panel scrolls under the finger. Values are readable but there is no typed entry. | Highlights and shadows separately, vibrance, sharpness, and a curve. Google Photos and Samsung Gallery both split exposure into highlights and shadows. | Highlights/shadows: yes, it is the one adjustment people reach for on a bright sky. Curve: no, it is a desktop idea. |
| **Filters** | Seven presets over the same four values: Original, Warm, Cool, Mono, Vivid, Fade, Deep. Live preview per tile. | No intensity control: a filter is on or off. No way to save a look the user made by hand. | Strength slider per filter, custom saved presets. | Strength slider: yes, cheap and it stops "too much". Saved presets: no. |
| **Crop** | Free crop with corner handles, "Whole photo", "Trim the edges". Save keeps the frame. | No aspect ratio presets, no straighten by degrees, no zoom, so a slightly tilted horizon cannot be fixed and a precise corner is a guess at phone size. | 1:1, 4:5, 16:9, original ratio, straighten with a degree ruler, rotate 90 inside crop. | Yes: straighten and the ratio presets are the two most used crop features anywhere. |
| **Rotate** | Rotate left, Rotate right, Mirror, Upside down. | Works. No fine angle, which is why straighten belongs in Crop. | Free rotation with a grid. | Free rotation: yes, but only once, inside Crop. |
| **Blur** | One amount row with a ruler. | No brush: the blur covers the whole photo, so a face or a plate cannot be blurred alone. No zoom, so the amount is judged on a small preview. | Blur brush with size and strength, plus the full-frame blur this already has. | The brush: yes, it is the reason people blur at all. Zoom: yes. |
| **Draw** | Six fixed colours, three widths, freehand strokes. | No eraser, no stroke-level undo beyond the global undo, no zoom, so a detail cannot be drawn on. Colours are fixed with no picker. | Eraser, colour picker, opacity, zoom, stroke list. | Eraser and zoom: yes. Stroke list: no. |
| **Text** | Type a line, Add, six fixed colours. Placed text is drawn into the photo. | No font, no size control (it is fixed at 42), no bold or italic, no alignment, no outline, no shadow, no background chip. Once added, text cannot be reopened: the controls do not come back with its values. | All of the above, and tap-to-edit. | Yes, all of it: text on a photo is unreadable without an outline or a chip. |
| **Compress** | Target size: Small 500 KB, Balanced 1 MB, High 2 MB, Best 4 MB, and a custom size typed or slid, floor about 15 KB. JPEG only. | Until this build it wrote to `Pictures/Aves` while the screen said `Pictures/Memoria`. It re-encodes from a decoded bitmap, so EXIF, GPS and the capture date are dropped from the copy. No format choice, no separate dimension control. | Format choice (JPEG or WebP), keep-metadata switch, explicit pixel dimensions, batch compress. | Keep metadata: yes, losing the date and place in a gallery copy is a real loss. WebP: yes if it is free to add, it is roughly a third smaller at the same quality. Batch: no. |
| **Upscale** | A downloaded 4x model. Until this build the source was capped at 768 px, so a phone photo came back smaller than it started. | The cap is replaced by a measured memory budget and 2x, 3x, 4x and 8x factors, which is in flight. No before/after compare yet (also in flight). | Compare divider, factor choice, batch. | Factor choice and compare: yes. Batch: no, one pass is already minutes on a phone. |
| **Trim** (video) | A range slider and "Save trimmed copy", lossless stream copy. | Video has no other tool: no compress, no rotate, no crop, no mute. | Compress with a target size, rotate, crop, extract a frame. | Compress and rotate: yes, phone videos are large and often sideways. Extract a frame: cheap and useful. |
| **Editor shell** | Close, undo, redo, Reset, Save copy, a tool row, per-tool panels. | No zoom anywhere in the preview, so every precise operation is done on a small picture. The tool row scrolls and clips its end labels. Panels can cover the part being edited. | Pinch zoom with double tap to fit, panels that collapse, a zoomed loupe for brushes. | Zoom: yes, it is the single change that most improves crop, blur and draw. |
| **Saving** | Always a copy to `Pictures/Memoria`, with a snackbar. | No choice of overwrite versus copy. No way to reopen a saved edit and continue from it. | Overwrite option, non-destructive edit history. | Overwrite: no, a copy is the safer default. Edit history: no. |

## Heavy dependencies to avoid

- Any upscale model beyond the one already downloaded: each is a download the
  owner pays for in data, and the current model is free.
- Cloud anything: no account, no upload, no subscription.
- On-device ML for segmentation or sky replacement: it needs a model per task
  and hundreds of MB.

## What the evidence is

Controls and defaults come from the editor source. Rendering comes from the
emulator captures: `03-editor`, `03a-edit-light*`, `03a-edit-filters`,
`03a-edit-crop*`, `03a-edit-rotate*` at full resolution. The Blur and Upscale
captures in that set landed on other tools because the walk tapped fixed
coordinates on a row that scrolls, so those two rows are from the source, not
from a frame, and are marked as needing a capture.

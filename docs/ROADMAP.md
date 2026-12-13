# Roadmap

Fingra stays **lightweight**. Heavy ideas (accounts, live whiteboard sharing for online teaching,
cloud sync) belong in a separate, larger project that can reuse Fingra's modules.

| Stage | Content | Status |
|---|---|---|
| 1 | Finger drawing, pen width, colors, eraser, undo/redo, pan/zoom canvas, grid, autosave, SD-first storage, palm rejection | **done (0.1.0)** |
| 1.1 | Auto-hide toolbar, line smoothing, pen offset, zoom presets | **done (0.2.0)** |
| 2 | Geometric shapes: triangle, polygon, rectangle, square, circle, semicircle, quarter circle; select, drag, resize, delete | planned |
| 3 | Template-based recognizer ($P family): clean up rough shapes and recognize math symbols (√, π, ∞, ∫, Σ, ≤ …); on demand, trained from the user's own handwriting; originals are kept so conversion is reversible | planned |
| 4 | Text boxes and a symbol palette (x², √, π, ≤, ½ …); simple formula markup such as `x^2`, `sqrt(...)` | planned |
| 5 | Multiple notes, note list, export to PNG/PDF, user-chosen notes folder (survives uninstall) | planned |
| 6 | Optional advanced formula rendering | idea |

Recognizer tuning (stage 3) is driven by real examples: share screenshots of wrong conversions in an
issue so thresholds and templates can be improved.

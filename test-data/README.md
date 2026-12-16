# Nutrition Label OCR Test Fixtures

Real-world bilingual EN/FR Canadian product fixtures transcribed directly from package photos.
These files are used as the single source of truth for:

1. **Automated JVM unit tests** (`app/src/test/java/com/example/LabelFixtureUnitTest.kt`).
2. **Debug-only preview quick-test presets** (`Load Sample Label` on the Scan screen, excluded from `release` builds).

## Fixtures

| Folder | Product | Serving | Photos | Expected Verdict |
| :--- | :--- | :--- | :--- | :--- |
| `innofoods-keto-granola/` | Innofoods Organic Keto Grain Free Granola | `1 cup (55 g)` | Front, full back, close-up | `MODERATE` |
| `skotidakis-greek-yogurt-5/` | Skotidakis Greek Plain Yogurt 5% M.F. | `1/2 cup (115 g)` | Front, nutrition panel, ingredients | `KETO_FRIENDLY` |
| `fennec-sliced-strawberries/` | Fennec Organic Sliced Strawberries | `1 cup (140 g)` | Front, back nutrition + ingredients | `MODERATE` |

## File Layout

Each fixture directory contains:
- `ocr_*.txt` — raw OCR text corresponding to each photo (matching `photoFiles` in `expected.json`).
- `expected.json` — ground-truth serving info, raw per-serving values, normalized per-100g values, 30g portion values, expected presets, ingredients audit expectations, and verdict.

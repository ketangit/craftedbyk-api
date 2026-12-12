# Watermark resources

`PreviewRenderer` draws these SVG paths into each customer preview PNG. Java 2D draws paths only, so the API needs no font at run time.

| File | Source |
|---|---|
| `craftedbyk-com.path` | The text `craftedbyk.com` in Outfit Bold 700, made by `tools/watermark/make_text_path.py` from `design-spec/design/fonts/Outfit-Variable.ttf`. Units: 1 em = 1000, y down, baseline at y = 0. The first line gives the advance width. |
| `header-wordmark.path`, `header-k-sliced.path`, `header-spark.path` | The shapes with these IDs in `design-spec/assets/CraftedByK storefront header transparent.svg` (design-spec commit `f628849`), in its 1600 × 400 coordinates. The first line gives the fill color. |
| `OFL.txt` | The SIL Open Font License 1.1 of Outfit |

Do not edit the paths by hand. Make them again from the sources.

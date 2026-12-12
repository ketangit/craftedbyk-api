"""Makes the watermark text as one SVG path from Outfit Bold 700.

One-time tool. The output is a resource of the API; Java 2D draws it, so the API needs no font
at run time. Run again only to change the text or the font:

    pip install fonttools
    python -I tools/watermark/make_text_path.py <path to Outfit-Variable.ttf> > src/main/resources/watermark/craftedbyk-com.path

The font is design-spec/design/fonts/Outfit-Variable.ttf (SIL OFL 1.1). Output units: 1 em = 1000,
y down (SVG), baseline at y = 0, the text starts at x = 0. The first line is "# width <advance>".
"""

import sys

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

TEXT = "craftedbyk.com"
WEIGHT = 700


def main(font_path: str) -> None:
    sys.stdout.reconfigure(newline="\n")  # LF on Windows too
    font = instancer.instantiateVariableFont(TTFont(font_path), {"wght": WEIGHT})
    scale = 1000 / font["head"].unitsPerEm
    cmap = font.getBestCmap()
    glyphs = font.getGlyphSet()
    hmtx = font["hmtx"]
    pen = SVGPathPen(glyphs, ntos=lambda v: f"{v:.1f}".rstrip("0").rstrip("."))
    x = 0.0
    for ch in TEXT:
        name = cmap[ord(ch)]
        # Font units are y up; SVG is y down.
        glyphs[name].draw(TransformPen(pen, (scale, 0, 0, -scale, x, 0)))
        x += hmtx[name][0] * scale
    print(f"# width {x:.1f}")
    print(pen.getCommands())


if __name__ == "__main__":
    main(sys.argv[1])

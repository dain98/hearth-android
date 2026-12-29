"""Makes lining, equal-width digits the default in Zilla Slab, because Android doesn't apply its lnum and tnum features together.
Usage: uvx --from fonttools python3 tools/font.py app/src/main/res/font/*.ttf"""
import sys
from fontTools.ttLib import TTFont

for path in sys.argv[1:]:
    font = TTFont(path)
    names = set(font.getGlyphOrder())
    for table in font["cmap"].tables:
        for digit in range(0x30, 0x3A):
            if digit in table.cmap:
                glyph = f"uni{digit:04X}.tnum_lnum"
                assert glyph in names, f"{path} has no {glyph}"
                table.cmap[digit] = glyph
    font.save(path)

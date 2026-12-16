"""產生 res/font 的思源宋體、思源黑體子集（規格 5.2；實作者同意內嵌）。fonttools 只在電腦上用，不是 App 的依賴。

來源：github.com/google/fonts（commit 8b0a1d0f5983，SIL OFL 1.1）
  serif：ofl/notoseriftc/NotoSerifTC[wght].ttf
  sans ：ofl/notosanstc/NotoSansTC[wght].ttf
用法：pip install fonttools==4.69.1，再執行 python -X utf8 tools/subset_fonts.py serif|sans <字型檔路徑>
字集：Big5 常用字＋介面文字＋車站名裡不在常用字的字；範圍外的字由 Android 退回系統字型。
介面文字有增改時要重新執行。
"""
import glob
import hashlib
import os
import sys

from fontTools.subset import Options, Subsetter
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

FAMILIES = {
    "serif": ("0077e18f57c6908f4a000969880940bdb0dad057c0e8d98b49dc364c3d1b09c6", "noto_serif_tc", ((900, "black"), (700, "bold"))),
    "sans": ("864727d210d54f2537bbe23b3a839436c3992af72de9322af5270897246bd44f", "noto_sans_tc", ((400, "regular"), (500, "medium"), (700, "bold"))),
}
APP = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main")
STATION_EXTRA = "埕堀墘庄槺湳漚瀧硐碇芎荖莿菓萡轆（）"  # 2026-11-30 的 1372 筆車站
SYMBOLS = "·•…—–－→←↑↓⇄「」『』（）、。，；：！？・～％／＋−×＄¥　○●◎〇"


def charset():
    chars = set(STATION_EXTRA + SYMBOLS) | {chr(i) for i in range(0x20, 0x7F)} | {chr(i) for i in range(0xFF10, 0xFF5F)}
    for lead in range(0xA4, 0xC7):  # Big5 常用字
        for trail in [*range(0x40, 0x7F), *range(0xA1, 0xFF)]:
            chars |= set(bytes([lead, trail]).decode("big5", "ignore"))
    for pattern in ("res/values*/*.xml", "java/**/*.kt"):
        for path in glob.glob(os.path.join(APP, pattern), recursive=True):
            with open(path, encoding="utf-8") as f:
                chars |= set(f.read())
    return {c for c in chars if c.isprintable() or c == "\u3000"}


def main(family, src):
    sha256, prefix, weights = FAMILIES[family]
    with open(src, "rb") as f:
        if hashlib.sha256(f.read()).hexdigest() != sha256:
            sys.exit("來源字型的 SHA-256 不符")
    source = set(TTFont(src).getBestCmap())
    everything = {ord(c) for c in charset()}
    wanted = everything & source
    print("來源字型沒有、會退回系統字型：", "".join(sorted(map(chr, everything - source))))
    for weight, name in weights:
        font = instancer.instantiateVariableFont(TTFont(src), {"wght": weight})
        options = Options()
        options.layout_features = ["kern", "palt", "vert", "liga"]
        options.hinting = False
        options.notdef_outline = True
        subsetter = Subsetter(options)
        subsetter.populate(unicodes=wanted)
        subsetter.subset(font)
        out = os.path.join(APP, "res", "font", f"{prefix}_{name}.ttf")
        font.save(out)
        have = set(TTFont(out).getBestCmap())
        lost = wanted - have
        assert not lost, f"子集少了 {len(lost)} 個字"
        print(name, len(have), "字", os.path.getsize(out), "bytes")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])

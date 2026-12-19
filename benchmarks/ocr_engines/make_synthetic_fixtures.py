#!/usr/bin/env python3
"""Create deterministic synthetic dialogue panels with exact OCR ground truth."""
from __future__ import annotations
import json
import os
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

OUT = Path("benchmarks/ocr_engines/fixtures/synthetic")
JP_LINES = [
    "――人を羨んだコトはあるか？",
    "これはテスト用の文章です。",
    "文字を正しく認識できるか確認します。",
]
EN_LINES = [
    "This is a dialogue recognition test.",
    "The speaker name must remain separate.",
]

def find_font(candidates):
    for candidate in candidates:
        p = Path(candidate)
        if p.exists():
            return str(p)
    return None

def main():
    OUT.mkdir(parents=True, exist_ok=True)
    latin_path = find_font([
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation2/LiberationSans-Regular.ttf",
    ])
    latin_font = ImageFont.truetype(latin_path, 25) if latin_path else ImageFont.load_default()
    # Japanese fixtures are only emitted when a Japanese-capable font exists.
    termux_prefix = os.environ.get("PREFIX", "")
    jp_path = find_font([
        str(Path(termux_prefix) / "share/fonts/OTC/NotoSansCJK-Regular.ttc") if termux_prefix else "",
        "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
        "/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc",
        "/usr/share/fonts/opentype/ipafont-gothic/ipag.ttf",
    ])
    cases = []
    for idx, line in enumerate(EN_LINES):
        image = Image.new("RGB", (1536, 688), (5, 8, 18))
        d = ImageDraw.Draw(image)
        d.rectangle((20, 500, 1515, 675), fill=(9, 32, 73), outline=(95, 190, 230), width=3)
        d.rectangle((24, 460, 520, 510), fill=(17, 64, 120))
        d.text((48, 466), "TEST SPEAKER", font=latin_font, fill="white")
        d.text((95, 548), line, font=latin_font, fill="white")
        d.text((1390, 520), "LOG", font=latin_font, fill="white")
        d.text((1390, 580), "AUTO", font=latin_font, fill="white")
        name = f"synthetic_en_{idx+1}.png"
        image.save(OUT / name)
        cases.append({"image": name, "speaker": "TEST SPEAKER", "lines": [line], "language": "en"})
    if jp_path:
        jp_font = ImageFont.truetype(jp_path, 26)
        for idx, line in enumerate(JP_LINES):
            image = Image.new("RGB", (1536, 688), (5, 8, 18))
            d = ImageDraw.Draw(image)
            d.rectangle((20, 500, 1515, 675), fill=(9, 32, 73), outline=(95, 190, 230), width=3)
            d.rectangle((24, 460, 520, 510), fill=(17, 64, 120))
            d.text((48, 466), "？？？", font=jp_font, fill="white")
            d.text((95, 548), line, font=jp_font, fill="white")
            d.text((1390, 520), "LOG", font=latin_font, fill="white")
            d.text((1390, 580), "AUTO", font=latin_font, fill="white")
            name = f"synthetic_ja_{idx+1}.png"
            image.save(OUT / name)
            cases.append({"image": name, "speaker": "？？？", "lines": [line], "language": "ja"})
    (OUT / "ground_truth.json").write_text(json.dumps(cases, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Created {len(cases)} fixtures in {OUT}. Japanese fixtures: {'yes' if jp_path else 'no Japanese font found'}.")

if __name__ == "__main__":
    main()

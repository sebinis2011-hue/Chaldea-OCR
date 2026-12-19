#!/usr/bin/env python3
"""Create deterministic synthetic dialogue panels with exact OCR ground truth."""
from __future__ import annotations

import json
import os
import subprocess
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
    """Return the first existing regular font file, never a directory or empty path."""
    for candidate in candidates:
        if not candidate:
            continue
        path = Path(candidate)
        if path.is_file():
            return str(path)
    return None


def find_japanese_font():
    prefix = os.environ.get("PREFIX", "")
    candidates = [
        str(Path(prefix) / "share/fonts/OTC/NotoSansCJK-Regular.ttc") if prefix else None,
        "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
        "/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc",
        "/usr/share/fonts/opentype/ipafont-gothic/ipag.ttf",
    ]
    path = find_font(candidates)
    if path:
        try:
            ImageFont.truetype(path, 26)
            return path
        except OSError:
            pass

    # Fontconfig resolves the installed font's real path across Ubuntu versions.
    try:
        result = subprocess.run(
            ["fc-match", "-f", "%{file}", "Noto Sans CJK JP"],
            check=True, capture_output=True, text=True, timeout=10,
        )
        path = find_font([result.stdout.strip()])
        if path:
            ImageFont.truetype(path, 26)
            return path
    except (FileNotFoundError, subprocess.SubprocessError, OSError):
        pass
    return None


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    latin_path = find_font([
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation2/LiberationSans-Regular.ttf",
    ])
    latin_font = ImageFont.truetype(latin_path, 25) if latin_path else ImageFont.load_default()
    jp_path = find_japanese_font()

    cases = []
    for idx, line in enumerate(EN_LINES):
        image = Image.new("RGB", (1536, 688), (5, 8, 18))
        draw = ImageDraw.Draw(image)
        draw.rectangle((20, 500, 1515, 675), fill=(9, 32, 73), outline=(95, 190, 230), width=3)
        draw.rectangle((24, 460, 520, 510), fill=(17, 64, 120))
        draw.text((48, 466), "TEST SPEAKER", font=latin_font, fill="white")
        draw.text((95, 548), line, font=latin_font, fill="white")
        draw.text((1390, 520), "LOG", font=latin_font, fill="white")
        draw.text((1390, 580), "AUTO", font=latin_font, fill="white")
        name = f"synthetic_en_{idx + 1}.png"
        image.save(OUT / name)
        cases.append({"image": name, "speaker": "TEST SPEAKER", "lines": [line], "language": "en"})

    if jp_path:
        jp_font = ImageFont.truetype(jp_path, 26)
        for idx, line in enumerate(JP_LINES):
            image = Image.new("RGB", (1536, 688), (5, 8, 18))
            draw = ImageDraw.Draw(image)
            draw.rectangle((20, 500, 1515, 675), fill=(9, 32, 73), outline=(95, 190, 230), width=3)
            draw.rectangle((24, 460, 520, 510), fill=(17, 64, 120))
            draw.text((48, 466), "？？？", font=jp_font, fill="white")
            draw.text((95, 548), line, font=jp_font, fill="white")
            draw.text((1390, 520), "LOG", font=latin_font, fill="white")
            draw.text((1390, 580), "AUTO", font=latin_font, fill="white")
            name = f"synthetic_ja_{idx + 1}.png"
            image.save(OUT / name)
            cases.append({"image": name, "speaker": "？？？", "lines": [line], "language": "ja"})

    (OUT / "ground_truth.json").write_text(
        json.dumps(cases, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    print(
        f"Created {len(cases)} fixtures in {OUT}. "
        f"Japanese fixtures: {'yes' if jp_path else 'no Japanese font found'}."
    )
    if not jp_path:
        raise SystemExit("Japanese font is required for the 5-fixture benchmark.")


if __name__ == "__main__":
    main()

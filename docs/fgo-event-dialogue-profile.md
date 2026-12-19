# FGO event dialogue profile

Status: experimental heuristic profile. This profile classifies OCR regions after recognition; it does not replace the OCR detector or recognizer and does not guarantee that every character is read correctly.

## Goal

Make the existing FGO screenshot flow more useful for event scenes that do not have an available translation. The profile separates speaker labels, dialogue, known UI controls, locations, and uncertain text while preserving all recognized regions.

The profile is event-agnostic. It does not contain event scripts, story text, spoilers, or event-specific character assumptions.

## Current behavior

- **SPEAKER:** short name-like text in the normalized speaker-plate area immediately above the dialogue panel. Unknown labels such as `???` are retained as speaker labels.
- **DIALOGUE:** Japanese or Latin text in the lower dialogue-panel area.
- **UI:** known FGO menu labels and common dialogue controls such as LOG, AUTO, and SKIP.
- **LOCATION:** known location-like labels outside the dialogue panel.
- **OTHER:** all remaining uncertain text. Regions are never silently discarded.

Geometry uses ratios of the original image width and height rather than fixed pixel coordinates. This allows the heuristic to work across different screenshot resolutions, but different aspect ratios, UI scaling, portrait scenes, and unusual event layouts still need validation.

## Reference fixture

The initial geometry regression is based on a user-provided 1536 × 688 FGO screenshot. The image is not copied into this repository. The tests use manually transcribed text and representative boxes:

- Speaker label: `???`
- Dialogue line: `――人を羨んだコトはあるか？`
- UI controls: `LOG`, `AUTO`, `SKIP`

These are layout/classification tests, not an OCR accuracy test. They do not prove that PP-OCRv6 recognizes those pixels correctly.

## Validation still required

1. Run the unit tests and Android CI.
2. Test on physical ARM64 Android with real FGO screenshots from multiple events.
3. Include both Japanese and English dialogue, short and long names, multi-line text, portraits, text effects, and different aspect ratios.
4. Measure OCR character error rate separately from classification accuracy.
5. Confirm that translation receives the speaker and dialogue in a stable, useful order.
6. Keep false-positive and OTHER counts visible; do not tune thresholds using only one screenshot.

Do not use event script dumps or story walkthroughs as a source of test labels when the user wants to avoid spoilers. Use screenshots supplied for OCR testing and spoiler-free interface references only.

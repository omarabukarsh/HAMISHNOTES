---
name: special-notebook-design
description: Use before designing or changing any UI of Special Notebook (this repo). Holds the «Margin» identity, tokens and component rules.
---
# Responsibility
Keep new UI consistent with the app's «Margin» design system.
# Activate when
A task adds or restyles a screen, bar, panel, dialog or icon.
# Workflow
1. Read docs/design/DESIGN_SYSTEM.md and docs/design/COMPONENT_LIBRARY.md.
2. Use tokens from DesignTokens.kt (`Tone`, `Space`, `Radius`, `Strokes`, `Durations`, `Touch`); never a hex color in a screen.
3. Reuse composables (TBtn, barItem, FolderTile, SpineItem, IconTile, ItemShape, ChipShape, BarShape, ChromeShape).
4. Margin color only for "you are here"; one filled ink button per area.
5. Check light and dark, Arabic (RTL) and English: run DesignShotsJvmTest (docs/design/VISUAL_QA_GUIDELINES.md).
6. Record any new rule in docs/design/DESIGN_DECISIONS.md.

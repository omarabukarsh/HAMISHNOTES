# Visual QA
Capture: GitHub Actions `Design screenshots` (pixel_tablet 2560x1600, API 34), test `DesignScreenshotsTest`, test subscription unlocked.
Check per image: alignment, spacing rhythm, radii (18/14/12), icon size, hierarchy, toolbar balance, no overlaps or clipping, selection visible, contrast in dark, touch targets, RTL/LTR text.
Compare with `screenshots/before`; write improvements and regressions. Unit tests: compare `unit.txt` with the baseline (92 tests, 7 failures before the redesign).
Not covered by the emulator: stylus feel, Huawei MatePad rendering, phones, split screen.

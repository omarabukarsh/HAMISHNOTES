# Visual QA
Two real capture paths, both drawing the actual app code:
1. **On the computer (no emulator)**: `DesignShotsJvmTest` launches `MainActivity` under Robolectric with native
   Android graphics on a 1100×720dp landscape tablet (density 2, close to MatePad 11.5) and draws every window.
   `gradle testDebugUnitTest -PdesignShots --tests '*DesignShotsJvmTest*'` → `app/build/design-shots-jvm/`.
   Limitation: PdfRenderer and PdfDocument do not exist there, so document pages cannot be shown (the editor
   capture shows the "could not open" state). Library, tabs, settings and dialogs are complete.
   If Maven Central rate-limits, add `-ProbolectricRepoUrl=<mirror>`.
2. **On an emulator**: GitHub Actions `Design screenshots` (pixel_tablet, API 34) runs `DesignScreenshotsTest`
   with real PDFs and the editor. It runs on push to `skills-app`.

Check per image: alignment, spacing rhythm (4dp), radii (16/12/10), hierarchy, one filled button per area,
margin color only on "you are here", no clipping, contrast in dark, 44–48dp targets, Arabic RTL and English LTR.
Unit tests: baseline 92 tests with 7 failures from before the redesign (EdgeMenuAndInkTest ×2, FloatingBarTapTest ×1,
TrayDragTest ×4); the redesign must not add any.

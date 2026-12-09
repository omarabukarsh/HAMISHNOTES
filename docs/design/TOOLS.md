# Tools used for the redesign
| Tool | Source | Purpose | Status |
|---|---|---|---|
| Android SDK (platform 36, build-tools 36) | dl.google.com (Google) | build and test in the cloud session | installed in the session only, not in the repo |
| Robolectric native graphics (`nativeruntime-dist-compat` 1.0.16) | Maven Central (Google mirror) | real screenshots on the JVM | test dependency, only with `-PdesignShots` |
| adaptive, edge-to-edge, jetpack-compose-performance (skills) | Google Android skills, Apache 2.0, `.claude/skills` | tablet layout, insets, Compose performance | committed in an earlier session |
| material-3 (skill) | MIT, `.claude/skills` | Material 3 components and color roles | committed in an earlier session |
| ui-ux-pro-max (skill) | plugin available in the session | palette and style direction (teal + warm accent, Swiss minimalism) | used; result adapted (font has no Arabic) |
| vectorlab-ux-skills (skills) | plugin available in the session | 60-30-10 color, spacing, anti-slop, motion checks | used as review checklist |
| Figma MCP | connected in the session | design files | not used: the redesign was built and verified in code |
| Android Emulator | — | on-device screenshots | not possible here (no KVM); the GitHub Actions workflow covers it |

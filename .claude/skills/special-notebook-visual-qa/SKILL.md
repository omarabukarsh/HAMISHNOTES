---
name: special-notebook-visual-qa
description: Use after a UI change to judge real emulator screenshots of Special Notebook against the previous ones.
---
# Responsibility
Verify the rendered app, never a mockup.
# Activate when
UI code changed and the change needs verification.
# Workflow
1. Set .github/design-shots-label to a new label and push the working branch (never main).
2. Wait for the "Design screenshots" workflow, then git pull; images are in docs/design/screenshots/<label>/.
3. Check results.txt and unit.txt; compare unit failures with the baseline.
4. Walk docs/design/VISUAL_QA_GUIDELINES.md for every image, side by side with `before`.
5. Report what improved AND what got worse; fix and recapture.

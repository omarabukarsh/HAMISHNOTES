# Special Notebook — Design System «Margin» (هامش)
Source of truth in code: `app/src/main/java/com/hamishnotes/app/DesignTokens.kt` (tokens) and `Theme.kt`
(`Palette`, `Lib` and the Material 3 scheme mapped onto the tokens). Never write a hex color in a screen: use `Tone`.

## Idea
The app is called «هامش», "margin". Its identity is the red margin rule of a paper notebook:
- **Paper**: warm, neutral surfaces that sit quietly around the page (60%).
- **Ink**: deep verdigris green for everything you can touch: buttons, selected states, links, progress (30%).
- **Margin**: vermilion, used *only* to say "you are here": active tab, selected sidebar item, selected tool,
  "continue where you left off", and the hairline margin down the library's content edge (10%).
No decorative gradients, no rainbow icon tiles, no cartoon art. Hierarchy comes from size, weight and spacing.

## Color — `Tone`
| Token | Light | Dark | Use |
|---|---|---|---|
| canvas | #F3F2EF | #0E0F11 | app background, tab rail |
| desk | #E7E5E0 | #0A0B0C | behind document pages |
| sidebar | #FAF9F7 | #131416 | library sidebar, active library tab |
| surface | #FFFFFF | #18191C | cards, toolbar, dialogs |
| raised | #F7F6F3 | #202125 | fields and grouped rows inside a surface |
| line / lineStrong | #E4E1DB / #CFCBC3 | #2A2C30 / #3B3E43 | hairlines, separators, outlines |
| text / textMuted / textFaint | #1B1E22 / #5B6068 / #8B9097 | #ECEBE7 / #A2A5AB / #6E7278 | faint = decoration only |
| ink (content) | #1D5C53 | #6CC0AF | text, icons and borders in the accent |
| inkFill (+ onInk white) | #1D5C53 | #2F7D70 | filled buttons; darker in dark mode so white text stays 4.9:1 |
| inkSoft | #E2EEEB | #1B2F2B | selected backgrounds |
| margin / onMargin / marginSoft | #B8431D / white / #FBE8E0 | #FF865E / #2A0D04 / #3A2018 | the "you are here" mark; purchase CTA |
| danger / success | #B42318 / #1F7A4D | #F97066 / #5FCB8F | states |

Measured contrast: text ≥ 14.9:1, textMuted ≥ 5.6:1 on canvas, ink on surface 7.7:1 (light) / 7.4:1 (dark),
white on inkFill 7.7:1 (light) / 4.9:1 (dark), margin text on white 5.4:1.

Legacy names stay for continuity and are aliases: `Palette.Navy` = ink, `Palette.NavyFill` = inkFill,
`Palette.Gold` = margin, `Palette.Divider` = line, `Lib.accent` = inkFill (content on it: `Lib.onAccent`).

## Type
Almarai (300/400/700/800), one family for Arabic and Latin. Kept deliberately: it is one of few families designed
for both scripts, and the brief's Latin-only suggestions (e.g. Plus Jakarta Sans) have no Arabic.
Page title 32 Bold, section 18 Bold, card title 15 Bold, body 14–15, meta 12–13 (sp).
Letter spacing only in English caps labels (never in Arabic: it breaks letter joining).

## Space (`Space`, 4dp base)
2 · 4 · 8 · 12 · 16 · 24 · 32 · 48. Tablet content gutter 32.

## Shape (`Radius`)
Containers 16 (toolbar, floating bars, cards) · items 12 (buttons, fields, list rows) · chips 10 · badges 6 · dialogs 22.
The active tab top is 14 with 12 concave feet that flow into the surface below.

## Elevation (`Elevation`)
Borders first, then shadow: flat 0 (hairline border) · floating 6 (bars over the page) · overlay 16 (dialogs).

## Strokes (`Strokes`)
hairline 1 · focus 2 · margin 3 (the margin rule).

## Motion (`Durations`)
instant 90 · quick 160 · standard 240 · emphasized 320 ms. Enter decelerates, exit is faster and accelerates.
Motion only answers a user action, and nothing animates on the ink path: the pen never waits.

## Touch (`Touch`)
Minimum 48dp; toolbar buttons 44dp (the toolbar scales to fit instead of scrolling: `fitWidth`).

## Direction
Library, tabs and settings follow the app language: Arabic = right to left (`UiDirection` in MainActivity.kt).
The editor keeps its current direction until on-page placement is verified mirrored on a device.

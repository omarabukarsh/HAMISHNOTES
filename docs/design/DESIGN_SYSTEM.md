# Special Notebook — Design System (editor)
Source of truth: `Theme.kt`, `ReaderScreen.kt`. Figma proposal: https://www.figma.com/design/0ldfYv7xN3Q8UzJHIcUb6e (icons there are placeholders).

## Identity
Navy leather, thin gold seal, white paper on a cool grey desk. Gold is never a large area.

## Color (light / dark)
| Token | Light | Dark | Use |
|---|---|---|---|
| ChromeBg | #FFFFFF | #1C1C1C | toolbar, floating bars |
| ChromeSel | #E8EDF5 | #2E2E2E | selected background |
| ChromeAccent | #1B365D | #F0D58E | selected content and border |
| ChromeMuted | #667085 | #B4B4B4 | idle icons |
| ChromeLine | #E2E6EC | #333333 | editor separators, tracks |
| SwatchLine | black 12% | white 35% | outline of color dots |
| Navy | #1B365D | #4B6FA8 | headings, sliders, switches |
| Gold | #C9A44C | #C9A44C | selection mark |
`Palette.Divider` (warm) is still used by the library and settings.

## Type
Almarai (300/400/700/800). Panel title 24, section 17, row 16, body 13-14, tile label 11 (sp).

## Shape
Containers 18 (toolbar, bars, side panels, popovers, tab top). Items inside 14 (`ItemShape`). Choice cards 12 (`ChipShape`). Tab concave flare 12.

## Spacing and targets
4dp base. Toolbar buttons 42dp (46 pitch). Floating bar items 44dp (48 pitch). Panel rows min 48dp.

## Icons
Phosphor drawables `res/drawable/ph_*`, 18-22dp. One icon per meaning inside a panel.

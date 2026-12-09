# Design Decisions
| Observed in real screenshots | Decision |
|---|---|
| Double separator before ⋮ | Zoom-group separator only when the group is visible |
| Insert and document tools run together | Separator before search/export |
| Radii 22/18/16/12 mixed | Containers 18, items 14, cards 12 |
| Solid navy blocks in popovers | `choiceCard`: soft fill + accent border |
| Dark mode ring navy while toolbar is gold | Rings and slots use ChromeAccent |
| Black ink dot invisible in dark | SwatchLine outline |
| No size slot selected by default | Default pen slots 2,3,6 (was 1,3,6); saved slots unchanged |
| Warm cream lines on cool chrome | ChromeLine #E2E6EC |
| Status bar colour differs from tab rail | Follows the rail |
| Page scrubber drawn over page panel | Hidden while the panel is open |
| Page panel cut off, repeated icons | Shorter rows (min 48), distinct icons |
| Off-brand blue current page | ChromeAccent |

## Rejected
Moving undo/redo (changes layout distribution); a heavy navy pill instead of the gold mark; text labels under toolbar icons; 18dp on every element.

## Open
Toolbar buttons stay 42dp (below Material's 48dp) to keep all tools visible.

## Visual QA round 1 (independent reviewer)
Fixed: Move page and Go to page got their own icons (`ph_move_page`, `ph_go_to_page`); switch-off and slider tracks use ChromeLine instead of cream.
Left as is (pre-existing): active tab title truncates; some popover and drawer borders stay warm (`Palette.Divider`); Arabic UI keeps an LTR layout; inactive tab text about 4.27:1.

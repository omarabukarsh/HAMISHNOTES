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

## «Margin» identity (redesign 2)
| Observed | Decision |
|---|---|
| Library cream/yellow and editor navy/gold/charcoal were two unrelated products | One token set (`Tone`) for every screen |
| Gold as selection mark read as decoration | Vermilion margin rule: the app is named "margin" |
| Navy could not be both readable text on dark and a fill under white text | Split ink (content) and inkFill (containers) |
| Hand-drawn yellow underline under titles | Removed; hierarchy from size and weight |
| Cartoon yellow folders dominated "All documents" | Compact subject cards with an ink icon |
| Resume card art was an illustration | Shows the document's real cover |
| Search placeholder truncated, pill buttons beside square ones | 44dp, radius 12 for every header control |
| Settings: a solid colored tile on every row, rainbow colors | Soft ink tiles; red only for destructive rows |
| Settings section headers in accent caps | Muted labels; caps only in English |
| Paywall and stats hero: navy gradients and gold | Solid deep ink panel; the purchase CTA is the one margin fill |
| Arabic app language on an English device rendered left to right | Library, tabs and settings follow the app language |
| Toolbar buttons 42dp | 44dp; the toolbar already scales to fit |

## Rejected
Replacing Almarai (no comparable Arabic+Latin family bundled); mirroring the editor without device verification
(on-page objects are placed by coordinates); a sidebar redesign to icons only (labels matter for subjects).

## Open
Editor RTL; editor screenshots in this identity need the emulator workflow (real PDFs); stylus feel on MatePad.

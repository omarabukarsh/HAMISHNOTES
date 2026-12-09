# Component Library
| Component | File | Spec |
|---|---|---|
| Tone, Space, Radius, Elevation, Strokes, Durations, Touch | DesignTokens.kt | all tokens |
| UiDirection | MainActivity.kt | layout direction from the app language |
| TabBar / TabItem | MainActivity.kt | active tab = surface + margin rule on top (animates width) |
| Spine / SpineItem | LibraryScreen.kt | 256dp sidebar, hairline edge; selected = inkSoft + 3dp margin rule |
| LibraryHeader | LibraryScreen.kt | count eyebrow + 32sp title; tablet: search and actions in the same row |
| SearchField, TextSearchButton, IconCircleButton | LibraryScreen.kt, LibraryUi.kt | 44dp, Radius.item, hairline |
| NewMenuButton | LibraryUi.kt | the screen's one filled ink button |
| ResumeCard | LibraryScreen.kt | real notebook cover, margin-colored label, 4dp ink progress |
| FolderTile | LibraryUi.kt | compact subject card: ink icon tile, name, count, chevron |
| DocCard / NotebookCover | LibraryScreen.kt, LibraryUi.kt | user-colored notebook covers |
| EmptyShelfArt | Glyphs.kt | ruled page with its margin line, theme-aware |
| TBtn | ReaderScreen.kt | 44dp; selected = inkSoft + margin mark under the icon |
| ChromeBtn | ReaderScreen.kt | 48dp edge buttons |
| ChromeShape / BarShape / ToolbarShape / ItemShape / ChipShape | ReaderScreen.kt | Radius.container / item / chip |
| IconTile, GroupRow, GroupLabel | Settings.kt | soft tinted tile (ink, or danger for destructive) |
| GoldButton | Premium.kt | purchase CTA = margin fill |

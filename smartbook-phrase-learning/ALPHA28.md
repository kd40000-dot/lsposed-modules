# Alpha 28 — Font settings interface

Alpha 27 is accepted by the user. Inline saved-definition preference logic is unchanged.

Settings → Interface → Font now opens a themed bottom-positioned sheet instead of a generic AlertDialog. Four independent roles have their own row, current font name and preview. Tap a role to choose its face or import a font. Previously imported files remain selectable after switching to another face; new imports retain their display filenames. Original Smart Book font picker remains available via a dedicated row. Existing role preferences and imported files are unchanged.

Sheet styling uses the actual Interface Font row text appearance and surrounding theme. This is a module-built native-styled Android dialog, not the original application's bottom-sheet class. Native book-face previews depend on whether the reader has supplied its original Typeface in the current process; otherwise the preview falls back to default. Actual rendering hooks are unchanged.

Device tests: confirm sheet layout and theme, previews, selection persistence, import and reselect, original font picker, English dictionary definitions, and the unchanged inline dictionary preference. No changes to Chữ Nôm font generator or export.

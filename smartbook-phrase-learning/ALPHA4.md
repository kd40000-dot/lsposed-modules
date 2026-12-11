# Alpha 4 — phrase highlighting

Alpha 3 device screenshots show the native Learned toggle checked for MẸ KIẾP and a single lowercase mẹ kiếp row in the learned-word manager. In the book only MẸ is green, not the full phrase. This verifies reader-side entry creation, not restart persistence or removal.

Static inspection of the supplied 3.6 classes3.dex:
- cn8.transient(...) at 0x2c45dc calls the dictionary phrase matcher jnd.record at code unit 0x14, then a separate native learned-word state lookup n86.extends at 0x261 in its ordinary token rendering path. The earlier phrase branch creates bg9 spans before this lookup.
- bn8.invokeSuspend(Object), code 0x2c4544, publishes completed Spannable text through ReaderText.setText.
- cn8.goto is eg9; eg9.instanceof is n86, eg9.public is dm1, dm1.transient returns gb3 language pair. x86.null is the native language-keyed map of learned sets. x86.extends uses Locale.ROOT lowercase and returns null when highlighting disabled.
- cn8.val is kf9; kf9.package is om8; bg9.updateDrawState (0x2e17e0) reads om8.super for Lag9.native learned-word color.
- p86.invokeSuspend (0x282254) adds/removes the whole normalized string to/from the language-specific set and emits native updates.

Alpha 4 retains Alpha 3 hooks. It attaches draw-only spans to complete matching ranges after native reader publication; refreshes active rendered paragraphs on native phrase writes and the highlight preference change; validates actual native learned status and reuses the configured learned color. No changes to book content, native click spans, dictionary, counts, statistics, bulk-add, or underlying vocabulary. Only own spans removed on refresh. Uses exact whitespace and word boundaries; does not merge hyphenated and spaced forms.

Device checks: complete phrase green, repeated occurrences, add/remove immediate, reopening, no false partial matches, correct color and highlight toggle, existing single/hyphenated entries unchanged, translation selection unchanged. Runtime span ordering and redraw behavior remain unverified; if color is overwritten by a native span, inspect native paint precedence next. No selected text in logs.

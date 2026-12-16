# Alpha 24 — Separate reader fonts

Reader overflow → Separate fonts. Four persistent roles: Book text (native font picker by default), Dictionary headword (same as book by default), Translations and definitions (system serif by default), Reader interface (native by default). Each role accepts native/system faces or an imported TTF/OTF using Android's document picker. Custom files are validated and copied to Smart Book's private files; no storage permission or system font modification. Import cap 64 MiB. The native picker remains available.

Hooks are limited to the supported Smart Book 3.6 fingerprint, reader paragraph holder, known dictionary panel adapters/header and reader/panel chrome. No change to source strings, hyphenation, selection, color spans, dictionaries or export. Definition rows are assigned a normal face, not linguistically parsed; mixed-language definitions use that face throughout. Header identification uses exact normalized selected text; unmatched labels remain interface/native. Reader chrome scope is not every screen in the application. Device checks are required for native spans, recycled rows, and UI not reached by these hooks.

## Device checklist
1. Upgrade the existing permanently signed module, restart Smart Book via LSPosed.
2. Open reader overflow → Separate fonts. Confirm four choices.
3. Keep Book text native (if already using Chu Nom Reading) or import its TTF. Set Dictionary headword to Same as book text. Set definitions to system serif; leave reader interface native.
4. Tap a hyphenated learned expression: headword should be Chữ Nôm, English definition fully Latin. Verify saved/AI/translation tabs, scrolling, selection and colors.
5. Choose another role font, reopen the book and restart Smart Book; check persistence and normal native picker.
6. Verify Noesis export menu and existing learning actions remain available. No change to Alpha 23 export implementation.
7. Rollback: choose Smart Book default for each role, or disable module in LSPosed and restart Smart Book. If settings don't take effect, report exact role/tab and LSPosed logs (no book content).

The font file and Chữ Nôm dictionary build remain in the separate Chu-Nom repository.

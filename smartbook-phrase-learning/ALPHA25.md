# Alpha 25 — settings relocation

- Settings → Interface → Font opens the four role font choices. Original font picker remains available via the dialog's neutral button. Imports can now originate from a settings Activity, with an owner- and request-specific result hook.
- Book settings → Advanced settings: add the saved dictionary definitions switch after Online Translator, using the existing persisted preference and invalidating the saved-definition lookup state when changed.
- Removed both module-added reader options-menu entries; leave native menu entries and native toolbar visibility untouched.
- Existing font preferences and imported files persist; no migration or change to learning, dictionary export, hyphenation or highlighting.
- No new storage permissions; use Android's document picker.
- Original APK from library could not be materialized for static settings layout analysis. SettingsPlacement therefore identifies the English native labels at runtime, requires an actual clickable Font row, and adds the switch only to a safe vertical native LinearLayout (never RecyclerView). It fails closed for unsupported layouts; the original font action remains available. This placement is experimental and must be checked on the actual device.

## Device checklist
1. Upgrade signed module and restart Smart Book. Open Settings → Interface → Font; verify four font roles and original font picker.
2. Import a font from settings; reopen reader, verify persistence and role separation.
3. Open Book settings, verify saved dictionary definitions switch, toggle it, reopen book and check behavior.
4. Verify reader overflow no longer has the two module entries and that no native menu items were removed.
5. If placement fails, provide screenshot of Interface settings and LSPosed module logs. Logs include only placement status, not book contents.

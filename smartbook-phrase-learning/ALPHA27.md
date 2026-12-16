# Alpha 27 — inline saved dictionary preference

User confirms Alpha 26 shows the switch in its own footer. Remove footer placement completely. Insert the preference immediately before Online Translator under Advanced settings.

Use the actual native row layout resource and same CompoundButton subclass when the layout can be independently inflated. For a programmatically built row, instantiate the native switch class and copy its typography, drawables, and tint state; never substitute a generic Android switch. For a native vertical list insert immediately before Online Translator. For a recycled list expand the existing wrap-content setting item to include the new row above its native content, without changing adapter positions or replacing native holders. Restore on recycle/detach or unsupported layout. Fail closed if the actual native structure cannot support insertion.

The setting uses the existing saved-definition preference and invalidation routine. No font changes. Existing overflow cleanup remains.

Original APK is not accessible for static analysis in this session; native layout and runtime expansion remain experimental until verified on device.

## Device test
- Open Book settings and verify preference directly above Online Translator, below Advanced settings.
- Verify matching switch appearance, row typography, spacing, and no footer.
- Tap switch and its label, confirm native Online Translator does not change.
- Scroll away and return; verify no duplicate or misplaced row.
- Restart Smart Book; confirm persistence and saved-definition lookup behavior.
- If missing, report LSPosed logs containing Inline or Saved-definition placement messages and native layout class. 

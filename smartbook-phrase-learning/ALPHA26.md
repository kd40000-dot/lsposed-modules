# Alpha 26 — Book settings placement correction

Alpha 25 screen recording confirms Settings → Interface → Font opens the four role choices, the reading font remains active, a dictionary translation displays Latin text, and the two module-added overflow actions are gone. The saved-definition switch is absent from Book settings.

Alpha 26 loosens Book settings identification to the visible title plus any recognized settings anchor; the original requirement for both Common settings and Online Translator was incompatible with some scrolling layouts. Prefer inline insertion when the native vertical list is safe. If the list is recycled or does not admit a child, reserve a separate bottom row inside the Book settings activity content frame. Do not overlay native rows or reparent the native view. Restore the original bottom margin when leaving the settings screen. Log placement or unsupported content structure. This fallback is limited to the Activity content frame with one match-parent child.

No changes to font role selection, dictionary semantics, saved preferences, or native reader menu. Static APK access remains unavailable; the fallback layout is unverified on device.

## Device test
Open Book settings from reader. Confirm the saved-definition switch appears, either inline or in the reserved bottom row. Toggle it, scroll to the last settings without obstruction, leave Book settings, check that the row is gone, reopen and confirm persistence. Check Settings → Interface → Font still opens and book rendering remains unchanged. If missing, share LSPosed module logs containing Book settings placement messages.

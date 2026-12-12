# Smart Book Phrase Learning — Alpha 14

Experimental reader-only LSPosed module for Smart Book 3.6 (1804). Alpha 6 learned-phrase color and behavior accepted by device tester. Alpha 7 adds native selection-popup Hyphenate/Unhyphenate actions with book-wide and occurrence-specific corrections, applied before paragraph tokenization. Alpha 7 device validation passed 11 of 12 checks, with book-wide corrections untested. Alpha 9 improves selection-menu availability; device validation of that fix has not been reported. Alpha 10 preserves its runtime code and restores permanent release signing.

The module permits multiword learned entries via the existing reader control. It uses native storage and does not change the book, dictionary, bulk-add UI, tokenizer or statistics; adds presentation-only phrase highlighting and optional local separator corrections. Scope is limited to com.kursx.smartbook's main process and the verified classes3.dex fingerprint; mismatches fail closed.

## Build
JDK 17, Gradle 8.9, Android SDK 35. From this module directory:

```sh
sh tests/run.sh
gradle --no-daemon :app:assembleDebug
```

See the root GitHub Actions workflow for CI. Alpha 10 onward uses permanent release signing in CI with no debug fallback. Push builds are skipped until the certificate fingerprint variable is configured; manual dispatch validates the credentials. See SIGNING.md.

## Device test
Back up vocabulary. Install the module, enable it only for Smart Book in LSPosed and force-stop/reopen Smart Book. Select a multiword dictionary entry, mark it learned, confirm the whole phrase is stored and its components are unaffected. Restart and toggle it off. Test 2–5 words and ordinary single words. Observe highlighting without assuming it works. Disable the module to restore the native UI; native vocabulary entries are not deleted by disabling.

If the control is missing, check LSPosed logs for [SmartBookPhrase]. The module records phrase binding scope, predicate invocation, repository state availability, visibility and listener status. It never logs selected text. For the one-time transition from a debug-signed APK, uninstall only this module (not Smart Book), install the permanently signed APK and re-enable its scope. Subsequent builds should upgrade in place.

## Scope
No arbitrary word count cap. Highlighting matches full expressions with ordinary spaces and the exact native lowercase spelling; no hyphen/space migration. Horizontal whitespace and lexical tokens only; paragraph boundaries and sentence punctuation excluded in Alpha 1. No target APK or credentials included.

## Manual hyphenation
Long-press and select a complete expression in the reader, open its native selection menu, choose Hyphenate or Unhyphenate, and choose scope. Single horizontal Unicode spaces and ASCII hyphens are supported. Outer selection whitespace and punctuation are ignored; internal punctuation, multiple consecutive separators, partial existing compounds and cross-paragraph selections remain rejected. Alpha 9 uses native selection records, exact source-range alignment and native holder recovery. Corrections persist in a separate private preference file in Smart Book. The original book and saved vocabulary are not rewritten. Existing vocabulary keys are not migrated between hyphenated and spaced forms. Reverse a correction with the opposite action. Disable the module to see original text; clearing Smart Book data also removes the overlay. Reader tokenization, dictionary matching, translation context, reading position and runtime popup integration require device testing.

## Alpha 10–11 validation
Alpha 10 permanently signed build passed all seven user device checks: installation, LSPosed recognition, preservation of previous corrections and learned highlights, new hyphenation, unhyphenation, and multiword learning. Alpha 11 changes version metadata and artifact naming only; its purpose is validating in-place upgrade using the same signing certificate. Book-wide corrections and exact Alpha 9 selection edge cases have not been independently reported as tested. Stable release pending upgrade validation.

## Alpha 12 — dictionary-first reader translation
Translation tabs (native `translations` or custom AI prompt named `Translation`) check the exact selected word, source language and target language in the currently active built-in SQLDelight dictionary before dispatching the native translator. Saved definitions and available contexts are shown in the existing native panel. A `Generate AI translation` link invokes the original provider path for the current selection. Missing/deleted entries, blank definitions, other dictionary backends, lookup errors and a 2.5-second timeout fall back to native translation. Summary and other analysis tabs are not intercepted. No dictionary writes or second dictionary; no hyphen/space alias lookup. Read every time rather than maintain another cache. Preference defaults on internally; settings UI deferred until device validation. Alpha 12 uses the established signing workflow. In-place installation and full native dictionary behavior require device validation.

## Alpha 13 — initial reader panel and diagnostic coverage
Alpha 12 installed in place successfully; user screenshots showed ordinary native translation rather than the saved definition. Vector logs confirmed hook installation only. APK inspection shows dlc.onViewCreated can populate pl directly from the initial selection's h4c result, without companion dispatch. Alpha 13 checks both paths. Initial lookup keeps native rows intact on a miss; dispatch lookup still tries to prevent a native request on a hit. A current saved panel is guarded against late native pl.record updates. Custom wk9 tabs with explicit action IDs are eligible by exact Translation title. Every early exit is logged without selected text, definitions or prompt contents. Initial non-pl panels remain native. Runtime success and network avoidance on the initial path are not established; initial native translation may already have run.

## Alpha 14 — earlier lookup and compact panel
Alpha 13 exact saved-definition display confirmed on device; user reports about one second delay. Alpha 14 adds an optional early dictionary lookup in the native dmc initial IO coroutine, only while a reader is foreground, for Word/Selection translation modes and a resolvable nonexternal native provider. On a hit returns the native nxa/h4c result shape without executing the translator body; the same result identity can hand off exact definitions and contexts to the reader panel within two seconds. Known native dictionary writes invalidate handoffs. No long-lived dictionary index or extra persistent storage. If early hooks cannot be installed or a request is ineligible, retain Alpha 13 lookup and native fallback. Manual override marks the selection/tab and a brief exact-word/language bypass for asynchronous native requests. All saved content uses one native body row, smaller labels/actions, collapsed per-definition contexts and theme-derived link colors. Timing diagnostics queryMs/panelMs are internal stage measurements, not end-to-end tap time. Early interception, provider routing, manual override and visual sizing require device validation; avoiding all AI requests is not yet demonstrated.

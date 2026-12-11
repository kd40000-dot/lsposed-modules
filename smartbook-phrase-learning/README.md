# Smart Book Phrase Learning — Alpha 6

Experimental reader-only LSPosed module for Smart Book 3.6 (1804). Alpha 3 verified phrase storage on device; Alpha 4 verified phrase highlighting and toggling, but used recommendation color. Alpha 5 used normal text color by mistake. Alpha 6 uses om8.abstract, traced directly to the native LEARNT_COLOR and NIGHT_LEARNT_COLOR settings. Runtime color validation remains pending.

The module permits multiword learned entries via the existing reader control. It uses native storage and does not change the book, dictionary, bulk-add UI, tokenizer or statistics; adds presentation-only phrase highlighting. Scope is limited to com.kursx.smartbook's main process and the verified classes3.dex fingerprint; mismatches fail closed.

## Build
JDK 17, Gradle 8.9, Android SDK 35. From this module directory:

```sh
sh tests/run.sh
gradle --no-daemon :app:assembleDebug
```

See the root GitHub Actions workflow for CI. APKs are debug signed initially. A stable signing key is needed for reliable upgrades across CI runners.

## Device test
Back up vocabulary. Install the module, enable it only for Smart Book in LSPosed and force-stop/reopen Smart Book. Select a multiword dictionary entry, mark it learned, confirm the whole phrase is stored and its components are unaffected. Restart and toggle it off. Test 2–5 words and ordinary single words. Observe highlighting without assuming it works. Disable the module to restore the native UI; native vocabulary entries are not deleted by disabling.

If the control is missing, check LSPosed logs for [SmartBookPhrase]. Alpha 6 records phrase binding scope, predicate invocation, repository state availability, visibility and listener status. It never logs selected text. If Android rejects an upgrade due to CI debug signing, uninstall only this module (not Smart Book), install the new APK and re-enable its scope.

## Scope
No arbitrary word count cap. Highlighting matches full expressions with ordinary spaces and the exact native lowercase spelling; no hyphen/space migration. Horizontal whitespace and lexical tokens only; paragraph boundaries and sentence punctuation excluded in Alpha 1. No target APK or credentials included.

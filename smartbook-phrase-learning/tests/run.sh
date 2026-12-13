#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
javac -encoding UTF-8 -d "$OUT" app/src/main/java/io/github/smartbookphrase/PhrasePolicy.java tests/PhrasePolicyTest.java
java -cp "$OUT" PhrasePolicyTest

javac -encoding UTF-8 -d "$OUT" app/src/main/java/io/github/smartbookphrase/HeaderPolicy.java tests/HeaderPolicyTest.java
java -cp "$OUT" HeaderPolicyTest

javac -encoding UTF-8 -cp "$OUT" -d "$OUT" app/src/main/java/io/github/smartbookphrase/PhraseHighlightPolicy.java tests/PhraseHighlightPolicyTest.java
java -cp "$OUT" PhraseHighlightPolicyTest

javac -encoding UTF-8 -cp "$OUT" -d "$OUT" app/src/main/java/io/github/smartbookphrase/HyphenationPolicy.java tests/HyphenationPolicyTest.java
java -cp "$OUT" HyphenationPolicyTest

javac -encoding UTF-8 -cp "$OUT" -d "$OUT" app/src/main/java/io/github/smartbookphrase/SavedDefinitionPolicy.java tests/SavedDefinitionPolicyTest.java
java -cp "$OUT" SavedDefinitionPolicyTest

javac -encoding UTF-8 -cp "$OUT" -d "$OUT" app/src/main/java/io/github/smartbookphrase/NativeCompoundPolicy.java tests/NativeCompoundPolicyTest.java
java -cp "$OUT" NativeCompoundPolicyTest

javac -encoding UTF-8 -cp "$OUT" -d "$OUT" app/src/main/java/io/github/smartbookphrase/ConstructionPolicy.java tests/ConstructionPolicyTest.java
java -cp "$OUT" ConstructionPolicyTest

javac -encoding UTF-8 -cp "$OUT" -d "$OUT" app/src/main/java/io/github/smartbookphrase/NoesisCsvPolicy.java tests/NoesisCsvPolicyTest.java
java -cp "$OUT" NoesisCsvPolicyTest

javac -encoding UTF-8 -cp "$OUT" -d "$OUT" app/src/main/java/io/github/smartbookphrase/NoesisDirectPolicy.java tests/NoesisDirectPolicyTest.java
java -cp "$OUT" NoesisDirectPolicyTest

javac -encoding UTF-8 -cp "$OUT" -d "$OUT" app/src/main/java/io/github/smartbookphrase/NoesisMenuPolicy.java tests/NoesisMenuPolicyTest.java
java -cp "$OUT" NoesisMenuPolicyTest

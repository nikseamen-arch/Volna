#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk" ]]; then echo "Укажите ANDROID_HOME либо ANDROID_SDK_ROOT" >&2; exit 1; fi
tools="$sdk/build-tools/34.0.0"
# UNSIGNED_APK — готовая неподписанная сборка: тогда Gradle не запускается.
unsigned="${UNSIGNED_APK:-}"
if [[ -z "$unsigned" ]]; then
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
opts=(assembleRelease)
if [[ "${SKIP_LINT:-0}" == 1 ]]; then
  opts+=(-x lintVitalRelease -x lintVitalAnalyzeRelease -x lintVitalReportRelease)
fi
bash ./gradlew --no-daemon testReleaseUnitTest "${opts[@]}"
fi
version=$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" app/build.gradle)
test -n "$version"
mkdir -p dist
aligned=$(mktemp dist/.aligned.XXXXXX)
trap 'rm -f "$aligned"' EXIT
"$tools/zipalign" -f 4 "$unsigned" "$aligned"
output="dist/Volna-$version.apk"
"$tools/apksigner" sign --ks signing/volna-release.p12 --ks-key-alias volna --ks-pass file:signing/volna-signing-password.txt --v4-signing-enabled false --out "$output" "$aligned"
"$tools/zipalign" -c 4 "$output"
cert=$("$tools/apksigner" verify --print-certs "$output" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
test "$cert" = f8a9b94d118014753dc3eacbd6ed3367cddb4a82881261fbf43dd03b9daa2bbb
printf 'APK готов: %s\n' "$output"

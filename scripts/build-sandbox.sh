#!/usr/bin/env bash
# (Sandbox layout: this script lives next to project/, keys/, src/ and setup-env.sh; paths are environment-specific.)
# Daphne sandbox build -> out/Daphne-<ver>-unsigned-aligned.apk (zipaligned, unsigned) and
#                          out/Daphne-<ver>.apk (signed v1+v2+v3 with keys/daphne-release.jks).
# The FPA runtime payloads in manager/src/main/assets/fpa/extra come from build-fpa.sh.
# Usage: bash build.sh            (foreground)
#        setsid nohup bash build.sh > /tmp/daphne-build.log 2>&1 &   (background, poll the log)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
P="$ROOT/project"
source "$ROOT/setup-env.sh"
echo "sdk.dir=$ANDROID_SDK_ROOT" > "$P/local.properties"
EXTRA=("-Pandroid.aapt2FromMavenOverride=$BT/aapt2" "-Pandroid.enableResourceOptimizations=false")
cd "$P"
TASK=${1:-:manager:assembleRelease}
"$G/bin/gradle" --no-daemon --console=plain "${EXTRA[@]}" -x lint -x lintVitalRelease $TASK
[ "$TASK" = ":manager:assembleRelease" ] || { echo BUILD_DONE; exit 0; }
A=$(ls manager/build/outputs/apk/release/*.apk | head -1)
unzip -Z1 "$A" > /tmp/dp-list.txt; grep -qx AndroidManifest.xml /tmp/dp-list.txt || { echo "BROKEN_APK: no AndroidManifest.xml"; exit 1; }
rm -rf /tmp/dp-align; mkdir /tmp/dp-align; cp "$A" /tmp/dp-align/in.apk
zip -q -d /tmp/dp-align/in.apk 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.EC' 'META-INF/MANIFEST.MF' 2>/dev/null || true
"$BT/zipalign" -f -p 4 /tmp/dp-align/in.apk /tmp/dp-align/out.apk
"$BT/zipalign" -c -p 4 /tmp/dp-align/out.apk
mkdir -p "$ROOT/out"; VER=$(grep -o 'versionName = "[^"]*"' build.gradle | cut -d'"' -f2 | sed 's/-daphne//')
OUT="$ROOT/out/Daphne-$VER-unsigned-aligned.apk"
cp /tmp/dp-align/out.apk "$OUT"
if "$BT/apksigner" verify "$OUT" >/dev/null 2>&1; then echo "ERROR: APK carries a signature" >&2; exit 1; fi
"$BT/aapt2" dump badging "$OUT" | grep -E "^package:|^application-label|^sdkVersion|^targetSdkVersion|^launchable-activity|native-code"
KP="$ROOT/keys/keystore.properties"
SIGNED="$ROOT/out/Daphne-$VER.apk"
if [ -f "$KP" ]; then
  PW=$(grep '^storePassword=' "$KP" | cut -d= -f2-)
  "$BT/apksigner" sign --ks "$ROOT/keys/daphne-release.jks" --ks-key-alias daphne --ks-pass "pass:$PW" --key-pass "pass:$PW" \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --out "$SIGNED" "$OUT"
  "$BT/apksigner" verify --verbose --print-certs "$SIGNED" | grep -E "Verified using|Signer #1 certificate (DN|SHA-256)"
fi
(cd "$ROOT/out" && sha256sum "$(basename "$OUT")" $( [ -f "$SIGNED" ] && basename "$SIGNED") | tee SHA256.txt && stat -c '%n %s bytes' "$(basename "$OUT")" $( [ -f "$SIGNED" ] && basename "$SIGNED") | tee -a SHA256.txt)
echo BUILD_DONE

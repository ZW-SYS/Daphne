#!/usr/bin/env bash
# Builds FPA's runtime payloads (loader stub, core, hook cores, Xposed API wrappers) from the published
# FPA source (src/FPA, branch "daphne") and drops them into Daphne's assets as fpa/extra/*.
# Needs: NDK r30 (sdk/ndk/30.0.16248370) + CMake 3.30.5 (sdk/cmake/3.30.5), see NOTES.md.
# The core .so embeds the SHA-256 of Daphne's release certificate (keys/daphne-release.jks), so the
# patched apps only accept a Daphne manager signed with that key.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
F="$ROOT/src/FPA"
source "$ROOT/setup-env.sh"
BT="$ANDROID_SDK_ROOT/build-tools/37.0.0"
G=/tmp/gradle-8.14
KP="$ROOT/keys/keystore.properties"
PW=$(grep '^storePassword=' "$KP" | cut -d= -f2-)
echo "sdk.dir=$ANDROID_SDK_ROOT" > "$F/local.properties"
cd "$F"
"$G/bin/gradle" --no-daemon --console=plain \
  "-Pandroid.aapt2FromMavenOverride=$BT/aapt2" -PfpaCmakeVersion=3.30.5 \
  "-PfpaKeystore=$ROOT/keys/daphne-release.jks" -PfpaKeyAlias=daphne "-PfpaKeyPassword=$PW" \
  :core:loader:assembleRelease :core:core:assembleRelease :stub:hidden_api_wrapper:jar \
  :wrapper:xp89:assembleRelease :wrapper:xp100:assembleRelease :wrapper:xp101:assembleRelease :wrapper:xp102:assembleRelease \
  :hook:lsplant:assembleRelease :hook:pine:assembleRelease
python3 "$ROOT/package-fpa.py" "$F" "$ROOT/project/manager/src/main/assets/fpa/extra" "$BT/lib/d8.jar" "$ANDROID_SDK_ROOT/platforms/android-36/android.jar" "$J21/bin/java"
echo FPA_DONE

#!/usr/bin/env bash
# Daphne sandbox build -> out/Daphne-1.0.0-unsigned-aligned.apk (UNSIGNED, zipaligned).
# Usage: bash build.sh            (foreground)
#        setsid nohup bash build.sh > /tmp/daphne-build.log 2>&1 &   (background, poll the log)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
P="$ROOT/project"
source /workspace/work/tools/env.sh
J21=/tmp/j21/jdk-21.0.13+9
[ -x $J21/bin/java ] || (mkdir -p /tmp/j21 && tar xzf /workspace/work/tools/jdk21-aarch64.tgz -C /tmp/j21)
export JAVA_HOME=$J21 PATH=$J21/bin:$PATH
BT="$ANDROID_SDK_ROOT/build-tools/37.0.0"
G=/tmp/gradle-8.14
[ -x "$G/bin/gradle" ] || (cd /tmp && curl -sL -o g814.zip https://services.gradle.org/distributions/gradle-8.14-bin.zip && unzip -q -o g814.zip -d /tmp)
export GRADLE_USER_HOME=/tmp/gh-daphne
mkdir -p "$GRADLE_USER_HOME"
python3 - <<'PY'
import os,urllib.parse as u
px=os.environ.get('HTTPS_PROXY') or os.environ.get('https_proxy')
L=["org.gradle.java.installations.paths=/tmp/j21/jdk-21.0.13+9","org.gradle.java.installations.auto-download=false",
   "org.gradle.jvmargs=-Xmx3200m -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8","kotlin.compiler.execution.strategy=in-process","org.gradle.workers.max=2","org.gradle.parallel=false"]
if px:
  p=u.urlparse(px); user=u.unquote(p.username or ''); pw=u.unquote(p.password or '')
  for s in ('http','https'):
    L+=[f"systemProp.{s}.proxyHost={p.hostname}",f"systemProp.{s}.proxyPort={p.port}"]
    if user: L+=[f"systemProp.{s}.proxyUser={user}",f"systemProp.{s}.proxyPassword={pw}"]
  L+=["systemProp.jdk.http.auth.tunneling.disabledSchemes=","systemProp.jdk.http.auth.proxying.disabledSchemes="]
open(os.environ['GRADLE_USER_HOME']+'/gradle.properties','w').write("\n".join(L)+"\n")
PY
chmod 600 "$GRADLE_USER_HOME/gradle.properties"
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
mkdir -p "$ROOT/out"; OUT="$ROOT/out/Daphne-1.0.0-unsigned-aligned.apk"
cp /tmp/dp-align/out.apk "$OUT"
if "$BT/apksigner" verify "$OUT" >/dev/null 2>&1; then echo "ERROR: APK carries a signature" >&2; exit 1; fi
"$BT/aapt2" dump badging "$OUT" | grep -E "^package:|^application-label|^sdkVersion|^targetSdkVersion|^launchable-activity|native-code"
(cd "$ROOT/out" && sha256sum "$(basename "$OUT")" | tee SHA256.txt && stat -c '%s bytes' "$(basename "$OUT")" | tee -a SHA256.txt)
echo BUILD_DONE

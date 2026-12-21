# Shared toolchain setup (JDK 21, Gradle 8.14, proxy) for build.sh and build-fpa.sh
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

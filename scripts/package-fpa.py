#!/usr/bin/env python3
"""Same packaging as FPA's gradle/fpa-packaging.gradle (buildFpaUnsignedApk), minus the manager APK:
writes extra/{app_stub,core,lsplant,pine,xp89,xp100,xp101,xp102}.dex and extra/{core,lsplant,pine}.so."""
import os, subprocess, sys, tempfile, zipfile, shutil

F, OUT, D8, ANDROID_JAR, JAVA = sys.argv[1:6]
os.makedirs(OUT, exist_ok=True)
tmp = tempfile.mkdtemp(prefix="fpa-pack-")

def entry(archive, name):
    with zipfile.ZipFile(archive) as z:
        return z.read(name)

def write(path, data):
    with open(path, "wb") as f:
        f.write(data)

def d8(jar, with_lib):
    out = os.path.join(tmp, os.path.basename(jar) + ".zip")
    cmd = [JAVA, "-cp", D8, "com.android.tools.r8.D8"]
    if with_lib:
        cmd += ["--lib", ANDROID_JAR]
    cmd += ["--release", "--min-api", "28", "--output", out, jar]
    subprocess.check_call(cmd)
    return entry(out, "classes.dex")

aar = lambda p: os.path.join(F, p)
loader = aar("core/loader/build/outputs/aar/loader-release.aar")
core = aar("core/core/build/outputs/aar/core-release.aar")
hidden_wrapper = aar("stub/hidden_api_wrapper/build/libs/hidden_api_wrapper.jar")

stub_jar = os.path.join(tmp, "app_stub_pre.jar"); write(stub_jar, entry(loader, "classes.jar"))
core_pre = os.path.join(tmp, "core_pre.jar"); write(core_pre, entry(core, "classes.jar"))
core_merged = os.path.join(tmp, "core_pre0.jar")
with zipfile.ZipFile(core_merged, "w") as zo:
    seen = set()
    for src, pred in ((core_pre, lambda n: True), (hidden_wrapper, lambda n: n.startswith("fpa/bridge"))):
        with zipfile.ZipFile(src) as zi:
            for i in zi.infolist():
                if not pred(i.filename) or i.filename in seen:
                    continue
                seen.add(i.filename)
                zo.writestr(i, zi.read(i.filename))

write(os.path.join(OUT, "app_stub.dex"), d8(stub_jar, True))
write(os.path.join(OUT, "core.dex"), d8(core_merged, True))
write(os.path.join(OUT, "core.so"), entry(core, "jni/arm64-v8a/libfpacore.so"))
for h in ("lsplant", "pine"):
    a = aar(f"hook/{h}/build/outputs/aar/{h}-release.aar")
    j = os.path.join(tmp, f"{h}_classes.jar"); write(j, entry(a, "classes.jar"))
    write(os.path.join(OUT, f"{h}.dex"), d8(j, False))
    write(os.path.join(OUT, f"{h}.so"), entry(a, f"jni/arm64-v8a/lib{h}.so"))
for w in ("xp89", "xp100", "xp101", "xp102"):
    a = aar(f"wrapper/{w}/build/outputs/aar/{w}-release.aar")
    j = os.path.join(tmp, f"{w}_classes.jar"); write(j, entry(a, "classes.jar"))
    write(os.path.join(OUT, f"{w}.dex"), d8(j, False))
shutil.rmtree(tmp)
for n in sorted(os.listdir(OUT)):
    print(n, os.path.getsize(os.path.join(OUT, n)))

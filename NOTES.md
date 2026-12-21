# Daphne 1.0.1 — developer notes

Package `moe.shizuku.privileged.api`, label **Daphne**, versionName `1.0.1-daphne`,
versionCode 14101. Delivered **signed** (`out/Daphne-1.0.1.apk`, apksigner v1+v2+v3 after
zipalign) plus an unsigned aligned copy (`out/Daphne-1.0.1-unsigned-aligned.apk`).

Release certificate (CN=Daphne, O=ZW-SYS, RSA 4096, valid 2026-12-20 – 2056-12-20):
SHA-256 `9D:98:FB:49:4B:83:1F:C3:C6:76:31:C5:C1:26:9A:F4:29:46:2B:B5:89:6D:71:1B:4F:FA:79:BF:4D:99:F4:95`.
The keystore is **not** in the repository (kept by the maintainer). FPA's native core
(`assets/fpa/extra/core.so`) has this SHA-256 compiled in: patched apps only start when the
installed `moe.shizuku.privileged.api` carries this certificate, so any rebuild that is signed
with another key must also rebuild the FPA payloads (`scripts/build-fpa.sh`) with that key.

Source: `project/` (local git). Commit `f0813d9` = pristine Shizuku-Next v14.0.47
(111fa0f, api 1b11e52); commit `05a463d` = all Daphne changes; later build fixes on top.
Upstream checkouts used for porting are in `src/`. Licenses/credits: `NOTICE`.

## What came from where

| Area | Where in Daphne | Source |
|---|---|---|
| Base app, server, starter, UI, Labs, firewall, watchdog, Wi-Fi tools, modules (ADB) | everything not listed below | Shizuku-Next 111fa0f (← thedjchi/Shizuku ← RikkaApps/Shizuku) |
| Native libs libshizuku / libadb / librish | `project/prebuilt-jni/<abi>/` | Prebuilt, extracted from the Shizuku-Next v14.0.47 release APK (`prebuilt/sn.apk`); no NDK in the build box |
| Stellar API server side (com.stellar.server.IStellarService & friends, BinderContainer, binder delivery to Stellar clients, follow_stellar_startup, remote/PTY process) | `server/src/main/aidl/com/stellar/server/*`, `server/src/main/java/com/stellar/api/BinderContainer.java`, `server/src/main/java/moe/daphne/stellar/StellarCompat.kt`, hooks in `ShizukuService.java`, `BinderSender.java`, `ServerConstants.java` | Stellar bf1e06b / Stellar-API e22b3a0 (MPL-2.0), re-implemented on the Shizuku server — one process serves both APIs |
| Stellar authorization UI (Stellar apps section, "Stellar" tag, follow-startup switch) | `manager/.../daphne/AuthorizationExtras.kt`, `RequestPermissionActivity.kt`, `AppsScreen.kt` | Daphne, modelled on Stellar |
| Built-in Dhizuku server (device-owner provider, request activity, device admin receiver) | `manager/.../daphne/dhizuku/DaphneDhizuku.kt`, manifest | Dhizuku-SERVER_API 0.3.0 (MIT) + approach of Dhizuku 9dde1f2 / ShizukuPlus 9c94db8 |
| 冻结 (freezer: Hail working modes — Shizuku / root / Dhizuku / owner / Island-Insular / privileged app × stop / disable / hide / suspend; freeze list; optimistic update + per-package re-query) | `manager/.../daphne/freeze/` | Hail 6bcf26d (GPL-3.0) (AppManager / HailData / HIsland model) |
| 模块 → Xposed (rootless Xposed): patch flow, scope, signing keys, silent install, FrameworkBridge provider + remote prefs | `manager/.../daphne/fpa/` (Daphne UI/logic), `manager/src/main/java/fun/fpa/**` + `com/android/tools/build/apkzlib/**` (FPA patcher, verbatim), `assets/fpa/extra/*` (FPA runtime built from source) | FPA 3.8.1 de92d57 (GPL-3.0, HiCore / QTool; github.com/armv7a/FPA), Daphne changes in `docs/fpa-daphne.patch` |
| Pinyin / initials / T9 search (fixes Hail's dial-pad search bug) | `manager/.../daphne/PinyinMatcher.kt` | Daphne + pinyin4j 2.5.1 |
| 增强 → 硬件与体验: bypass charging, charge limit (sysfs / vendor setting / software guard), game boost, FPS overlay, outdoor brightness, wireless-debugging wizard, offline start | `manager/.../daphne/enhance/` | Daphne; offline start idea from wess09/shizuku-m bcb2b62 |
| 服务医生 (Service Doctor), SU 兼容桥 | `enhance/Doctor.kt`, `assets/daphne_su` | ShizukuPlus 9c94db8 (Apache-2.0) |
| ColorOS/HyperOS permission fallback, modern-client hint | `RequestPermissionActivity.kt`, `ShizukuService.java` | HSSkyBoy/Shizuku 6ec02f8 (cf8c487) |
| Tabs: 首页 / 授权 / 冻结 / 增强 / 模块 / 设置 (Labs lives inside 增强 → 工具箱) | `ui/ShizukuApp.kt`, `daphne/ModulesTab.kt` | Daphne |
| Merge sources compared, nothing shipped verbatim | — | ShizukuX b17f8c1, Cinnazuku ed3206b, GentleClash ef91b57, asrtroh d66bd3e |

## Status

**Builds:** yes (release, R8 minified, resource shrinking off, unsigned).

**Expected to work (same code paths as Shizuku-Next):** start via wireless debugging / USB adb / root,
Shizuku API clients, authorization list, shell/rish, Labs tools.

**Implemented but untested on a device (no device in the build environment):**
- Stellar clients connecting (binder delivery, permission dialog, follow_stellar_startup, remote/PTY process).
- Dhizuku clients after `dpm set-device-owner` (activation needs no accounts on the device).
- Freezer modes on every ROM (`pm suspend` / `pm hide` behave differently on MIUI/ColorOS).
- Bypass charging / charge limit nodes — vendor-specific, offered only when the node exists and a
  write sticks; most nodes need **root** start.
- FPS overlay (SurfaceFlinger frame counter hidden on some ROMs → falls back to refresh rate),
  game boost, outdoor mode, offline start, SU bridge, Service Doctor.
- Native libs are the Shizuku-Next v14.0.47 binaries, not rebuilt from this tree.

**1.0.1, implemented but untested on a device:** Hail working modes (Island/Insular and
privileged-system-app modes in particular), Dhizuku grant persistence across process death,
the whole FPA flow (patch, install, scope, remote prefs) — the APK builds and the patcher code is
FPA's own, but nothing was run on a phone here.

**Not ported:**
- ShizukuPlus "Plus API" (extended client API).
- Hail auto-freeze on screen off (and other Hail automation: shortcuts, tiles, auto-unfreeze).
- Android 17 QPR `MANAGE_DEBUGGING` fallback.
- FPA extras: the libxposed `IXposedService` push to module apps (FPA's ModuleXposedServiceSupport
  in its shell daemon), so a modern module's own settings UI may report the framework inactive and
  cannot request scope; multi-user / clone install page; log viewer; MT file-provider injection;
  "stubloader into the original dex"; custom versionCode. Remote preferences/files are served by
  Daphne's own process (`FpaBridgeProvider`), started on demand by the patched app.

## FPA integration (1.0.1)
- Runtime payloads: `scripts/build-fpa.sh` builds FPA's `core/loader`, `core/core` (libfpacore,
  Dobby, sign-bypass), `hook/lsplant`, `hook/pine`, `stub/*`, `wrapper/xp89..xp102` from
  `src/FPA` (branch `daphne` = de92d57 + `docs/fpa-daphne.patch`) and `scripts/package-fpa.py`
  packs them exactly like FPA's `gradle/fpa-packaging.gradle` into
  `manager/src/main/assets/fpa/extra/` (app_stub.dex, core.dex/.so, lsplant.dex/.so,
  pine.dex/.so, xp89/100/101/102.dex). Needs NDK r30 (30.0.16248370) + CMake 3.30.x; the sandbox
  used HomuHomu833/android-ndk-custom r30 (aarch64-linux-gnu host) and pip `cmake==3.30.5`.
- Daphne patch to FPA: core checks package `moe.shizuku.privileged.api` (was `fun.fpa`) against
  the Daphne cert; RemoteAccessBridge authority `moe.shizuku.privileged.api.fpa.FrameworkBridge`;
  `PAGE_SIZE/PAGE_MASK` fallback for NDK r27+; compileSdk 36 / build-tools 37 for the sandbox;
  AppManager excluded from the build (Daphne is the manager).
- Patcher: FPA's `AppPatchHandler` unchanged except: payloads read from assets (`FpaAssets`),
  `<queries>` gets Daphne's package, NPatch's `assets/npatch/origin.apk` recognised for repatch.
  Built-in keys: FPAAppSign = FPA's public test p12, LSPatchSign = LSPatch's public BKS (key0/123456).
- Scope: Daphne keeps (module → enabled, api) per target in its prefs and writes FPA's file
  `/storage/emulated/<u>/Android/media/<pkg>/<sha1(pkg+".scope")>` =
  `{"scopes":[{packageName, apkPath, globalEnable, useApiLevel}]}` through its shell service
  (`echo b64 | base64 -d >`), so no MANAGE_EXTERNAL_STORAGE. The patched app's core reads it at
  start and calls the bridge provider, which rewrites it with current module APK paths.
- Install: APKs staged in Daphne's `Android/media/.../fpa-install`, then
  `pm install-create/-write/-commit` through the service; `INSTALL_FAILED_UPDATE_INCOMPATIBLE`
  → offer `pm uninstall` + install; no service → PackageInstaller session (user confirms).

## Build changes vs. Shizuku-Next
- No CMake/NDK: `jniLibs.srcDirs += ../prebuilt-jni`; prefab off.
- Release `signingConfig = null`, `shrinkResources = false`, `collapseReleaseResourceNames` hook removed.
- versionCode fixed (14101 for 1.0.1, no git count), versionName `1.0.1-daphne`.
- `server` has `aidl = true` for the Stellar interfaces.
- ProGuard: keep `com.rosan.dhizuku.**`, `com.rosan.app_process.**`, `com.stellar.server.**`,
  `moe.daphne.stellar.**`, keepnames `com.stellar.api.BinderContainer`, `-dontwarn android.app.LoadedApk`
  (hidden API referenced by Dhizuku-SERVER_API's app_process helper; R8 failed on it).
- Packaging: Shizuku-Next excludes all Java resources (`excludes += ["**"]`); Daphne adds
  `pickFirsts += ["pinyindb/**"]` so pinyin4j's tables ship (without them pinyin search silently
  matched nothing).
- `build.sh`: manifest check no longer pipes `unzip | grep -q` under `pipefail` (SIGPIPE gave a
  false "BROKEN_APK").
- R8 repackages most classes into `rikka.shizuku.*` (Shizuku-Next's `-repackageclasses`), so the
  freezer / pinyin4j classes don't appear under their own names in the dex; their strings do.

## How to rebuild
```
./gradlew :manager:assembleRelease   # standard build (needs Android SDK + JDK 21)
bash scripts/build-sandbox.sh          # the author's sandbox script (paths are environment-specific)
```
Needs: JDK 21 (unpacked to /tmp/j21 from `/workspace/work/tools/jdk21-aarch64.tgz`), Gradle 8.14
(/tmp/gradle-8.14, downloaded if missing), Android SDK + build-tools 37.0.0 from
`/workspace/work/tools/env.sh`. Gradle heap 3.2 GB, 2 workers, no daemon; on a ~8 GB box kill stray
Gradle/Kotlin daemons before a run (R8 is the memory peak). The script zipaligns (`-p 4`), strips
any META-INF signature, verifies the aligned APK is unsigned, then signs a copy with
`keys/daphne-release.jks` (password in `keys/keystore.properties`, never committed) using apksigner
v1+v2+v3, verifies it with `--print-certs`, prints badging and writes `out/SHA256.txt`.
On a normal machine with an NDK you can restore the CMake block from `f0813d9` instead of the prebuilt libs.

## 1.0.2（2026-12-21）
- Dhizuku 保活：`daphne/dhizuku/DhizukuKeepAlive.kt`（前台服务 specialUse + setUserControlDisabledPackages + deviceidle/appops/standby）。开关在 授权 → Dhizuku 卡片 → 详情。
- 设备管理：`daphne/owner/`（参考 OwnDroid / InstallerX Revived / Dhizuku 行为重写，均 GPL-3.0）。
- R8：`Shizuku#newProcess` 被反射调用，需 `-keep`（1.0.1 因此所有特权 shell 命令失败）；AXML 改用系统 XmlPullParser，keep `org.xmlpull.v1.**`、`fun.fpa.**`。
- FPA：新增 Xposed 服务推送（fpa/XposedService.kt）、输出自动存 Download/FPA、作用域页重启/其他用户安装/Dexopt。沙箱测试脚本 scripts/fpa-e2e/。
- 全部未真机测试。

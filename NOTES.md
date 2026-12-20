# Daphne 1.0.0 — developer notes

Package `moe.shizuku.privileged.api`, label **Daphne**, versionName `1.0.0-daphne`,
versionCode 14100. Delivered **unsigned + zipaligned**
(`out/Daphne-1.0.0-unsigned-aligned.apk`); sign it with your own key
(`apksigner sign --ks my.jks Daphne-1.0.0-unsigned-aligned.apk`).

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
| 冻结 (freezer: disable-user / hide / suspend, freeze list, one-tap freeze/unfreeze) | `manager/.../daphne/freeze/` | Hail 6bcf26d (GPL-3.0) core ported onto Daphne's own service |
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

**Not ported:**
- ShizukuPlus "Plus API" (extended client API).
- Hail auto-freeze on screen off (and other Hail automation: shortcuts, tiles, auto-unfreeze).
- Android 17 QPR `MANAGE_DEBUGGING` fallback.
- 模块 → Xposed（免 Root）tab is a **placeholder** ("规划中"); the rootless module loader is
  pending NPatch integration (planned; based on 7723mod/NPatch).

## Build changes vs. Shizuku-Next
- No CMake/NDK: `jniLibs.srcDirs += ../prebuilt-jni`; prefab off.
- Release `signingConfig = null`, `shrinkResources = false`, `collapseReleaseResourceNames` hook removed.
- versionCode fixed at 14100 (no git count), versionName `1.0.0-daphne`.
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
any META-INF signature, verifies the APK is unsigned, prints badging and writes `out/SHA256.txt`.
On a normal machine with an NDK you can restore the CMake block from `f0813d9` instead of the prebuilt libs.

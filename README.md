# Daphne 1.0.1

Daphne 是一个融合版 Shizuku：以 Shizuku-Next 为底座，同时兼容 **Shizuku API** 和 **Stellar API**，内置 **Dhizuku（设备所有者）服务端**、Hail 式**应用冻结**、以及充电/帧率等**硬件增强**工具。另外集成了 **FPA 免 Root Xposed**（模块页）。包名仍是 `moe.shizuku.privileged.api`，原有的 Shizuku 应用无需改动即可使用。

> 版本：1.0.1-daphne　|　安装包：`Daphne-1.0.1.apk`（**已签名**，v1+v2+v3）　|　更新内容见 [CHANGELOG.md](CHANGELOG.md)
>
> 签名证书 SHA-256：`9D:98:FB:49:4B:83:1F:C3:C6:76:31:C5:C1:26:9A:F4:29:46:2B:B5:89:6D:71:1B:4F:FA:79:BF:4D:99:F4:95`（CN=Daphne, O=ZW-SYS）

## 安装前必读

1. **先卸载其他 Shizuku 版本**（官方 Shizuku、Shizuku-Next、ShizukuPlus、Stellar 等）。Daphne 与它们包名相同、签名不同，不卸载无法覆盖安装。卸载后建议**重启一次手机**，把旧版残留的服务进程清掉。
2. 从 1.0.1 起安装包**已签名**，直接安装即可。**装过 1.0.0 的请先卸载**：1.0.0 是未签名包、各自签名，和 1.0.1 的签名不同，不卸载无法覆盖。以后的版本都会用同一个密钥签名，可以直接覆盖升级。
3. 支持 Android 7.0 及以上；arm64、armv7、x86、x86_64 均可。

## 如何启动

打开 Daphne →「首页」，任选一种方式：

- **无线调试（Android 11+，无需电脑）**：开发者选项 → 打开「无线调试」→ 在 Daphne 里点「配对」，按通知输入配对码（或打开「免输入自动配对」）→ 启动。「增强」页有配对向导，华为/荣耀有专门说明。
- **USB 调试（需要电脑）**：连接电脑后执行首页显示的 `adb shell ...` 命令。
- **Root**：已 Root 的设备直接点「启动（Root）」。
- **离线启动**：用无线调试 + TCP 模式启动过一次后，在下次重启前可以不连 Wi-Fi 从 127.0.0.1 再次启动。

启动不了或经常被杀？到「增强 → 服务医生」一键检查电池优化、自启动、幽灵进程限制等。

## 主要功能

| 页面 | 功能 |
|---|---|
| 首页 | 启动 / 停止服务、状态 |
| 授权 | Shizuku 应用与 **Stellar 应用**（带“Stellar”标签）统一管理；Stellar 的“跟随服务启动”开关；Dhizuku 授权 |
| 冻结 | Hail 同款「工作模式」（Daphne/Root/Dhizuku/设备所有者/炼妖壶·Insular/系统应用 × 强行停止/停用/隐藏/暂停），冻结列表、一键冻结/解冻，状态即时刷新；搜索支持中文、包名、全拼、首字母（如 `wx` 找微信） |
| 增强 | 旁路供电、充电上限、游戏自动满血、帧率悬浮窗、户外高亮、无线调试向导、服务医生、SU 兼容桥；「工具箱」= Shizuku-Next 的实验室功能 |
| 模块 | ADB 模块；「Xposed（免 Root）」= FPA：Patch 应用、作用域里开关 Xposed 模块 |
| 设置 | 开机自启、看门狗、主题等 |

## Dhizuku（设备所有者）

Hail、OwnDroid、InstallerX 等 Dhizuku 应用需要一个“设备所有者”。Daphne 内置 Dhizuku 服务端，不用再装 Dhizuku：

1. 先启动 Daphne 服务。
2. **设置设备所有者前，需要先删除手机上的所有账户**（小米账户、Google 账户、华为账号、应用分身/多用户等），否则系统会拒绝。
3. 在「授权」页的 Dhizuku 卡片点「立即激活」（相当于执行 `dpm set-device-owner moe.shizuku.privileged.api/...`）。成功后可以重新登录账户。
4. Dhizuku 应用第一次连接时会弹窗，点「允许」即可。不再需要时可点「移除设备所有者」。

## Stellar 应用

Stellar 应用无需修改即可连接 Daphne。但在 **Android 11 及以上**，如果某个 Stellar 应用自己没有声明，它会“看不到” Daphne。请让应用开发者在 `AndroidManifest.xml` 中加入：

```xml
<queries>
    <package android:name="moe.shizuku.privileged.api" />
</queries>
```

## 免 Root Xposed（模块 → Xposed，FPA）

基于 FPA（HiCore / QTool）作者公开的源码。流程和 FPA 一样：先只 Patch 应用，再在作用域里选模块，换模块不用重打包。

1. 「模块」页切到「Xposed」，点右下角 **+** →「选择已安装的应用」或「选择 Apk 文件」（支持 .apk / .apks / .xapk）。
2. **Patch 配置**：选过签方案（none / seccomp / hook / mix(实验性)，一般用默认的 seccomp）、Hook 核心（LSPlant / Pine）、重打包签名（FPAAppSign 默认 / LSPatchSign / 自己导入的密钥）、可选「预置官方 APK」、可选「在主进程启用动态加载模式」，点「开始 Patch」。
3. 完成后点「安装」（Daphne 服务在运行时静默安装；签名不同会提示先卸载原应用——**会清除该应用数据**）或「复制到 Download」（`Download/Daphne/…_Patch_*.apk`）。
4. 在列表里点这个应用 →「<应用名>作用域」，打开需要的模块，必要时点「选择 API 版本」指定「使用 API」。重启该应用生效。

说明：
- 作用域由 Daphne 服务写到 `Android/media/<包名>/`，被 Patch 的应用自己就能读到，所以 **Daphne 不需要常驻后台**，也不需要“所有文件访问”权限（写作用域时需要 Daphne 服务在运行）。
- 被 Patch 的应用启动时会校验手机上装的是**这个签名的 Daphne**；如果卸载了 Daphne 或换成别的签名，被 Patch 的应用会无法启动。
- FPAAppSign / LSPatchSign 的私钥是公开的，任何人都能用它签发“更新”；需要私有更新身份时在「签名管理」导入自己的 jks / p12 / bks。
- 对已经被 FPA / LSPatch / NPatch / OPatch 打过的包，会先取出里面的原始 APK 再重新 Patch。

## 旁路供电 / 充电上限

这类功能依赖厂商内核节点，**大多数机型需要以 Root 方式启动 Daphne** 才能写入；adb 身份通常只能读取。Daphne 只会显示本机真实存在且写入成功的选项，否则显示“本机不支持”。没有 Root 时，充电上限可退回“软件守护”方式（充到设定值暂停，回落 5% 后恢复），前提是本机有可写的充电开关。

## 已知限制

- 尚未移植：ShizukuPlus 的 Plus API、Hail 的“锁屏自动冻结”、Android 17 QPR 的 MANAGE_DEBUGGING 兜底。
- 免 Root Xposed：模块自己的设置界面连接框架用的 libxposed「XposedService」推送尚未移植，带设置界面的新式模块可能显示“框架未激活”，但模块在被 Patch 的应用里照常生效；FPA 的「多用户/分身安装」「日志查看」「注入 MT 文件提供器」等附加功能未移植。
- 1.0.1 新增与修复的部分（工作模式、Dhizuku 修复、FPA 模块页）在构建环境里没有真机测试，如遇问题请到 Issues 反馈。

## 致谢

RikkaApps/Shizuku、Shizuku-Next、FPA（HiCore / QTool）、LSPlant、Pine、Stellar / Stellar-API、Dhizuku / Dhizuku-API、ShizukuPlus、ShizukuX、Hail、HSSkyBoy、Cinnazuku、GentleClash、wess09、asrtroh 等项目。详见 `NOTICE`。

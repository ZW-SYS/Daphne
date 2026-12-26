# Daphne 1.0.4

Daphne 是一个融合版 Shizuku：以 Shizuku-Next 为底座，同时兼容 **Shizuku API** 和 **Stellar API**，内置 **Dhizuku（设备所有者）服务端**、Hail 式**应用冻结**、以及充电/帧率等**硬件增强**工具。另外集成了 **FPA 免 Root Xposed**（模块页）。包名仍是 `moe.shizuku.privileged.api`，原有的 Shizuku 应用无需改动即可使用。

> 版本：1.0.4-daphne　|　安装包：`Daphne-1.0.4.apk`（**已签名**，v1+v2+v3）　|　更新内容见 [CHANGELOG.md](CHANGELOG.md)
>
> 签名证书 SHA-256：`9D:98:FB:49:4B:83:1F:C3:C6:76:31:C5:C1:26:9A:F4:29:46:2B:B5:89:6D:71:1B:4F:FA:79:BF:4D:99:F4:95`（CN=Daphne, O=ZW-SYS）

## 安装前必读

1. **先卸载其他 Shizuku 版本**（官方 Shizuku、Shizuku-Next、ShizukuPlus、Stellar 等）。Daphne 与它们包名相同、签名不同，不卸载无法覆盖安装。卸载后建议**重启一次手机**，把旧版残留的服务进程清掉。
2. 从 1.0.1 起安装包**已签名**，直接安装即可。**装过 1.0.0 的请先卸载**：1.0.0 是未签名包、各自签名，和 1.0.1 的签名不同，不卸载无法覆盖。以后的版本都会用同一个密钥签名，可以直接覆盖升级（1.0.1 → 1.0.4 直接覆盖）。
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
| 授权 | Shizuku 应用与 **Stellar 应用**（带“Stellar”标签）统一管理；Stellar 的“跟随服务启动”开关；Dhizuku 授权；长按应用设置 **API 范围** |
| 冻结 | Hail 同款「工作模式」（Daphne/Root/Dhizuku/设备所有者/炼妖壶·Insular/系统应用 × 强行停止/停用/隐藏/暂停），冻结列表、一键冻结/解冻，状态即时刷新；搜索支持中文、包名、全拼、首字母（如 `wx` 找微信） |
| 增强 | 旁路供电、充电上限、游戏自动满血、帧率悬浮窗、户外高亮、无线调试向导、服务医生；「设备管理」= 设备所有者工具（OwnDroid / InstallerX 同款，含批量挂起）；「Root 与 SU」= SU 桥、按应用 Root 策略、命令审计；「工具箱」= Shizuku-Next 的实验室功能（含私人 DNS、网络模式磁贴） |
| 模块 | ADB 模块；「Xposed（免 Root）」= FPA：Patch 应用、作用域里开关 Xposed 模块；「实时面具」= 在已有 root 上临时运行官方 Magisk（实验） |
| 设置 | 开机自启、看门狗、主题等 |

## Dhizuku（设备所有者）

Hail、OwnDroid、InstallerX 等 Dhizuku 应用需要一个“设备所有者”。Daphne 内置 Dhizuku 服务端，不用再装 Dhizuku：

1. 先启动 Daphne 服务。
2. **设置设备所有者前，需要先删除手机上的所有账户**（小米账户、Google 账户、华为账号、应用分身/多用户等），否则系统会拒绝。
3. 在「授权」页的 Dhizuku 卡片点「立即激活」（相当于执行 `dpm set-device-owner moe.shizuku.privileged.api/...`）。成功后可以重新登录账户。
4. Dhizuku 应用第一次连接时会弹窗，点「允许」即可。不再需要时可点「移除设备所有者」。

**Dhizuku 守护（1.0.2，默认开启）**：Daphne 是设备所有者时会常驻一条低优先级通知「Dhizuku 守护」，防止 Daphne 被划掉后台/冻结后，已授权的 Dhizuku 应用失去权限；同时把 Daphne 设为禁止强停、加入电池白名单（服务运行时）。可在 Dhizuku 卡片「详情」里关闭，或在系统通知设置里把该渠道折叠。

## 设备管理（增强 → 设备管理）

直接使用 Daphne 自己的设备所有者权限，不需要再装 OwnDroid：应用隐藏/挂起/禁止卸载/禁止强停/权限/清数据/静默卸载，静默安装 APK/APKS/XAPK，约 50 项用户限制，系统选项（相机、截屏、状态栏、自动时间、USB 数据、重启…），锁屏策略，始终开启的 VPN 与私人 DNS，锁定默认安装器/桌面，权限委派。功能移植自 OwnDroid 与 InstallerX Revived（GPL-3.0）。
注意：「禁止调试功能」「关闭 USB 调试」会让通过 ADB 启动的 Daphne 服务立刻停止。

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
3. 完成后自动保存到 `Download/FPA/FPA_Patch_<应用>_<版本>.apk`；点「安装」（Daphne 服务在运行时或 Daphne 是设备所有者时静默安装；签名不同会提示先卸载原应用——**会清除该应用数据**）。
4. 在列表里点这个应用 →「<应用名>作用域」，打开需要的模块，必要时点「选择 API 版本」指定「使用 API」，再点「重启应用」生效。作用域页还有「安装到其他用户」（分身/多用户）和「Dexopt」。
5. 新式模块（libxposed）自己的设置页会收到 Daphne 推送的 Xposed 服务，显示“已激活”，可以申请作用域、保存远程配置。

说明：
- 作用域由 Daphne 服务写到 `Android/media/<包名>/`，被 Patch 的应用自己就能读到，所以 **Daphne 不需要常驻后台**，也不需要“所有文件访问”权限。服务没运行时修改会先保存，服务启动后自动写入。原来用 FPA 设置过的作用域会被自动导入。
- 被 Patch 的应用启动时会校验手机上装的是**这个签名的 Daphne**；如果卸载了 Daphne 或换成别的签名，被 Patch 的应用会无法启动。
- FPAAppSign / LSPatchSign 的私钥是公开的，任何人都能用它签发“更新”；需要私有更新身份时在「签名管理」导入自己的 jks / p12 / bks。
- 对已经被 FPA / LSPatch / NPatch / OPatch 打过的包，会先取出里面的原始 APK 再重新 Patch。

## Root 与 SU（增强 → Root 与 SU，1.0.4）

- **SU 桥**：部署 `/data/local/tmp/daphne/bin/su`，由 Daphne 服务执行命令（root 启动 = 真 root，adb 启动 = shell）。应用需要在 Daphne 授权；可打开「未授权应用调用 su 时弹出授权」。
- **按应用 Root 策略**：Root（默认）/ Shell（该应用启动的进程降为 uid 2000，Binder 调用不变）/ 拒绝 / 隐藏（不发送服务 Binder）。
- **命令审计日志**：记录应用通过服务启动的每个进程，服务重启后清空。

## 实时面具（模块 → 实时面具，1.0.4，实验）

适合“手机自带 root 能让 Daphne 以 root 运行，但装不了 Magisk”的情况。按 Magisk 官方 `scripts/avd_setup.sh` 的流程，不修补 boot 临时启动官方 Magisk，然后在 Magisk 应用里装模块。

1. 用 root 启动 Daphne，打开「模块 → 实时面具」，看检测结果（uid 0、挂载命名空间、SELinux/策略热加载、linker、ABI）。
2. 选择官方 Magisk APK，或点「下载最新版」（从 GitHub topjohnwu/Magisk 下载，Daphne 不内置 Magisk）。
3. 点「测试策略加载」，通过后点「启动 Magisk」：屏幕会黑一下，框架软重启，之后打开 Magisk 应用管理模块。
4. 可选「开机自动启动」（每次开机多一次软重启）。

注意：**不持久**，重启手机即恢复原状（这也是关闭方法）；需要真正的 root 并且能热加载 SELinux 策略，很多厂商自带 su 做不到；不向 boot/system 写任何东西，变砖风险低。不要在 Magisk 应用里点“安装/修补/附加设置”。**此功能未经真机测试。** 参考：Magisk avd_setup.sh、SnuSnuRoot（voidnullvalue）。

## 旁路供电 / 充电上限

这类功能依赖厂商内核节点，**大多数机型需要以 Root 方式启动 Daphne** 才能写入；adb 身份通常只能读取。Daphne 只会显示本机真实存在且写入成功的选项，否则显示“本机不支持”。没有 Root 时，充电上限可退回“软件守护”方式（充到设定值暂停，回落 5% 后恢复），前提是本机有可写的充电开关。

## 已知限制

- 尚未移植：ShizukuPlus 的 Plus API、Hail 的“锁屏自动冻结”、Android 17 QPR 的 MANAGE_DEBUGGING 兜底。
- 免 Root Xposed：FPA 的「日志查看」「注入 MT 文件提供器」「stubloader 并入原 dex」「自定义版本号」未移植；模块仓库不接入。
- 1.0.1–1.0.4 新增与修复的部分（工作模式、Dhizuku 守护、设备管理、FPA 模块页与 Xposed 服务推送、API 范围、私人 DNS/网络模式磁贴、SU 桥/Root 策略、实时面具）在构建环境里没有真机测试，如遇问题请到 Issues 反馈。

## 致谢

RikkaApps/Shizuku、Shizuku-Next、Magisk、Sui、SnuSnuRoot、FPA（HiCore / QTool）、LSPlant、Pine、Stellar / Stellar-API、Dhizuku / Dhizuku-API、OwnDroid、InstallerX Revived、ShizukuPlus、ShizukuX、Hail、HSSkyBoy、Cinnazuku、GentleClash、wess09、asrtroh 等项目。详见 `NOTICE`。

# 更新日志

## 1.0.4（2026-12-26，versionCode 14104，`1.0.4-daphne`）

> 与 1.0.1–1.0.3 同一把发布密钥签名，可直接覆盖升级。

### 修复
- 修复：服务明明在运行，却到处提示「Daphne 服务未运行，请先在首页启动服务」（Dhizuku 立即激活、保活策略、充电/帧率、FPA 作用域等全部受影响）。原因是等待特权命令结束时用了 `Process.waitFor(超时)`，远程进程在运行中会抛出另一种异常，导致每条命令都立刻失败；改用 Shizuku 的 `waitForTimeout`。
- Dhizuku「立即激活」改用 Dhizuku 同款方式：临时把 user_setup_complete 设为 0，直接调用 setActiveAdmin / setDeviceOwner，再恢复。一般不需要先退出账户。失败时退回 `dpm set-device-owner`，并显示原因。
- 修复缓存越用越大（几天能到 800 MB+）：FPA 每次打包都把目标 App 的 APK、分包、签名分包、补丁产物留在缓存里。现在离开进度页、选择新的 App、以及每次启动 Daphne 时自动清理（成品已在 Download/FPA）。

### 新增：Shizuku-Next 上游（v14.0.47 之后，至 4317c56）
- **按应用的 API 范围**（授权页长按应用 →「API 范围」）：Shell/进程/用户服务、包管理、活动与进程管理、AppOps 与权限、系统设置可以分别对单个应用关闭，由服务端强制执行；可选「保留 Shell 命令」（上游 baab580、4317c56，思路来自 ShizukuPlus）。上游对 Shizuku-API 子模块的改动没有公开，服务端钩子由 Daphne 自己在 `api/server-shared` 里实现。
- **私人 DNS 配置档 + 快捷设置磁贴**（工具箱 →「私人 DNS」）：保存多个 DoT 主机、预设、导入导出，磁贴一键切换，长按磁贴弹出选择器（上游 c9e07a2、81b1687、3cd34d0）。
- **网络模式磁贴与页面**（工具箱 →「网络模式」）：磁贴在 5G/4G/3G 等模式间循环，可选 SIM 卡（上游 d3ec596，基于 NetToggle）。
- **设备管理新增（上游「Dhizuku Labs」中适合 Daphne 的部分）**：批量挂起应用（多选一次挂起/取消挂起，系统界面、设置、电话、权限控制器等关键应用自动排除）；首页直接开关「禁止截屏」「禁止 USB 文件传输」（上游 6b52b7a、4557f36，移植自 ShizukuPlus）。
- 未移植：上游把 Dhizuku 改成“Shizuku 本身做设备所有者”的整套新实现（0cf40b0 起约 30 个提交）——Daphne 早已内置自己的 Dhizuku 服务端和设备管理页，两套会冲突，只取了上面的功能点；更新对话框、首页启动卡片改版等 UI 提交也未合入。

### 新增：Root 模式（服务以 uid 0 运行时）
- **增强 → Root 与 SU**（新页面）：
  - **SU 桥**：在 `/data/local/tmp/daphne/bin/su` 部署一个由 Daphne 服务提供的 su（root 启动时就是真 root），可填到支持自定义 su 路径的应用里。可选「未授权应用调用 su 时弹出授权」（弹出 Daphne 的授权对话框）、「优先使用系统自带 su」（默认关闭，所有调用都经过 Daphne 授权与审计）。思路来自 ShizukuPlus / ShizukuX（Apache-2.0）。
  - **按应用的 Root 策略**（思路来自 Sui，GPL-3.0）：每个应用（按 UID）可设 Root（默认）/ Shell（它启动的进程降为 uid 2000 执行）/ 拒绝 / 隐藏（不再发送服务 Binder）。
  - **命令审计日志**：应用通过服务启动的每个进程（su 桥、rish、newProcess）都会记录时间、应用、命令。
  - 服务不是 root 时页面会说明哪些功能不可用。

### 新增：实时 Magisk（模块 → 实时面具）
- 给“自带 root 能让 Daphne 以 root 运行、但装不了 Magisk”的手机：按 Magisk 官方 `scripts/avd_setup.sh` 的流程，**不修补 boot** 临时启动官方 Magisk，然后在 Magisk 应用里管理模块。
- 先显示检测面板（是否 uid 0、是否全局挂载命名空间、SELinux 状态与能否用 `magiskpolicy --live` 热加载策略、/system/bin/linker、ABI、magiskd 是否在运行）。
- 选择官方 Magisk APK，或确认后由 Daphne 从 GitHub topjohnwu/Magisk 下载最新正式版；Daphne 不内置 Magisk。
- 「启动 Magisk」：停止框架 → tmpfs 作为 MAGISKTMP → 热加载 sepolicy → `magisk --post-fs-data` → 启动框架 → `--service` → `--boot-complete`，并安装 Magisk 应用。启动前会先测试策略能否加载，不能加载就什么都不改。
- 可选「开机自动启动」：Daphne 的 root 服务开机自启后运行一次（每次开机多一次软重启，每次开机最多尝试一次）。
- **不持久**（重启即恢复，这也是关闭方法），需要真正的 root 和策略加载权限；不向 boot/system 写任何东西。参考了 SnuSnuRoot（voidnullvalue）。**此功能没有在真机上测试过。**

## 1.0.3（2026-12-22）

- 修复 FPA「生成目标 APK」失败（Failed to generate v1 signature / Failed to encode signature block）：签名库 apksig 的 ASN.1 编码靠反射读注解，发布版混淆把它改坏了；现在整包保留 apksig、BouncyCastle、ARSCLib。

## 1.0.2（versionCode 14102，`1.0.2-daphne`）

> 与 1.0.1 同一把发布密钥签名，可直接覆盖升级。

### 修复
- **Dhizuku 划掉后台约 1 分钟就失效**（Android 12+ 的缓存进程冻结 / 厂商清理会让 Daphne 进程里的 Dhizuku Binder 失效，授权记录还在但调用全失败）：新增 **Dhizuku 守护**（默认开启，「授权 → Dhizuku → 详情」可关）——
  - Daphne 是设备/资料所有者时常驻一个低优先级前台服务（通知渠道「Dhizuku 守护」，`specialUse` 类型），在打开应用、开机（含首次解锁前 `LOCKED_BOOT_COMPLETED`）、应用更新、成为设备所有者以及每次有 Dhizuku 应用连接时自动启动；与 Dhizuku 原版的 DaemonService 做法相同。
  - 作为设备所有者把 Daphne 加入 `setUserControlDisabledPackages`（Android 11+：禁止强停/清数据，并免受待机限制）；Daphne 服务运行时再执行 `cmd deviceidle whitelist +包名`、`cmd appops set 包名 RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND allow`、`am set-standby-bucket 包名 active`。可在详情里点「立即应用保活策略」查看每一步结果。
  - 新版 Dhizuku-API 客户端在 Binder 断开后会自己重新连接（Provider 会冷启动 Daphne 并直接给出 Binder）；老版本客户端没有重连逻辑，只能靠守护避免断开。
- **FPA 打包卡在「修改 Manifest」**（`Invalid parser class list … rikka.shizuku.Ku has no zero argument constructor`）：发布版的 R8 把 ARSCLib 自带的那份 `org.xmlpull.v1` 改名打包，`XmlPullParserFactory` 用的是改了名的副本。现在 AXML 编码直接用系统的 `android.util.Xml.newPullParser()`，并为 `org.xmlpull.v1.**`、`fun.fpa.**`（含泛型签名 `Signature` 属性，AXML 块按泛型父类反射创建）等加了 keep 规则。已在沙箱里用**发布版 dex 里的打包器代码**对真实 APK 跑通整个打包流程（见下文「测试」）。
- **作用域页提示「写入作用域失败：请先启动 Daphne 服务」而服务明明在运行**：根因是 1.0.1 发布版里 R8 删掉了 `Shizuku.newProcess`（Daphne 通过反射调用它执行特权命令），于是**所有**从 App 进程发出的 shell 命令都失败——作用域写入、静默安装、冻结（Shizuku 模式）、充电节点等都受影响。已加 keep 规则并在构建映射里确认保留。另外：服务没运行时作用域会先保存，服务一启动就自动写入（不再报错）；有“所有文件访问”权限时也可直接写。

### 新增
- **增强 → 设备管理**（需要 Daphne 是设备所有者，直接用它分享给 Dhizuku 的那份权限；功能移植自 OwnDroid / InstallerX Revived，GPL-3.0）：
  - 应用管理：隐藏、挂起、禁止卸载、禁止用户强停/清数据、禁止计量网络、运行时权限（默认/允许/拒绝）、清除数据、静默卸载、启用系统应用；支持拼音搜索、显示系统应用。
  - 静默安装 APK / APKS / XAPK（设备所有者安装无需确认）。
  - 用户限制：约 50 项（WLAN、蓝牙、USB、安装/卸载、恢复出厂、调试功能等），会断开 ADB 的项目有二次确认。
  - 系统选项：禁用相机、禁止截屏、禁用状态栏、自动时间/时区、全局静音、USB 数据信号、充电常亮、USB 调试、位置、立即锁屏、重启。
  - 锁屏与密码策略：锁屏功能禁用（相机/通知/指纹/人脸/Smart Lock/小部件）、最长自动锁定时间、锁屏信息、策略提示语。
  - 网络：始终开启的 VPN（可锁定模式）、全局私人 DNS。
  - 锁定默认应用：把默认安装器 / 桌面固定为指定应用（InstallerX Revived 的做法）。
  - 权限委派：把「隐藏/挂起应用」「授予权限」「证书」等单项设备所有者能力交给其他应用。
- **模块 → Xposed（FPA）对齐原版**：
  - **Xposed 服务推送**：向现代模块（libxposed API 100+）推送 `IXposedService`，模块自己的设置页可显示“框架已激活”、读取/申请作用域、使用远程偏好和远程文件（移植自 FPA 的 ModuleXposedServiceSupport；数据与作用域页、补丁应用读到的是同一份）。打开模块页、服务启动、模块界面打开时自动推送。
  - 打包成功后自动保存到 **`Download/FPA/FPA_Patch_<应用>_<版本>.apk`**（与 FPA 相同的位置和命名）。
  - 作用域页新增「重启应用」（切换模块后立即生效）、「安装到其他用户」（分身/多用户，`pm install-existing`）、「Dexopt」。
  - 首次打开某个应用的作用域时，若该应用已有 FPA 原版写的作用域文件，会自动导入。
  - Daphne 是设备所有者时，没有 Shizuku 服务也能静默安装补丁包。

### 测试
- 沙箱里把发布版 `classes.dex`（R8 处理后的代码）转成 jar，在 JVM 上直接调用其中 FPA 打包器的「修改 Manifest」阶段（`AppPatchHandler.patchAXML` → AXML 解码 → DOM 修改 → AXML 编码），对两个真实 APK（Shizuku-Next 14.0.47、FPA 3.8）都成功；把结果放回 APK 后 `aapt2` 能正常解析，`appComponentFactory=fpa.AppEntry`、`<queries>` 含 `moe.shizuku.privileged.api`。整条打包流程（生成目标 APK、重签名）在 JVM 上被 dex 反向转换工具对 R8 优化代码的翻译错误挡住（与 Android 运行无关），未能在沙箱内跑完。测试脚本在 `scripts/fpa-e2e/`。
- 顺带修复 FPA AXML 编码器把“看起来像数字”的字符串改成数字类型的问题（如 `versionName="5.10"` 变成 5.1、`<meta-data android:value="123456">` 用 `getString()` 读到 null）：解码时给这类字符串加显式字符串标记；两个测试 APK 的 Manifest 解码→编码后与原文件内容逐项一致。
- 以上新功能均**未在真机上测试**。

## 1.0.1（versionCode 14101，`1.0.1-daphne`）

> **从这一版起安装包已签名**（Daphne 自己的发布密钥，证书 SHA-256 见 README / Release 说明）。
> 1.0.0 是未签名包、由各人自行签名，签名不同，**请先卸载 1.0.0 再安装 1.0.1**。
> 卸载会清掉授权列表；Dhizuku 设备所有者会随卸载一起解除，装好后需要重新激活。

### 修复
- **去掉所有第三方打赏入口**：首页「请我喝杯咖啡」卡片、设置里的「请我喝杯咖啡」、所有语言的相关文字和 buymeacoffee 链接、仓库的 FUNDING.yml 都已删除。
- **检查更新 / 应用内链接改为本仓库**：检查更新读取 `ZW-SYS/Daphne` 的 Releases，正确比较 `v1.0.1` 这类标签与 `1.0.1-daphne` 版本号，有新版时提示并下载其中的 APK（优先已签名包，有 GitHub 摘要时校验 SHA-256）；没有附件时打开发布页。「报告问题」里的发布页 / Issues 链接也改为本仓库。
- **冻结后状态不刷新**：点冻结/解冻后列表立刻显示新状态，命令完成后再向系统读取该应用的真实状态；每一项有单独的进度圈；失败时底部提示原因；从别的应用回到 Daphne 时自动刷新。（1.0.0 读的是本进程缓存的包信息，所以看起来没变。）
- **Dhizuku 杀后台后权限丢失**：原因是 Dhizuku 客户端在 Daphne 进程被杀后第一次连接时，Provider 会在 Application 初始化完成之前被调用，旧的授权存储依赖尚未初始化的全局 Context，于是每次检查都失败、表现为“没授权”。现在授权保存在设备加密前即可读取的存储里，按「uid + 包名 + 签名证书」记录，不依赖界面或全局状态，Daphne 被杀后客户端调用会冷启动 Provider 并直接从保存的授权提供 Binder；客户端重新请求授权时也能正确识别发起方。退出/杀后台不会清除设备所有者（只有点「移除设备所有者」才会）。1.0.0 的授权会自动迁移。

### 新增
- **冻结「工作模式」（Hail 同款）**：空闲；Daphne（Shizuku）- 强行停止 / 停用 / 隐藏 / 暂停；Root - 强行停止 / 停用 / 隐藏 / 暂停；Dhizuku - 隐藏 / 暂停；设备所有者 - 隐藏 / 暂停；炼妖壶 / Insular - 隐藏 / 暂停；系统应用 - 强行停止 / 停用。当前不可用的模式会变灰并写明原因；冻结按所选模式执行，解冻会自动用可用的方式撤销任何一种冻结。
- **模块 → Xposed（免 Root）= FPA**：集成 FPA（HiCore / QTool 公开的源码）——
  - 列出已 Patch 的应用（「抖音(LSPlant,381)」样式：名称、版本、包名）；右下角「签名管理」「导出」「+（选择已安装的应用 / 选择 Apk 文件，支持 .apks/.xapk）」，搜索支持中文、拼音、首字母、包名。
  - Patch 配置：过签方案 none / seccomp / hook / mix(实验性)；Hook 核心 LSPlant / Pine；重打包签名 FPAAppSign（默认）/ LSPatchSign / 自己导入的密钥；预置官方 APK（可选）；「在主进程启用动态加载模式」；开始 Patch。
  - 进度页：准备原始 APK / 修改 Manifest / 读取签名信息 / 生成目标 APK（有 split 时还有「签名 split APK」），完成后可「复制到 Download」（保存为 `Download/Daphne/<应用>_<版本>_Patch_<时间>.apk`）或「安装」。
  - 只打包应用本身，不把模块打进去（本地模式）；原始 APK 被嵌入补丁包，之后原文件删掉也不影响；对已被 FPA / LSPatch / NPatch / OPatch 打过的包会先提取原始 APK 再打。
  - 通过 Daphne 的特权服务静默安装；签名不一致时提示先卸载原应用再安装；服务没运行时交给系统安装器。
  - 点已 Patch 的应用进入「<应用名>作用域」：列出已安装的 Xposed 模块（名称、版本、支持的 API、描述、开关），可单独指定「使用 API」；切换模块不需要重新 Patch，重启该应用即可。作用域写在目标应用自己能读的 `Android/media/<包名>/` 下（通过 Daphne 服务写入，不需要“所有文件访问”权限），Daphne 不用常驻后台。支持旧版 Xposed API 与 libxposed 100 / 101 / 102。

### 其他
- 安装包改为签名发布（v1 + v2 + v3），同时保留一份未签名的 zipalign 包。
- FPA 运行时（core / LSPlant / Pine / API 包装层）由本仓库按 FPA 源码重新编译，核心库内校验的管理器换成 Daphne（包名 `moe.shizuku.privileged.api` + Daphne 发布证书）。

## 1.0.0（versionCode 14100）
- 首个版本：Shizuku-Next 14.0.47 底座 + Stellar API 兼容层 + 内置 Dhizuku 服务端 + Hail 式冻结 + 硬件增强工具。

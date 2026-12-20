# Daphne 1.0.0

Daphne 是一个融合版 Shizuku：以 Shizuku-Next 为底座，同时兼容 **Shizuku API** 和 **Stellar API**，内置 **Dhizuku（设备所有者）服务端**、Hail 式**应用冻结**、以及充电/帧率等**硬件增强**工具。包名仍是 `moe.shizuku.privileged.api`，原有的 Shizuku 应用无需改动即可使用。

> 版本：1.0.0-daphne　|　安装包：`Daphne-1.0.0-unsigned-aligned.apk`（**未签名**，已 zipalign）

## 安装前必读

1. **先卸载其他 Shizuku 版本**（官方 Shizuku、Shizuku-Next、ShizukuPlus、Stellar 等）。Daphne 与它们包名相同、签名不同，不卸载无法覆盖安装。卸载后建议**重启一次手机**，把旧版残留的服务进程清掉。
2. 安装包**没有签名**，需要先自己签名再安装，例如：
   ```
   apksigner sign --ks 你的密钥.jks Daphne-1.0.0-unsigned-aligned.apk
   adb install Daphne-1.0.0-unsigned-aligned.apk
   ```
   以后升级请一直用同一个密钥签名。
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
| 冻结 | 停用 / 隐藏 / 暂停三种冻结方式，冻结列表、一键冻结/解冻；搜索支持中文、包名、全拼、首字母（如 `wx` 找微信） |
| 增强 | 旁路供电、充电上限、游戏自动满血、帧率悬浮窗、户外高亮、无线调试向导、服务医生、SU 兼容桥；「工具箱」= Shizuku-Next 的实验室功能 |
| 模块 | ADB 模块；「Xposed（免 Root）」目前只是占位，尚未实现 |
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

## 旁路供电 / 充电上限

这类功能依赖厂商内核节点，**大多数机型需要以 Root 方式启动 Daphne** 才能写入；adb 身份通常只能读取。Daphne 只会显示本机真实存在且写入成功的选项，否则显示“本机不支持”。没有 Root 时，充电上限可退回“软件守护”方式（充到设定值暂停，回落 5% 后恢复），前提是本机有可写的充电开关。

## 已知限制

- 尚未移植：ShizukuPlus 的 Plus API、Hail 的“锁屏自动冻结”、Android 17 QPR 的 MANAGE_DEBUGGING 兜底。
- 「Xposed（免 Root）」模块页为占位，计划集成 NPatch。
- 本版本在构建环境中没有真机测试，Stellar / Dhizuku / 冻结 / 增强功能如遇问题请反馈。

## 致谢

RikkaApps/Shizuku、Shizuku-Next、Stellar / Stellar-API、Dhizuku / Dhizuku-API、ShizukuPlus、ShizukuX、Hail、HSSkyBoy、Cinnazuku、GentleClash、wess09、asrtroh 等项目。详见 `NOTICE`。

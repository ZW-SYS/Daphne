# FPA 打包器沙箱测试

把发布版 APK 的 classes.dex 用 dex2jar 转成 `apk/classes-d2j.jar` 后，用 `manifest-test.sh <src.apk>` 在 JVM 上跑「修改 Manifest」阶段并用 aapt2 校验。`stubs/` 为最小 Android API 桩，`fixer/` 修正 dex2jar 输出的接口问题。jar 依赖不入库。

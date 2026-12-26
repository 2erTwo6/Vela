# Vela 开发与验证

- 先看 `git status --short`，保留已有改动。按符号搜索 `app/src/main/java/com/vela/browser/`，工程索引见 README。无需遍历 SDK、构建目录或整份过滤规则。
- 单模块，仅启用 release。纯文档改动检查 diff 即可。Kotlin 迭代用 `tools/vela compile`，仅需安装包时用 `tools/vela apk`。最终需要构建与 lint 时直接跑一次 `tools/vela check`，无需先依次跑前两项。检查退出码，避免用管道掩盖失败。
- 脚本优先使用 README 中的本地工具链、离线缓存和 Gradle 配置缓存。首次缺依赖时按 README 联网准备。APK 位于 `app/build/outputs/apk/release/app-release.apk`。

## 验证范围

- 默认只做代码审查和按需编译、构建、lint 或本地单元测试。涉及 WebView、Cookie、生命周期或手势的改动也遵循此规则。
- 除非用户明确要求，否则不做 UI 或设备验证，不调用 ADB、不安装或启动应用、不抓取界面树或截图。代码检查通过后即可结束，不声称已验证设备行为。

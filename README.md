# Vela

轻量 Android 浏览器，使用 Kotlin 与系统 WebView 构建，单模块工程，仅使用 ZXing Core 做二维码编解码。

## 功能

- 多标签浏览、无痕模式、标签预览与底栏手势切换
- 地址栏搜索建议、页内查找、阅读模式、网页源码查看
- 书签、历史记录、下载管理与数据导入导出
- 每站点配置：JavaScript、图片、UA、电脑模式、布局缩放、字体大小、权限与重定向
- 广告拦截与自定义过滤规则订阅
- 用户脚本管理、编辑与 `GM_*` 接口支持
- 主页样式定制：Logo、搜索框、背景、收藏与自定义 CSS
- 夜间模式、隐私开关、安全设置、启动页与返回手势适配
- 语音朗读、视频手势、键盘快捷键与快捷菜单定制
- 二维码扫描（相机 / 相册 / 长按图片识别）与链接二维码生成

## 多线程下载

在网页下载确认窗口或「下载 → 新建」中，点「下载线程数」从列表中选择 8、16、32、48 或 64 线程（默认 8）。重新下载时沿用该任务的线程数。

多线程下载会检查服务器的分段响应，不支持分段或分段校验失败时自动改用单连接。若应用进程被终止，可在下载列表中点击失败的任务重新下载。

### 从其他应用下载

在其他应用中分享 HTTP/HTTPS 文件直链，选择「用 Vela 下载」。确认文件名、来源域名和线程数后点「下载」，即可返回原应用，在 Vela 的「下载」中查看进度。首次使用会先显示使用协议。外部下载不会附带浏览器的 Cookie 或来源页，需登录的链接可能无法下载。

其他应用可通过以下方式打开下载确认框：

- 使用 `ACTION_SEND` 分享 `text/plain`，Vela 读取 `Intent.EXTRA_TEXT` 中的第一个 HTTP/HTTPS 链接。
- 使用 `ACTION_VIEW`，通过 `setDataAndType` 同时指定 HTTP/HTTPS 链接和文件 MIME 类型。普通不带类型的网页链接仍由浏览器打开。
- 直接调用 Vela 时可使用以下 Kotlin 代码，无需提供文件类型。

```kotlin
val download = Intent("com.vela.browser.action.DOWNLOAD", Uri.parse(url))
    .setPackage("com.vela.browser")
startActivity(download)
```

## 布局缩放

打开网页后，点「菜单 → 工具箱 → 布局缩放」，在居中对话框中点百分比输入 50～200 的整数，或点 −、+ 每次调整 5 个百分点。网页会实时预览有效的缩放比例。点「恢复默认」可重置为 100%。调整比例后，点「还原」可恢复打开对话框时的比例，之后仍可继续调整。点「确定」、点对话框外的空白处或返回关闭对话框，都会保存最后一次有效的预览比例。缩放比例按域名保存，带 www 和不带 www 的地址共用设置，其他子域名分别保存。布局缩放通过调整页面视口实现，需要该网站启用 JavaScript；若当前网站关闭了 JavaScript，点击布局缩放时会提示并可直接为当前网站开启。

## 网页翻译

在菜单或工具箱中点击「翻译」，默认在原位置用译文替换原文。点击「原文」即可停止翻译并恢复原文。在「设置 → 通用 → 网页翻译 → 翻译模式」中可选「双语对照」，下次翻译时会在原段落下方显示译文。默认使用微软翻译，目标语言跟随系统。

在「设置 → 通用 → 网页翻译」切换到 OpenAI 兼容接口，填写 API 地址（如 `https://api.openai.com/v1`）、密钥和模型 ID。使用 Chat Completions，模型需要能按要求返回 JSON 字符串数组。仅本机回环地址允许 HTTP。修改地址会清除原密钥。

翻译需要网页启用 JavaScript。每次只处理点击时主文档中最多 500 个文本片段、约 6 万字符，跳过表单、可编辑区和代码块。无痕模式下主动翻译也会把文字发送至所选服务。密钥保存在应用私有偏好设置中，不随数据导出。

## 环境要求

- JDK 17 或更高版本
- Android SDK Platform 37
- Android Build Tools 37.0.0
- Gradle Wrapper

工程内 `.toolchain/` 可放置本地 JDK、Android SDK 与 Gradle 缓存；该目录不纳入版本管理。

```bash
mkdir -p .toolchain/home .toolchain/xdg/data .toolchain/xdg/config .toolchain/xdg/cache .toolchain/android-home
export HOME=$PWD/.toolchain/home
export XDG_DATA_HOME=$PWD/.toolchain/xdg/data
export XDG_CONFIG_HOME=$PWD/.toolchain/xdg/config
export XDG_CACHE_HOME=$PWD/.toolchain/xdg/cache
export JAVA_HOME=$PWD/.toolchain/jdk
export ANDROID_HOME=$PWD/.toolchain/android-sdk
export GRADLE_USER_HOME=$PWD/.toolchain/gradle-home
export ANDROID_USER_HOME=$PWD/.toolchain/android-home
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/37.0.0:$PATH

./gradlew assembleRelease --offline
./gradlew lintRelease --offline
```

也可以直接联网运行 `./gradlew assembleRelease`。APK 输出在 `app/build/outputs/apk/release/app-release.apk`。

## 签名

`signing/vela-release.p12` 与 `local.properties` 不纳入版本管理。本地生成签名密钥：

```bash
keytool -genkeypair -keystore signing/vela-release.p12 -storetype PKCS12 -alias vela \
  -keyalg RSA -keysize 2048 -validity 10000 -storepass '<PASSWORD>' -keypass '<PASSWORD>' \
  -dname "CN=Vela, O=Vela, C=CN"
printf 'releasePassword=%s\n' '<PASSWORD>' > local.properties
```

## 安装

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -n com.vela.browser/.MainActivity

# 打开外部链接
adb shell am start -a android.intent.action.VIEW -d 'https://example.com/' com.vela.browser
```

- 应用 ID：`com.vela.browser`
- 版本：`1.0.0`（1）
- minSdk：27
- targetSdk：37
- 内部协议：`vela://`

## 使用提示

- 首次启动显示欢迎与条款页面，同意后进入主页。
- 主页收藏可通过菜单中的「添加主页收藏」或书签编辑页添加。
- 用户脚本入口：设置 → 脚本 → 管理用户脚本，也可访问 `vela://scripts`。
- 广告规则订阅：设置 → 广告拦截 → 规则订阅。
- 应用主题：设置 → 通用 → 夜间模式 → 应用主题。
- 主页样式：设置 → 定制 → 主页样式，可实时预览并支持自定义 CSS。

## 工程结构

```text
.
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/                主页 CSS、Logo、条款与过滤规则
│       ├── java/com/vela/browser/
│       │   ├── MainActivity.kt    浏览器主界面与生命周期协调
│       │   ├── tabs/
│       │   │   ├── BrowserTab.kt  单页 WebView 与页面回调
│       │   │   ├── TabHistory.kt  标签记录、历史项与按需恢复
│       │   │   ├── HistoryPolicy.kt 历史实例释放与会话保存范围
│       │   │   ├── TabManager.kt  标签集合、选择与关闭
│       │   │   └── TabSessionStore.kt 标签会话持久化
│       │   ├── privacy/
│       │   │   ├── PrivacyPolicy.kt 权限、站点信息与数据清理
│       │   │   └── IncognitoManager.kt 隐身模式切换
│       │   ├── navigation/
│       │   │   ├── UrlResolver.kt 地址解析与内部协议路由
│       │   │   └── SuggestionController.kt 地址栏输入与搜索建议
│       │   ├── download/
│       │   │   ├── DownloadActivity.kt、ExternalDownload.kt 外部下载入口与链接解析
│       │   │   ├── DownloadController.kt、ThreadSelector.kt 下载窗口与网页保存
│       │   │   └── DownloadService.kt、DownloadTask.kt、RangeDownload.kt 分段下载与文件保存
│       │   ├── qr/
│       │   │   ├── QrCode.kt      二维码编解码
│       │   │   ├── QrScanActivity.kt 扫码界面
│       │   │   └── QrController.kt 扫码与二维码弹窗流程
│       │   ├── ui/
│       │   │   ├── BottomBar.kt   底栏与手势标签预览
│       │   │   ├── BrowserMenu.kt 主菜单、工具箱与长按菜单
│       │   │   └── TabSwitcher.kt 标签切换器与标签操作
│       │   ├── HomeView.kt        主页 WebView
│       │   ├── HomePage.kt        主页 HTML/CSS 生成
│       │   ├── UiCore.kt          通用 UI 组件、弹层、工具栏与动画
│       │   ├── UiKit.kt           主题兼容与布局辅助
│       │   ├── SettingsActivity.kt / SettingsScreens.kt
│       │   ├── LibraryActivity.kt / LibraryRows.kt
│       │   ├── BookmarkDialogs.kt
│       │   ├── ScriptsActivity.kt / Userscripts.kt / PageScripts.kt
│       │   ├── SiteConfigActivity.kt / SiteSettingsActivity.kt / SiteInfo.kt
│       │   ├── HomeStyleActivity.kt / HomeStyleCss.kt / HomeStyleStore.kt
│       │   ├── GestureSettingsUi.kt / GestureSettingsStore.kt
│       │   ├── VideoGestures.kt / WebSwipeGesture.kt
│       │   ├── KeyboardShortcuts.kt / Motion.kt
│       │   ├── MenuCustomize.kt / MenuConfigStore.kt
│       │   ├── Theme.kt / WelcomeActivity.kt
│       │   ├── Tts.kt / Userscripts.kt / Translation.kt
│       │   └── data/              VelaDatabase、Library、DownloadStore、Prefs、AdBlocker 等
│       └── res/                   drawable、anim、mipmap、values
├── build.gradle.kts
├── settings.gradle.kts
└── README.md
```

当前包含 62 个 Kotlin 文件、约 2.0 万行 Kotlin 代码、155 个 drawable 与 6 个动画资源。

## 说明

- 首次安装时书签、历史和下载列表为空。
- 书签、文件夹、主页收藏、浏览历史和下载记录存储在本地 SQLite 数据库 `vela.db`。升级后首次打开数据库时自动迁移旧数据，提交成功后清理对应的旧偏好项。标签页会话和设置沿用原有存储方式。
- 设置与浏览数据默认保存在应用私有目录，卸载或清除应用数据后移除。
- 广告过滤规则支持 Adblock Plus 语法及远程订阅。
- 主页背景图片与自定义 Logo 保存在应用私有目录。

## 许可证

Vela 采用 [GNU GPL v3.0](LICENSE)（GPL-3.0-only）。第三方组件和过滤规则保留各自的许可。

网页翻译基于 [Read Frog 及其贡献者的工作](https://github.com/mengxi-ream/read-frog/tree/942120146517ebf49212548a4f21d89fca3ab81f)（GPL v3）。`assets/translate.js` 简化了 DOM 遍历和段落划分，`Translation.kt` 参照其使用的 `@read-frog/providers` 0.8.1 实现微软翻译请求，并为 Android WebView 实现分批调用和译文恢复。

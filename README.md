# DuLink

面向蓝牙音频固件开发者的 Android 本地调试工具，中文界面，Jetpack Compose 实现。

## 当前进度

当前版本 `0.1.0` 为可构建的工程基线，包含首页、主页/设置切换、Navigation 3 页面导航、OTA 后续版本说明，以及设备发现、BLE、SPP 的明确开发中页面。

蓝牙扫描、GATT、RFCOMM、指令集导入/导出与序列执行尚未实现。界面不使用模拟设备或配对状态冒充真实调试通道。

## 开发环境

| 项目 | 版本 |
| --- | --- |
| Android Gradle Plugin | 9.1.1 |
| Gradle Wrapper | 9.3.1，包含发行包 SHA-256 校验 |
| Kotlin / Compose 编译器 | 2.2.10，使用 AGP 内置 Kotlin |
| Compose BOM | 2026.09.00 |
| Navigation 3 | 1.2.0 |
| compileSdk / targetSdk | 37 |
| minSdk | 26（Android 8.0） |
| JDK | 本机验证使用 Android Studio JBR 21.0.10；字节码目标 17 |

依赖精确版本统一维护于 `gradle/libs.versions.toml`。AGP 与 Gradle 兼容依据：[Android 官方 AGP 9.1 发布说明](https://developer.android.com/build/releases/agp-9-1-0-release-notes)。Navigation 3 1.2.0 与当前 Compose 依赖要求 API 37 和 AGP 9.1 以上。

Android Studio 打开项目根目录，SDK 路径通过 `ANDROID_HOME` 或本机 `local.properties` 提供，不提交个人路径。第一次构建需能访问 Google Maven、Maven Central 和 Gradle 分发服务。

## Windows 构建与检查

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

APK：`app/build/outputs/apk/debug/app-debug.apk`。

安装并启动（设备连接、调试授权及 USB 安装许可需已开启）：

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.dulink.app/com.dulink.app.MainActivity
```

## 结构

单个 `app` 模块，命名空间 `com.dulink`，应用 ID `com.dulink.app`。

- `app`：Activity、应用级依赖装配、Navigation 3。
- `designsystem`：冻结首页的颜色、尺寸、字体与图标。
- `feature/home`：首页及 ViewModel，生命周期感知状态收集。
- `core/model`：端点与链路状态，选中设备和通道 Ready 分开建模。
- `core/data`：应用作用域连接仓库，目前仅发布初始断开状态。

工程基线使用集中式手动依赖装配；当前没有数据库或平台蓝牙实现，后续按实际功能接入 Hilt、Room、DataStore 等，避免增加未使用的构建插件与依赖。

## 验证记录（2026-10-20）

- Debug APK 构建通过。
- 两项通道 Ready 语义单元测试通过，覆盖仅选中/连接中/发现中/失败时不能显示已连接，以及任一调试通道 Ready 时才显示已连接。
- `lintDebug` 通过，报告为 `No issues found`；仅关闭依赖有更新提醒，保留其他 lint 检查与 warnings-as-errors。
- ADB 识别小米 13（2211133C），Android 16 / API 36，设备已授权。
- 真机安装两次被系统以 `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user` 拦截，因此启动、截图、系统栏、大字体、导航交互及真实蓝牙行为均为【待验证】。

首页实现保留冻结视觉 Token；针对综合稿已确认规则修正参考实现中的系统连接语义、等待连接文案和时间增量推进涟漪相位。使用可滚动页面、最小高度和单次系统 Insets 消费以支持小屏/字体缩放；这些适配尚需真机视觉验收。

## 版本管理

`Doc/`、所有 `AGENTS.md`、Gradle/Kotlin 缓存、构建目录、APK、IDE 配置、本机 SDK 路径及签名密钥均已忽略。Gradle Wrapper 的脚本和 JAR 属于可复现构建工具，纳入版本管理。

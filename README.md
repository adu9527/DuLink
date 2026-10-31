# DuLink

DuLink 是一款面向蓝牙音频固件开发者、硬件调试人员的 Android 蓝牙调试工具，将 **BLE GATT 调试、经典蓝牙 SPP 通信、指令集与序列执行、BES OTA 固件升级**整合在一个应用中。

中文界面，本地优先，无需账号，无广告。支持 Android 8.0 及以上版本。

## 功能介绍

### 设备发现与连接

- 分别扫描 BLE 广播设备和附近可发现的经典蓝牙设备，查看名称、MAC 地址及信号强度。
- 支持名称 / MAC 搜索、RSSI 筛选，以及 BLE 原始广播、服务 UUID、厂商数据查看。
- 系统已配对设备独立分组，区分“已配对”和“已连接”状态。
- 首页展示系统当前已连接的经典蓝牙设备，BLE 与 SPP 调试通道分别管理。

### BLE GATT 调试

- 浏览服务、特征值及描述符，查看属性与完整 UUID。
- 根据端点能力执行读取、写入，以及 Notification / Indication 订阅。
- 查看 MTU 和操作结果，以 HEX 或文本观察收发数据。

### SPP 串口终端

- 通过经典蓝牙 RFCOMM 建立串口连接，支持自定义服务 UUID。
- 支持 HEX、ASCII、UTF-8 输入及换行设置。
- 收发消息分向展示，支持筛选、暂停显示、清屏、复制和完整消息查看。
- 可将输入保存为带备注的快捷指令。

### 指令集与自动序列

- 本地管理指令集，支持完整 JSON 导入 / 导出，以及 CSV / JSON 批量指令导入、模板导出。
- 测试模式提供备注指令按钮和收发消息窗口，支持聊天记录导出为 TXT。
- 按步骤执行指令，支持固定延时、等待响应、字节匹配与文本正则匹配。
- 支持超时、重试、暂停、恢复与结束；序列运行期间锁定手动发送。
- 指令集格式与示例见 [`contracts/commandset-v1.schema.json`](contracts/commandset-v1.schema.json) 和 [`contracts/example-commandset.json`](contracts/example-commandset.json)。示例数据需按目标设备协议修改。

### BES OTA 固件升级

- 从“OTA → BES”选择 SPP 或 BLE 通道，再连接设备、选择本地 `.bin` 固件。
- 提供 SPP 2.0 / SPP TOTA 2.0、BLE 2.0 / BLE TOTA 2.0 协议选项。
- 提供固件信息解析、校验、升级进度与预计剩余时间，以及单耳 / 对耳、速度设置。
- 保存匹配设备和固件的续传信息，再次由用户发起升级时协商断点恢复。

OTA 需要设备固件开启对应服务并支持所选协议；不同设备的单耳 / 对耳、TOTA、快速模式及断点续传兼容性仍需实机验证。升级时保持应用前台，完成后重启设备核对固件版本。

### 主题与日志

- 支持跟随系统、浅色、深色主题，保存外观和发送偏好。
- 操作、连接和调试事件以带毫秒时间戳的 UTF-8 TXT 日志保存在本机。
- 日志每片最多 2 MiB，总量最多 100 MiB，超限清理最旧文件；设置页可查看占用、清除日志及复制存储路径。

## 使用说明

1. 打开手机蓝牙，根据提示授予权限：Android 12 及以上使用“附近设备”权限；Android 8–11 扫描还需要位置权限及位置服务。
2. 从首页进入 BLE 或 SPP，选择对应设备并建立调试连接。经典蓝牙设备需处于可发现状态才能被搜索到。
3. BLE 连接后选择 GATT 端点操作；SPP 连接后进入终端收发，也可使用指令集和测试模式。
4. 使用 OTA 时，将固件放入应用存储目录的 `bin/`，在升级页选择与设备对应的协议和固件。

系统配对、系统音频连接与 DuLink 调试通道就绪是独立状态。发现或配对成功不代表设备支持 SPP，只有对应调试通道就绪后才能收发。

应用通常使用以下目录，实际路径可在“设置 → 诊断与日志”中复制：

```text
/storage/emulated/0/Android/data/com.dulink.app/files/
├── bin/    本地 OTA 固件
└── log/    TXT 日志
```

受 Android 存储访问限制，可通过 ADB 传入固件（先启动应用以创建目录）：

```powershell
adb push "firmware.bin" /sdcard/Android/data/com.dulink.app/files/bin/
```

## 开发环境

| 项目 | 要求 / 当前配置 |
| --- | --- |
| Android Studio | 支持 AGP 9.1 的版本，建议使用稳定版 |
| JDK | 推荐 21；当前构建环境为 Android Studio JBR 21.0.10 |
| Android SDK | Android SDK Platform 37、SDK Build-Tools、Platform-Tools |
| 最低运行版本 | Android 8.0（API 26） |
| compileSdk / targetSdk | 37 / 37 |
| Android Gradle Plugin | 9.1.1 |
| Gradle | 9.3.1，使用仓库自带 Wrapper |
| Kotlin / Compose 编译插件 | 2.2.10，使用 AGP 内置 Kotlin |
| Compose BOM | 2026.09.00 |
| Java / Kotlin 字节码目标 | 17 |

使用 Android Studio 打开项目根目录，在 SDK Manager 中安装所需 SDK，并将 Gradle JDK 指向 JDK 21。命令行构建需设置 `JAVA_HOME`；SDK 路径通过 `ANDROID_HOME` 或本机 `local.properties` 中的 `sdk.dir` 提供。

首次构建需要访问 Google Maven、Maven Central、Gradle Plugin Portal 和 Gradle 分发服务。依赖版本集中维护在 `gradle/libs.versions.toml`，无需另外安装系统 Gradle。

## Android 打包与安装

以下命令在项目根目录的 Windows PowerShell 中执行。macOS / Linux 可将 `.\gradlew.bat` 替换为 `./gradlew`。

### Debug APK

```powershell
.\gradlew.bat :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`，使用本机默认 Debug 签名。

连接并授权 Android 设备、开启 USB 调试后安装启动：

```powershell
adb install -r "app/build/outputs/apk/debug/app-debug.apk"
adb shell am start -W -n com.dulink.app/com.dulink.app.MainActivity
```

### Release APK / AAB

```powershell
# Release APK
.\gradlew.bat :app:assembleRelease

# Release Android App Bundle
.\gradlew.bat :app:bundleRelease
```

- APK：`app/build/outputs/apk/release/app-release-unsigned.apk`。
- AAB：`app/build/outputs/bundle/release/app-release.aab`。
- Release 已启用代码混淆和资源收缩，仓库未配置私有签名。发布或安装前，在 Android Studio 使用 **Build → Generate Signed App Bundle or APK**，选择自己的 keystore 生成签名包。
- 覆盖安装需要应用 ID 和签名一致；请妥善保存签名材料。卸载应用会删除其本地数据，重要指令集请先导出。

### 构建检查

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

构建检查不代表真实外设的蓝牙收发或 OTA 兼容性验收。

## 仓库说明

- `app/`：Android 应用源码、资源及测试。
- `contracts/`：指令集 JSON 格式规范与示例。
- `gradle/`、`gradlew`、`gradlew.bat`：可复现构建所需的 Gradle Wrapper。
- `Doc/`：仅保留 `.gitkeep` 占位，本地文档不纳入版本管理。

构建缓存、APK / AAB、IDE 配置、本机 SDK 路径、环境文件和签名材料均通过 `.gitignore` 排除。

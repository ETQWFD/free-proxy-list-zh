# 免费代理列表 · 安卓客户端（中文版）

本目录是 Proxifly 免费代理列表简体中文版的**原生安卓客户端**源码。原项目仅包含代理数据，本客户端由 [ETQWFD](https://github.com/ETQWFD) 编写，沿用 GPL-3.0 许可证，数据来源：Proxifly（https://github.com/proxifly/free-proxy-list）。

## 功能

- 内置完整中文代理数据（13,002 条，离线可用）
- **节点自动同步**：每 5 分钟自动从原仓库 `proxifly/free-proxy-list` 拉取 `proxies/all/data.json`（raw 优先、jsDelivr 备用），使用内置城市映射表实时翻译为中文后缓存；手动「同步节点」可立即刷新；切回应用时若距上次同步超过 5 分钟立即同步
- **软件自更新**：自动检查本仓库 `ETQWFD/free-proxy-list-zh` 的 `version.json`（备用 GitHub Releases API），发现新版本后提示、自动下载 APK、校验 SHA-256 并调起系统安装替换；Android 8+ 首次需允许「安装未知应用」
- 按协议（HTTP / HTTPS / SOCKS4 / SOCKS5）、匿名度（透明 / 匿名 / 高匿）、国家/地区、仅 HTTPS、仅收藏、仅可用筛选
- **批量测活**：对当前筛选列表并发检测 TCP 端口连通性（32 线程、超时 1.8 秒），显示进度、可随时停止；测完可用「仅可用」筛选（仅代表 TCP 端口可连接，不保证代理协议实际可用）
- 关键词搜索（IP、端口、城市、国家/地区）
- 一键收藏、复制完整代理地址、单条 TCP 检测与延迟显示
- 复制/导出当前筛选结果（`.txt` 分享）
- 全中文界面，纯 Java 实现，无原生库，32 位 / 64 位设备通用

## 技术信息

| 项目 | 说明 |
|------|------|
| 应用名称 | 免费代理列表 |
| 应用 ID | `com.etc.freeproxylist` |
| 版本 | 1.1.0（versionCode 10100） |
| 最低系统 | Android 6.0（API 23），已适配 Android 10 与 Android 15 |
| 目标 SDK | 35 |
| 语言 | Java（原生 View + AndroidX AppCompat / Material / RecyclerView） |
| 数据 | `app/src/main/assets/proxies.json`（中文版 `proxies/all/data.json`） |
| 节点同步 | 原仓库 `raw.githubusercontent.com/proxifly/free-proxy-list/main/`，失败回退 `cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/`，每 5 分钟一次 |
| 软件更新 | 本仓库 `version.json`（raw → jsDelivr），失败回退 GitHub Releases API；APK 来自本仓库 Release 并校验 SHA-256 |
| 权限 | `INTERNET`、`ACCESS_NETWORK_STATE`、`REQUEST_INSTALL_PACKAGES`（仅用于应用自更新覆盖安装） |

## 目录结构

```
android/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/            # 内置中文代理数据、元信息、城市中文映射表
│       ├── java/com/etc/freeproxylist/
│       │   ├── MainActivity.java    # 主界面、周期同步、批量测活、更新流程
│       │   ├── ProxyAdapter.java    # 列表适配器
│       │   ├── ProxyStore.java      # 原仓库数据解析、中文映射、缓存存储
│       │   ├── AppUpdater.java      # version.json / Release 解析与 SHA-256 校验
│       │   ├── Proxy.java           # 数据模型
│       │   └── CountryNames.java    # 146 个国家/地区的中文名称
│       └── res/               # 布局、主题、图标
│   └── src/test/              # Robolectric 单元测试
├── keystore/freeproxy.jks     # 公共演示签名密钥（口令：freeproxy2026）
├── build.gradle
├── settings.gradle
└── gradlew
```

## 构建

需要 JDK 17 与 Android SDK（platform 35、build-tools 35）。

```shell
cd android
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

也可直接使用已发布的 APK：仓库 `dist/free-proxy-list-zh-v1.1.0.apk` 或 Releases 页面。

## 发布新版本（应用内自动更新）

1. 修改 `app/build.gradle` 的 `versionCode`（规则：`major*10000 + minor*100 + patch`）与 `versionName`；
2. 构建签名 APK，上传到本仓库 GitHub Release（标签如 `v1.1.0`）；
3. 更新仓库根目录 `version.json` 的 `versionCode`、`versionName`、`apkUrl`、`size`、`sha256` 与更新说明。

客户端会优先读取 `version.json`，发现 `versionCode` 大于当前版本时自动下载并校验安装。

## 测试

数据解析与主界面交互测试基于 JUnit 4 + Robolectric：

```shell
./gradlew testDebugUnitTest
```

覆盖：13,002 条数据加载、HTTP / 高匿 / 仅 HTTPS 筛选、关键词搜索、国家选择与关于弹窗、收藏功能、仅可用筛选与批量测活确认框；原仓库英文数据中文化解析；`version.json` / Release 解析与 APK SHA-256 校验。

## 签名说明

`keystore/freeproxy.jks` 为公开的演示签名（alias：`freeproxy`，store/key 口令：`freeproxy2026`），仅用于让本仓库构建出的 APK 可直接安装升级；如要正式发布，请替换为你自己的签名。

## 许可证

GPL-3.0，详见仓库根目录 `LICENSE` 与 `LICENSE.zh-CN.md`。
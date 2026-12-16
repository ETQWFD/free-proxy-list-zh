# 免费代理列表 · 安卓客户端（中文版）

本目录是 Proxifly 免费代理列表简体中文版的**原生安卓客户端**源码。原项目仅包含代理数据，本客户端由 [ETQWFD](https://github.com/ETQWFD) 编写，沿用 GPL-3.0 许可证，数据来源：Proxifly（https://github.com/proxifly/free-proxy-list）。

## 功能

- 内置完整中文代理数据（13,002 条，离线可用），支持在线更新
- 按协议（HTTP / HTTPS / SOCKS4 / SOCKS5）、匿名度（透明 / 匿名 / 高匿）、国家/地区、仅 HTTPS、仅收藏筛选
- 关键词搜索（IP、端口、城市、国家/地区）
- 一键收藏、复制完整代理地址
- TCP 连通性检测与延迟显示
- 复制/导出当前筛选结果（`.txt` 分享）
- 全中文界面，纯 Java 实现，无原生库，32 位 / 64 位设备通用

## 技术信息

| 项目 | 说明 |
|------|------|
| 应用名称 | 免费代理列表 |
| 应用 ID | `com.etc.freeproxylist` |
| 版本 | 1.0.0 |
| 最低系统 | Android 6.0（API 23），已适配 Android 10 与 Android 15 |
| 目标 SDK | 35 |
| 语言 | Java（原生 View + AndroidX AppCompat / Material / RecyclerView） |
| 数据 | `app/src/main/assets/proxies.json`（中文版 `proxies/all/data.json`） |
| 在线更新 | `cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/`，失败回退 `raw.githubusercontent.com` |

## 目录结构

```
android/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/            # 内置中文代理数据与元信息
│       ├── java/com/etc/freeproxylist/
│       │   ├── MainActivity.java    # 主界面与全部交互逻辑
│       │   ├── ProxyAdapter.java    # 列表适配器
│       │   ├── ProxyStore.java      # 数据解析 / 缓存 / 在线更新存储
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

也可直接使用已发布的 APK：仓库 `dist/free-proxy-list-zh-v1.0.0.apk` 或 Releases 页面。

## 测试

数据解析与主界面交互测试基于 JUnit 4 + Robolectric：

```shell
./gradlew testDebugUnitTest
```

覆盖：13,002 条数据加载、HTTP / 高匿 / 仅 HTTPS 筛选、关键词搜索、国家选择与关于弹窗、收藏功能。

## 签名说明

`keystore/freeproxy.jks` 为公开的演示签名（alias：`freeproxy`，store/key 口令：`freeproxy2026`），仅用于让本仓库构建出的 APK 可直接安装升级；如要正式发布，请替换为你自己的签名。

## 许可证

GPL-3.0，详见仓库根目录 `LICENSE` 与 `LICENSE.zh-CN.md`。
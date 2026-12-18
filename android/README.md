# 免费代理列表 · 安卓客户端（中文版）

本目录是 Proxifly 免费代理列表简体中文版的**原生安卓客户端**源码。原项目仅包含代理数据，本客户端由 [ETQWFD](https://github.com/ETQWFD) 编写，沿用 GPL-3.0 许可证，数据来源：Proxifly（https://github.com/proxifly/free-proxy-list）。

## 功能

- 内置完整最新中文代理数据（13,680 条，147 个地区，离线可用）
- **节点自动同步**：每 5 分钟自动从原仓库 `proxifly/free-proxy-list` 拉取 `proxies/all/data.json`（raw 优先、jsDelivr 备用），使用内置城市映射表实时翻译为中文后缓存；手动「同步节点」可立即刷新
- **真实 HTTPS 端到端测速**：HTTP CONNECT 443 / HTTPS 代理先 TLS 再 CONNECT / SOCKS4 / SOCKS5 建立隧道后，与探测站点完成 TLS 握手并请求 204 地址校验 HTTP 200/204；延迟含握手、隧道、TLS 与首包真实耗时，判定不可用的节点自动从列表移除并按原仓库数据时间戳持久化
- **优质节点**：按真实延迟从低到高快速筛选 Top 25 / 50 / 100 / 自定义（1–500），可用不足时只扫描尚未验证节点，凑够数量立即停止
- **自动选最近**：优先本地区及周边节点（混入少量其他地区节点），真实测速找到可用节点后自动选择延迟最低者并直接发起启用代理；已有近期结果且最低延迟 ≤1200 ms 时直接启用
- **应用代理黑名单**：搜索并勾选不经过 VPN 的应用，直接使用手机原本网络；通过 `VpnService.Builder.addDisallowedApplication` 生效；保存后若代理运行中会自动重启 VPN 立即生效；本应用自身始终放行防止回环
- **内置 mihomo 1.19.35（Clash Meta）内核**：官方 `cmfa` 构建标签，支持 arm64-v8a 与 armeabi-v7a；通过 Android `VpnService` 建立全局 TUN 代理，通知栏常驻「已锁定」，活动节点直接点击「取消代理」
- **一键订阅**：把当前筛选结果发布为本地订阅链接，支持 Clash Meta / Mihomo 完整 YAML（DNS + 节点选择 / 自动测速 / 故障转移 + 国内直连规则）、sing-box 完整 JSON（混合入站 + TUN 入站 + 选择器 + URLTest）、NekoBox / 通用 Base64，并支持导出文件分享
- **导入我的配置**：可选择自己的 Clash(mihomo) YAML、sing-box JSON 或分享链接文件，解析出 HTTP / HTTPS / SOCKS4 / SOCKS5 节点（含账号密码认证）并入订阅；可管理、启用、删除自定义节点，原文件同时托管到 `/custom` 链接
- **权限引导**：通知权限（Android 13+）→ 忽略电池优化 → 系统 VPN 授权
- **软件自更新**：读取本仓库 `version.json`（备用 GitHub Releases API），下载 APK 并校验 SHA-256 后调起安装
- 关键词搜索、收藏、复制/导出列表，全中文界面

## 技术信息

| 项目 | 说明 |
|------|------|
| 应用名称 | 免费代理列表 |
| 应用 ID | `com.etc.freeproxylist` |
| 版本 | 1.6.0（versionCode 10600） |
| 最低系统 | Android 6.0（API 23），已适配 Android 10 与 Android 15 |
| 目标 SDK | 35 |
| 语言 | Java + Go（mihomo 原生内核 + JNI 桥接） |
| 数据 | `app/src/main/assets/proxies.json`（中文版 `proxies/all/data.json`） |
| 节点同步 | 原仓库 `raw.githubusercontent.com/proxifly/free-proxy-list/main/`，失败回退 `cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/` |
| 软件更新 | 本仓库 `version.json`（raw → jsDelivr），失败回退 GitHub Releases API；APK 来自本仓库 Release 并校验 SHA-256 |
| 权限 | `INTERNET`、`ACCESS_NETWORK_STATE`、`REQUEST_INSTALL_PACKAGES`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`POST_NOTIFICATIONS`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`、`QUERY_ALL_PACKAGES`（读取已安装应用供代理黑名单选择） |

## 目录结构

```
android/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/            # 内置中文代理数据、元信息、城市中文映射表
│       ├── java/com/etc/freeproxylist/
│       │   ├── MainActivity.java       # 主界面、同步、测速、自动选最近、黑名单弹窗、更新流程
│       │   ├── ProxyAdapter.java       # 列表适配器
│       │   ├── ProxyStore.java         # 原仓库数据解析、中文映射、缓存存储
│       │   ├── ProxyChecker.java       # 真实 HTTPS 端到端测速
│       │   ├── ProxyHealthStore.java   # 测速结果与失效节点持久化
│       │   ├── ProxyVpnService.java    # VpnService + mihomo TUN 全局代理、应用黑名单放行
│       │   ├── BypassAppsStore.java    # 应用代理黑名单存储与已安装应用列表
│       │   ├── UserRegion.java         # 用户所在地区与周边地区判断
│       │   ├── ClashConfig.java        # mihomo 配置生成
│       │   ├── LocalProxyRelay.java    # 本地 SOCKS5 中继
│       │   ├── SubscriptionBuilder.java / LocalSubscriptionServer.java / SubscriptionService.java
│       │   ├── ConfigImporter.java     # 自定义 Clash YAML / sing-box JSON / 分享链接解析
│       │   ├── CustomNodesStore.java   # 自定义节点与原样配置持久化
│       │   ├── AppUpdater.java / Proxy.java / CountryNames.java / TlsHelper.java
│       │   └── core/                   # ClashCore JNI 封装
│       └── res/               # 布局、主题、图标
│   └── src/test/              # Robolectric / JUnit 单元测试
├── native/                    # mihomo 内核构建脚本与 JNI 桥接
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

也可直接使用已发布的 APK：仓库 `dist/free-proxy-list-zh-v1.6.0.apk` 或 Releases 页面。

## 发布新版本（应用内自动更新）

1. 修改 `app/build.gradle` 的 `versionCode`（规则：`major*10000 + minor*100 + patch`）与 `versionName`；
2. 构建签名 APK，上传到本仓库 GitHub Release（标签如 `v1.6.0`）；
3. 更新仓库根目录 `version.json` 的 `versionCode`、`versionName`、`apkUrl`、`size`、`sha256` 与更新说明。

客户端会优先读取 `version.json`，发现 `versionCode` 大于当前版本时自动下载并校验安装。

## 测试

数据解析与主界面交互测试基于 JUnit 4 + Robolectric：

```shell
./gradlew testDebugUnitTest
```

当前共 70 项测试，覆盖数据加载与筛选、真实延迟与健康记录、优质节点快速扫描、失效节点清理与恢复、自动选最近（缓存最快直启 / 真实测速选最低延迟）、应用黑名单选择与持久化、订阅生成与本地服务、自定义配置解析（Clash YAML / sing-box JSON / 分享链接 / Base64）、自定义节点持久化与订阅合并、代理账号密码中继认证、Clash 配置、VPN 服务启动/取消/任务移除清理与自更新校验。

## 签名说明

`keystore/freeproxy.jks` 为公开的演示签名（alias：`freeproxy`，store/key 口令：`freeproxy2026`），仅用于让本仓库构建出的 APK 可直接安装升级；如要正式发布，请替换为你自己的签名。

## 许可证

GPL-3.0，详见仓库根目录 `LICENSE` 与 `LICENSE.zh-CN.md`。
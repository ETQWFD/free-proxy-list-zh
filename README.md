<p align="center">
  <a href="https://proxifly.dev"><img src="https://cdn.itwcreativeworks.com/assets/proxifly/images/logo/proxifly-brandmark-black-x.svg" width="100px" alt="Proxifly"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/每5分钟更新-通过-success">
  <br>
  <a href="https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/all/data.txt"><img src="https://img.shields.io/badge/全部-13680-blue"></a>
  <a href="https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/http/data.txt"><img src="https://img.shields.io/badge/http-4527-blue"></a>
  <a href="https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/https/data.txt"><img src="https://img.shields.io/badge/https-968-blue"></a>
  <a href="https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks4/data.txt"><img src="https://img.shields.io/badge/socks4-1120-blue"></a>
  <a href="https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks5/data.txt"><img src="https://img.shields.io/badge/socks5-7065-blue"></a>
  <br>
  <img src="https://img.shields.io/badge/平台-Android-3DDC84?logo=android&logoColor=white">
  <img src="https://img.shields.io/github/license/ETQWFD/free-proxy-list-zh">
  <br>
  <br>
  <a href="https://github.com/ETQWFD/free-proxy-list-zh/releases/latest">📱 下载安卓 APK</a> | <a href="https://github.com/ETQWFD/free-proxy-list-zh/tree/main/android">安卓源码</a> | <a href="https://github.com/proxifly/free-proxy-list">上游原仓库</a> | <a href="https://proxifly.dev">Proxifly 官网</a>
</p>

# 🌎 Proxifly 免费代理列表（简体中文版）

每隔 5 分钟，**Proxifly** 都会从互联网各处抓取最新鲜的免费代理，包括 **HTTP**、**HTTPS**、**SOCKS4** 和 **SOCKS5** 代理。

> 最新一次更新中，Proxifly 从 **147** 个国家和地区找到了 **13680** 个可用代理（数据时间：2026-12-18 04:24，北京时间；原始时间戳：2026-12-17T20:24:16.139Z）。

> **项目说明**：本项目是 [proxifly/free-proxy-list](https://github.com/proxifly/free-proxy-list) 的非官方简体中文版，原项目采用 GPL-3.0 许可证。本仓库完成了六项工作：
> 1. 将 README、贡献指南、许可证参考译文与代理数据的中文可读字段本地化（匿名度、Unknown、常用城市名；无通用中文译名的偏远小镇保留原文）；
> 2. 新增原生安卓客户端源码（`android/`），中文界面、内置离线数据；
> 3. 集成 mihomo（Clash Meta）1.19.35 内核与 Android `VpnService`，可在节点卡片右侧一键启用真实全局代理；
> 4. 新增真实测速后自动淘汰失效节点、按数量快速筛选优质节点（Top 25 / 50 / 100 / 自定义）与一键生成本地订阅链接（Clash Meta / sing-box / NekoBox 完整配置），并支持导入自己的内核配置；
> 5. 新增应用代理黑名单（勾选应用不经过 VPN、直接使用原网络）与「自动选最近」节点功能；
> 6. 提供可直接安装的 APK（`dist/free-proxy-list-zh-v1.6.0.apk`，并同步发布在 Releases）。

## 📱 安卓客户端（新增）

原仓库只是数据仓库，并没有安卓客户端。本仓库在 `android/` 中新增了**完全原生编写的中文安卓 APP**（Java + Go 原生内核），**32 位 / 64 位设备通用**（支持 Android 6.0 及以上，已适配 Android 10 与 Android 15）。

**主要功能：**

- 📴 **离线可用**：安装包内置完整的最新中文代理数据（13680 条），首次打开即可直接筛选使用
- 🔎 **中文界面**：协议、匿名度、国家/地区、城市全部中文化展示
- 🗂️ **多维筛选**：点击顶部协议卡片按 HTTP / HTTPS / SOCKS4 / SOCKS5 筛选；支持匿名度（透明 / 匿名 / 高匿）、仅 HTTPS、仅收藏、国家/地区选择器与关键词搜索
- ⭐ **收藏与复制**：一键收藏常用代理，点击复制完整代理地址（如 `socks5://1.2.3.4:1080`）
- ⚡ **真实 HTTPS 端到端测速**：单条「检测」与批量「测活」都会完整模拟手机访问 HTTPS 网站：连接代理 → 协议握手（HTTP 代理发送 `CONNECT host:443`；HTTPS 代理先与代理做 TLS 再 CONNECT；SOCKS4 / SOCKS5 建立到目标 443 的隧道）→ 通过隧道与目标站点完成 TLS 握手 → 请求 `cp.cloudflare.com/generate_204`（备用 `connectivitycheck.gstatic.com/generate_204`），只有拿到 HTTP 200/204 才判定可用；**HTTP 代理必须支持 CONNECT HTTPS 隧道**，只支持普通 HTTP 的代理会明确显示不可用及原因。显示的延迟包含建连、代理握手、CONNECT、目标 TLS 握手与首包响应，是真实可用的端到端延迟，不再是 TCP 端口延迟或纯 HTTP 延迟
- ✅ **批量测活 + 淘汰失效节点 + 仅可用筛选**：批量检测当前筛选列表（可随时停止，最多 48 并发），每测完一个节点实时更新结果；测完后点「仅可用」只看真正可用的节点；**真实测速判定「不可用」的节点会自动从列表移除并持久化**，顶部协议统计与副标题同步只计算有效节点；同一批上游数据每 5 分钟重新同步时不会把已淘汰节点复活，原仓库数据时间戳变化时自动清空旧记录重新验证；应用重启后只信任最近 30 分钟内测出的可用结果。可在「关于 → 恢复失效节点」手动恢复被移除节点；批量检测期间自动暂停 5 分钟节点同步，避免检测被中断
- 🏆 **优质节点 · 按数量快速筛选**：点击「优质节点·数量」可选 **Top 25 / Top 50 / Top 100 / 自定义数量（1–500）**；只保留已通过真实 HTTPS 测速的可用节点，按真实延迟从低到高排序（同延迟时评分高、支持 HTTPS 优先）；若当前可用结果不足，会先补齐差额再显示——**只检测尚未验证的节点，按随机顺序并发寻找，找到足够数量的可用节点后立即停止并显示结果**（无需等待整份列表测完），已测失效节点同步移除、未测节点保留，测速进度实时显示在结果栏
- ⚡ **自动选最近 / 最低延迟节点**：点击「自动选最近」，优先按当前 SIM/系统地区扫描本地区及周边节点，并混入少量其他地区节点；用真实 HTTPS 端到端测速找到可用节点后自动选出延迟最低的一个并直接发起启用代理；已有近期测速结果且最低延迟 ≤1200 ms 时直接启用，无需等待重新测速；扫描进度与当前最佳延迟实时显示在结果栏，过程中可再次点击取消
- 🛡️ **应用代理黑名单（分流放行）**：点击「应用黑名单」搜索并勾选不经过 VPN 的应用，这些应用直接使用手机原本网络；支持已安装应用列表搜索/勾选/清空/保存，使用 `VpnService.Builder.addDisallowedApplication` 生效；保存后若全局代理正在运行会自动用当前节点重启 VPN 使黑名单立即生效；本应用自身始终放行防止回环
- 🔗 **一键生成订阅链接（导入其他客户端）**：点击「订阅」把当前筛选结果发布为手机本地订阅服务，随机 token 校验，提供三种格式：
  - **Clash Meta / Mihomo**：完整 Clash YAML（mixed-port、DNS、`PROXY` 节点选择 / `AUTO` 自动测速 / `FALLBACK` 故障转移三个策略组、内网与国内直连规则；HTTP / HTTPS / SOCKS5，自动跳过 Clash 不支持的 SOCKS4 并提示数量）
  - **sing-box**：完整 JSON 配置（混合入站 127.0.0.1:2080 + TUN 入站、`proxy` 选择器 + `auto` URLTest、私有地址直连；HTTP / HTTPS / SOCKS4 / SOCKS5 全协议支持）
  - **NekoBox / 通用 Base64 订阅**：分享链接列表整体 Base64，适配 NekoBox、v2rayN 等；另提供 `/nekobox` 别名
  - 弹窗同时给出「本机 127.0.0.1」和「局域网 IPv4」两种地址一键复制，并支持导出 Clash YAML / sing-box JSON 文件用系统分享发送给其他客户端；订阅由前台服务保活，导入完成后可在弹窗或通知栏随时停止，停止订阅不影响 VPN 代理
- 📥 **导入我的配置（自定义内核）**：订阅弹窗里的「导入我的配置」可选择自己的 Clash(mihomo) YAML、sing-box JSON 或分享链接文件，自动解析其中的 HTTP / HTTPS / SOCKS4 / SOCKS5 节点（含账号密码认证）并排在订阅最前面；「管理自定义节点」可直接启用代理（含代理认证）或删除；原始配置文件同时原样托管到 `/custom` 链接，可交给对应内核的客户端直接下载使用
- 🌐 **Clash 内核全局代理（VpnService）**：
  - 集成 mihomo 1.19.35（Clash Meta）原生内核（arm64-v8a + armeabi-v7a）与 Android `VpnService`，使用官方 `cmfa` 构建标签（不再读取普通应用无权限访问的 `/data/system/packages.xml`），修复 Android 10 等系统上 TUN 启动报 `build android rules: read packages list: permission denied` 的问题，建立系统级 TUN 全局代理
  - 节点卡片右侧新增「**启用代理**」按钮：首次启用会按系统引导依次申请 **通知权限（Android 13+）→ 忽略电池优化（后台保活）→ 系统 VPN 授权**，全部处理完成后启动内置 mihomo 内核并启用该节点代理
  - 本地 SOCKS5 中继把 Clash 流量转为当前节点真实的 HTTP / HTTPS / SOCKS4 / SOCKS5 协议，四种节点都能真正走通
  - 启用成功后状态栏常驻通知标题「**已锁定**」，应用顶部同时显示绿色「已锁定 · 全局代理运行中」状态条；活动节点的按钮显示红色「**取消代理**」，**直接点击立即断开该节点代理，不再弹二次确认框**；顶部状态条和通知栏「停止代理」同样一键取消；点击其他节点的「启用代理」即可直接切换节点
  - fake-ip DNS + 强制 IPv4，仅本应用流量绕过 VPN 防止回环；停止或系统撤销 VPN 时自动回收内核与 TUN 资源
- 📤 **导出与分享**：把当前筛选结果一键复制或导出为 `.txt` 文件分享
- 🔄 **节点自动同步（原仓库）+ 本地真实验证**：上游仓库本身只发布抓取后的节点数据与 `meta/data.json` 时间戳（无客户端验证/淘汰代码），因此安卓端每 5 分钟同步 `proxies/all/data.json` 后，再由本机执行真实 HTTPS 测速淘汰失效节点；按内置映射表实时中文化显示并缓存；切回应用时若距上次同步超过 5 分钟会立即同步，也可点右上角「同步节点」手动刷新，网络失败时继续使用本地缓存
- ⬆️ **软件自更新（本仓库）**：启动后自动检查（也可在「关于 → 检查更新」手动触发）本仓库根目录的 `version.json`（备用 GitHub Release API），发现新版本会提示并自动下载 APK，校验 SHA-256 后调起系统安装覆盖旧版

**下载方式：**

- 最新版：[Releases 页面](https://github.com/ETQWFD/free-proxy-list-zh/releases/latest)
- 仓库内文件：[`dist/free-proxy-list-zh-v1.6.0.apk`](dist/free-proxy-list-zh-v1.6.0.apk)
- 直链下载：<https://github.com/ETQWFD/free-proxy-list-zh/raw/main/dist/free-proxy-list-zh-v1.6.0.apk>

**从源码构建：**

```shell
# 1) 如需重新生成 Clash 原生内核（仓库已内置编译好的 jniLibs）
cd android && bash native/build-core.sh /path/to/mihomo-src

# 2) 构建签名 APK（需要 Android SDK 35 与 JDK 17）
cd android
ANDROID_HOME=/path/to/android-sdk ./gradlew assembleRelease
# 产物：android/app/build/outputs/apk/release/app-release.apk
```

> 安卓端源码位于 [`android/`](android/)，应用 ID 为 `com.etc.freeproxylist`；内核与数据来源标注为 mihomo / Proxifly（GPL-3.0）。原生内核源码与 JNI 桥接位于 [`android/native/`](android/native/)。

## 🦄 功能特点

* ⚡ 速度极快
* 📝 每 5 分钟验证一次
* 📓 按 **HTTP**、**HTTPS**、**SOCKS4**、**SOCKS5** 分类整理
* 🌎 包含来自 **147** 个国家和地区的代理
* 📦 提供 **.json**、**.txt**、**.csv** 与 **.yaml** 四种格式
* 🔐 支持 HTTPS 连接
* 😊 自动去重

## 💛 赞助商

#### <a href="https://github.com/omegajs-dev/omega">OMEGA</a> —— 用于创建和运营品牌的全能型 JavaScript 框架。
<a href="https://github.com/omegajs-dev/omega"><img src="sponsors/omega.gif" alt="OMEGA" width="100%"></a>

#### <a href="https://github.com/itw-creative-works/workkit">workkit</a> —— 面向 Claude Code 的问题流水线工作流插件。
<a href="https://github.com/itw-creative-works/workkit"><img src="sponsors/workkit.gif" alt="workkit" width="100%"></a>

## 📦 如何使用这些代理？

获取代理有几种方式：

🛑 使用本项目时，请遵守 [GitHub 可接受使用政策](https://docs.github.com/en/site-policy/acceptable-use-policies/github-acceptable-use-policies)。请负责任地使用这些代理，不得滥用，也不得用于任何违法目的。

### 👑 从官网下载：[免费代理列表](https://proxifly.dev/tools/proxy-list)

[![从官网查看免费代理列表](https://flat.badgen.net/badge/label/Download%20from%20Website?icon=chrome&color=4285F4&label=&labelColor=4285F4&scale=1.5)](https://proxifly.dev/tools/proxy-list)

### 💎 下载官方[免费代理抓取软件](https://proxifly.dev/download)

[![Windows](https://flat.badgen.net/badge/label/Windows?icon=windows&color=blue&label=&labelColor=blue&scale=1.5)](https://proxifly.dev/download?download=windows)
[![MacOS](https://flat.badgen.net/badge/label/MacOS?icon=apple&color=black&label=&labelColor=black&scale=1.5)](https://proxifly.dev/download?download=macos)
[![Linux](https://flat.badgen.net/badge/label/Linux?icon=terminal&color=orange&label=&labelColor=orange&scale=1.5)](https://proxifly.dev/download?download=linux)

### 🔗 直接下载链接（本中文仓库）

点击你需要的文件格式，获取最新中文版列表：

| 类型 | 数量 | .json | .txt | .csv | .yaml |
|------|------|-------|------|------|-------|
| 全部代理 | 13680 | [JSON 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/all/data.json) | [文本文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/all/data.txt) | [CSV 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/all/data.csv) | [YAML 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/all/data.yaml) |
| HTTP 代理 | 4527 | [JSON 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/http/data.json) | [文本文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/http/data.txt) | [CSV 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/http/data.csv) | [YAML 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/http/data.yaml) |
| HTTPS 代理 | 968 | [JSON 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/https/data.json) | [文本文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/https/data.txt) | [CSV 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/https/data.csv) | [YAML 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/https/data.yaml) |
| SOCKS4 代理 | 1120 | [JSON 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks4/data.json) | [文本文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks4/data.txt) | [CSV 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks4/data.csv) | [YAML 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks4/data.yaml) |
| SOCKS5 代理 | 7065 | [JSON 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks5/data.json) | [文本文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks5/data.txt) | [CSV 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks5/data.csv) | [YAML 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks5/data.yaml) |
| 美国代理（[查看更多国家/地区](https://github.com/ETQWFD/free-proxy-list-zh/tree/main/proxies/countries)） | 2961 | [JSON 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/countries/US/data.json) | [文本文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/countries/US/data.txt) | [CSV 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/countries/US/data.csv) | [YAML 文件](https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/countries/US/data.yaml) |

#### 其他分类代理

* [🌎 按国家/地区获取代理](https://github.com/ETQWFD/free-proxy-list-zh/tree/main/proxies/countries)
* [🧩 按协议获取代理](https://github.com/ETQWFD/free-proxy-list-zh/tree/main/proxies/protocols)

## 📚 中文数据格式说明

JSON 中的字段名保持原样，便于程序直接读取；可读文本字段已翻译为中文：

```json
{
  "proxy": "socks5://208.102.51.6:58208",
  "protocol": "socks5",
  "ip": "208.102.51.6",
  "port": 58208,
  "https": false,
  "anonymity": "透明",
  "score": 1,
  "geolocation": {
    "country": "US",
    "city": "亚历山大"
  }
}
```

- `protocol` 保持 `http` / `https` / `socks4` / `socks5` 标准写法；`country` 保持 ISO 国家/地区代码。
- `anonymity`：`transparent` → **透明**，`anonymous` → **匿名**，`elite` → **高匿**。
- `geolocation.city`：`Unknown` 与空值统一译为 **未知**；常用城市译为中文，无通用中文译名的偏远城镇保留原文（约 88% 的已填城市条目完成本地化，映射表见 [`tools/city_zh_map.json`](tools/city_zh_map.json)）。
- `.csv` 列顺序不变：`代理地址,国家代码,城市`；`.txt` 仅包含代理地址；`.yaml` 与 JSON 字段一一对应。

## 🙌 使用 Proxifly NPM 模块

通过官方 **Proxifly NPM 模块**，可以轻松在你的应用中获取最新代理：

```shell
# 运行以下命令安装模块：
npm install proxifly
```

```js
// ESM
import Proxifly from 'proxifly';

// CommonJS
const Proxifly = require('proxifly');
```

```js
const proxifly = new Proxifly({
  // 非必填；填写后可解除调用次数限制（在 https://proxifly.dev 获取密钥）。
  apiKey: 'your-api-key'
});
```

`https://ip:port` 形式的代理，表示你的客户端会直接与代理建立 TLS 连接；这与 HTTP 代理上的 `https` 标志不是一回事（后者仅表示该代理可以访问 HTTPS 目标地址）。

```js
// 按所需条件获取代理：
proxifly.getProxy({
  protocol: 'http', // http | https | socks4 | socks5
  anonymity: 'elite', // transparent | anonymous | elite
  country: 'US', // ISO 国家代码
  https: true, // true | false
  format: 'json', // json | text
  quantity: 1, // 1 - 20
})
.then(proxy => {
  console.log('代理：', proxy);
})
.catch(e => {
  console.error(e);
})
```

## 🔑 使用 cURL 获取

使用以下命令获取最新中文版代理列表：

#### 全部代理
```shell
curl -sL https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/all/data.txt -o all.txt
```

#### HTTP 代理
```shell
curl -sL https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/http/data.txt -o http.txt
```

#### HTTPS 代理
```shell
curl -sL https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/https/data.txt -o https.txt
```

#### SOCKS4 代理
```shell
curl -sL https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks4/data.txt -o socks4.txt
```

#### SOCKS5 代理
```shell
curl -sL https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/protocols/socks5/data.txt -o socks5.txt
```

#### 美国代理（[查看更多国家/地区](https://github.com/ETQWFD/free-proxy-list-zh/tree/main/proxies/countries)）
```shell
curl -sL https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/proxies/countries/US/data.txt -o us.txt
```

## 🛠️ 翻译脚本与复现

仓库附带两个可复现脚本：

```shell
# 使用城市映射表重新翻译 proxies/ 下全部数据（幂等，可重复执行）
python3 tools/translate_to_zh.py
```

- [`tools/city_zh_map.json`](tools/city_zh_map.json)：城市/国家 → 中文译名映射表（由 GeoNames 城市库 + 人工校对生成）。
- [`tools/translate_to_zh.py`](tools/translate_to_zh.py)：批量翻译 JSON / YAML / CSV 中的 `anonymity`、`city` 字段。

## 🤝 参与贡献

欢迎贡献，非常感谢你的每一份帮助！详情见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 📄 许可证与致谢

- 原项目：[proxifly/free-proxy-list](https://github.com/proxifly/free-proxy-list)（作者 Proxifly），采用 **GNU GPL-3.0** 许可证。
- 本中文版仓库及安卓客户端同样采用 **GPL-3.0**，保留原作者版权与许可证声明；英文原文见 [`LICENSE`](LICENSE)，中文参考译文见 [`LICENSE.zh-CN.md`](LICENSE.zh-CN.md)（非官方译本，以英文原文为准）。
- 代理数据来源于公开网络，由 Proxifly 抓取与验证；免费代理的稳定性、速度与隐私安全性均无法保证，请勿用于账号登录、支付等敏感用途，并遵守所在地法律法规。
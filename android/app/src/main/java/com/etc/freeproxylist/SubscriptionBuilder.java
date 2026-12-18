package com.etc.freeproxylist;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 订阅内容生成器：把筛选好的节点转换成其他代理客户端可直接导入的完整配置。
 * - Clash Meta / Mihomo / Clash Verge：完整 YAML（DNS、节点选择、自动测速、故障转移、分流规则）
 * - sing-box / NekoBox（sing-box 内核）：完整 JSON（混合入站 + TUN 入站 + 选择器 + 自动测速）
 * - NekoBox / v2rayN / 通用订阅：一行一个分享链接后整体 Base64
 */
public final class SubscriptionBuilder {

    /** 自动测速地址，Clash 与 sing-box 共用。 */
    static final String TEST_URL = "http://www.gstatic.com/generate_204";

    private SubscriptionBuilder() {
    }

    /** Clash 支持的类型：http / https / socks5（SOCKS4 会被跳过）。 */
    public static List<Proxy> clashCompatible(List<Proxy> nodes) {
        List<Proxy> out = new ArrayList<>();
        if (nodes == null) return out;
        for (Proxy p : nodes) {
            if (p == null || p.protocol == null) continue;
            String proto = p.protocol.toLowerCase(Locale.ROOT);
            if ("http".equals(proto) || "https".equals(proto) || "socks5".equals(proto)) {
                out.add(p);
            }
        }
        return out;
    }

    public static int clashCompatibleCount(List<Proxy> nodes) {
        return clashCompatible(nodes).size();
    }

    /** sing-box 支持的类型：http / https / socks4 / socks5。 */
    static boolean singBoxCompatible(String protocol) {
        if (protocol == null) return false;
        String proto = protocol.toLowerCase(Locale.ROOT);
        return "http".equals(proto) || "https".equals(proto)
                || "socks4".equals(proto) || "socks5".equals(proto);
    }

    /** 生成唯一、简短、纯 ASCII 的节点名，避免各客户端转义问题。 */
    static String nodeName(int index, Proxy p) {
        String cc = p.countryCode == null ? "XX" : p.countryCode.trim().toUpperCase(Locale.ROOT);
        if (cc.isEmpty()) cc = "XX";
        String proto = p.protocol == null ? "proxy" : p.protocol.toLowerCase(Locale.ROOT);
        return String.format(Locale.ROOT, "%02d-%s-%s-%s-%d", index + 1, cc, proto, p.ip, p.port);
    }

    private static String yamlQuote(String s) {
        if (s == null) return "\"\"";
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '"') sb.append('\\');
            sb.append(c);
        }
        sb.append('"');
        return sb.toString();
    }

    /**
     * 生成 Clash Meta / Mihomo 可直接导入的完整订阅 YAML。
     * 包含 DNS、节点选择 / 自动测速 / 故障转移三个策略组与国内直连分流规则。
     */
    public static String buildClashYaml(List<Proxy> nodes) {
        List<Proxy> compat = clashCompatible(nodes);
        StringBuilder sb = new StringBuilder(8192);
        sb.append("# 免费代理列表 v1.6.0 · Clash Meta / Mihomo 订阅\n");
        sb.append("# 节点数：").append(compat.size()).append('\n');
        sb.append("mixed-port: 7890\n");
        sb.append("socks-port: 7891\n");
        sb.append("allow-lan: false\n");
        sb.append("bind-address: \"*\"\n");
        sb.append("mode: rule\n");
        sb.append("log-level: info\n");
        sb.append("ipv6: false\n");
        sb.append("unified-delay: true\n");
        sb.append("tcp-concurrent: true\n");
        sb.append("external-controller: 127.0.0.1:9090\n");
        sb.append("dns:\n");
        sb.append("  enable: true\n");
        sb.append("  ipv6: false\n");
        sb.append("  listen: 127.0.0.1:1053\n");
        sb.append("  enhanced-mode: redir-host\n");
        sb.append("  default-nameserver:\n");
        sb.append("    - 223.5.5.5\n");
        sb.append("    - 119.29.29.29\n");
        sb.append("  nameserver:\n");
        sb.append("    - https://dns.alidns.com/dns-query\n");
        sb.append("    - https://doh.pub/dns-query\n");
        sb.append("  fallback:\n");
        sb.append("    - tls://8.8.8.8:853\n");
        sb.append("  fallback-filter:\n");
        sb.append("    geoip: true\n");
        sb.append("    geoip-code: CN\n");
        if (compat.isEmpty()) {
            sb.append("proxies: []\n");
        } else {
            sb.append("proxies:\n");
            for (int i = 0; i < compat.size(); i++) {
                appendClashProxy(sb, i, compat.get(i));
            }
        }

        List<String> names = new ArrayList<>();
        for (int i = 0; i < compat.size(); i++) names.add(nodeName(i, compat.get(i)));

        sb.append("proxy-groups:\n");
        sb.append("  - name: \"PROXY\"\n");
        sb.append("    type: select\n");
        sb.append("    proxies:\n");
        if (names.isEmpty()) {
            sb.append("      - \"DIRECT\"\n");
        } else {
            sb.append("      - \"AUTO\"\n");
            sb.append("      - \"FALLBACK\"\n");
            for (String name : names) sb.append("      - ").append(yamlQuote(name)).append('\n');
            sb.append("      - \"DIRECT\"\n");
        }
        if (!names.isEmpty()) {
            sb.append("  - name: \"AUTO\"\n");
            sb.append("    type: url-test\n");
            sb.append("    url: ").append(yamlQuote(TEST_URL)).append('\n');
            sb.append("    interval: 300\n");
            sb.append("    tolerance: 50\n");
            sb.append("    lazy: false\n");
            sb.append("    proxies:\n");
            for (String name : names) sb.append("      - ").append(yamlQuote(name)).append('\n');
            sb.append("  - name: \"FALLBACK\"\n");
            sb.append("    type: fallback\n");
            sb.append("    url: ").append(yamlQuote(TEST_URL)).append('\n');
            sb.append("    interval: 300\n");
            sb.append("    proxies:\n");
            for (String name : names) sb.append("      - ").append(yamlQuote(name)).append('\n');
        }
        sb.append("rules:\n");
        sb.append("  - IP-CIDR,127.0.0.0/8,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,10.0.0.0/8,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,172.16.0.0/12,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,192.168.0.0/16,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,100.64.0.0/10,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,169.254.0.0/16,DIRECT,no-resolve\n");
        sb.append("  - DOMAIN-SUFFIX,lan,DIRECT\n");
        sb.append("  - DOMAIN-SUFFIX,local,DIRECT\n");
        sb.append("  - GEOIP,CN,DIRECT\n");
        sb.append("  - MATCH,PROXY\n");
        return sb.toString();
    }

    private static void appendClashProxy(StringBuilder sb, int index, Proxy p) {
        String name = nodeName(index, p);
        String proto = p.protocol.toLowerCase(Locale.ROOT);
        sb.append("  - name: ").append(yamlQuote(name)).append('\n');
        if ("socks5".equals(proto)) {
            sb.append("    type: socks5\n");
            sb.append("    server: ").append(yamlQuote(p.ip)).append('\n');
            sb.append("    port: ").append(p.port).append('\n');
            sb.append("    udp: true\n");
        } else {
            sb.append("    type: http\n");
            sb.append("    server: ").append(yamlQuote(p.ip)).append('\n');
            sb.append("    port: ").append(p.port).append('\n');
            if ("https".equals(proto)) {
                sb.append("    tls: true\n");
                sb.append("    skip-cert-verify: true\n");
            }
        }
        if (p.hasCredentials()) {
            sb.append("    username: ").append(yamlQuote(p.username)).append('\n');
            sb.append("    password: ").append(yamlQuote(p.password == null ? "" : p.password)).append('\n');
        }
    }

    /**
     * 生成 sing-box 可直接作为配置导入的完整 JSON（全协议支持）。
     * 含混合入站（127.0.0.1:2080）、TUN 入站、自动测速与手动选择策略组。
     */
    public static String buildSingBoxJson(List<Proxy> nodes) throws Exception {
        List<Proxy> list = nodes == null ? new ArrayList<>() : nodes;
        JSONObject root = new JSONObject();
        root.put("log", new JSONObject().put("level", "warn").put("timestamp", true));

        JSONArray inbounds = new JSONArray();
        inbounds.put(new JSONObject()
                .put("type", "mixed")
                .put("tag", "mixed-in")
                .put("listen", "127.0.0.1")
                .put("listen_port", 2080));
        inbounds.put(new JSONObject()
                .put("type", "tun")
                .put("tag", "tun-in")
                .put("address", new JSONArray().put("172.19.0.1/30"))
                .put("mtu", 9000)
                .put("auto_route", true)
                .put("strict_route", false)
                .put("stack", "mixed"));
        root.put("inbounds", inbounds);

        JSONArray tags = new JSONArray();
        JSONArray nodeOutbounds = new JSONArray();
        for (int i = 0; i < list.size(); i++) {
            Proxy p = list.get(i);
            if (p == null || !singBoxCompatible(p.protocol)) continue;
            String proto = p.protocol.toLowerCase(Locale.ROOT);
            String tag = nodeName(i, p);
            tags.put(tag);
            JSONObject out = new JSONObject();
            out.put("tag", tag);
            out.put("server", p.ip);
            out.put("server_port", p.port);
            if ("http".equals(proto) || "https".equals(proto)) {
                out.put("type", "http");
                if (p.hasCredentials()) {
                    out.put("username", p.username);
                    out.put("password", p.password == null ? "" : p.password);
                }
                if ("https".equals(proto)) {
                    out.put("tls", new JSONObject()
                            .put("enabled", true)
                            .put("server_name", p.ip)
                            .put("insecure", true));
                }
            } else {
                out.put("type", "socks");
                out.put("version", "socks4".equals(proto) ? "4" : "5");
                if (p.hasCredentials() && "socks5".equals(proto)) {
                    out.put("username", p.username);
                    out.put("password", p.password == null ? "" : p.password);
                }
            }
            nodeOutbounds.put(out);
        }

        JSONArray outbounds = new JSONArray();
        JSONArray selectList = new JSONArray();
        if (tags.length() == 0) {
            selectList.put("direct");
            outbounds.put(new JSONObject()
                    .put("type", "selector")
                    .put("tag", "proxy")
                    .put("outbounds", selectList)
                    .put("default", "direct"));
        } else {
            selectList.put("auto");
            for (int i = 0; i < tags.length(); i++) selectList.put(tags.getString(i));
            selectList.put("direct");
            outbounds.put(new JSONObject()
                    .put("type", "selector")
                    .put("tag", "proxy")
                    .put("outbounds", selectList)
                    .put("default", "auto"));
            outbounds.put(new JSONObject()
                    .put("type", "urltest")
                    .put("tag", "auto")
                    .put("outbounds", tags)
                    .put("url", TEST_URL)
                    .put("interval", "10m")
                    .put("tolerance", 50));
        }
        for (int i = 0; i < nodeOutbounds.length(); i++) outbounds.put(nodeOutbounds.get(i));
        outbounds.put(new JSONObject().put("type", "direct").put("tag", "direct"));
        root.put("outbounds", outbounds);

        JSONArray rules = new JSONArray();
        rules.put(new JSONObject().put("ip_is_private", true).put("outbound", "direct"));
        root.put("route", new JSONObject()
                .put("auto_detect_interface", true)
                .put("rules", rules)
                .put("final", "proxy"));
        return root.toString(2);
    }

    /** 生成分享链接（每行一个）并整体 Base64，兼容 NekoBox / v2rayN 等通用订阅。 */
    public static String buildShareLinksBase64(List<Proxy> nodes) {
        return Base64.encodeToString(buildShareLinks(nodes).getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);
    }

    /** 生成分享链接文本（每行一个），NekoBox / v2rayN 可直接作为链接订阅内容。 */
    public static String buildShareLinks(List<Proxy> nodes) {
        StringBuilder sb = new StringBuilder();
        if (nodes != null) {
            int idx = 0;
            for (Proxy p : nodes) {
                if (p == null || !singBoxCompatible(p.protocol)) continue;
                String proto = p.protocol.toLowerCase(Locale.ROOT);
                String scheme;
                if ("https".equals(proto)) {
                    scheme = "https";
                } else if ("http".equals(proto)) {
                    scheme = "http";
                } else if ("socks4".equals(proto)) {
                    scheme = "socks4";
                } else {
                    scheme = "socks5";
                }
                String name = nodeName(idx, p);
                idx++;
                if (sb.length() > 0) sb.append('\n');
                sb.append(scheme).append("://");
                if (p.hasCredentials()) {
                    sb.append(urlEncode(p.username)).append(':')
                            .append(urlEncode(p.password == null ? "" : p.password)).append('@');
                }
                sb.append(p.ip).append(':').append(p.port)
                        .append('#').append(urlEncode(name));
            }
        }
        return sb.toString();
    }

    private static String urlEncode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }
}
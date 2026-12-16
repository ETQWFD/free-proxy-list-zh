package com.etc.freeproxylist;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 订阅内容生成器：把筛选好的节点转换成其他代理客户端可导入的格式。
 * - Clash Meta / Mihomo：标准 Clash YAML（HTTP / HTTPS / SOCKS5；SOCKS4 不受 Clash 支持会被跳过）
 * - sing-box：完整 JSON 配置（HTTP / HTTPS / SOCKS4 / SOCKS5 全支持）
 * - NekoBox / v2rayN 等通用订阅：一行一个分享链接后整体 Base64
 */
public final class SubscriptionBuilder {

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

    /** 生成 Clash Meta / Mihomo 可直接导入的标准订阅 YAML。 */
    public static String buildClashYaml(List<Proxy> nodes) {
        List<Proxy> compat = clashCompatible(nodes);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("# Free Proxy List ZH v1.3.0 - Clash Meta / Mihomo Subscription\n");
        sb.append("# proxies: ").append(compat.size()).append("\n");
        sb.append("mixed-port: 7890\n");
        sb.append("allow-lan: false\n");
        sb.append("mode: rule\n");
        sb.append("log-level: info\n");
        sb.append("ipv6: false\n");
        if (compat.isEmpty()) sb.append("proxies: []\n");
        else sb.append("proxies:\n");
        List<String> names = new ArrayList<>();
        for (int i = 0; i < compat.size(); i++) {
            Proxy p = compat.get(i);
            String name = nodeName(i, p);
            names.add(name);
            String proto = p.protocol.toLowerCase(Locale.ROOT);
            sb.append("  - name: ").append(yamlQuote(name)).append('\n');
            if ("socks5".equals(proto)) {
                sb.append("    type: socks5\n");
                sb.append("    server: ").append(yamlQuote(p.ip)).append('\n');
                sb.append("    port: ").append(p.port).append('\n');
                sb.append("    udp: false\n");
            } else {
                sb.append("    type: http\n");
                sb.append("    server: ").append(yamlQuote(p.ip)).append('\n');
                sb.append("    port: ").append(p.port).append('\n');
                if ("https".equals(proto)) {
                    sb.append("    tls: true\n");
                    sb.append("    skip-cert-verify: true\n");
                }
            }
        }
        sb.append("proxy-groups:\n");
        sb.append("  - name: \"PROXY\"\n");
        sb.append("    type: select\n");
        sb.append("    proxies:\n");
        if (names.isEmpty()) {
            sb.append("      - DIRECT\n");
        } else {
            for (String name : names) sb.append("      - ").append(yamlQuote(name)).append('\n');
        }
        sb.append("rules:\n");
        sb.append("  - IP-CIDR,127.0.0.0/8,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,10.0.0.0/8,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,172.16.0.0/12,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,192.168.0.0/16,DIRECT,no-resolve\n");
        sb.append("  - MATCH,PROXY\n");
        return sb.toString();
    }

    /** 生成 sing-box 可直接作为配置导入的 JSON（全协议支持）。 */
    public static String buildSingBoxJson(List<Proxy> nodes) throws Exception {
        List<Proxy> list = nodes == null ? new ArrayList<>() : nodes;
        JSONObject root = new JSONObject();
        root.put("log", new JSONObject().put("level", "warn"));

        JSONArray inbounds = new JSONArray();
        inbounds.put(new JSONObject()
                .put("type", "mixed")
                .put("tag", "mixed-in")
                .put("listen", "127.0.0.1")
                .put("listen_port", 2080));
        root.put("inbounds", inbounds);

        JSONArray tags = new JSONArray();
        JSONArray nodeOutbounds = new JSONArray();
        for (int i = 0; i < list.size(); i++) {
            Proxy p = list.get(i);
            if (p == null || p.protocol == null) continue;
            String proto = p.protocol.toLowerCase(Locale.ROOT);
            if (!("http".equals(proto) || "https".equals(proto)
                    || "socks4".equals(proto) || "socks5".equals(proto))) continue;
            String tag = nodeName(tags.length(), p);
            tags.put(tag);
            JSONObject out = new JSONObject();
            out.put("tag", tag);
            out.put("server", p.ip);
            out.put("server_port", p.port);
            if ("http".equals(proto) || "https".equals(proto)) {
                out.put("type", "http");
                if ("https".equals(proto)) {
                    out.put("tls", new JSONObject()
                            .put("enabled", true)
                            .put("server_name", p.ip)
                            .put("insecure", true));
                }
            } else {
                out.put("type", "socks");
                out.put("version", "socks4".equals(proto) ? "4" : "5");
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
            outbounds.put(new JSONObject()
                    .put("type", "selector")
                    .put("tag", "proxy")
                    .put("outbounds", selectList)
                    .put("default", "auto"));
            outbounds.put(new JSONObject()
                    .put("type", "urltest")
                    .put("tag", "auto")
                    .put("outbounds", tags)
                    .put("url", "http://www.gstatic.com/generate_204")
                    .put("interval", "10m")
                    .put("tolerance", 50));
        }
        for (int i = 0; i < nodeOutbounds.length(); i++) outbounds.put(nodeOutbounds.get(i));
        outbounds.put(new JSONObject().put("type", "direct").put("tag", "direct"));
        root.put("outbounds", outbounds);
        root.put("route", new JSONObject()
                .put("auto_detect_interface", true)
                .put("final", "proxy"));
        return root.toString(2);
    }

    /** 生成分享链接（每行一个）并整体 Base64，兼容 NekoBox / v2rayN 等通用订阅。 */
    public static String buildShareLinksBase64(List<Proxy> nodes) {
        StringBuilder sb = new StringBuilder();
        if (nodes != null) {
            int idx = 0;
            for (Proxy p : nodes) {
                if (p == null || p.protocol == null) continue;
                String proto = p.protocol.toLowerCase(Locale.ROOT);
                String scheme;
                if ("https".equals(proto)) {
                    scheme = "https";
                } else if ("http".equals(proto)) {
                    scheme = "http";
                } else if ("socks4".equals(proto)) {
                    scheme = "socks4";
                } else if ("socks5".equals(proto)) {
                    scheme = "socks5";
                } else {
                    continue;
                }
                String name = nodeName(idx, p);
                idx++;
                if (sb.length() > 0) sb.append('\n');
                sb.append(scheme).append("://").append(p.ip).append(':').append(p.port)
                        .append('#').append(urlEncode(name));
            }
        }
        return Base64.encodeToString(sb.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    private static String urlEncode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return s;
        }
    }
}
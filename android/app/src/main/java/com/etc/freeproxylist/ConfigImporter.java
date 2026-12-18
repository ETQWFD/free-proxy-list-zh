package com.etc.freeproxylist;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 自定义内核配置导入器：把用户自己的 Clash / mihomo YAML、sing-box JSON、
 * 分享链接（http / https / socks4 / socks5）解析成本应用可用的节点。
 * 解析失败的条目会计入 skipped，由界面提示有多少条被跳过（例如 ss / vmess / trojan 等本应用不支持的协议）。
 */
public final class ConfigImporter {

    /** 单次导入的节点上限，避免超大配置拖慢界面。 */
    static final int MAX_NODES = 5000;

    private ConfigImporter() {
    }

    /** 导入结果。 */
    public static final class Result {
        public final List<Proxy> nodes;
        public final int skipped;
        public final String format;

        Result(List<Proxy> nodes, int skipped, String format) {
            this.nodes = nodes;
            this.skipped = skipped;
            this.format = format;
        }

        public String summary() {
            StringBuilder sb = new StringBuilder();
            sb.append("识别格式：").append(format).append('\n');
            sb.append("可用节点：").append(nodes.size()).append(" 个");
            if (skipped > 0) sb.append("，跳过不支持的类型：").append(skipped).append(" 个");
            return sb.toString();
        }
    }

    /** 解析一段配置文本；无论格式是否识别都会返回结果对象（nodes 可能为空）。 */
    public static Result parse(String text) {
        if (text == null) return new Result(new ArrayList<>(), 0, "空内容");
        String t = text.replace("\uFEFF", "").trim();
        if (t.isEmpty()) return new Result(new ArrayList<>(), 0, "空内容");
        if (t.startsWith("{") || t.startsWith("[")) {
            Result json = parseSingBox(t);
            if (json != null) return json;
        }
        if (hasProxiesSection(t)) {
            return parseClash(t);
        }
        if (!t.contains("://")) {
            String decoded = tryBase64(t);
            if (decoded != null && decoded.contains("://")) {
                Result inner = parseLinks(decoded, "分享链接（Base64 订阅）");
                return inner;
            }
        }
        if (t.contains("://")) {
            return parseLinks(t, "分享链接");
        }
        return new Result(new ArrayList<>(), 0, "未识别的配置格式");
    }

    private static boolean hasProxiesSection(String text) {
        for (String line : text.split("\r?\n")) {
            String s = line.trim();
            if (s.equals("proxies:") || s.startsWith("proxies: ") || s.startsWith("proxies:\t")) {
                return true;
            }
        }
        return false;
    }

    private static String tryBase64(String text) {
        try {
            String compact = text.replaceAll("\\s", "");
            if (!compact.matches("[A-Za-z0-9+/=_-]{16,}")) return null;
            byte[] raw = android.util.Base64.decode(compact,
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
            return new String(raw, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable e) {
            return null;
        }
    }

    // ---------- Clash / mihomo YAML ----------

    private static Result parseClash(String text) {
        String[] lines = text.split("\r?\n", -1);
        int start = -1;
        int sectionIndent = 0;
        for (int i = 0; i < lines.length; i++) {
            String s = lines[i].trim();
            if (s.equals("proxies:") || s.startsWith("proxies: ") || s.startsWith("proxies:\t")) {
                start = i + 1;
                sectionIndent = indentOf(lines[i]);
                break;
            }
        }
        Map<String, Proxy> found = new LinkedHashMap<>();
        int skipped = 0;
        if (start >= 0) {
            Map<String, String> current = null;
            int entryIndent = -1;
            for (int i = start; i < lines.length; i++) {
                String raw = lines[i];
                String s = raw.trim();
                if (s.isEmpty() || s.startsWith("#")) continue;
                int ind = indentOf(raw);
                if (ind <= sectionIndent) break;
                if (s.startsWith("- ")) {
                    if (current != null) {
                        if (!flushClashEntry(current, found)) skipped++;
                    }
                    current = new LinkedHashMap<>();
                    entryIndent = ind;
                    String rest = s.substring(2).trim();
                    if (rest.startsWith("{")) {
                        parseInlineMap(rest, current);
                    } else if (!rest.isEmpty()) {
                        putKeyValue(rest, current);
                    }
                } else if (current != null && ind > entryIndent) {
                    putKeyValue(s, current);
                }
            }
            if (current != null) {
                if (!flushClashEntry(current, found)) skipped++;
            }
        }
        return new Result(new ArrayList<>(found.values()), skipped, "Clash / mihomo YAML");
    }

    private static int indentOf(String line) {
        int i = 0;
        while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) i++;
        return i;
    }

    private static void parseInlineMap(String body, Map<String, String> out) {
        String inner = body.trim();
        if (inner.startsWith("{")) inner = inner.substring(1);
        if (inner.endsWith("}")) inner = inner.substring(0, inner.length() - 1);
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        char quote = 0;
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < inner.length(); i++) {
            char c = inner.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
                cur.append(c);
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
                cur.append(c);
                continue;
            }
            if (c == '[' || c == '{') depth++;
            if (c == ']' || c == '}') depth--;
            if (c == ',' && depth == 0) {
                parts.add(cur.toString());
                cur.setLength(0);
                continue;
            }
            cur.append(c);
        }
        if (cur.length() > 0) parts.add(cur.toString());
        for (String part : parts) putKeyValue(part.trim(), out);
    }

    private static void putKeyValue(String line, Map<String, String> out) {
        int c = line.indexOf(':');
        if (c <= 0) return;
        String key = line.substring(0, c).trim().toLowerCase(Locale.ROOT);
        String value = line.substring(c + 1).trim();
        if (key.isEmpty()) return;
        out.put(key, unquote(value));
    }

    private static String unquote(String v) {
        String s = v;
        if (s.length() >= 2) {
            char a = s.charAt(0);
            char b = s.charAt(s.length() - 1);
            if ((a == '"' && b == '"') || (a == '\'' && b == '\'')) {
                s = s.substring(1, s.length() - 1);
            }
        }
        if (s.endsWith("}")) {
            int brace = s.indexOf('{');
            if (brace > 0) s = s.substring(0, brace).trim();
        }
        return s;
    }

    private static boolean flushClashEntry(Map<String, String> entry, Map<String, Proxy> out) {
        String type = lower(entry.get("type"));
        String server = trimToNull(entry.get("server"));
        int port = parseInt(entry.get("port"));
        if (type == null || server == null || port <= 0) return true; // 配置块自身无效，不计入跳过
        String protocol;
        boolean https = false;
        if ("http".equals(type)) {
            protocol = "http";
            String tls = lower(entry.get("tls"));
            if ("true".equals(tls) || "1".equals(tls)) {
                protocol = "https";
                https = true;
            }
        } else if ("https".equals(type)) {
            protocol = "https";
            https = true;
        } else if ("socks5".equals(type) || "socks".equals(type)) {
            protocol = "socks5";
            https = true;
        } else if ("socks4".equals(type)) {
            protocol = "socks4";
            https = true;
        } else {
            return false; // ss / vmess / trojan 等本应用不支持，计入跳过
        }
        addNode(out, protocol, https, server, port,
                trimToNull(entry.get("username")), entry.get("password"), entry.get("name"));
        return true;
    }

    // ---------- sing-box JSON ----------

    private static Result parseSingBox(String text) {
        JSONObject root;
        try {
            root = new JSONObject(text);
        } catch (Throwable e) {
            return null;
        }
        JSONArray arr = root.optJSONArray("outbounds");
        if (arr == null) return null;
        Map<String, Proxy> found = new LinkedHashMap<>();
        int skipped = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String type = lower(o.optString("type", ""));
            if (type.isEmpty()) continue;
            if ("selector".equals(type) || "urltest".equals(type) || "direct".equals(type)
                    || "block".equals(type) || "dns".equals(type)) {
                continue;
            }
            String server = trimToNull(o.optString("server", ""));
            int port = o.optInt("server_port", 0);
            if (server == null || port <= 0) {
                skipped++;
                continue;
            }
            String protocol;
            boolean https = false;
            if ("http".equals(type)) {
                JSONObject tls = o.optJSONObject("tls");
                boolean tlsOn = tls != null && tls.optBoolean("enabled", false);
                protocol = tlsOn ? "https" : "http";
                https = true;
            } else if ("socks".equals(type)) {
                protocol = "4".equals(o.optString("version", "5")) ? "socks4" : "socks5";
                https = true;
            } else {
                skipped++;
                continue;
            }
            String user = trimToNull(o.optString("username", ""));
            String pass = o.has("password") ? o.optString("password", "") : null;
            addNode(found, protocol, https, server, port, user, pass,
                    trimToNull(o.optString("tag", "")));
        }
        return new Result(new ArrayList<>(found.values()), skipped, "sing-box JSON");
    }

    // ---------- 分享链接 ----------

    private static Result parseLinks(String text, String format) {
        Map<String, Proxy> found = new LinkedHashMap<>();
        int skipped = 0;
        for (String line : text.split("\r?\n")) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            int scheme = s.indexOf("://");
            if (scheme <= 0) {
                skipped++;
                continue;
            }
            String proto = s.substring(0, scheme).toLowerCase(Locale.ROOT);
            String normalized;
            boolean https = true;
            if ("http".equals(proto)) {
                normalized = "http";
            } else if ("https".equals(proto)) {
                normalized = "https";
            } else if ("socks4".equals(proto) || "socks4a".equals(proto)) {
                normalized = "socks4";
            } else if ("socks5".equals(proto) || "socks5h".equals(proto) || "socks".equals(proto)) {
                normalized = "socks5";
            } else {
                skipped++;
                continue;
            }
            String body = s.substring(scheme + 3);
            int hash = body.indexOf('#');
            if (hash >= 0) body = body.substring(0, hash);
            int question = body.indexOf('?');
            if (question >= 0) body = body.substring(0, question);
            String user = null;
            String pass = null;
            int at = body.lastIndexOf('@');
            if (at >= 0) {
                String cred = body.substring(0, at);
                body = body.substring(at + 1);
                int colon = cred.indexOf(':');
                if (colon >= 0) {
                    user = decode(cred.substring(0, colon));
                    pass = decode(cred.substring(colon + 1));
                } else {
                    user = decode(cred);
                    pass = "";
                }
            }
            int slash = body.indexOf('/');
            if (slash >= 0) body = body.substring(0, slash);
            String host;
            int port;
            if (body.startsWith("[")) {
                int close = body.indexOf(']');
                if (close <= 0) {
                    skipped++;
                    continue;
                }
                host = body.substring(1, close);
                int colon = body.indexOf(':', close);
                port = colon > 0 ? parseInt(body.substring(colon + 1)) : 0;
            } else {
                int colon = body.lastIndexOf(':');
                if (colon <= 0) {
                    skipped++;
                    continue;
                }
                host = body.substring(0, colon);
                port = parseInt(body.substring(colon + 1));
            }
            if (host.isEmpty() || port <= 0 || port > 65535) {
                skipped++;
                continue;
            }
            addNode(found, normalized, https, host, port, user, pass, null);
        }
        return new Result(new ArrayList<>(found.values()), skipped, format);
    }

    private static void addNode(Map<String, Proxy> out, String protocol, boolean https,
                                String server, int port, String user, String pass, String name) {
        if (out.size() >= MAX_NODES) return;
        String host = server.trim();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        StringBuilder addr = new StringBuilder();
        addr.append(protocol).append("://");
        if (user != null && !user.isEmpty()) {
            addr.append(user).append(':').append(pass == null ? "" : pass).append('@');
        }
        addr.append(host).append(':').append(port);
        String key = addr.toString();
        if (out.containsKey(key)) return;
        String display = name == null || name.trim().isEmpty() ? "自定义配置" : name.trim();
        out.put(key, new Proxy(key, protocol, host, port, https, "自定义", 0,
                "ZZ", "自定义节点", display, user, pass));
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }

    private static String lower(String s) {
        String v = trimToNull(s);
        return v == null ? null : v.toLowerCase(Locale.ROOT);
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static int parseInt(String s) {
        if (s == null) return 0;
        String t = s.trim();
        int space = t.indexOf(' ');
        if (space > 0) t = t.substring(0, space);
        try {
            return Integer.parseInt(t);
        } catch (Throwable e) {
            return 0;
        }
    }
}
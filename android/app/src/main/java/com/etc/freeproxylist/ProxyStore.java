package com.etc.freeproxylist;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 负责解析内置 / 原仓库在线代理数据、中文城市映射以及缓存在线同步结果。 */
public final class ProxyStore {
    public static final String ASSET_DATA = "proxies.json";
    public static final String ASSET_META = "meta.json";
    public static final String ASSET_CITY_MAP = "city_zh_map.json";
    public static final String ONLINE_DATA = "proxies_online.json";
    public static final String ONLINE_META = "meta_online.json";

    public static final String SOURCE_BUILTIN = "builtin";
    public static final String SOURCE_ONLINE = "online";
    public static final String SOURCE_UPSTREAM = "upstream";

    private static volatile Map<String, String> cityMap;
    private static volatile Map<String, String> pairMap;

    public static class LoadResult {
        public final List<Proxy> list;
        public final String timestamp;
        public final boolean fromOnline;
        public final String source;

        public LoadResult(List<Proxy> list, String timestamp, boolean fromOnline) {
            this(list, timestamp, fromOnline, fromOnline ? SOURCE_ONLINE : SOURCE_BUILTIN);
        }

        public LoadResult(List<Proxy> list, String timestamp, boolean fromOnline, String source) {
            this.list = list;
            this.timestamp = timestamp == null ? "" : timestamp;
            this.fromOnline = fromOnline;
            this.source = source == null ? (fromOnline ? SOURCE_ONLINE : SOURCE_BUILTIN) : source;
        }
    }

    private ProxyStore() {
    }

    /** 优先加载上次同步的在线数据；不存在或损坏时回退到安装包内置数据。 */
    public static LoadResult loadLocal(Context context) throws Exception {
        ensureCityMaps(context);
        File dataFile = new File(context.getFilesDir(), ONLINE_DATA);
        File metaFile = new File(context.getFilesDir(), ONLINE_META);
        if (dataFile.isFile()) {
            try {
                List<Proxy> list = parseArrayInternal(readFile(dataFile), context);
                if (!list.isEmpty()) {
                    String ts = "";
                    String source = SOURCE_ONLINE;
                    if (metaFile.isFile()) {
                        String meta = readFile(metaFile);
                        ts = parseTimestamp(meta);
                        source = parseSource(meta);
                    }
                    return new LoadResult(list, ts, true, source);
                }
            } catch (Exception ignored) {
                // 在线数据损坏：删除并回退内置数据
                //noinspection ResultOfMethodCallIgnored
                dataFile.delete();
                //noinspection ResultOfMethodCallIgnored
                metaFile.delete();
            }
        }
        String dataJson = readAsset(context, ASSET_DATA);
        List<Proxy> list = parseArrayInternal(dataJson, context);
        String ts = "";
        try {
            ts = parseTimestamp(readAsset(context, ASSET_META));
        } catch (Exception ignored) {
        }
        return new LoadResult(list, ts, false, SOURCE_BUILTIN);
    }

    /** 读取城市中文映射表（assets/city_zh_map.json），只需加载一次。 */
    public static void ensureCityMaps(Context context) {
        if (cityMap != null && pairMap != null) return;
        synchronized (ProxyStore.class) {
            if (cityMap != null && pairMap != null) return;
            Map<String, String> cm = new HashMap<>();
            Map<String, String> pm = new HashMap<>();
            try {
                JSONObject root = new JSONObject(readAsset(context.getApplicationContext(), ASSET_CITY_MAP));
                JSONObject c = root.optJSONObject("city_map");
                if (c != null) {
                    for (java.util.Iterator<String> it = c.keys(); it.hasNext(); ) {
                        String k = it.next();
                        cm.put(k, c.optString(k, k));
                    }
                }
                JSONObject p = root.optJSONObject("pair_map");
                if (p != null) {
                    for (java.util.Iterator<String> it = p.keys(); it.hasNext(); ) {
                        String k = it.next();
                        pm.put(k, p.optString(k, k));
                    }
                }
            } catch (Exception ignored) {
                // 映射缺失时退回保留原文城市名，不影响主流程
            }
            pairMap = pm;
            cityMap = cm;
        }
    }

    private static String readAsset(Context context, String name) throws IOException {
        try (InputStream in = context.getAssets().open(name)) {
            return readStream(in);
        }
    }

    /** 不加载城市映射的解析入口（兼容已有调用与测试）。 */
    public static List<Proxy> parseArray(String json) throws Exception {
        return parseArrayInternal(json, null);
    }

    /** 解析数据并将英文城市名按内置映射表转换为中文（用于原仓库英文数据）。 */
    public static List<Proxy> parseArray(String json, Context context) throws Exception {
        ensureCityMaps(context);
        return parseArrayInternal(json, context);
    }

    private static List<Proxy> parseArrayInternal(String json, Context localizeContext) throws Exception {
        JSONArray arr = new JSONArray(json);
        List<Proxy> list = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String protocol = o.optString("protocol", "").trim().toLowerCase(Locale.ROOT);
            String ip = o.optString("ip", "").trim();
            int port = o.optInt("port", 0);
            if (ip.isEmpty() || port <= 0) continue;
            String proxy = o.optString("proxy", "");
            if (proxy.isEmpty() && !protocol.isEmpty()) {
                proxy = protocol + "://" + ip + ":" + port;
            }
            boolean https = o.optBoolean("https", false);
            String anonym = normalizeAnonymity(o.optString("anonymity", ""));
            int score = o.optInt("score", 1);
            JSONObject geo = o.optJSONObject("geolocation");
            String countryCode = "ZZ";
            String rawCity = "";
            if (geo != null) {
                countryCode = geo.optString("country", "ZZ").trim();
                rawCity = geo.optString("city", "").trim();
                if (countryCode.isEmpty()) countryCode = "ZZ";
            }
            String city = localizeContext != null ? translateCity(rawCity, countryCode) : normalizeCity(rawCity);
            list.add(new Proxy(proxy, protocol, ip, port, https, anonym, score,
                    countryCode, CountryNames.zh(countryCode), city));
        }
        return list;
    }

    /** 把英文 / 中文城市名统一为中文显示；无通用译名时保留原文。 */
    public static String translateCity(String rawCity, String countryCode) {
        String v = rawCity == null ? "" : rawCity.trim();
        if (v.isEmpty() || "unknown".equalsIgnoreCase(v) || "未知".equals(v)) {
            return "未知";
        }
        Map<String, String> pm = pairMap;
        if (pm != null) {
            String cc = countryCode == null ? "" : countryCode.trim();
            String hit = pm.get(v + "|" + cc);
            if (hit == null) hit = pm.get(v + "|" + cc.toUpperCase(Locale.ROOT));
            if (hit != null && !hit.isEmpty()) return hit;
        }
        Map<String, String> cm = cityMap;
        if (cm != null) {
            String hit = cm.get(v);
            if (hit != null && !hit.isEmpty()) return hit;
        }
        return normalizeCity(v);
    }

    /** 兼容英文原版与中文版数据中的匿名度写法。 */
    public static String normalizeAnonymity(String raw) {
        String v = raw == null ? "" : raw.trim();
        switch (v.toLowerCase(Locale.ROOT)) {
            case "transparent":
            case "透明":
                return "透明";
            case "anonymous":
            case "匿名":
                return "匿名";
            case "elite":
            case "高匿":
                return "高匿";
            default:
                return v.isEmpty() ? "未知" : v;
        }
    }

    public static String normalizeCity(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty() || "unknown".equalsIgnoreCase(v) || "未知".equals(v)) {
            return "未知";
        }
        return v;
    }

    public static String parseTimestamp(String metaJson) {
        try {
            JSONObject o = new JSONObject(metaJson);
            return o.optString("timestamp", "");
        } catch (Exception e) {
            return "";
        }
    }

    public static String parseSource(String metaJson) {
        try {
            JSONObject o = new JSONObject(metaJson);
            String s = o.optString("source", "");
            return s.isEmpty() ? SOURCE_ONLINE : s;
        } catch (Exception e) {
            return SOURCE_ONLINE;
        }
    }

    public static void saveOnline(Context context, String dataJson, String metaJson) throws IOException {
        File dir = context.getFilesDir();
        writeFileAtomic(new File(dir, ONLINE_DATA), dataJson);
        writeFileAtomic(new File(dir, ONLINE_META), metaJson);
    }

    private static void writeFileAtomic(File target, String content) throws IOException {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
            try {
                out.getFD().sync();
            } catch (IOException ignored) {
            }
        }
        if (target.exists() && !target.delete()) {
            throw new IOException("无法替换旧文件：" + target);
        }
        if (!tmp.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("无法写入文件：" + target);
        }
    }

    public static String readFile(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            return readStream(in);
        }
    }

    public static String readStream(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        int total = 0;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > 40 * 1024 * 1024) {
                throw new IOException("数据文件过大");
            }
            out.write(buf, 0, n);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
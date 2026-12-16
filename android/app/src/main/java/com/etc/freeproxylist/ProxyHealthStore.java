package com.etc.freeproxylist;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * 本机节点健康记录持久化（按上游数据时间戳隔离）：
 * - 保存真实 HTTPS 测速结果与测速时间；重启后可用结果只信任最近 30 分钟内的记录；
 * - 保存已从列表移除的失效节点集合，原仓库每 5 分钟重新拉取同一批数据时不会把已淘汰节点复活；
 * - 原仓库数据时间戳变化（真正刷新出新一批节点）时自动丢弃旧记录，从头验证。
 */
final class ProxyHealthStore {

    static final String FILE_NAME = "health_cache.json";
    /** 可用测速结果在本机缓存中最多信任 30 分钟。 */
    static final long ALIVE_MAX_AGE_MS = 30 * 60 * 1000L;

    static final class Snapshot {
        String listStamp = "";
        final Map<String, String> results = new HashMap<>();
        final Map<String, Long> testedAt = new HashMap<>();
        final Set<String> removed = new HashSet<>();
    }

    private ProxyHealthStore() {
    }

    static boolean isAliveMessage(String message) {
        return message != null && message.startsWith("延迟");
    }

    static boolean isDeadMessage(String message) {
        return message != null && message.startsWith("不可用：");
    }

    static Snapshot load(File dir, String expectedStamp, long now) {
        Snapshot empty = new Snapshot();
        if (dir == null) return empty;
        File file = new File(dir, FILE_NAME);
        if (!file.isFile()) return empty;
        try {
            String text = readFile(file);
            JSONObject root = new JSONObject(text);
            String stamp = root.optString("listStamp", "");
            if (expectedStamp != null && !expectedStamp.isEmpty() && !expectedStamp.equals(stamp)) {
                return empty;
            }
            Snapshot snap = new Snapshot();
            snap.listStamp = stamp;
            JSONObject entries = root.optJSONObject("entries");
            if (entries != null) {
                for (Iterator<String> it = entries.keys(); it.hasNext(); ) {
                    String key = it.next();
                    JSONObject item = entries.optJSONObject(key);
                    if (item == null) continue;
                    String msg = item.optString("m", "");
                    long t = item.optLong("t", 0L);
                    if (msg.isEmpty() || "检测中…".equals(msg)) continue;
                    if (isAliveMessage(msg)) {
                        // 可用状态有时效：太旧的结果不再当作当前可用，避免给出已经失效的“优质节点”
                        if (t <= 0L || now - t > ALIVE_MAX_AGE_MS || now < t - 60_000L) continue;
                    }
                    snap.results.put(key, msg);
                    snap.testedAt.put(key, t);
                }
            }
            JSONArray removed = root.optJSONArray("removed");
            if (removed != null) {
                for (int i = 0; i < removed.length(); i++) {
                    String key = removed.optString(i, "");
                    if (!key.isEmpty()) snap.removed.add(key);
                }
            }
            return snap;
        } catch (Exception ignored) {
            return empty;
        }
    }

    static void save(File dir, String stamp, Map<String, String> results,
                     Map<String, Long> testedAt, Set<String> removed, long now) throws IOException {
        if (dir == null) return;
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建健康记录目录");
        JSONObject root = new JSONObject();
        try {
            root.put("listStamp", stamp == null ? "" : stamp);
            JSONObject entries = new JSONObject();
            if (results != null) {
                for (Map.Entry<String, String> e : results.entrySet()) {
                    String key = e.getKey();
                    String msg = e.getValue();
                    if (key == null || msg == null || "检测中…".equals(msg)) continue;
                    JSONObject item = new JSONObject();
                    item.put("m", msg);
                    Long t = testedAt == null ? null : testedAt.get(key);
                    item.put("t", t == null ? now : t.longValue());
                    entries.put(key, item);
                }
            }
            root.put("entries", entries);
            JSONArray arr = new JSONArray();
            if (removed != null) {
                for (String key : removed) {
                    if (key != null && !key.isEmpty()) arr.put(key);
                }
            }
            root.put("removed", arr);
        } catch (Exception e) {
            throw new IOException("构造健康记录失败：" + e.getMessage());
        }
        File target = new File(dir, FILE_NAME);
        File tmp = new File(dir, FILE_NAME + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(root.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
            try {
                out.getFD().sync();
            } catch (IOException ignored) {
            }
        }
        if (target.exists() && !target.delete()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("无法替换健康记录文件");
        }
        if (!tmp.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("无法写入健康记录文件");
        }
    }

    private static String readFile(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }
}
package com.etc.freeproxylist;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 自定义节点存储：保存用户导入的配置里可用的节点（http / https / socks4 / socks5），
 * 同时原样保存用户导入的配置文本，供订阅服务以 /custom 原样提供下载。
 * 数据落在应用私有目录 custom_nodes/，卸载即清除。
 */
public final class CustomNodesStore {

    private static final String DIR = "custom_nodes";
    private static final String NODES = "nodes.json";
    private static final String RAW = "raw_config";
    private static final String RAW_NAME = "raw_name.txt";
    private static final Object LOCK = new Object();

    private CustomNodesStore() {
    }

    public static File dir(Context context) {
        File d = new File(context.getFilesDir(), DIR);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** 读取全部自定义节点（按导入顺序，去重）。 */
    public static List<Proxy> load(Context context) {
        synchronized (LOCK) {
            List<Proxy> out = new ArrayList<>();
            File f = new File(dir(context), NODES);
            if (!f.isFile()) return out;
            try {
                String text = readText(f);
                JSONArray arr = new JSONArray(text);
                Map<String, Proxy> uniq = new LinkedHashMap<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String protocol = o.optString("protocol", "");
                    String ip = o.optString("ip", "");
                    int port = o.optInt("port", 0);
                    if (protocol.isEmpty() || ip.isEmpty() || port <= 0) continue;
                    String user = o.has("username") ? o.optString("username", "") : null;
                    String pass = o.has("password") ? o.optString("password", "") : null;
                    Proxy p = new Proxy(o.optString("proxy", protocol + "://" + ip + ":" + port),
                            protocol, ip, port, o.optBoolean("https", true),
                            "自定义", 0, "ZZ", "自定义节点",
                            o.optString("city", "自定义配置"), user, pass);
                    uniq.put(p.key(), p);
                }
                out.addAll(uniq.values());
            } catch (Throwable ignored) {
            }
            return out;
        }
    }

    public static void save(Context context, List<Proxy> nodes) {
        synchronized (LOCK) {
            JSONArray arr = new JSONArray();
            if (nodes != null) {
                Map<String, Proxy> uniq = new LinkedHashMap<>();
                for (Proxy p : nodes) {
                    if (p == null) continue;
                    uniq.put(p.key(), p);
                }
                for (Proxy p : uniq.values()) {
                    JSONObject o = new JSONObject();
                    try {
                        o.put("proxy", p.proxy);
                        o.put("protocol", p.protocol);
                        o.put("ip", p.ip);
                        o.put("port", p.port);
                        o.put("https", p.https);
                        o.put("city", p.city == null ? "自定义配置" : p.city);
                        if (p.username != null) o.put("username", p.username);
                        if (p.password != null) o.put("password", p.password);
                    } catch (Throwable ignored) {
                    }
                    arr.put(o);
                }
            }
            try {
                writeText(new File(dir(context), NODES), arr.toString());
            } catch (IOException ignored) {
            }
        }
    }

    /** 合并导入节点（按 key 去重），返回合并后的总数。 */
    public static int add(Context context, List<Proxy> nodes) {
        synchronized (LOCK) {
            List<Proxy> all = load(context);
            Map<String, Proxy> uniq = new LinkedHashMap<>();
            for (Proxy p : all) uniq.put(p.key(), p);
            if (nodes != null) {
                for (Proxy p : nodes) {
                    if (p != null) uniq.put(p.key(), p);
                }
            }
            List<Proxy> merged = new ArrayList<>(uniq.values());
            save(context, merged);
            return merged.size();
        }
    }

    public static boolean remove(Context context, String key) {
        synchronized (LOCK) {
            List<Proxy> all = load(context);
            List<Proxy> keep = new ArrayList<>();
            boolean removed = false;
            for (Proxy p : all) {
                if (key != null && key.equals(p.key())) {
                    removed = true;
                } else {
                    keep.add(p);
                }
            }
            if (removed) save(context, keep);
            return removed;
        }
    }

    public static void clear(Context context) {
        synchronized (LOCK) {
            save(context, new ArrayList<>());
        }
    }

    // ---------- 原样配置 ----------

    /** 原样保存用户导入的配置文本，扩展名沿用原文件名。 */
    public static void saveRaw(Context context, String text, String fileName) {
        synchronized (LOCK) {
            try {
                String ext = extensionOf(fileName);
                File d = dir(context);
                File[] old = d.listFiles();
                if (old != null) {
                    for (File f : old) {
                        if (f.getName().startsWith(RAW + ".")) {
                            //noinspection ResultOfMethodCallIgnored
                            f.delete();
                        }
                    }
                }
                File target = new File(d, RAW + (ext.isEmpty() ? ".txt" : "." + ext));
                writeText(target, text == null ? "" : text);
                writeText(new File(dir(context), RAW_NAME),
                        (fileName == null || fileName.trim().isEmpty() ? "custom" + (ext.isEmpty() ? ".txt" : "." + ext)
                                : fileName.trim()));
            } catch (IOException ignored) {
            }
        }
    }

    /** 用户导入的原始配置文件；未导入过时返回 null。 */
    public static File rawFile(Context context) {
        synchronized (LOCK) {
            File d = dir(context);
            File[] files = d.listFiles();
            if (files == null) return null;
            for (File f : files) {
                String n = f.getName();
                if (n.startsWith(RAW + ".") && f.isFile() && f.length() > 0) return f;
            }
            return null;
        }
    }

    /** 原始配置的文件名（用于订阅下载时的文件名）。 */
    public static String rawFileName(Context context) {
        synchronized (LOCK) {
            try {
                File meta = new File(dir(context), RAW_NAME);
                if (!meta.isFile()) return "custom.yaml";
                String name = readText(meta).trim();
                return name.isEmpty() ? "custom.yaml" : name;
            } catch (IOException e) {
                return "custom.yaml";
            }
        }
    }

    public static void clearRaw(Context context) {
        synchronized (LOCK) {
            File d = dir(context);
            File[] files = d.listFiles();
            if (files == null) return;
            for (File f : files) {
                String n = f.getName();
                if (n.startsWith(RAW + ".") || n.equals(RAW_NAME)) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
    }

    static String extensionOf(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) return "";
        String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return ext.length() > 6 ? "" : ext;
    }

    private static String readText(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(64, f.length()));
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void writeText(File f, String text) throws IOException {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }
}
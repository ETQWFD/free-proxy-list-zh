package com.etc.freeproxylist;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.Locale;

/** 软件自身更新：解析本仓库 version.json / GitHub Release 信息、校验 APK。 */
public final class AppUpdater {

    public static final String RELEASE_PREFIX =
            "https://github.com/ETQWFD/free-proxy-list-zh/releases/download/";

    public static class UpdateInfo {
        public final int versionCode;
        public final String versionName;
        public final String apkUrl;
        public final String sha256;
        public final long size;
        public final String notes;

        public UpdateInfo(int versionCode, String versionName, String apkUrl,
                          String sha256, long size, String notes) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.apkUrl = apkUrl;
            this.sha256 = sha256 == null ? "" : sha256;
            this.size = size;
            this.notes = notes == null ? "" : notes;
        }
    }

    private AppUpdater() {
    }

    /** 版本号规则：major * 10000 + minor * 100 + patch，例如 1.1.0 -> 10100。 */
    public static int versionCodeFromName(String name) {
        if (name == null) return 0;
        String s = name.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        String[] parts = s.split("\\.");
        try {
            int major = parts.length > 0 ? Integer.parseInt(parts[0]) : 0;
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            int patch = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
            if (major < 0 || minor < 0 || patch < 0) return 0;
            return major * 10000 + minor * 100 + patch;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 只允许从本项目 GitHub 仓库的 Release 下载 APK。 */
    public static boolean isAllowedApkUrl(String url) {
        return url != null
                && url.startsWith(RELEASE_PREFIX)
                && url.endsWith(".apk")
                && !url.contains("..")
                && !url.contains(" ");
    }

    /** 解析仓库根目录的 version.json。 */
    public static UpdateInfo parseVersionJson(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        String versionName = o.optString("versionName", "").trim();
        int versionCode = o.optInt("versionCode", 0);
        if (versionCode <= 0) versionCode = versionCodeFromName(versionName);
        String apkUrl = o.optString("apkUrl", "").trim();
        if (versionCode <= 0 || !isAllowedApkUrl(apkUrl)) {
            throw new IllegalArgumentException("版本信息无效");
        }
        if (versionName.isEmpty()) versionName = "1.0.0";
        return new UpdateInfo(versionCode, versionName, apkUrl,
                o.optString("sha256", "").trim(),
                o.optLong("size", 0),
                o.optString("notes", "").trim());
    }

    /** 解析 GitHub Releases API 的 latest 响应（备用更新源）。 */
    public static UpdateInfo parseReleaseJson(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        String tag = o.optString("tag_name", "").trim();
        int code = versionCodeFromName(tag);
        if (code <= 0) throw new IllegalArgumentException("Release 版本号无效");
        JSONArray assets = o.optJSONArray("assets");
        if (assets == null) throw new IllegalArgumentException("Release 中没有安装包");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a == null) continue;
            String name = a.optString("name", "");
            String url = a.optString("browser_download_url", "").trim();
            if (name.endsWith(".apk") && isAllowedApkUrl(url)) {
                String versionName = tag.startsWith("v") || tag.startsWith("V")
                        ? tag.substring(1) : tag;
                return new UpdateInfo(code, versionName, url, "",
                        a.optLong("size", 0), o.optString("body", "").trim());
            }
        }
        throw new IllegalArgumentException("Release 中没有有效的 APK");
    }

    public static String humanSize(long bytes) {
        if (bytes <= 0) return "未知大小";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    public static String sha256(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }
}
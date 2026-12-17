package com.etc.freeproxylist;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 应用代理黑名单：勾选的应用在启用全局 VPN 代理时会被系统放行，
 * 不经过 VPN，直接使用手机原本的网络。
 */
public final class BypassAppsStore {

    public static final String KEY_BYPASS_APPS = "bypass_apps";

    public static final class AppInfo {
        public final String label;
        public final String packageName;
        public final boolean systemApp;

        public AppInfo(String label, String packageName, boolean systemApp) {
            this.label = label == null ? "" : label;
            this.packageName = packageName == null ? "" : packageName;
            this.systemApp = systemApp;
        }

        public String displayName() {
            return label + " · " + packageName;
        }
    }

    private BypassAppsStore() {
    }

    /** 读取已保存的黑名单包名集合（自动去空）。 */
    public static Set<String> load(Context context) {
        Set<String> out = new HashSet<>();
        if (context == null) return out;
        SharedPreferences sp = context.getSharedPreferences(ProxyVpnService.PREFS,
                Context.MODE_PRIVATE);
        Set<String> saved = sp.getStringSet(KEY_BYPASS_APPS, null);
        if (saved == null) return out;
        for (String value : saved) {
            if (value == null) continue;
            String pkg = value.trim();
            if (!pkg.isEmpty()) out.add(pkg);
        }
        return out;
    }

    /** 保存黑名单包名集合（去重、去空）。 */
    public static void save(Context context, Set<String> packages) {
        if (context == null) return;
        Set<String> clean = new HashSet<>();
        if (packages != null) {
            for (String value : packages) {
                if (value == null) continue;
                String pkg = value.trim();
                if (!pkg.isEmpty()) clean.add(pkg);
            }
        }
        context.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_BYPASS_APPS, clean).apply();
    }

    /** 生成传给 VpnService.Builder.addDisallowedApplication 的包名列表：本应用始终在首位，其他去重。 */
    public static List<String> resolveDisallowedPackages(String ownPackage, Set<String> bypassPackages) {
        List<String> out = new ArrayList<>();
        if (ownPackage != null) {
            String own = ownPackage.trim();
            if (!own.isEmpty()) out.add(own);
        }
        if (bypassPackages != null) {
            for (String value : bypassPackages) {
                if (value == null) continue;
                String pkg = value.trim();
                if (!pkg.isEmpty() && !out.contains(pkg)) out.add(pkg);
            }
        }
        return out;
    }

    /** 列出可供用户勾选的已安装应用（排除本应用自身），用户应用在前、系统应用在后。 */
    public static List<AppInfo> listInstalledApps(Context context) {
        List<AppInfo> out = new ArrayList<>();
        if (context == null) return out;
        Context app = context.getApplicationContext();
        PackageManager pm = app.getPackageManager();
        if (pm == null) return out;
        String own = app.getPackageName();
        List<ApplicationInfo> infos;
        try {
            infos = pm.getInstalledApplications(0);
        } catch (Throwable t) {
            return out;
        }
        if (infos == null) return out;
        for (ApplicationInfo info : infos) {
            if (info == null || info.packageName == null) continue;
            if (own != null && own.equals(info.packageName)) continue;
            String label = info.packageName;
            try {
                CharSequence cs = info.loadLabel(pm);
                if (cs != null && cs.toString().trim().length() > 0) {
                    label = cs.toString().trim();
                }
            } catch (Throwable ignored) {
            }
            boolean system = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            out.add(new AppInfo(label, info.packageName, system));
        }
        final Collator collator = Collator.getInstance(Locale.CHINA);
        Collections.sort(out, (a, b) -> {
            if (a.systemApp != b.systemApp) return a.systemApp ? 1 : -1;
            int c = collator.compare(a.label, b.label);
            if (c != 0) return c;
            return a.packageName.compareTo(b.packageName);
        });
        return out;
    }
}
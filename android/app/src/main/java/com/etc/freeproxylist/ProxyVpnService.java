package com.etc.freeproxylist;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import androidx.core.app.ServiceCompat;

import com.etc.freeproxylist.core.ClashCore;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 基于 Clash（mihomo）内核 + Android VpnService 的全局代理服务。
 *
 * 启动流程：
 * 1. 启动只监听 127.0.0.1 的 SOCKS5 中继（把当前节点协议转换为标准 SOCKS5 出口）；
 * 2. 生成 Clash 配置并加载 mihomo 内核；
 * 3. 通过 VpnService.Builder 建立 TUN 虚拟网卡（本应用自身加入放行列表避免回环）；
 * 4. 把 TUN fd 交给 mihomo，由 sing-tun 协议栈接管并转发到本地中继；
 * 5. 启动前台服务并常驻通知「已锁定」。
 */
public class ProxyVpnService extends VpnService {

    public static final String ACTION_START = "com.etc.freeproxylist.action.START_PROXY";
    public static final String ACTION_STOP = "com.etc.freeproxylist.action.STOP_PROXY";
    public static final String ACTION_STATE = "com.etc.freeproxylist.action.PROXY_STATE";

    public static final String EXTRA_PROXY = "proxy_key";
    public static final String EXTRA_PROTOCOL = "protocol";
    public static final String EXTRA_IP = "ip";
    public static final String EXTRA_PORT = "port";
    public static final String EXTRA_LABEL = "label";
    public static final String EXTRA_USER = "proxy_user";
    public static final String EXTRA_PASS = "proxy_pass";
    public static final String EXTRA_ACTIVE = "active";
    public static final String EXTRA_ERROR = "error";

    public static final String PREFS = "proxy_prefs";
    public static final String KEY_ACTIVE_PROXY = "active_proxy_key";
    public static final String KEY_ACTIVE_LABEL = "active_proxy_label";
    public static final String KEY_ACTIVE_SINCE = "active_proxy_since";
    public static final String KEY_VPN_ERROR = "vpn_last_error";

    private static final String CHANNEL_ID = "proxy_vpn_status";
    private static final String CHANNEL_NAME = "全局代理状态";
    private static final int NOTIFY_ID = 12001;

    private static final String TUN_GATEWAY_ADDRESS = "172.19.0.1";
    private static final int TUN_PREFIX = 30;
    private static final String TUN_PORTAL = "172.19.0.2";
    private static final String TUN_DNS = "172.19.0.2";
    private static final String TUN_GATEWAY_PREFIX = "172.19.0.1/30";
    private static final String TUN_STACK = "mips";
    private static final String TUN_DNS_HIJACK = "0.0.0.0";
    private static final String TUN_DEVICE = "tun0";
    private static final int TUN_MTU = 9000;

    private static volatile boolean sRunning;

    private final Object lock = new Object();
    private final AtomicInteger generation = new AtomicInteger();

    private ExecutorService worker;
    private LocalProxyRelay relay;
    private boolean coreInitialized;
    private boolean tunStarted;
    private NotificationManager notificationManager;

    /** 当前是否已成功建立全局代理。 */
    public static boolean isRunning() {
        return sRunning;
    }

    /** 读取当前活动节点 key（未启用返回 null）。 */
    public static String activeProxyKey(Context context) {
        String value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ACTIVE_PROXY, null);
        return value == null || value.isEmpty() ? null : value;
    }

    public static String activeProxyLabel(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ACTIVE_LABEL, "");
    }

    /** 清掉可能残留的活动状态（应用被系统回收后重新打开时调用）。 */
    public static void clearStaleStateIfNotRunning(Context context) {
        if (sRunning) return;
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.contains(KEY_ACTIVE_PROXY) || sp.contains(KEY_ACTIVE_LABEL)) {
            sp.edit().remove(KEY_ACTIVE_PROXY).remove(KEY_ACTIVE_LABEL)
                    .remove(KEY_ACTIVE_SINCE).apply();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "proxy-vpn-worker");
            t.setDaemon(true);
            return t;
        });
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        ensureChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            requestStop(null, startId);
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            requestStop(null, startId);
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(action)) {
            requestStop(null, startId);
            return START_NOT_STICKY;
        }

        final String proxyKey = safe(intent.getStringExtra(EXTRA_PROXY));
        final String protocol = safe(intent.getStringExtra(EXTRA_PROTOCOL));
        final String ip = safe(intent.getStringExtra(EXTRA_IP));
        final int port = intent.getIntExtra(EXTRA_PORT, 0);
        final String label = safe(intent.getStringExtra(EXTRA_LABEL));
        final String user = safe(intent.getStringExtra(EXTRA_USER));
        final String pass = safe(intent.getStringExtra(EXTRA_PASS));
        if (proxyKey.isEmpty() || ip.isEmpty() || port <= 0 || port > 65535) {
            requestStop("代理参数无效", startId);
            return START_NOT_STICKY;
        }

        final int gen = generation.incrementAndGet();
        sRunning = false;
        clearActivePrefs();
        ensureChannel();
        startForegroundCompat(buildNotification("正在启动代理…", "正在加载 Clash 内核", false));
        notifyState(false, null);

        worker.execute(() -> startInternal(gen, proxyKey, protocol, ip, port, label, user, pass));
        return START_NOT_STICKY;
    }

    @Override
    public void onRevoke() {
        requestStop("VPN 已被系统或其他应用断开", -1);
        super.onRevoke();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // 用户从最近任务划掉应用时，立即结束后台代理，避免通知、VPN 与进程残留。
        requestStop(null, -1);
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        generation.incrementAndGet();
        synchronized (lock) {
            teardownLocked();
        }
        sRunning = false;
        clearActivePrefs();
        stopForegroundCompat();
        if (notificationManager != null) notificationManager.cancel(NOTIFY_ID);
        if (worker != null) worker.shutdownNow();
        super.onDestroy();
    }

    /**
     * 立即撤销界面与通知状态，再在后台线程彻底关闭 TUN、内核、本地中继并停止服务。
     * 即使启动流程仍在排队，generation 递增也会让旧的启动任务在检查点自行清理退出。
     */
    private void requestStop(final String reason, final int stopId) {
        generation.incrementAndGet();
        sRunning = false;
        clearActivePrefs();
        stopForegroundCompat();
        if (notificationManager != null) notificationManager.cancel(NOTIFY_ID);
        notifyState(false, reason);
        if (worker == null || worker.isShutdown()) {
            synchronized (lock) {
                teardownLocked();
            }
            if (stopId > 0) stopSelf(stopId); else stopSelf();
            return;
        }
        worker.execute(() -> {
            stopInternal(reason);
            if (stopId > 0) stopSelf(stopId); else stopSelf();
        });
    }

    private void startInternal(int gen, String proxyKey, String protocol, String ip, int port,
                               String label, String user, String pass) {
        synchronized (lock) {
            if (gen != generation.get()) {
                return;
            }
            teardownLocked();
            LocalProxyRelay newRelay = null;
            ParcelFileDescriptor pfd = null;
            int detachedFd = -1;
            try {
                if (!ClashCore.load()) {
                    throw new IOException("Clash 内核加载失败：当前设备架构不受支持");
                }
                newRelay = new LocalProxyRelay(protocol, ip, port,
                        user == null || user.isEmpty() ? null : user, pass);
                int relayPort = newRelay.start();
                relay = newRelay;
                int dnsPort = findFreeLoopbackPort();
                String configYaml = ClashConfig.build(relayPort, dnsPort);

                File home = new File(getFilesDir(), "clash");
                if (!home.exists() && !home.mkdirs()) {
                    throw new IOException("无法创建内核数据目录");
                }
                int rc = ClashCore.nativeInit(home.getAbsolutePath(), currentVersionName(), configYaml);
                if (rc != 0) {
                    throw new IOException("Clash 内核配置加载失败（" + rc + "）：" + ClashCore.nativeLastError());
                }
                coreInitialized = true;
                if (gen != generation.get()) {
                    teardownLocked();
                    return;
                }

                VpnService.Builder builder = new VpnService.Builder();
                builder.setSession("免费代理列表");
                builder.setMtu(TUN_MTU);
                builder.addAddress(TUN_GATEWAY_ADDRESS, TUN_PREFIX);
                builder.addRoute("0.0.0.0", 0);
                builder.addDnsServer(TUN_DNS);
                builder.setBlocking(false);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    builder.setMetered(false);
                }
                Intent configureIntent = new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                builder.setConfigureIntent(PendingIntent.getActivity(this, 0, configureIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                // 本应用始终绕过 VPN（中继访问上游代理、Clash 访问本地中继直接走底层网络，避免回环）；
                // 再把用户应用黑名单里的应用加入放行列表，让它们直接使用手机原本网络
                for (String pkg : BypassAppsStore.resolveDisallowedPackages(
                        getPackageName(), BypassAppsStore.load(this))) {
                    try {
                        builder.addDisallowedApplication(pkg);
                    } catch (Exception ignored) {
                        // 应用已卸载或包名无效时跳过，不影响 VPN 启动
                    }
                }

                pfd = builder.establish();
                if (pfd == null) {
                    throw new IOException("系统未授权 VPN 或虚拟网卡建立失败");
                }
                if (gen != generation.get()) {
                    throw new IOException("启动已取消");
                }
                detachedFd = pfd.detachFd();
                pfd = null;
                int trc = ClashCore.nativeStartTun(detachedFd, TUN_STACK, TUN_GATEWAY_PREFIX,
                        TUN_PORTAL, TUN_DNS_HIJACK, TUN_DEVICE);
                if (trc != 0) {
                    // nativeStartTun 失败时 fd 仍归 Java 管理，需要主动关闭
                    try {
                        ParcelFileDescriptor.adoptFd(detachedFd).close();
                    } catch (Exception ignored) {
                    }
                    detachedFd = -1;
                    throw new IOException("Clash TUN 启动失败（" + trc + "）：" + ClashCore.nativeLastError());
                }
                detachedFd = -1;
                tunStarted = true;
                if (gen != generation.get()) {
                    teardownLocked();
                    clearActivePrefs();
                    return;
                }

                sRunning = true;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_ACTIVE_PROXY, proxyKey)
                        .putString(KEY_ACTIVE_LABEL, label)
                        .putLong(KEY_ACTIVE_SINCE, System.currentTimeMillis())
                        .remove(KEY_VPN_ERROR)
                        .apply();
                int bypassCount = BypassAppsStore.load(this).size();
                String notifyText = "全局代理运行中 · " + label
                        + (bypassCount > 0 ? " · 不代理 " + bypassCount + " 个应用" : "");
                Notification n = buildNotification("已锁定", notifyText, true);
                if (notificationManager != null) notificationManager.notify(NOTIFY_ID, n);
                notifyState(true, null);
            } catch (Throwable t) {
                teardownLocked();
                if (pfd != null) {
                    try {
                        pfd.close();
                    } catch (Exception ignored) {
                    }
                }
                if (detachedFd >= 0) {
                    try {
                        ParcelFileDescriptor.adoptFd(detachedFd).close();
                    } catch (Exception ignored) {
                    }
                }
                String msg = t.getMessage() == null ? "内核启动失败" : t.getMessage();
                sRunning = false;
                clearActivePrefs();
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_VPN_ERROR, msg).apply();
                notifyState(false, msg);
                stopForegroundCompat();
                stopSelf();
            }
        }
    }

    /** 只能由 worker 线程或 onDestroy 调用，资源清理幂等。 */
    private void teardownLocked() {
        if (coreInitialized) {
            try {
                if (tunStarted && ClashCore.isLoaded()) ClashCore.nativeStopTun();
            } catch (Throwable ignored) {
            }
            try {
                if (ClashCore.isLoaded()) ClashCore.nativeStop();
            } catch (Throwable ignored) {
            }
        }
        tunStarted = false;
        coreInitialized = false;
        if (relay != null) {
            relay.stop();
            relay = null;
        }
        sRunning = false;
    }

    private void stopInternal(String reason) {
        synchronized (lock) {
            teardownLocked();
            clearActivePrefs();
        }
        sRunning = false;
        stopForegroundCompat();
        if (notificationManager != null) notificationManager.cancel(NOTIFY_ID);
        notifyState(false, reason);
    }

    private void clearActivePrefs() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .remove(KEY_ACTIVE_PROXY)
                .remove(KEY_ACTIVE_LABEL)
                .remove(KEY_ACTIVE_SINCE)
                .apply();
    }

    private void notifyState(boolean active, String error) {
        Intent i = new Intent(ACTION_STATE).setPackage(getPackageName());
        i.putExtra(EXTRA_ACTIVE, active);
        if (error != null && !error.isEmpty()) i.putExtra(EXTRA_ERROR, error);
        i.putExtra(EXTRA_PROXY, active ? activeProxyKey(this) == null ? "" : activeProxyKey(this) : "");
        i.putExtra(EXTRA_LABEL, active ? activeProxyLabel(this) : "");
        sendBroadcast(i);
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || notificationManager == null) return;
        if (notificationManager.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("全局代理运行状态（已锁定）");
        channel.setShowBadge(false);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        notificationManager.createNotificationChannel(channel);
    }

    private Notification buildNotification(String title, String text, boolean active) {
        Intent openIntent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPI = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_lock)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(contentPI)
                .setOngoing(active)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            b.setPriority(Notification.PRIORITY_LOW);
        }
        Intent stopIntent = new Intent(this, ProxyVpnService.class).setAction(ACTION_STOP);
        PendingIntent stopPI = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        b.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_stat_lock), "停止代理", stopPI).build());
        return b.build();
    }

    private void startForegroundCompat(Notification notification) {
        int type = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
        }
        try {
            ServiceCompat.startForeground(this, NOTIFY_ID, notification, type);
        } catch (Throwable t) {
            try {
                startForeground(NOTIFY_ID, notification);
            } catch (Throwable ignored) {
            }
        }
    }

    private void stopForegroundCompat() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        } catch (Throwable ignored) {
        }
    }

    private static int findFreeLoopbackPort() throws IOException {
        try (ServerSocket ss = new ServerSocket()) {
            ss.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 1);
            return ss.getLocalPort();
        }
    }

    private String currentVersionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (info.versionName != null) return info.versionName;
        } catch (Exception ignored) {
        }
        return "1.6.0";
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
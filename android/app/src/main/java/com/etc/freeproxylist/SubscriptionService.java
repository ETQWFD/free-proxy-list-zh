package com.etc.freeproxylist;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.ServiceCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;

/**
 * 订阅服务：在后台以前台服务形式运行本地订阅 HTTP 服务，保持进程存活，
 * 让同一手机上的 Clash Meta / sing-box / NekoBox 或同一局域网的其他设备
 * 可以通过链接导入当前筛选好的节点。用户可在通知栏或订阅弹窗里随时停止。
 */
public class SubscriptionService extends Service {

    public static final String ACTION_START = "com.etc.freeproxylist.action.START_SUB";
    public static final String ACTION_STOP = "com.etc.freeproxylist.action.STOP_SUB";
    public static final String ACTION_STATE = "com.etc.freeproxylist.action.SUB_STATE";

    public static final String EXTRA_READY = "ready";
    public static final String EXTRA_PORT = "port";
    public static final String EXTRA_TOKEN = "token";
    public static final String EXTRA_ERROR = "error";

    public static final String PREFS = "proxy_prefs";
    public static final String KEY_TOKEN = "sub_token";
    public static final String KEY_PORT = "sub_port";

    private static final String CHANNEL_ID = "subscription_status";
    private static final String CHANNEL_NAME = "本地订阅服务";
    private static final int NOTIFY_ID = 12002;

    private static volatile boolean sRunning;
    private static volatile int sPort;

    private LocalSubscriptionServer server;
    private NotificationManager notificationManager;

    /** 当前订阅 HTTP 服务是否已启动。 */
    public static boolean isRunning() {
        return sRunning;
    }

    public static int currentPort() {
        return sPort;
    }

    public static File contentDir(Context context) {
        return new File(context.getFilesDir(), "subscription");
    }

    /** 获取（必要时生成）随机的订阅访问 token，并持久化。 */
    public static synchronized String token(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String t = sp.getString(KEY_TOKEN, "");
        if (t != null && t.matches("[0-9a-f]{16,64}")) return t;
        byte[] rnd = new byte[8];
        new SecureRandom().nextBytes(rnd);
        StringBuilder sb = new StringBuilder(16);
        for (byte b : rnd) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        t = sb.toString();
        sp.edit().putString(KEY_TOKEN, t).apply();
        return t;
    }

    /**
     * 把当前筛选好的节点写入订阅目录（clash/singbox/links 三个文件），
     * 并自动合并用户导入的自定义节点、托管用户导入的原始配置文件。
     */
    public static void publish(Context context, List<Proxy> nodes) throws Exception {
        File dir = contentDir(context);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建订阅目录");
        List<Proxy> merged = mergeCustomNodes(context, nodes);
        writeString(new File(dir, LocalSubscriptionServer.FILE_CLASH),
                SubscriptionBuilder.buildClashYaml(merged));
        writeString(new File(dir, LocalSubscriptionServer.FILE_SINGBOX),
                SubscriptionBuilder.buildSingBoxJson(merged));
        writeString(new File(dir, LocalSubscriptionServer.FILE_LINKS),
                SubscriptionBuilder.buildShareLinksBase64(merged));
        publishRawConfig(context, dir);
    }

    /** 自定义节点排在最前，其余节点按原顺序拼接，按 key 去重。 */
    public static List<Proxy> mergeCustomNodes(Context context, List<Proxy> nodes) {
        java.util.LinkedHashMap<String, Proxy> uniq = new java.util.LinkedHashMap<>();
        for (Proxy p : CustomNodesStore.load(context)) {
            if (p != null) uniq.put(p.key(), p);
        }
        if (nodes != null) {
            for (Proxy p : nodes) {
                if (p != null) uniq.put(p.key(), p);
            }
        }
        return new java.util.ArrayList<>(uniq.values());
    }

    /** 把用户导入的原始配置复制到订阅目录，供 /custom 原样下载。 */
    private static void publishRawConfig(Context context, File dir) {
        File[] existing = dir.listFiles();
        if (existing != null) {
            for (File f : existing) {
                if (f.getName().startsWith("custom.")) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
        File raw = CustomNodesStore.rawFile(context);
        if (raw == null || !raw.isFile()) return;
        String name = raw.getName();
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot) : ".txt";
        File target = new File(dir, "custom" + ext);
        try (java.io.FileInputStream in = new java.io.FileInputStream(raw);
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            out.flush();
        } catch (IOException ignored) {
        }
    }

    private static void writeString(File f, String content) throws IOException {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        ensureChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopInternal();
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        ensureChannel();
        startForegroundCompat(buildNotification());
        if (server != null && sRunning) {
            notifyState(true, sPort, token(this), null);
            return START_NOT_STICKY;
        }
        try {
            String t = token(this);
            LocalSubscriptionServer s = new LocalSubscriptionServer(contentDir(this), t);
            s.start();
            server = s;
            sRunning = true;
            sPort = s.getPort();
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_PORT, sPort).apply();
            notifyState(true, sPort, t, null);
        } catch (Throwable e) {
            sRunning = false;
            sPort = 0;
            server = null;
            String msg = e.getMessage() == null ? "订阅服务启动失败" : e.getMessage();
            notifyState(false, 0, token(this), msg);
            stopForegroundCompat();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void stopInternal() {
        if (server != null) {
            server.stop();
            server = null;
        }
        sRunning = false;
        sPort = 0;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_PORT).apply();
        notifyState(false, 0, token(this), null);
        if (notificationManager != null) notificationManager.cancel(NOTIFY_ID);
        stopForegroundCompat();
        stopSelf();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        stopInternal();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        if (server != null) {
            server.stop();
            server = null;
        }
        sRunning = false;
        sPort = 0;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_PORT).apply();
        stopForegroundCompat();
        if (notificationManager != null) notificationManager.cancel(NOTIFY_ID);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void notifyState(boolean ready, int port, String token, String error) {
        Intent i = new Intent(ACTION_STATE).setPackage(getPackageName());
        i.putExtra(EXTRA_READY, ready);
        i.putExtra(EXTRA_PORT, port);
        i.putExtra(EXTRA_TOKEN, token == null ? "" : token);
        if (error != null && !error.isEmpty()) i.putExtra(EXTRA_ERROR, error);
        sendBroadcast(i);
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || notificationManager == null) return;
        if (notificationManager.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("本地订阅链接服务运行状态");
        channel.setShowBadge(false);
        notificationManager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPI = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_lock)
                .setContentTitle("订阅服务运行中")
                .setContentText("本地订阅链接已生成 · 导入完成后可点停止")
                .setContentIntent(contentPI)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            b.setPriority(Notification.PRIORITY_LOW);
        }
        Intent stopIntent = new Intent(this, SubscriptionService.class).setAction(ACTION_STOP);
        PendingIntent stopPI = PendingIntent.getService(this, 2, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        b.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_stat_lock), "停止订阅", stopPI).build());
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
}
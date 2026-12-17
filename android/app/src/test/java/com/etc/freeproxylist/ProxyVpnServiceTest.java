package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import static org.robolectric.Shadows.shadowOf;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

/** 验证 VPN 服务在缺少原生库的宿主 JVM 上也能优雅失败，不崩溃并回传错误、清理活动状态。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ProxyVpnServiceTest {

    @Test
    public void startFailureBroadcastsErrorAndClearsActiveState() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        app.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        ServiceController<ProxyVpnService> controller =
                Robolectric.buildService(ProxyVpnService.class).create();
        ProxyVpnService service = controller.get();
        Intent start = new Intent(service, ProxyVpnService.class)
                .setAction(ProxyVpnService.ACTION_START)
                .putExtra(ProxyVpnService.EXTRA_PROXY, "http://1.2.3.4:8080")
                .putExtra(ProxyVpnService.EXTRA_PROTOCOL, "http")
                .putExtra(ProxyVpnService.EXTRA_IP, "1.2.3.4")
                .putExtra(ProxyVpnService.EXTRA_PORT, 8080)
                .putExtra(ProxyVpnService.EXTRA_LABEL, "HTTP 1.2.3.4:8080 · 美国 · 未知");
        int result = service.onStartCommand(start, 0, 1);
        assertEquals(android.app.Service.START_NOT_STICKY, result);
        assertFalse("启动过程中不应处于运行状态", ProxyVpnService.isRunning());
        assertNull(ProxyVpnService.activeProxyKey(app));

        String error = null;
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            error = app.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE)
                    .getString(ProxyVpnService.KEY_VPN_ERROR, null);
            if (error != null) break;
            Thread.sleep(50);
        }
        assertTrue("宿主 JVM 缺少 Android 原生库，应上报内核加载失败: " + error,
                error != null && error.contains("Clash"));
        assertFalse(ProxyVpnService.isRunning());
        assertNull(ProxyVpnService.activeProxyKey(app));
        controller.destroy();
        app.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
    }


    @Test
    public void stopActionImmediatelyClearsActiveStateAndBroadcastsInactive() {
        Context app = ApplicationProvider.getApplicationContext();
        app.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(ProxyVpnService.KEY_ACTIVE_PROXY, "socks5://1.2.3.4:1080")
                .putString(ProxyVpnService.KEY_ACTIVE_LABEL, "SOCKS5 1.2.3.4:1080")
                .putLong(ProxyVpnService.KEY_ACTIVE_SINCE, 123456L)
                .commit();
        ServiceController<ProxyVpnService> controller =
                Robolectric.buildService(ProxyVpnService.class).create();
        ProxyVpnService service = controller.get();

        int result = service.onStartCommand(new Intent(service, ProxyVpnService.class)
                .setAction(ProxyVpnService.ACTION_STOP), 0, 2);

        assertEquals(android.app.Service.START_NOT_STICKY, result);
        assertFalse(ProxyVpnService.isRunning());
        assertNull("取消代理后活动节点键必须立即清空", ProxyVpnService.activeProxyKey(app));
        assertNull("取消代理后活动节点标签必须立即清空",
                app.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE)
                        .getString(ProxyVpnService.KEY_ACTIVE_LABEL, null));

        Intent state = null;
        for (Intent i : shadowOf((android.app.Application) app).getBroadcastIntents()) {
            if (ProxyVpnService.ACTION_STATE.equals(i.getAction())) state = i;
        }
        assertNotNull("取消代理必须广播状态刷新", state);
        assertFalse("取消代理广播必须为未运行", state.getBooleanExtra(ProxyVpnService.EXTRA_ACTIVE, true));
        assertNull("正常取消不应携带错误提示", state.getStringExtra(ProxyVpnService.EXTRA_ERROR));
        controller.destroy();
    }

    @Test
    public void taskRemovedStopsProxyState() {
        Context app = ApplicationProvider.getApplicationContext();
        app.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(ProxyVpnService.KEY_ACTIVE_PROXY, "http://5.6.7.8:8080")
                .putString(ProxyVpnService.KEY_ACTIVE_LABEL, "HTTP 5.6.7.8:8080")
                .commit();
        ServiceController<ProxyVpnService> controller =
                Robolectric.buildService(ProxyVpnService.class).create();
        ProxyVpnService service = controller.get();

        service.onTaskRemoved(new Intent());

        assertFalse(ProxyVpnService.isRunning());
        assertNull("划掉应用后不得保留活动代理状态", ProxyVpnService.activeProxyKey(app));
        Intent state = null;
        for (Intent i : shadowOf((android.app.Application) app).getBroadcastIntents()) {
            if (ProxyVpnService.ACTION_STATE.equals(i.getAction())) state = i;
        }
        assertNotNull(state);
        assertFalse(state.getBooleanExtra(ProxyVpnService.EXTRA_ACTIVE, true));
        controller.destroy();
    }
}

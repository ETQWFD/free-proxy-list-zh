package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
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
}
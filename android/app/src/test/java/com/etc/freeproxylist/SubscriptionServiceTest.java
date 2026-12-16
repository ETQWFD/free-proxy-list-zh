package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 验证订阅服务的发布、随机 token 持久化、前台启动后可通过本地链接拉取以及停止。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SubscriptionServiceTest {

    @Test
    public void publishStartServeAndStop() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        List<Proxy> nodes = new ArrayList<>();
        nodes.add(new Proxy("socks5://1.2.3.4:1080", "socks5", "1.2.3.4", 1080,
                true, "高匿", 5, "US", "美国", "未知"));
        nodes.add(new Proxy("http://5.6.7.8:8080", "http", "5.6.7.8", 8080,
                true, "匿名", 3, "DE", "德国", "未知"));

        SubscriptionService.publish(app, nodes);
        String token = SubscriptionService.token(app);
        assertTrue(token.matches("[0-9a-f]{16}"));
        assertEquals(token, SubscriptionService.token(app));
        FileCheck.assertThreeFiles(app);

        Intent start = new Intent(app, SubscriptionService.class).setAction(SubscriptionService.ACTION_START);
        ServiceController<SubscriptionService> controller =
                Robolectric.buildService(SubscriptionService.class, start).create();
        SubscriptionService service = controller.get();
        service.onStartCommand(start, 0, 1);
        assertTrue(SubscriptionService.isRunning());
        int port = SubscriptionService.currentPort();
        assertTrue(port > 0);

        HttpURLConnection c = (HttpURLConnection) new URL(
                "http://127.0.0.1:" + port + "/sub/" + token + "/clash").openConnection();
        c.setConnectTimeout(2000);
        c.setReadTimeout(2000);
        assertEquals(200, c.getResponseCode());
        StringBuilder sb = new StringBuilder();
        try (InputStream in = c.getInputStream();
             BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        String body = sb.toString();
        assertTrue(body.contains("01-US-socks5-1.2.3.4-1080"));
        assertTrue(body.contains("02-DE-http-5.6.7.8-8080"));
        assertTrue(body.contains("MATCH,PROXY"));

        HttpURLConnection wrong = (HttpURLConnection) new URL(
                "http://127.0.0.1:" + port + "/sub/wrong/clash").openConnection();
        assertEquals(404, wrong.getResponseCode());

        Intent stop = new Intent(app, SubscriptionService.class).setAction(SubscriptionService.ACTION_STOP);
        service.onStartCommand(stop, 0, 2);
        assertFalse(SubscriptionService.isRunning());
        assertEquals(0, SubscriptionService.currentPort());
        controller.destroy();
    }

    private static class FileCheck {
        static void assertThreeFiles(Context app) {
            java.io.File[] fs = SubscriptionService.contentDir(app).listFiles();
            assertEquals(3, fs == null ? 0 : fs.length);
        }
    }
}
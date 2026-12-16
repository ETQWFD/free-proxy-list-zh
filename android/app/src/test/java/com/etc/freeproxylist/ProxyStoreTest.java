package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ProxyStoreTest {

    @Test
    public void parseChineseAndEnglishValues() throws Exception {
        String json = "["
                + "{\"proxy\":\"socks5://1.2.3.4:1080\",\"protocol\":\"socks5\",\"ip\":\"1.2.3.4\",\"port\":1080,"
                + "\"https\":true,\"anonymity\":\"高匿\",\"score\":1,"
                + "\"geolocation\":{\"country\":\"US\",\"city\":\"未知\"}},"
                + "{\"proxy\":\"http://5.6.7.8:8080\",\"protocol\":\"http\",\"ip\":\"5.6.7.8\",\"port\":8080,"
                + "\"https\":false,\"anonymity\":\"transparent\",\"score\":1,"
                + "\"geolocation\":{\"country\":\"CN\",\"city\":\"Unknown\"}},"
                + "{\"proxy\":\"http://9.9.9.9:3128\",\"protocol\":\"HTTP\",\"ip\":\"9.9.9.9\",\"port\":3128,"
                + "\"https\":false,\"anonymity\":\"elite\",\"score\":1,"
                + "\"geolocation\":{\"country\":\"HK\",\"city\":\"\"}}"
                + "]";
        List<Proxy> list = ProxyStore.parseArray(json);
        assertEquals(3, list.size());

        Proxy a = list.get(0);
        assertEquals("socks5", a.protocol);
        assertEquals("高匿", a.anonym);
        assertTrue(a.https);
        assertEquals("美国", a.countryName);
        assertEquals("未知", a.city);
        assertEquals("socks5://1.2.3.4:1080", a.proxy);

        Proxy b = list.get(1);
        assertEquals("透明", b.anonym);
        assertEquals("中国", b.countryName);
        assertEquals("未知", b.city);
        assertFalse(b.https);

        Proxy c = list.get(2);
        assertEquals("http", c.protocol);
        assertEquals("高匿", c.anonym);
        assertEquals("中国香港", c.countryName);
        assertEquals("未知", c.city);
    }

    @Test
    public void parseUpstreamEnglishDataWithLocalization() throws Exception {
        String json = "[{\"proxy\":\"http://1.2.3.4:8080\",\"protocol\":\"http\","
                + "\"ip\":\"1.2.3.4\",\"port\":8080,\"https\":true,"
                + "\"anonymity\":\"anonymous\",\"score\":2,"
                + "\"geolocation\":{\"country\":\"RU\",\"city\":\"Moscow\"}}]";
        Context ctx = ApplicationProvider.getApplicationContext();
        List<Proxy> list = ProxyStore.parseArray(json, ctx);
        assertEquals(1, list.size());
        Proxy p = list.get(0);
        assertEquals("匿名", p.anonym);
        assertEquals("俄罗斯", p.countryName);
        assertEquals("莫斯科", p.city);
        assertTrue(p.https);
        assertEquals("未知", ProxyStore.translateCity("Unknown", "US"));
    }

    @Test
    public void parseTimestamp() {
        String meta = "{\"timestamp\":\"2026-12-16T03:52:22.216Z\",\"totals\":{\"all\":1}}";
        assertEquals("2026-12-16T03:52:22.216Z", ProxyStore.parseTimestamp(meta));
    }

    @Test
    public void normalization() {
        assertEquals("透明", ProxyStore.normalizeAnonymity("transparent"));
        assertEquals("匿名", ProxyStore.normalizeAnonymity("anonymous"));
        assertEquals("高匿", ProxyStore.normalizeAnonymity("elite"));
        assertEquals("高匿", ProxyStore.normalizeAnonymity("高匿"));
        assertEquals("未知", ProxyStore.normalizeCity("Unknown"));
        assertEquals("未知", ProxyStore.normalizeCity(""));
        assertEquals("上海", ProxyStore.normalizeCity(" 上海 "));
    }
}
package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 验证 Clash YAML / sing-box JSON / 通用 Base64 订阅生成内容与协议兼容性。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SubscriptionBuilderTest {

    private static List<Proxy> sampleNodes() {
        return new ArrayList<>(Arrays.asList(
                new Proxy("http://1.2.3.4:8080", "http", "1.2.3.4", 8080,
                        true, "高匿", 3, "US", "美国", "未知"),
                new Proxy("https://5.6.7.8:443", "https", "5.6.7.8", 443,
                        true, "匿名", 2, "DE", "德国", "未知"),
                new Proxy("socks4://9.9.9.9:1080", "socks4", "9.9.9.9", 1080,
                        true, "高匿", 4, "FR", "法国", "未知"),
                new Proxy("socks5://10.0.0.1:1081", "socks5", "10.0.0.1", 1081,
                        true, "高匿", 5, "JP", "日本", "东京")
        ));
    }

    @Test
    public void clashYamlSkipsSocks4AndKeepsHttpTlsAndSocks5() {
        List<Proxy> nodes = sampleNodes();
        assertEquals(3, SubscriptionBuilder.clashCompatibleCount(nodes));
        String yaml = SubscriptionBuilder.buildClashYaml(nodes);
        assertTrue(yaml.contains("proxies:\n  - name: \"01-US-http-1.2.3.4-8080\""));
        assertTrue(yaml.contains("  - name: \"02-DE-https-5.6.7.8-443\""));
        assertTrue(yaml.contains("  - name: \"03-JP-socks5-10.0.0.1-1081\""));
        assertFalse("Clash 不应包含 SOCKS4 节点: " + yaml, yaml.contains("9.9.9.9"));
        assertTrue(yaml.contains("type: http"));
        assertTrue(yaml.contains("tls: true"));
        assertTrue(yaml.contains("skip-cert-verify: true"));
        assertTrue(yaml.contains("type: socks5"));
        assertTrue(yaml.contains("udp: true"));
        assertTrue(yaml.contains("proxy-groups:"));
        assertTrue(yaml.contains("name: \"PROXY\""));
        assertTrue(yaml.contains("name: \"AUTO\""));
        assertTrue(yaml.contains("type: url-test"));
        assertTrue(yaml.contains("name: \"FALLBACK\""));
        assertTrue(yaml.contains("type: fallback"));
        assertTrue(yaml.contains("dns:"));
        assertTrue(yaml.contains("enhanced-mode: redir-host"));
        assertTrue(yaml.contains("GEOIP,CN,DIRECT"));
        assertTrue(yaml.contains("MATCH,PROXY"));
        // Clash 分组引用必须与节点名一致
        assertTrue(yaml.contains("      - \"01-US-http-1.2.3.4-8080\""));
        assertTrue(yaml.contains("      - \"03-JP-socks5-10.0.0.1-1081\""));
    }

    @Test
    public void clashYamlWithOnlySocks4StillValidEmptyConfig() {
        List<Proxy> only = new ArrayList<>();
        only.add(sampleNodes().get(2));
        String yaml = SubscriptionBuilder.buildClashYaml(only);
        assertEquals(0, SubscriptionBuilder.clashCompatibleCount(only));
        assertTrue(yaml.contains("proxies: []"));
        assertTrue(yaml.contains("\"DIRECT\""));
        assertTrue(yaml.contains("MATCH,PROXY"));
    }

    @Test
    public void singBoxJsonSupportsAllFourProtocols() throws Exception {
        String json = SubscriptionBuilder.buildSingBoxJson(sampleNodes());
        JSONObject root = new JSONObject(json);
        JSONArray outbounds = root.getJSONArray("outbounds");
        boolean hasHttp = false, hasHttpsTls = false, hasSocks4 = false, hasSocks5 = false, hasSelector = false;
        for (int i = 0; i < outbounds.length(); i++) {
            JSONObject o = outbounds.getJSONObject(i);
            String type = o.optString("type");
            String tag = o.optString("tag");
            if ("selector".equals(type)) {
                hasSelector = true;
                assertEquals("proxy", tag);
                assertEquals("auto", o.optString("default"));
            }
            if ("http".equals(type)) {
                hasHttp = true;
                if ("02-DE-https-5.6.7.8-443".equals(tag)) {
                    hasHttpsTls = o.has("tls") && o.getJSONObject("tls").getBoolean("enabled")
                            && o.getJSONObject("tls").getBoolean("insecure");
                }
            }
            if ("socks".equals(type)) {
                if ("4".equals(o.optString("version"))) hasSocks4 = true;
                if ("5".equals(o.optString("version"))) hasSocks5 = true;
            }
        }
        assertTrue(hasSelector);
        assertTrue(hasHttp);
        assertTrue(hasHttpsTls);
        assertTrue(hasSocks4);
        assertTrue(hasSocks5);
        assertEquals("proxy", root.getJSONObject("route").optString("final"));
    }

    @Test
    public void singBoxEmptyNodesSelectorFallsBackToDirect() throws Exception {
        String json = SubscriptionBuilder.buildSingBoxJson(new ArrayList<>());
        JSONObject root = new JSONObject(json);
        JSONArray outbounds = root.getJSONArray("outbounds");
        JSONObject selector = outbounds.getJSONObject(0);
        assertEquals("selector", selector.getString("type"));
        assertEquals("direct", selector.getString("default"));
        assertEquals("direct", selector.getJSONArray("outbounds").getString(0));
    }

    @Test
    public void shareLinksBase64ContainsAllProtocolsAndNames() {
        String b64 = SubscriptionBuilder.buildShareLinksBase64(sampleNodes());
        String plain = new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8);
        String[] lines = plain.split("\n");
        assertEquals(4, lines.length);
        assertTrue(lines[0].startsWith("http://1.2.3.4:8080#01-US-http-1.2.3.4-8080"));
        assertTrue(lines[1].startsWith("https://5.6.7.8:443#02-DE-https-5.6.7.8-443"));
        assertTrue(lines[2].startsWith("socks4://9.9.9.9:1080#03-FR-socks4-9.9.9.9-1080"));
        assertTrue(lines[3].startsWith("socks5://10.0.0.1:1081#04-JP-socks5-10.0.0.1-1081"));
    }


    @Test
    public void credentialsAreExportedToAllFormats() throws Exception {
        List<Proxy> nodes = new ArrayList<>();
        nodes.add(new Proxy("socks5://u1:p1@7.7.7.7:1080", "socks5", "7.7.7.7", 1080,
                true, "自定义", 0, "ZZ", "自定义节点", "我的私有节点", "u1", "p1"));
        nodes.add(new Proxy("http://u2:p2@8.8.8.8:8080", "http", "8.8.8.8", 8080,
                true, "自定义", 0, "ZZ", "自定义节点", "公司代理", "u2", "p2"));
        String yaml = SubscriptionBuilder.buildClashYaml(nodes);
        assertTrue(yaml.contains("username: \"u1\""));
        assertTrue(yaml.contains("password: \"p1\""));
        assertTrue(yaml.contains("username: \"u2\""));

        JSONObject root = new JSONObject(SubscriptionBuilder.buildSingBoxJson(nodes));
        JSONArray outbounds = root.getJSONArray("outbounds");
        boolean socksAuth = false, httpAuth = false;
        for (int i = 0; i < outbounds.length(); i++) {
            JSONObject o = outbounds.getJSONObject(i);
            if ("socks".equals(o.optString("type")) && "u1".equals(o.optString("username"))) socksAuth = true;
            if ("http".equals(o.optString("type")) && "u2".equals(o.optString("username"))) httpAuth = true;
        }
        assertTrue(socksAuth);
        assertTrue(httpAuth);

        String links = new String(Base64.decode(SubscriptionBuilder.buildShareLinksBase64(nodes),
                Base64.DEFAULT), StandardCharsets.UTF_8);
        assertTrue(links.contains("socks5://u1:p1@7.7.7.7:1080"));
        assertTrue(links.contains("http://u2:p2@8.8.8.8:8080"));
    }

    @Test
    public void singBoxHasTunInboundAndPrivateRule() throws Exception {
        JSONObject root = new JSONObject(SubscriptionBuilder.buildSingBoxJson(sampleNodes()));
        JSONArray inbounds = root.getJSONArray("inbounds");
        boolean tun = false, mixed = false;
        for (int i = 0; i < inbounds.length(); i++) {
            JSONObject o = inbounds.getJSONObject(i);
            if ("tun".equals(o.optString("type"))) {
                tun = true;
                assertTrue(o.optBoolean("auto_route"));
            }
            if ("mixed".equals(o.optString("type"))) mixed = true;
        }
        assertTrue(tun);
        assertTrue(mixed);
        JSONArray rules = root.getJSONObject("route").getJSONArray("rules");
        assertTrue(rules.getJSONObject(0).optBoolean("ip_is_private"));
        assertEquals("direct", rules.getJSONObject(0).optString("outbound"));
    }
}

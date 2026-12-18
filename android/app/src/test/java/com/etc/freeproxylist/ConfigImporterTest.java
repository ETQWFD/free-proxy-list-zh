package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

/** 验证自定义配置导入：Clash YAML、sing-box JSON、分享链接与 Base64 订阅。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ConfigImporterTest {

    @Test
    public void parsesClashYamlBlockAndInlineEntries() {
        String yaml = "port: 7890\n"
                + "proxies:\n"
                + "  - name: \"我的香港\"\n"
                + "    type: http\n"
                + "    server: 1.1.1.1\n"
                + "    port: 8080\n"
                + "    username: \"user\"\n"
                + "    password: \"pass\"\n"
                + "  - {name: 公司socks, type: socks5, server: 2.2.2.2, port: 1080, username: u2, password: p2}\n"
                + "  - name: 不支持的ss\n"
                + "    type: ss\n"
                + "    server: 3.3.3.3\n"
                + "    port: 8388\n"
                + "proxy-groups:\n"
                + "  - name: PROXY\n";
        ConfigImporter.Result r = ConfigImporter.parse(yaml);
        assertEquals("Clash / mihomo YAML", r.format);
        assertEquals(2, r.nodes.size());
        assertEquals(1, r.skipped);
        Proxy first = r.nodes.get(0);
        assertEquals("http", first.protocol);
        assertEquals("1.1.1.1", first.ip);
        assertEquals(8080, first.port);
        assertEquals("user", first.username);
        assertEquals("pass", first.password);
        assertEquals("我的香港", first.city);
        Proxy second = r.nodes.get(1);
        assertEquals("socks5", second.protocol);
        assertEquals("u2", second.username);
        assertEquals("公司socks", second.city);
    }

    @Test
    public void clashTlsMapsToHttps() {
        String yaml = "proxies:\n"
                + "  - name: tls代理\n"
                + "    type: http\n"
                + "    server: 4.4.4.4\n"
                + "    port: 443\n"
                + "    tls: true\n";
        ConfigImporter.Result r = ConfigImporter.parse(yaml);
        assertEquals(1, r.nodes.size());
        assertEquals("https", r.nodes.get(0).protocol);
        assertTrue(r.nodes.get(0).https);
    }

    @Test
    public void parsesSingBoxJsonOutbounds() {
        String json = "{\"outbounds\":["
                + "{\"type\":\"selector\",\"tag\":\"proxy\",\"outbounds\":[\"a\"]},"
                + "{\"type\":\"http\",\"tag\":\"a\",\"server\":\"5.5.5.5\",\"server_port\":8080,"
                + "\"username\":\"ua\",\"password\":\"pa\"},"
                + "{\"type\":\"socks\",\"tag\":\"b\",\"server\":\"6.6.6.6\",\"server_port\":1080,\"version\":\"4\"},"
                + "{\"type\":\"socks\",\"tag\":\"c\",\"server\":\"7.7.7.7\",\"server_port\":1081},"
                + "{\"type\":\"vless\",\"tag\":\"d\",\"server\":\"8.8.8.8\",\"server_port\":443},"
                + "{\"type\":\"direct\",\"tag\":\"direct\"}"
                + "]}";
        ConfigImporter.Result r = ConfigImporter.parse(json);
        assertEquals("sing-box JSON", r.format);
        assertEquals(3, r.nodes.size());
        assertEquals(1, r.skipped);
        assertEquals("http", r.nodes.get(0).protocol);
        assertEquals("ua", r.nodes.get(0).username);
        assertEquals("socks4", r.nodes.get(1).protocol);
        assertEquals("socks5", r.nodes.get(2).protocol);
    }

    @Test
    public void parsesShareLinksWithCredentialsAndSkipsUnsupported() {
        String links = "http://u:p@9.9.9.9:8080#香港 HTTP\n"
                + "socks5://10.10.10.10:1080#socks\n"
                + "ss://whatever#ss节点\n"
                + "vmess://eyJhZGQiOiIxLjEuMS4xIn0=\n"
                + "trojan://pass@11.11.11.11:443#trojan\n";
        ConfigImporter.Result r = ConfigImporter.parse(links);
        assertEquals("分享链接", r.format);
        assertEquals(2, r.nodes.size());
        assertEquals(3, r.skipped);
        assertEquals("http", r.nodes.get(0).protocol);
        assertEquals("u", r.nodes.get(0).username);
        assertEquals("p", r.nodes.get(0).password);
        assertEquals("socks5", r.nodes.get(1).protocol);
    }

    @Test
    public void parsesBase64Subscription() {
        String plain = "http://1.2.3.4:8080#a\nsocks5://5.6.7.8:1080#b";
        String b64 = android.util.Base64.encodeToString(plain.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                android.util.Base64.NO_WRAP);
        ConfigImporter.Result r = ConfigImporter.parse(b64);
        assertEquals(2, r.nodes.size());
        assertEquals("分享链接（Base64 订阅）", r.format);
    }

    @Test
    public void duplicatesAreMergedAndEmptyInputHandled() {
        String links = "http://1.2.3.4:8080#a\nhttp://1.2.3.4:8080#b\n";
        assertEquals(1, ConfigImporter.parse(links).nodes.size());
        ConfigImporter.Result empty = ConfigImporter.parse("   ");
        assertTrue(empty.nodes.isEmpty());
        assertEquals("空内容", empty.format);
        ConfigImporter.Result unknown = ConfigImporter.parse("just some text without config");
        assertTrue(unknown.nodes.isEmpty());
        assertNotNull(unknown.summary());
    }

    @Test
    public void importedNodeBuildsSubscriptionConfig() throws Exception {
        ConfigImporter.Result r = ConfigImporter.parse("socks5://u:p@1.2.3.4:1080#row");
        List<Proxy> nodes = r.nodes;
        String yaml = SubscriptionBuilder.buildClashYaml(nodes);
        assertTrue(yaml.contains("type: socks5"));
        assertTrue(yaml.contains("username: \"u\""));
        String json = SubscriptionBuilder.buildSingBoxJson(nodes);
        assertTrue(json.contains("\"version\": \"5\""));
        assertFalse(json.contains("server_port\": 0"));
        assertEquals("ZZ", nodes.get(0).countryCode);
    }
}
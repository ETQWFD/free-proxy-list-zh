package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 验证本地订阅 HTTP 服务：三种格式、token 校验、404/HEAD/查询参数及停止后关闭端口。 */
public class LocalSubscriptionServerTest {

    private File dir;
    private LocalSubscriptionServer server;
    private static final String TOKEN = "0123456789abcdef";

    @Before
    public void setUp() throws Exception {
        dir = Files.createTempDirectory("sub-test").toFile();
        write(new File(dir, LocalSubscriptionServer.FILE_CLASH), "proxies:\n  - name: \"test\"\n");
        write(new File(dir, LocalSubscriptionServer.FILE_SINGBOX), "{\"outbounds\":[]}");
        write(new File(dir, LocalSubscriptionServer.FILE_LINKS), "dGVzdA==");
        server = new LocalSubscriptionServer(dir, TOKEN);
        server.start();
        assertTrue(server.getPort() > 0);
    }

    @After
    public void tearDown() {
        if (server != null) server.stop();
        if (dir != null) {
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            dir.delete();
        }
    }

    private static void write(File f, String s) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(StandardCharsets.UTF_8));
        }
    }

    private String base() {
        return "http://127.0.0.1:" + server.getPort() + "/sub/" + TOKEN;
    }

    private HttpURLConnection open(String url, String method) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(2000);
        c.setReadTimeout(2000);
        c.setRequestMethod(method);
        return c;
    }

    private static String body(HttpURLConnection c) throws Exception {
        try (InputStream in = c.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String errorBody(HttpURLConnection c) throws Exception {
        InputStream in = c.getErrorStream();
        return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    public void servesClashYamlWithHeaders() throws Exception {
        HttpURLConnection c = open(base() + "/clash", "GET");
        assertEquals(200, c.getResponseCode());
        assertTrue(c.getContentType().contains("text/yaml"));
        assertTrue(c.getHeaderField("Content-Disposition").contains("clash.yaml"));
        assertEquals("no-store, no-cache, must-revalidate", c.getHeaderField("Cache-Control"));
        assertEquals("proxies:\n  - name: \"test\"\n", body(c));
    }

    @Test
    public void servesSingboxAndLinksAndDefaultClash() throws Exception {
        HttpURLConnection sb = open(base() + "/singbox?x=1", "GET");
        assertEquals(200, sb.getResponseCode());
        assertTrue(sb.getContentType().contains("application/json"));
        assertEquals("{\"outbounds\":[]}", body(sb));

        HttpURLConnection links = open(base() + "/links", "GET");
        assertEquals(200, links.getResponseCode());
        assertTrue(links.getContentType().contains("text/plain"));
        assertEquals("dGVzdA==", body(links));

        HttpURLConnection def = open(base(), "GET");
        assertEquals(200, def.getResponseCode());
        assertTrue(def.getContentType().contains("text/yaml"));
        assertEquals("proxies:\n  - name: \"test\"\n", body(def));
    }

    @Test
    public void rejectsWrongTokenUnknownFormatAndMissingFile() throws Exception {
        HttpURLConnection wrong = open("http://127.0.0.1:" + server.getPort() + "/sub/badtoken/clash", "GET");
        assertEquals(404, wrong.getResponseCode());

        HttpURLConnection unknown = open(base() + "/unknown", "GET");
        assertEquals(404, unknown.getResponseCode());

        new File(dir, LocalSubscriptionServer.FILE_LINKS).delete();
        HttpURLConnection missing = open(base() + "/links", "GET");
        assertEquals(404, missing.getResponseCode());
        assertTrue(errorBody(missing).contains("订阅尚未生成"));
    }

    @Test
    public void headRequestHasContentLengthButNoBody() throws Exception {
        HttpURLConnection c = open(base() + "/clash", "HEAD");
        assertEquals(200, c.getResponseCode());
        assertTrue(c.getContentLengthLong() > 0);
        try (InputStream in = c.getInputStream()) {
            assertEquals(-1, in.read());
        }
    }

    @Test
    public void stopClosesListeningPort() throws Exception {
        int port = server.getPort();
        server.stop();
        assertFalse(server.isRunning());
        boolean failed = false;
        try {
            HttpURLConnection c = open("http://127.0.0.1:" + port + "/sub/" + TOKEN + "/clash", "GET");
            c.getResponseCode();
        } catch (Exception e) {
            failed = true;
        }
        assertTrue("停止后端口应不再可访问", failed);
    }
}
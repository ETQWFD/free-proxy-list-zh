package com.etc.freeproxylist;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

/**
 * 使用本地模拟代理服务器 + 本地 TLS 源站验证完整的 HTTPS 端到端代理检测逻辑：
 * 代理协议握手 → CONNECT/隧道到 443 → 目标 TLS 握手 → HTTP 204 校验。
 */
public class ProxyCheckerTest {

    private static SSLContext sslContext;
    private static SSLServerSocket originServer;
    private static Thread originThread;
    private static int originPort;
    private static volatile String originRequestLine = "";
    private static volatile Throwable originError;

    @BeforeClass
    public static void startTlsOrigin() throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = ProxyCheckerTest.class.getResourceAsStream("/test-tls.p12")) {
            if (in == null) throw new IllegalStateException("缺少 test-tls.p12");
            ks.load(in, "testpass".toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, "testpass".toCharArray());
        sslContext = SSLContext.getInstance("TLS");
        sslContext.init(kmf.getKeyManagers(), null, null);
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        originServer = (SSLServerSocket) sslContext.getServerSocketFactory()
                .createServerSocket(0, 50, loopback);
        originPort = originServer.getLocalPort();
        originThread = new Thread(() -> {
            while (!originServer.isClosed()) {
                try {
                    final SSLSocket s = (SSLSocket) originServer.accept();
                    Thread handler = new Thread(() -> handleOrigin(s), "test-tls-origin");
                    handler.setDaemon(true);
                    handler.start();
                } catch (Throwable t) {
                    if (!originServer.isClosed()) originError = t;
                }
            }
        });
        originThread.setDaemon(true);
        originThread.start();
    }

    private static void handleOrigin(SSLSocket s) {
        try (SSLSocket sock = s) {
            sock.setSoTimeout(5000);
            sock.startHandshake();
            InputStream in = sock.getInputStream();
            originRequestLine = readLine(in);
            String line;
            while (!(line = readLine(in)).isEmpty()) {
                // skip headers
            }
            respond204(sock);
        } catch (Throwable t) {
            originError = t;
        }
    }

    @AfterClass
    public static void stopTlsOrigin() throws Exception {
        if (originServer != null) originServer.close();
        if (originThread != null) originThread.join(1500);
    }

    @Before
    public void resetOrigin() {
        originRequestLine = "";
        originError = null;
    }

    private static class AcceptThread extends Thread {
        final ServerSocket server;
        volatile Throwable error;
        volatile String observedRequestLine = "";
        volatile String observedDomain = "";
        volatile int observedPort = -1;

        AcceptThread(ServerSocket server) {
            this.server = server;
            setDaemon(true);
        }

        @Override
        public void run() {
            try {
                try (Socket s = server.accept()) {
                    s.setSoTimeout(4000);
                    handle(s);
                }
            } catch (Throwable t) {
                error = t;
            }
        }

        void handle(Socket s) throws Exception {
        }
    }

    private static ServerSocket newServer() throws IOException {
        return new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
    }

    private static SSLServerSocket newTlsServer() throws IOException {
        return (SSLServerSocket) sslContext.getServerSocketFactory()
                .createServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new IOException("EOF");
            off += n;
        }
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') break;
            if (b != '\r') sb.append((char) b);
            if (sb.length() > 2048) break;
        }
        return sb.toString();
    }

    private static String readHttpRequest(Socket s) throws IOException {
        InputStream in = s.getInputStream();
        String first = readLine(in);
        String line;
        while (!(line = readLine(in)).isEmpty()) {
            // skip headers
        }
        return first;
    }

    private static void respond204(Socket s) throws IOException {
        OutputStream out = s.getOutputStream();
        out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n"
                .getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    /** 模拟代理建立隧道后连接真实 TLS 源站并双向转发字节。 */
    private static void pipeToOriginTls(Socket client) throws Exception {
        try (Socket upstream = new Socket(InetAddress.getByName("127.0.0.1"), originPort)) {
            Thread back = new Thread(() -> copy(upstream, client));
            back.setDaemon(true);
            back.start();
            copy(client, upstream);
            try {
                client.shutdownOutput();
            } catch (IOException ignored) {
            }
            back.join(2500);
        }
    }

    private static void copy(Socket from, Socket to) {
        byte[] buf = new byte[4096];
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException ignored) {
        }
    }

    private static void sendConnectOk(Socket s) throws IOException {
        s.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n"
                .getBytes(StandardCharsets.ISO_8859_1));
        s.getOutputStream().flush();
    }

    @Test
    public void httpProxyConnectTlsToOriginSucceeds() throws Exception {
        ServerSocket server = newServer();
        AcceptThread t = new AcceptThread(server) {
            @Override
            void handle(Socket s) throws Exception {
                observedRequestLine = readHttpRequest(s);
                sendConnectOk(s);
                pipeToOriginTls(s);
            }
        };
        t.start();
        ProxyChecker.Result r = ProxyChecker.check("http", "127.0.0.1", server.getLocalPort(), 5000);
        t.join(3000);
        server.close();
        assertTrue("应通过 HTTP 代理完成 CONNECT+TLS+204: " + r.message, r.ok);
        assertTrue(r.message.startsWith("延迟 "));
        assertTrue(r.latencyMs >= 1);
        assertTrue("应发 CONNECT 443: " + t.observedRequestLine,
                t.observedRequestLine.contains("CONNECT cp.cloudflare.com:443 HTTP/1.1"));
        assertTrue("TLS 内应为 GET /generate_204: " + originRequestLine,
                originRequestLine.startsWith("GET /generate_204 HTTP/1.1"));
        assertTrue("TLS 源站不应异常: " + originError, originError == null);
    }

    @Test
    public void httpsProxyTlsConnectTlsToOriginSucceeds() throws Exception {
        SSLServerSocket proxyServer = newTlsServer();
        HttpsProxyMock holder = new HttpsProxyMock(proxyServer);
        holder.start();
        ProxyChecker.Result r = ProxyChecker.check("https", "127.0.0.1", proxyServer.getLocalPort(), 5000);
        holder.join(3000);
        proxyServer.close();
        assertTrue("应通过 HTTPS 代理完成 TLS+CONNECT+TLS+204: " + r.message, r.ok);
        assertTrue("应发 CONNECT 443: " + holder.observedRequestLine,
                holder.observedRequestLine.contains("CONNECT cp.cloudflare.com:443 HTTP/1.1"));
        assertTrue("TLS 内应为 GET /generate_204: " + originRequestLine,
                originRequestLine.startsWith("GET /generate_204 HTTP/1.1"));
    }

    private static class HttpsProxyMock extends Thread {
        final SSLServerSocket server;
        volatile String observedRequestLine = "";
        volatile Throwable error;

        HttpsProxyMock(SSLServerSocket server) {
            this.server = server;
            setDaemon(true);
        }

        @Override
        public void run() {
            try (SSLSocket s = (SSLSocket) server.accept()) {
                s.setSoTimeout(4000);
                s.startHandshake();
                observedRequestLine = readHttpRequest(s);
                sendConnectOk(s);
                pipeToOriginTls(s);
            } catch (Throwable t) {
                error = t;
            }
        }
    }

    @Test
    public void httpProxyWithoutConnectIsUnavailable() throws Exception {
        ServerSocket server = newServer();
        AcceptThread t = new AcceptThread(server) {
            @Override
            void handle(Socket s) throws Exception {
                observedRequestLine = readHttpRequest(s);
                s.getOutputStream().write("HTTP/1.1 405 Method Not Allowed\r\n\r\n"
                        .getBytes(StandardCharsets.ISO_8859_1));
                s.getOutputStream().flush();
            }
        };
        t.start();
        ProxyChecker.Result r = ProxyChecker.check("http", "127.0.0.1", server.getLocalPort(), 2000);
        t.join(3000);
        server.close();
        assertFalse(r.ok);
        assertTrue("应说明不支持 HTTPS 隧道: " + r.message,
                r.message.contains("CONNECT") || r.message.contains("HTTPS 隧道"));
    }

    @Test
    public void httpProxy407IsUnavailable() throws Exception {
        ServerSocket server = newServer();
        AcceptThread t = new AcceptThread(server) {
            @Override
            void handle(Socket s) throws Exception {
                readHttpRequest(s);
                s.getOutputStream().write("HTTP/1.1 407 Proxy Authentication Required\r\n\r\n"
                        .getBytes(StandardCharsets.ISO_8859_1));
                s.getOutputStream().flush();
            }
        };
        t.start();
        ProxyChecker.Result r = ProxyChecker.check("http", "127.0.0.1", server.getLocalPort(), 2000);
        t.join(3000);
        server.close();
        assertFalse(r.ok);
        assertTrue(r.message.contains("407") || r.message.contains("认证"));
    }

    @Test
    public void socks5ProxyHandshakeAndHttpsSucceeds() throws Exception {
        ServerSocket server = newServer();
        AcceptThread t = new AcceptThread(server) {
            @Override
            void handle(Socket s) throws Exception {
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                byte[] greet = new byte[2];
                readFully(in, greet);
                byte[] methods = new byte[greet[1]];
                readFully(in, methods);
                out.write(new byte[]{5, 0});
                out.flush();
                byte[] reqHead = new byte[4];
                readFully(in, reqHead);
                int len = in.read();
                byte[] domain = new byte[len];
                readFully(in, domain);
                observedDomain = new String(domain, StandardCharsets.UTF_8);
                byte[] port = new byte[2];
                readFully(in, port);
                observedPort = ((port[0] & 0xFF) << 8) | (port[1] & 0xFF);
                out.write(new byte[]{5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
                out.flush();
                pipeToOriginTls(s);
            }
        };
        t.start();
        ProxyChecker.Result r = ProxyChecker.check("socks5", "127.0.0.1", server.getLocalPort(), 5000);
        t.join(3000);
        server.close();
        assertTrue("SOCKS5 应完成 TLS+204: " + r.message, r.ok);
        assertTrue(r.message.startsWith("延迟 "));
        assertTrue("目标域名: " + t.observedDomain, "cp.cloudflare.com".equals(t.observedDomain));
        assertTrue("目标端口应为 443: " + t.observedPort, t.observedPort == 443);
        assertTrue("TLS 内应为 GET /generate_204: " + originRequestLine,
                originRequestLine.startsWith("GET /generate_204 HTTP/1.1"));
    }

    @Test
    public void socks4ProxyHandshakeAndHttpsSucceeds() throws Exception {
        ServerSocket server = newServer();
        AcceptThread t = new AcceptThread(server) {
            @Override
            void handle(Socket s) throws Exception {
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                byte[] head = new byte[9];
                readFully(in, head);
                observedPort = ((head[2] & 0xFF) << 8) | (head[3] & 0xFF);
                if ((head[4] & 0xFF) == 0 && (head[5] & 0xFF) == 0
                        && (head[6] & 0xFF) == 0 && (head[7] & 0xFF) == 1) {
                    // SOCKS4a：读取域名直到 NUL
                    ByteArrayOutputStream domain = new ByteArrayOutputStream();
                    int b;
                    while ((b = in.read()) > 0) domain.write(b);
                    observedDomain = new String(domain.toByteArray(), StandardCharsets.UTF_8);
                }
                out.write(new byte[]{0, 90, 0, 0, 0, 0, 0, 0});
                out.flush();
                pipeToOriginTls(s);
            }
        };
        t.start();
        ProxyChecker.Result r = ProxyChecker.check("socks4", "127.0.0.1", server.getLocalPort(), 5000);
        t.join(3000);
        server.close();
        assertTrue("SOCKS4 应完成 TLS+204: " + r.message, r.ok);
        assertTrue(r.message.startsWith("延迟 "));
        assertTrue("目标端口应为 443: " + t.observedPort, t.observedPort == 443);
        assertTrue("TLS 内应为 GET /generate_204: " + originRequestLine,
                originRequestLine.startsWith("GET /generate_204 HTTP/1.1"));
    }

    @Test
    public void silentServerTimesOutWithRealReason() throws Exception {
        ServerSocket server = newServer();
        AcceptThread t = new AcceptThread(server) {
            @Override
            void handle(Socket s) throws Exception {
                Thread.sleep(900);
            }
        };
        t.start();
        long start = System.currentTimeMillis();
        ProxyChecker.Result r = ProxyChecker.check("socks5", "127.0.0.1", server.getLocalPort(), 300);
        long elapsed = System.currentTimeMillis() - start;
        server.close();
        assertFalse(r.ok);
        assertTrue("应提示超时: " + r.message, r.message.contains("超时"));
        assertTrue("不应瞬间返回: " + elapsed, elapsed >= 250);
        t.interrupt();
    }

    @Test
    public void closedPortReportsUnavailable() throws Exception {
        ServerSocket server = newServer();
        int port = server.getLocalPort();
        server.close();
        ProxyChecker.Result r = ProxyChecker.check("http", "127.0.0.1", port, 500);
        assertFalse(r.ok);
        assertTrue(r.message.startsWith("不可用："));
    }

    @Test
    public void unsupportedProtocolReportsUnavailable() {
        ProxyChecker.Result r = ProxyChecker.check("ftp", "127.0.0.1", 21, 300);
        assertFalse(r.ok);
        assertTrue(r.message.contains("不支持"));
    }
}
package com.etc.freeproxylist;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** 使用本地模拟代理服务器验证真实代理协议检测逻辑（HTTP / SOCKS4 / SOCKS5 / 失败与超时）。 */
public class ProxyCheckerTest {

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

    private static void readHttpRequest(Socket s, String[] out) throws IOException {
        InputStream in = s.getInputStream();
        out[0] = readLine(in);
        String line;
        while (!(line = readLine(in)).isEmpty()) {
            // skip headers
        }
    }

    private static void respond204(Socket s) throws IOException {
        OutputStream out = s.getOutputStream();
        out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n"
                .getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    @Test
    public void httpProxyRealRequestSucceeds() throws Exception {
        ServerSocket server = newServer();
        AcceptThread t = new AcceptThread(server) {
            @Override
            void handle(Socket s) throws Exception {
                String[] line = new String[1];
                readHttpRequest(s, line);
                observedRequestLine = line[0];
                respond204(s);
            }
        };
        t.start();
        ProxyChecker.Result r = ProxyChecker.check("http", "127.0.0.1", server.getLocalPort(), 2000);
        t.join(3000);
        server.close();
        assertTrue("应通过 HTTP 代理返回 204: " + r.message, r.ok);
        assertTrue(r.message.startsWith("延迟 "));
        assertTrue(r.latencyMs >= 1);
        assertTrue("应发送绝对 URI 请求: " + t.observedRequestLine,
                t.observedRequestLine.contains("GET http://cp.cloudflare.com/generate_204 HTTP/1.1"));
    }

    @Test
    public void httpProxy407IsUnavailable() throws Exception {
        ServerSocket server = newServer();
        AcceptThread t = new AcceptThread(server) {
            @Override
            void handle(Socket s) throws Exception {
                String[] line = new String[1];
                readHttpRequest(s, line);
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
    public void socks5ProxyHandshakeAndHttpSucceeds() throws Exception {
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
                String[] line = new String[1];
                readHttpRequest(s, line);
                observedRequestLine = line[0];
                respond204(s);
            }
        };
        t.start();
        ProxyChecker.Result r = ProxyChecker.check("socks5", "127.0.0.1", server.getLocalPort(), 2000);
        t.join(3000);
        server.close();
        assertTrue("SOCKS5 应成功: " + r.message, r.ok);
        assertTrue(r.message.startsWith("延迟 "));
        assertTrue("目标域名: " + t.observedDomain, "cp.cloudflare.com".equals(t.observedDomain));
        assertTrue(t.observedPort == 80);
        assertTrue("SOCKS 内应为原始路径: " + t.observedRequestLine,
                t.observedRequestLine.startsWith("GET /generate_204 HTTP/1.1"));
    }

    @Test
    public void socks4ProxyHandshakeAndHttpSucceeds() throws Exception {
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
                    ByteArrayOutputStreamExt domain = new ByteArrayOutputStreamExt();
                    int b;
                    while ((b = in.read()) > 0) domain.writeByte(b);
                    observedDomain = new String(domain.toByteArray(), StandardCharsets.UTF_8);
                }
                out.write(new byte[]{0, 90, 0, 0, 0, 0, 0, 0});
                out.flush();
                String[] line = new String[1];
                readHttpRequest(s, line);
                observedRequestLine = line[0];
                respond204(s);
            }
        };
        t.start();
        ProxyChecker.Result r = ProxyChecker.check("socks4", "127.0.0.1", server.getLocalPort(), 2000);
        t.join(3000);
        server.close();
        assertTrue("SOCKS4 应成功: " + r.message, r.ok);
        assertTrue(r.message.startsWith("延迟 "));
        assertTrue(t.observedPort == 80);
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

    /** 避免额外导入。 */
    private static final class ByteArrayOutputStreamExt extends java.io.ByteArrayOutputStream {
        void writeByte(int b) {
            write(b);
        }
    }
}
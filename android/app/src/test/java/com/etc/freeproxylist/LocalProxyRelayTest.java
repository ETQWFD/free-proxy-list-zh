package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** 验证本地 SOCKS5 中继能把 Clash 流量转发给 HTTP / SOCKS4 / SOCKS5 上游代理。 */
public class LocalProxyRelayTest {

    private interface Handler {
        void handle(Socket s) throws Exception;
    }

    private static ServerSocket startServer(Handler handler, Thread[] threadOut) throws Exception {
        ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            try (Socket s = server.accept()) {
                s.setSoTimeout(4000);
                handler.handle(s);
            } catch (Throwable ignored) {
            }
        });
        t.setDaemon(true);
        t.start();
        threadOut[0] = t;
        return server;
    }

    private static void readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
        int read = 0;
        while (read < len) {
            int n = in.read(buf, off + read, len - read);
            if (n < 0) throw new IOException("EOF");
            read += n;
        }
    }

    private static byte[] readFully(InputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        readFully(in, buf, 0, len);
        return buf;
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') break;
            if (b != '\r') sb.append((char) b);
        }
        return sb.toString();
    }

    private static void drainHeaders(InputStream in) throws IOException {
        String line;
        while (!(line = readLine(in)).isEmpty()) {
            // skip
        }
    }

    private static final class ConnectResult {
        Socket socket;
        int rep;
    }

    private static ConnectResult connectRelay(int relayPort, String targetHost, int targetPort) throws Exception {
        Socket s = new Socket();
        s.connect(new java.net.InetSocketAddress("127.0.0.1", relayPort), 3000);
        s.setSoTimeout(4000);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        out.write(new byte[]{5, 1, 0});
        out.flush();
        byte[] greet = readFully(in, 2);
        assertEquals(5, greet[0]);
        assertEquals(0, greet[1]);
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write(5);
        req.write(1);
        req.write(0);
        byte[] host = targetHost.getBytes(StandardCharsets.UTF_8);
        req.write(3);
        req.write(host.length);
        req.write(host, 0, host.length);
        req.write((targetPort >>> 8) & 0xFF);
        req.write(targetPort & 0xFF);
        out.write(req.toByteArray());
        out.flush();
        byte[] reply = readFully(in, 10);
        ConnectResult r = new ConnectResult();
        r.socket = s;
        r.rep = reply[1] & 0xFF;
        assertEquals(5, reply[0]);
        return r;
    }

    @Test
    public void relayThroughHttpConnectUpstreamEchoesData() throws Exception {
        Thread[] upThread = new Thread[1];
        ServerSocket upstream = startServer(s -> {
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            String connectLine = readLine(in);
            assertTrue(connectLine.startsWith("CONNECT test.example:443 HTTP/1.1"));
            drainHeaders(in);
            out.write("HTTP/1.1 200 Connection established\r\nProxy-Agent: test\r\n\r\n"
                    .getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            byte[] payload = readFully(in, 4);
            out.write(("echo:" + new String(payload, StandardCharsets.UTF_8))
                    .getBytes(StandardCharsets.UTF_8));
            out.flush();
        }, upThread);
        LocalProxyRelay relay = new LocalProxyRelay("http", "127.0.0.1", upstream.getLocalPort(), 2000, 2000);
        int relayPort = relay.start();
        try {
            ConnectResult c = connectRelay(relayPort, "test.example", 443);
            assertEquals(0, c.rep);
            c.socket.getOutputStream().write("ping".getBytes(StandardCharsets.UTF_8));
            c.socket.getOutputStream().flush();
            byte[] echo = readFully(c.socket.getInputStream(), 9);
            assertEquals("echo:ping", new String(echo, StandardCharsets.UTF_8));
            c.socket.close();
            upThread[0].join(3000);
        } finally {
            relay.stop();
            upstream.close();
        }
    }

    @Test
    public void relayThroughSocks5UpstreamEchoesData() throws Exception {
        Thread[] upThread = new Thread[1];
        ServerSocket upstream = startServer(s -> {
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            byte[] greet = readFully(in, 2);
            assertEquals(5, greet[0]);
            readFully(in, greet[1]);
            out.write(new byte[]{5, 0});
            out.flush();
            byte[] head = readFully(in, 4);
            assertEquals(1, head[1]);
            assertEquals(3, head[3]);
            int len = in.read();
            String domain = new String(readFully(in, len), StandardCharsets.UTF_8);
            assertEquals("test.example", domain);
            int port = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF);
            assertEquals(443, port);
            out.write(new byte[]{5, 0, 0, 1, 127, 0, 0, 1, 0, 0});
            out.flush();
            byte[] payload = readFully(in, 4);
            out.write(payload);
            out.flush();
        }, upThread);
        LocalProxyRelay relay = new LocalProxyRelay("socks5", "127.0.0.1", upstream.getLocalPort(), 2000, 2000);
        int relayPort = relay.start();
        try {
            ConnectResult c = connectRelay(relayPort, "test.example", 443);
            assertEquals(0, c.rep);
            c.socket.getOutputStream().write("ping".getBytes(StandardCharsets.UTF_8));
            c.socket.getOutputStream().flush();
            byte[] echo = readFully(c.socket.getInputStream(), 4);
            assertEquals("ping", new String(echo, StandardCharsets.UTF_8));
            c.socket.close();
            upThread[0].join(3000);
        } finally {
            relay.stop();
            upstream.close();
        }
    }

    @Test
    public void relayThroughSocks4aUpstreamEchoesData() throws Exception {
        Thread[] upThread = new Thread[1];
        ServerSocket upstream = startServer(s -> {
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            byte[] head = readFully(in, 9);
            assertEquals(4, head[0]);
            assertEquals(1, head[1]);
            assertEquals(0, head[6] & 0xFF);
            assertEquals(1, head[7] & 0xFF); // 0.0.0.1 中的最后一位
            assertEquals(0, head[8] & 0xFF); // userid 结束符
            ByteArrayOutputStream domain = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) > 0) domain.write(b);
            assertEquals("test.example", new String(domain.toByteArray(), StandardCharsets.UTF_8));
            out.write(new byte[]{0, 90, 0, 0, 0, 0, 0, 0});
            out.flush();
            byte[] payload = readFully(in, 4);
            out.write(payload);
            out.flush();
        }, upThread);
        LocalProxyRelay relay = new LocalProxyRelay("socks4", "127.0.0.1", upstream.getLocalPort(), 2000, 2000);
        int relayPort = relay.start();
        try {
            ConnectResult c = connectRelay(relayPort, "test.example", 443);
            assertEquals(0, c.rep);
            c.socket.getOutputStream().write("ping".getBytes(StandardCharsets.UTF_8));
            c.socket.getOutputStream().flush();
            byte[] echo = readFully(c.socket.getInputStream(), 4);
            assertEquals("ping", new String(echo, StandardCharsets.UTF_8));
            c.socket.close();
            upThread[0].join(3000);
        } finally {
            relay.stop();
            upstream.close();
        }
    }

    @Test
    public void relayRejectsWhenUpstreamConnectFails() throws Exception {
        Thread[] upThread = new Thread[1];
        ServerSocket upstream = startServer(s -> {
            InputStream in = s.getInputStream();
            readLine(in);
            drainHeaders(in);
            s.getOutputStream().write("HTTP/1.1 403 Forbidden\r\n\r\n"
                    .getBytes(StandardCharsets.ISO_8859_1));
            s.getOutputStream().flush();
        }, upThread);
        LocalProxyRelay relay = new LocalProxyRelay("http", "127.0.0.1", upstream.getLocalPort(), 2000, 2000);
        int relayPort = relay.start();
        try {
            ConnectResult c = connectRelay(relayPort, "test.example", 443);
            assertNotEquals(0, c.rep);
            c.socket.close();
            upThread[0].join(3000);
        } finally {
            relay.stop();
            upstream.close();
        }
    }

    @Test
    public void relayStopClosesListeningPort() throws Exception {
        LocalProxyRelay relay = new LocalProxyRelay("http", "127.0.0.1", 9, 200, 200);
        int port = relay.start();
        assertTrue(port > 0);
        relay.stop();
        boolean failed = false;
        try (Socket s = new Socket()) {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 300);
        } catch (IOException e) {
            failed = true;
        }
        assertTrue("停止后不应再能连接中继端口", failed);
    }


    @Test
    public void relaySendsHttpProxyAuthorizationWhenCredentialsProvided() throws Exception {
        Thread[] upThread = new Thread[1];
        ServerSocket upstream = startServer(s -> {
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            assertTrue(readLine(in).startsWith("CONNECT test.example:443 HTTP/1.1"));
            String auth = null;
            String line;
            while (!(line = readLine(in)).isEmpty()) {
                if (line.toLowerCase().startsWith("proxy-authorization:")) auth = line;
            }
            assertEquals("Proxy-Authorization: Basic dXNlcjpwYXNz", auth);
            out.write("HTTP/1.1 200 OK\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            byte[] payload = readFully(in, 4);
            out.write(payload);
            out.flush();
        }, upThread);
        LocalProxyRelay relay = new LocalProxyRelay("http", "127.0.0.1", upstream.getLocalPort(),
                "user", "pass", 2000, 2000);
        int relayPort = relay.start();
        try {
            ConnectResult c = connectRelay(relayPort, "test.example", 443);
            assertEquals(0, c.rep);
            c.socket.getOutputStream().write("ping".getBytes(StandardCharsets.UTF_8));
            c.socket.getOutputStream().flush();
            assertEquals("ping", new String(readFully(c.socket.getInputStream(), 4), StandardCharsets.UTF_8));
            c.socket.close();
            upThread[0].join(3000);
        } finally {
            relay.stop();
            upstream.close();
        }
    }

    @Test
    public void relayAuthenticatesSocks5UpstreamWhenCredentialsProvided() throws Exception {
        Thread[] upThread = new Thread[1];
        ServerSocket upstream = startServer(s -> {
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            byte[] greet = readFully(in, 2);
            assertEquals(5, greet[0]);
            int methods = greet[1];
            byte[] methodList = readFully(in, methods);
            boolean supportsAuth = false;
            for (byte m : methodList) {
                if ((m & 0xFF) == 0x02) supportsAuth = true;
            }
            assertTrue(supportsAuth);
            out.write(new byte[]{5, 2});
            out.flush();
            byte[] authHead = readFully(in, 2);
            assertEquals(1, authHead[0]);
            String user = new String(readFully(in, authHead[1] & 0xFF), StandardCharsets.UTF_8);
            int passLen = in.read();
            String pass = new String(readFully(in, passLen), StandardCharsets.UTF_8);
            assertEquals("user", user);
            assertEquals("pass", pass);
            out.write(new byte[]{1, 0});
            out.flush();
            byte[] head = readFully(in, 4);
            assertEquals(1, head[1]);
            int len = in.read();
            assertEquals("test.example", new String(readFully(in, len), StandardCharsets.UTF_8));
            in.read();
            in.read();
            out.write(new byte[]{5, 0, 0, 1, 127, 0, 0, 1, 0, 0});
            out.flush();
            byte[] payload = readFully(in, 4);
            out.write(payload);
            out.flush();
        }, upThread);
        LocalProxyRelay relay = new LocalProxyRelay("socks5", "127.0.0.1", upstream.getLocalPort(),
                "user", "pass", 2000, 2000);
        int relayPort = relay.start();
        try {
            ConnectResult c = connectRelay(relayPort, "test.example", 443);
            assertEquals(0, c.rep);
            c.socket.getOutputStream().write("ping".getBytes(StandardCharsets.UTF_8));
            c.socket.getOutputStream().flush();
            assertEquals("ping", new String(readFully(c.socket.getInputStream(), 4), StandardCharsets.UTF_8));
            c.socket.close();
            upThread[0].join(3000);
        } finally {
            relay.stop();
            upstream.close();
        }
    }
}

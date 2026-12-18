package com.etc.freeproxylist;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 本地 SOCKS5 中继。
 *
 * mihomo（Clash 内核）原生不支持上游为 SOCKS4 的节点，而原始节点列表里
 * HTTP / HTTPS / SOCKS4 / SOCKS5 四种协议都有。这里在 127.0.0.1 随机端口
 * 启动一个只监听本机的 SOCKS5 服务，把 Clash 转发过来的连接按当前节点的
 * 协议转换成真正的上游代理连接（HTTP CONNECT / HTTPS 代理 / SOCKS4 / SOCKS5），
 * 再把双向字节流透传。Clash 配置里只需要一个 socks5 出站指向本中继。
 */
public final class LocalProxyRelay {

    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 12_000;
    public static final int DEFAULT_HANDSHAKE_TIMEOUT_MS = 12_000;

    private final String protocol;
    private final String upstreamHost;
    private final int upstreamPort;
    private final String upstreamUser;
    private final String upstreamPass;
    private final int connectTimeoutMs;
    private final int handshakeTimeoutMs;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Set<Socket> activeSockets = ConcurrentHashMap.newKeySet();
    private final AtomicInteger threadSeq = new AtomicInteger();

    private volatile ServerSocket serverSocket;
    private volatile Thread acceptThread;
    private volatile ExecutorService workers;

    public LocalProxyRelay(String protocol, String upstreamHost, int upstreamPort) {
        this(protocol, upstreamHost, upstreamPort, null, null);
    }

    /** 带代理账号密码的构造（自定义导入的私有代理）。 */
    public LocalProxyRelay(String protocol, String upstreamHost, int upstreamPort,
                           String username, String password) {
        this(protocol, upstreamHost, upstreamPort, username, password,
                DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_HANDSHAKE_TIMEOUT_MS);
    }

    LocalProxyRelay(String protocol, String upstreamHost, int upstreamPort,
                    int connectTimeoutMs, int handshakeTimeoutMs) {
        this(protocol, upstreamHost, upstreamPort, null, null, connectTimeoutMs, handshakeTimeoutMs);
    }

    LocalProxyRelay(String protocol, String upstreamHost, int upstreamPort,
                    String username, String password, int connectTimeoutMs, int handshakeTimeoutMs) {
        this.protocol = protocol == null ? "" : protocol.toLowerCase(Locale.ROOT);
        this.upstreamHost = upstreamHost;
        this.upstreamPort = upstreamPort;
        this.upstreamUser = username == null || username.isEmpty() ? null : username;
        this.upstreamPass = password == null ? "" : password;
        this.connectTimeoutMs = connectTimeoutMs;
        this.handshakeTimeoutMs = handshakeTimeoutMs;
    }

    /** 启动中继，返回实际监听端口（只绑定 127.0.0.1）。 */
    public synchronized int start() throws IOException {
        if (running.get()) return port();
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 128);
        serverSocket = ss;
        final ThreadFactory tf = r -> {
            Thread t = new Thread(r, "proxy-relay-" + threadSeq.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        workers = Executors.newCachedThreadPool(tf);
        running.set(true);
        acceptThread = new Thread(this::acceptLoop, "proxy-relay-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        return ss.getLocalPort();
    }

    public int port() {
        ServerSocket ss = serverSocket;
        return ss == null ? -1 : ss.getLocalPort();
    }

    public boolean isRunning() {
        return running.get();
    }

    public void stop() {
        running.set(false);
        ServerSocket ss = serverSocket;
        serverSocket = null;
        if (ss != null) {
            try {
                ss.close();
            } catch (IOException ignored) {
            }
        }
        for (Socket s : activeSockets) {
            closeQuietly(s);
        }
        activeSockets.clear();
        ExecutorService pool = workers;
        workers = null;
        if (pool != null) pool.shutdownNow();
        Thread at = acceptThread;
        acceptThread = null;
        if (at != null) {
            at.interrupt();
            try {
                at.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void acceptLoop() {
        while (running.get()) {
            ServerSocket ss = serverSocket;
            if (ss == null) break;
            Socket client;
            try {
                client = ss.accept();
            } catch (IOException e) {
                if (!running.get()) break;
                continue;
            }
            activeSockets.add(client);
            ExecutorService pool = workers;
            if (pool == null || pool.isShutdown()) {
                closeQuietly(client);
                activeSockets.remove(client);
                continue;
            }
            try {
                pool.execute(() -> handleClient(client));
            } catch (Exception e) {
                closeQuietly(client);
                activeSockets.remove(client);
            }
        }
    }

    private void handleClient(Socket client) {
        Socket upstream = null;
        try {
            client.setTcpNoDelay(true);
            client.setSoTimeout(handshakeTimeoutMs);
            InputStream cin = client.getInputStream();
            OutputStream cout = client.getOutputStream();

            // 1. 接受来自 Clash 的 SOCKS5 无认证握手
            int ver = cin.read();
            if (ver != 0x05) return;
            int nMethods = cin.read();
            if (nMethods < 0) return;
            for (int i = 0; i < nMethods; i++) {
                if (cin.read() < 0) return;
            }
            cout.write(new byte[]{0x05, 0x00});
            cout.flush();

            // 2. 解析 SOCKS5 CONNECT 请求
            byte[] head = new byte[4];
            readFully(cin, head, 0, 4);
            if ((head[0] & 0xFF) != 0x05) return;
            int cmd = head[1] & 0xFF;
            if (cmd != 0x01) {
                cout.write(socks5Reply(0x07));
                cout.flush();
                return;
            }
            String targetHost;
            int atyp = head[3] & 0xFF;
            if (atyp == 0x01) {
                byte[] ip = new byte[4];
                readFully(cin, ip, 0, 4);
                targetHost = InetAddress.getByAddress(ip).getHostAddress();
            } else if (atyp == 0x04) {
                byte[] ip = new byte[16];
                readFully(cin, ip, 0, 16);
                targetHost = InetAddress.getByAddress(ip).getHostAddress();
            } else if (atyp == 0x03) {
                int len = cin.read();
                if (len < 0) return;
                byte[] domain = new byte[len];
                readFully(cin, domain, 0, len);
                targetHost = new String(domain, StandardCharsets.UTF_8);
            } else {
                cout.write(socks5Reply(0x08));
                cout.flush();
                return;
            }
            int portHi = cin.read();
            int portLo = cin.read();
            if (portHi < 0 || portLo < 0) return;
            int targetPort = ((portHi & 0xFF) << 8) | (portLo & 0xFF);
            if (targetPort <= 0) {
                cout.write(socks5Reply(0x01));
                cout.flush();
                return;
            }

            // 3. 连接真实上游代理并按协议建立到目标的隧道
            try {
                upstream = connectThroughUpstream(targetHost, targetPort);
            } catch (Exception e) {
                int rep = e instanceof SocketTimeoutException ? 0x04 : 0x05;
                try {
                    cout.write(socks5Reply(rep));
                    cout.flush();
                } catch (IOException ignored) {
                }
                return;
            }
            activeSockets.add(upstream);

            // 4. 告诉 Clash 隧道已建立，然后双向透传
            cout.write(socks5Reply(0x00));
            cout.flush();
            client.setSoTimeout(0);
            upstream.setSoTimeout(0);

            final Socket up = upstream;
            final InputStream uin = up.getInputStream();
            final OutputStream uout = up.getOutputStream();
            Thread back = new Thread(() -> {
                try {
                    copyStream(uin, cout);
                } catch (IOException ignored) {
                } finally {
                    halfCloseOutput(client);
                }
            }, "proxy-relay-back");
            back.setDaemon(true);
            back.start();
            try {
                copyStream(cin, uout);
            } catch (IOException ignored) {
            } finally {
                halfCloseOutput(up);
            }
            try {
                back.join(30_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        } catch (Exception ignored) {
        } finally {
            if (upstream != null) {
                closeQuietly(upstream);
                activeSockets.remove(upstream);
            }
            closeQuietly(client);
            activeSockets.remove(client);
        }
    }

    private Socket connectThroughUpstream(String targetHost, int targetPort) throws Exception {
        Socket raw = new Socket();
        boolean success = false;
        try {
            raw.connect(new InetSocketAddress(upstreamHost, upstreamPort), connectTimeoutMs);
            raw.setTcpNoDelay(true);
            raw.setSoTimeout(handshakeTimeoutMs);
            Socket channel = raw;
            if ("https".equals(protocol)) {
                channel = TlsHelper.wrap(raw, upstreamHost, upstreamPort, handshakeTimeoutMs);
            }
            channel.setSoTimeout(handshakeTimeoutMs);
            if ("socks5".equals(protocol)) {
                socks5Connect(channel, targetHost, targetPort);
            } else if ("socks4".equals(protocol)) {
                socks4Connect(channel, targetHost, targetPort);
            } else if ("http".equals(protocol) || "https".equals(protocol)) {
                httpConnect(channel, targetHost, targetPort);
            } else {
                throw new IOException("不支持的代理协议: " + protocol);
            }
            channel.setSoTimeout(0);
            success = true;
            return channel;
        } finally {
            if (!success) closeQuietly(raw);
        }
    }

    private void httpConnect(Socket channel, String targetHost, int targetPort) throws IOException {
        String authority = formatAuthority(targetHost, targetPort);
        StringBuilder head = new StringBuilder();
        head.append("CONNECT ").append(authority).append(" HTTP/1.1\r\n")
                .append("Host: ").append(authority).append("\r\n")
                .append("User-Agent: FreeProxyListZh/1.6 (Android; ClashRelay)\r\n")
                .append("Proxy-Connection: Keep-Alive\r\n")
                .append("Connection: Keep-Alive\r\n");
        if (upstreamUser != null) {
            String token = upstreamUser + ":" + upstreamPass;
            head.append("Proxy-Authorization: Basic ")
                    .append(Base64Lite.encode(token.getBytes(StandardCharsets.UTF_8)))
                    .append("\r\n");
        }
        head.append("\r\n");
        String req = head.toString();
        OutputStream out = channel.getOutputStream();
        out.write(req.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
        InputStream in = channel.getInputStream();
        String statusLine = readLine(in);
        if (statusLine == null || !statusLine.toUpperCase(Locale.ROOT).startsWith("HTTP/")) {
            throw new IOException("HTTP 代理响应异常");
        }
        String[] parts = statusLine.split(" ");
        int status;
        try {
            status = parts.length >= 2 ? Integer.parseInt(parts[1].trim().split(" ")[0]) : -1;
        } catch (NumberFormatException e) {
            status = -1;
        }
        // 读完响应头（逐字节读取，不预读隧道数据）
        String line;
        int guard = 0;
        while ((line = readLine(in)) != null && !line.isEmpty() && guard++ < 100) {
            // skip headers
        }
        if (status != 200) {
            throw new IOException("HTTP 代理 CONNECT 失败: " + status);
        }
    }

    private void socks5Connect(Socket channel, String targetHost, int targetPort) throws IOException {
        InputStream in = channel.getInputStream();
        OutputStream out = channel.getOutputStream();
        boolean auth = upstreamUser != null;
        if (auth) {
            out.write(new byte[]{0x05, 0x02, 0x00, 0x02});
        } else {
            out.write(new byte[]{0x05, 0x01, 0x00});
        }
        out.flush();
        byte[] greet = new byte[2];
        readFully(in, greet, 0, 2);
        if ((greet[0] & 0xFF) != 0x05) {
            throw new IOException("上游 SOCKS5 握手失败");
        }
        int method = greet[1] & 0xFF;
        if (method == 0x02) {
            if (!auth) throw new IOException("上游 SOCKS5 要求账号密码认证");
            byte[] user = upstreamUser.getBytes(StandardCharsets.UTF_8);
            byte[] pass = upstreamPass.getBytes(StandardCharsets.UTF_8);
            if (user.length > 255 || pass.length > 255) throw new IOException("账号密码过长");
            ByteArrayOutputStream authReq = new ByteArrayOutputStream();
            authReq.write(0x01);
            authReq.write(user.length);
            authReq.write(user, 0, user.length);
            authReq.write(pass.length);
            authReq.write(pass, 0, pass.length);
            out.write(authReq.toByteArray());
            out.flush();
            byte[] authResp = new byte[2];
            readFully(in, authResp, 0, 2);
            if ((authResp[1] & 0xFF) != 0x00) throw new IOException("上游 SOCKS5 账号密码错误");
        } else if (method != 0x00) {
            throw new IOException("上游 SOCKS5 握手失败");
        }
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write(0x05);
        req.write(0x01);
        req.write(0x00);
        InetAddress literal = parseIpLiteral(targetHost);
        if (literal instanceof Inet4Address) {
            req.write(0x01);
            req.write(literal.getAddress(), 0, 4);
        } else if (literal != null && literal.getAddress().length == 16) {
            req.write(0x04);
            req.write(literal.getAddress(), 0, 16);
        } else {
            byte[] domain = targetHost.getBytes(StandardCharsets.UTF_8);
            if (domain.length == 0 || domain.length > 255) throw new IOException("域名长度非法");
            req.write(0x03);
            req.write(domain.length);
            req.write(domain, 0, domain.length);
        }
        req.write((targetPort >>> 8) & 0xFF);
        req.write(targetPort & 0xFF);
        out.write(req.toByteArray());
        out.flush();

        byte[] head = new byte[4];
        readFully(in, head, 0, 4);
        if ((head[0] & 0xFF) != 0x05) throw new IOException("上游 SOCKS5 响应异常");
        if ((head[1] & 0xFF) != 0x00) throw new IOException("上游 SOCKS5 拒绝连接: " + (head[1] & 0xFF));
        int atyp = head[3] & 0xFF;
        if (atyp == 0x01) {
            skipFully(in, 6);
        } else if (atyp == 0x04) {
            skipFully(in, 18);
        } else if (atyp == 0x03) {
            int len = in.read();
            if (len < 0) throw new IOException("上游 SOCKS5 响应截断");
            skipFully(in, len + 2);
        } else {
            throw new IOException("上游 SOCKS5 地址类型异常");
        }
    }

    private void socks4Connect(Socket channel, String targetHost, int targetPort) throws IOException {
        InputStream in = channel.getInputStream();
        OutputStream out = channel.getOutputStream();
        byte[] userId = upstreamUser == null ? new byte[0]
                : upstreamUser.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write(0x04);
        req.write(0x01);
        req.write((targetPort >>> 8) & 0xFF);
        req.write(targetPort & 0xFF);
        InetAddress literal = parseIpLiteral(targetHost);
        if (literal instanceof Inet4Address) {
            req.write(literal.getAddress(), 0, 4);
            req.write(userId, 0, userId.length);
            req.write(0x00);
        } else {
            // SOCKS4a：由代理服务器解析域名
            req.write(0x00);
            req.write(0x00);
            req.write(0x00);
            req.write(0x01);
            req.write(userId, 0, userId.length);
            req.write(0x00);
            byte[] domain = targetHost.getBytes(StandardCharsets.UTF_8);
            req.write(domain, 0, domain.length);
            req.write(0x00);
        }
        out.write(req.toByteArray());
        out.flush();
        byte[] resp = new byte[8];
        readFully(in, resp, 0, 8);
        if ((resp[1] & 0xFF) != 90) {
            throw new IOException("上游 SOCKS4 拒绝连接: " + (resp[1] & 0xFF));
        }
    }

    private static InetAddress parseIpLiteral(String host) {
        if (host == null || host.isEmpty()) return null;
        // 只接受 IPv4/IPv6 字面量，域名交给代理解析
        boolean looksV4 = host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
        boolean looksV6 = host.indexOf(':') >= 0;
        if (!looksV4 && !looksV6) return null;
        try {
            return InetAddress.getByName(host);
        } catch (Exception e) {
            return null;
        }
    }

    private static String formatAuthority(String host, int port) {
        if (host.indexOf(':') >= 0 && !host.startsWith("[")) {
            return "[" + host + "]:" + port;
        }
        return host + ":" + port;
    }

    private static byte[] socks5Reply(int rep) {
        return new byte[]{0x05, (byte) rep, 0x00, 0x01, 0, 0, 0, 0, 0, 0};
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
            out.flush();
        }
    }

    private static void halfCloseOutput(Socket s) {
        try {
            if (!s.isClosed() && !s.isOutputShutdown()) s.shutdownOutput();
        } catch (IOException ignored) {
        }
    }

    private static void readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
        int read = 0;
        while (read < len) {
            int n = in.read(buf, off + read, len - read);
            if (n < 0) throw new IOException("连接提前关闭");
            read += n;
        }
    }

    private static void skipFully(InputStream in, int count) throws IOException {
        for (int i = 0; i < count; i++) {
            if (in.read() < 0) throw new IOException("响应截断");
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (buf.size() < 1024) {
            int b = in.read();
            if (b < 0) return buf.size() == 0 ? null : new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        return new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static void closeQuietly(Socket s) {
        try {
            if (s != null) s.close();
        } catch (IOException ignored) {
        }
    }
}
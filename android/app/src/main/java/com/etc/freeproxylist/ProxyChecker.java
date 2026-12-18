package com.etc.freeproxylist;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import javax.net.ssl.SSLSocket;


/**
 * 真实代理链路检测器（HTTPS 端到端）。
 *
 * 完整模拟手机通过代理访问 HTTPS 网站的真实流程：
 * 连接代理 → 协议握手（HTTP 代理发送 CONNECT host:443；HTTPS 代理先与代理做 TLS 再 CONNECT；
 * SOCKS4/SOCKS5 建立到目标 443 的隧道）→ 通过隧道与目标站点完成 TLS 握手
 * → 请求返回 204 的探测地址 → 校验返回 HTTP 200/204。
 * 只有整条 HTTPS 链路成功才算可用；耗时包含建连、代理握手、CONNECT 隧道、
 * 目标 TLS 握手和首包响应，因此延迟是真实的端到端延迟，而不是 TCP 端口握手时间。
 */
public final class ProxyChecker {

    /** Cloudflare 的 204 探测地址（用于验证目标 443 的 HTTPS 访问）。 */
    static final String PRIMARY_TARGET = "cp.cloudflare.com";
    /** 备用探测地址，仅在主地址经代理返回异常状态码时重试。 */
    static final String FALLBACK_TARGET = "connectivitycheck.gstatic.com";
    static final int TARGET_PORT = 443;
    static final String TARGET_PATH = "/generate_204";

    private static final int MAX_LINE = 512;

    private ProxyChecker() {
    }

    public static final class Result {
        public final boolean ok;
        public final long latencyMs;
        public final String message;

        Result(boolean ok, long latencyMs, String message) {
            this.ok = ok;
            this.latencyMs = latencyMs;
            this.message = message;
        }

        public static Result success(long latencyMs) {
            return new Result(true, latencyMs, "延迟 " + latencyMs + " ms");
        }

        public static Result failure(String reason) {
            return new Result(false, -1L, "不可用：" + reason);
        }
    }

    public static Result check(Proxy p, int timeoutMs) {
        return check(p.protocol, p.ip, p.port,
                p.username == null ? null : p.username,
                p.password == null ? null : p.password, timeoutMs);
    }

    public static Result check(String protocol, String ip, int port, int timeoutMs) {
        return check(protocol, ip, port, null, null, timeoutMs);
    }

    public static Result check(String protocol, String ip, int port,
                               String username, String password, int timeoutMs) {
        String proto = protocol == null ? "" : protocol.toLowerCase(Locale.ROOT);
        if (!("http".equals(proto) || "https".equals(proto)
                || "socks4".equals(proto) || "socks5".equals(proto))) {
            return Result.failure("不支持的协议");
        }
        long startNs = System.nanoTime();
        long budgetNs = Math.max(1, timeoutMs) * 2_000_000L;
        String[] targets = {PRIMARY_TARGET, FALLBACK_TARGET};
        CheckFailure last = null;
        for (int i = 0; i < targets.length; i++) {
            try {
                checkOnce(proto, ip, port, username, password, targets[i],
                        Math.max(1, timeoutMs), startNs, budgetNs);
                long ms = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
                return Result.success(ms);
            } catch (CheckFailure f) {
                last = f;
                if (!f.retryable) break;
            } catch (SocketTimeoutException e) {
                last = new CheckFailure("超时", false);
                break;
            } catch (Exception e) {
                last = new CheckFailure(describe(e), false);
                break;
            }
        }
        return Result.failure(last == null ? "连接失败" : last.getMessage());
    }

    private static void checkOnce(String proto, String ip, int port, String username, String password,
                                  String targetHost, int timeoutMs, long startNs, long budgetNs) throws Exception {
        int connectTimeout = remainingMs(startNs, budgetNs, timeoutMs);
        Socket raw = new Socket();
        Socket proxyChannel = null;
        SSLSocket targetTls = null;
        try {
            raw.connect(new InetSocketAddress(ip, port), connectTimeout);
            raw.setSoTimeout(connectTimeout);
            raw.setTcpNoDelay(true);
            proxyChannel = raw;
            if ("https".equals(proto)) {
                try {
                    proxyChannel = TlsHelper.wrap(raw, ip, port, remainingMs(startNs, budgetNs, timeoutMs));
                } catch (IOException e) {
                    throw new CheckFailure("HTTPS 代理 TLS 握手失败", false);
                }
                proxyChannel.setSoTimeout(remainingMs(startNs, budgetNs, timeoutMs));
            }
            String user = username == null || username.isEmpty() ? null : username;
            String pass = password == null ? "" : password;
            if ("http".equals(proto) || "https".equals(proto)) {
                httpConnect(proxyChannel, targetHost, TARGET_PORT, user, pass);
            } else if ("socks5".equals(proto)) {
                socks5Handshake(proxyChannel, targetHost, TARGET_PORT, user, pass);
            } else {
                socks4Handshake(proxyChannel, targetHost, TARGET_PORT, user);
            }
            proxyChannel.setSoTimeout(remainingMs(startNs, budgetNs, timeoutMs));
            try {
                targetTls = TlsHelper.wrap(proxyChannel, targetHost, TARGET_PORT,
                        remainingMs(startNs, budgetNs, timeoutMs));
            } catch (IOException e) {
                throw new CheckFailure("目标 HTTPS 握手失败", false);
            }
            targetTls.setSoTimeout(remainingMs(startNs, budgetNs, timeoutMs));
            httpsOriginCheck(targetTls, targetHost);
        } catch (SocketTimeoutException e) {
            throw new CheckFailure("超时", false);
        } finally {
            closeQuietly(targetTls);
            if (proxyChannel != null && proxyChannel != raw) closeQuietly(proxyChannel);
            closeQuietly(raw);
        }
    }

    private static void closeQuietly(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (IOException ignored) {
        }
    }

    private static int remainingMs(long startNs, long budgetNs, int maxMs) throws CheckFailure {
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        long remain = Math.min(maxMs, budgetNs / 1_000_000L - elapsedMs);
        if (remain <= 0) throw new CheckFailure("超时", false);
        return (int) Math.min(Integer.MAX_VALUE, Math.max(50L, remain));
    }

    /** 要求 HTTP(S) 代理建立到目标 443 的 CONNECT 隧道；不支持的代理无法代理 HTTPS 流量。 */
    private static void httpConnect(Socket channel, String targetHost, int targetPort,
                                    String username, String password) throws Exception {
        StringBuilder head = new StringBuilder();
        head.append("CONNECT ").append(targetHost).append(':').append(targetPort).append(" HTTP/1.1\r\n")
                .append("Host: ").append(targetHost).append(':').append(targetPort).append("\r\n")
                .append("Proxy-Connection: Keep-Alive\r\n");
        if (username != null) {
            head.append("Proxy-Authorization: Basic ")
                    .append(Base64Lite.encode(
                            (username + ":" + password).getBytes(StandardCharsets.UTF_8)))
                    .append("\r\n");
        }
        head.append("\r\n");
        String request = head.toString();
        OutputStream out = channel.getOutputStream();
        out.write(request.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();

        InputStream in = channel.getInputStream();
        String statusLine = readLine(in);
        if (statusLine == null || statusLine.isEmpty()) {
            throw new CheckFailure("代理未返回 CONNECT 响应", true);
        }
        if (!statusLine.toUpperCase(Locale.ROOT).startsWith("HTTP/")) {
            throw new CheckFailure("代理不支持 CONNECT HTTPS 隧道", false);
        }
        int status = parseStatus(statusLine);
        if (status < 200 || status >= 300) {
            if (status == 407) throw new CheckFailure("代理需要认证（HTTP 407）", false);
            // 代理不支持 CONNECT 443 时，换探测地址也不会成功
            throw new CheckFailure("代理不支持 HTTPS 隧道（CONNECT 返回 HTTP "
                    + (status > 0 ? status : "异常") + "）", false);
        }
        // 丢弃 CONNECT 响应头，直到空行
        for (int i = 0; i < 100; i++) {
            String line = readLine(in);
            if (line == null || line.isEmpty()) break;
        }
    }

    private static void httpsOriginCheck(Socket tls, String targetHost) throws Exception {
        String request = "GET " + TARGET_PATH + " HTTP/1.1\r\n"
                + "Host: " + targetHost + "\r\n"
                + "User-Agent: FreeProxyListZh/1.6 (Android; real-https-check)\r\n"
                + "Accept: */*\r\n"
                + "Connection: close\r\n\r\n";
        OutputStream out = tls.getOutputStream();
        out.write(request.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();

        String statusLine = readLine(tls.getInputStream());
        if (statusLine == null || statusLine.isEmpty()) {
            throw new CheckFailure("目标站点未返回任何数据", true);
        }
        if (!statusLine.toUpperCase(Locale.ROOT).startsWith("HTTP/")) {
            throw new CheckFailure("目标站点返回内容不是 HTTP 响应", true);
        }
        int status = parseStatus(statusLine);
        if (status == 204 || status == 200) return;
        // 407 是代理本身要求认证，换探测地址也不会成功，不必重试
        throw new CheckFailure(httpStatusReason(status), status != 407);
    }

    private static int parseStatus(String statusLine) {
        String[] parts = statusLine.split(" ");
        try {
            return parts.length >= 2 ? Integer.parseInt(parts[1].trim()) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String httpStatusReason(int status) {
        switch (status) {
            case 407:
                return "代理需要认证（HTTP 407）";
            case 403:
                return "探测地址拒绝访问（HTTP 403）";
            case 502:
            case 503:
            case 504:
                return "代理上游错误（HTTP " + status + "）";
            default:
                return status > 0 ? "代理链路返回 HTTP " + status : "代理返回异常响应";
        }
    }

    private static void socks5Handshake(Socket channel, String targetHost, int targetPort,
                                        String username, String password) throws Exception {
        InputStream in = channel.getInputStream();
        OutputStream out = channel.getOutputStream();
        boolean hasAuth = username != null;
        out.write(hasAuth ? new byte[]{0x05, 0x02, 0x00, 0x02} : new byte[]{0x05, 0x01, 0x00});
        out.flush();
        byte[] greet = new byte[2];
        readFully(in, greet, 0, 2);
        if ((greet[0] & 0xFF) != 0x05) throw new CheckFailure("不是 SOCKS5 代理", false);
        int method = greet[1] & 0xFF;
        if (method == 0x02) {
            if (!hasAuth) throw new CheckFailure("SOCKS5 代理要求账号密码", false);
            byte[] u = username.getBytes(StandardCharsets.UTF_8);
            byte[] p = password.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream auth = new ByteArrayOutputStream();
            auth.write(0x01);
            auth.write(u.length);
            auth.write(u, 0, u.length);
            auth.write(p.length);
            auth.write(p, 0, p.length);
            out.write(auth.toByteArray());
            out.flush();
            byte[] resp = new byte[2];
            readFully(in, resp, 0, 2);
            if ((resp[1] & 0xFF) != 0x00) throw new CheckFailure("SOCKS5 账号密码错误", false);
        } else if (method != 0x00) {
            throw new CheckFailure("SOCKS5 代理要求认证", false);
        }

        byte[] hostBytes = targetHost.getBytes(StandardCharsets.UTF_8);
        if (hostBytes.length > 255) throw new CheckFailure("目标域名过长", false);
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write(0x05);
        req.write(0x01);
        req.write(0x00);
        req.write(0x03);
        req.write(hostBytes.length);
        req.write(hostBytes, 0, hostBytes.length);
        req.write((targetPort >>> 8) & 0xFF);
        req.write(targetPort & 0xFF);
        out.write(req.toByteArray());
        out.flush();

        byte[] head = new byte[4];
        readFully(in, head, 0, 4);
        if ((head[0] & 0xFF) != 0x05) throw new CheckFailure("SOCKS5 握手响应异常", false);
        int rep = head[1] & 0xFF;
        if (rep != 0x00) throw new CheckFailure(socks5RepReason(rep), false);
        int atyp = head[3] & 0xFF;
        if (atyp == 0x01) {
            skip(in, 4 + 2);
        } else if (atyp == 0x04) {
            skip(in, 16 + 2);
        } else if (atyp == 0x03) {
            int len = in.read();
            if (len < 0) throw new CheckFailure("SOCKS5 响应被截断", false);
            skip(in, len + 2);
        } else {
            throw new CheckFailure("SOCKS5 地址类型异常", false);
        }
    }

    private static String socks5RepReason(int rep) {
        switch (rep) {
            case 0x01:
                return "SOCKS5 代理服务器故障";
            case 0x02:
                return "SOCKS5 规则不允许连接";
            case 0x03:
                return "SOCKS5 网络不可达";
            case 0x04:
                return "SOCKS5 主机不可达";
            case 0x05:
                return "SOCKS5 连接被拒绝";
            case 0x06:
                return "SOCKS5 TTL 过期";
            case 0x07:
                return "SOCKS5 不支持的命令";
            case 0x08:
                return "SOCKS5 不支持的地址类型";
            default:
                return "SOCKS5 握手失败（代码 " + rep + "）";
        }
    }

    private static void socks4Handshake(Socket channel, String targetHost, int targetPort,
                                         String username) throws Exception {
        InputStream in = channel.getInputStream();
        OutputStream out = channel.getOutputStream();
        byte[] userId = username == null ? new byte[0] : username.getBytes(StandardCharsets.UTF_8);
        byte[] req;
        InetAddress resolved;
        try {
            resolved = InetAddress.getByName(targetHost);
        } catch (Exception e) {
            resolved = null;
        }
        if (resolved instanceof Inet4Address) {
            byte[] ip = resolved.getAddress();
            ByteArrayOutputStream v4 = new ByteArrayOutputStream();
            v4.write(0x04);
            v4.write(0x01);
            v4.write((targetPort >>> 8) & 0xFF);
            v4.write(targetPort & 0xFF);
            v4.write(ip, 0, 4);
            v4.write(userId, 0, userId.length);
            v4.write(0x00);
            req = v4.toByteArray();
        } else {
            // SOCKS4a：把域名交给代理解析，避免本机 DNS 受污染导致误判
            byte[] hostBytes = targetHost.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            buf.write(0x04);
            buf.write(0x01);
            buf.write((targetPort >>> 8) & 0xFF);
            buf.write(targetPort & 0xFF);
            buf.write(0x00);
            buf.write(0x00);
            buf.write(0x00);
            buf.write(0x01);
            buf.write(userId, 0, userId.length);
            buf.write(0x00);
            buf.write(hostBytes, 0, hostBytes.length);
            buf.write(0x00);
            req = buf.toByteArray();
        }
        out.write(req);
        out.flush();
        byte[] resp = new byte[8];
        readFully(in, resp, 0, 8);
        int code = resp[1] & 0xFF;
        if (code != 90) throw new CheckFailure(socks4Reason(code), false);
    }

    private static String socks4Reason(int code) {
        switch (code) {
            case 91:
                return "SOCKS4 请求被拒绝或失败";
            case 92:
                return "SOCKS4 代理需要 identd 认证";
            case 93:
                return "SOCKS4 用户标识被拒绝";
            default:
                return "SOCKS4 握手失败（代码 " + code + "）";
        }
    }

    private static void readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
        int read = 0;
        while (read < len) {
            int n = in.read(buf, off + read, len - read);
            if (n < 0) throw new CheckFailure("代理提前关闭连接", false);
            read += n;
        }
    }

    private static void skip(InputStream in, int count) throws IOException {
        for (int i = 0; i < count; i++) {
            if (in.read() < 0) throw new CheckFailure("代理响应被截断", false);
        }
    }

    /** 读取一行文本（以 LF 结尾，自动去掉 CR），最多 MAX_LINE 字节。 */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (buf.size() < MAX_LINE) {
            int b = in.read();
            if (b < 0) break;
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        return new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static String describe(Exception e) {
        if (e instanceof SocketTimeoutException) return "超时";
        String name = e.getClass().getSimpleName();
        if (name.contains("Connect")) return "无法连接代理";
        if (name.contains("UnknownHost")) return "无法解析地址";
        if (name.contains("SSL") || name.contains("Handshake")) return "HTTPS 代理 TLS 握手失败";
        String msg = e.getMessage();
        return msg == null || msg.isEmpty() ? "连接失败" : msg;
    }

    private static final class CheckFailure extends IOException {
        final boolean retryable;

        CheckFailure(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }
    }
}
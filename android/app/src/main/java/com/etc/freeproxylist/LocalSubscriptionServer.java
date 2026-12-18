package com.etc.freeproxylist;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 手机内置的本地订阅 HTTP 服务（仅订阅服务运行期间开启）。
 * 地址形如 http://127.0.0.1:PORT/sub/TOKEN/clash ，供同一手机或同一局域网内
 * Clash Meta、sing-box、NekoBox 等客户端一键导入节点；所有接口都校验随机 TOKEN。
 */
public final class LocalSubscriptionServer {

    public static final String FILE_CLASH = "clash.yaml";
    public static final String FILE_SINGBOX = "singbox.json";
    public static final String FILE_LINKS = "links.txt";

    private final File contentDir;
    private final String token;
    private final AtomicInteger workers = new AtomicInteger();
    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService executor;

    public LocalSubscriptionServer(File contentDir, String token) {
        this.contentDir = contentDir;
        this.token = token == null ? "" : token;
    }

    public synchronized void start() throws IOException {
        if (running) return;
        if (contentDir == null) throw new IOException("订阅目录不可用");
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress("0.0.0.0", 0));
        serverSocket = ss;
        running = true;
        executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "sub-http-" + workers.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        acceptThread = new Thread(() -> {
            while (running) {
                try {
                    Socket s = ss.accept();
                    s.setSoTimeout(5000);
                    executor.execute(() -> handleClient(s));
                } catch (IOException e) {
                    if (!running || ss.isClosed()) break;
                } catch (Exception ignored) {
                }
            }
        }, "sub-http-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    public synchronized void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        acceptThread = null;
    }

    public boolean isRunning() {
        return running;
    }

    public int getPort() {
        ServerSocket ss = serverSocket;
        return ss == null ? 0 : ss.getLocalPort();
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket) {
            process(s);
        } catch (Exception ignored) {
        }
    }

    private void process(Socket s) throws IOException {
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        String requestLine = readLine(in, 8192);
        if (requestLine == null || requestLine.isEmpty()) return;
        // 读取并丢弃请求头
        for (int i = 0; i < 100; i++) {
            String h = readLine(in, 8192);
            if (h == null || h.isEmpty()) break;
        }
        String[] parts = requestLine.split(" ");
        String method = parts.length > 0 ? parts[0].toUpperCase(Locale.ROOT) : "";
        String target = parts.length > 1 ? parts[1] : "/";
        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            respond(out, 405, "text/plain; charset=utf-8", null, "Method Not Allowed".getBytes(StandardCharsets.UTF_8), false);
            return;
        }
        if (target.startsWith("http://") || target.startsWith("https://")) {
            int slash = target.indexOf('/', target.indexOf("://") + 3);
            target = slash >= 0 ? target.substring(slash) : "/";
        }
        int q = target.indexOf('?');
        if (q >= 0) target = target.substring(0, q);
        if (target.startsWith("/sub/" + token)) {
            String rest = target.substring(("/sub/" + token).length());
            String format;
            if (rest.isEmpty() || "/".equals(rest)) {
                format = "clash";
            } else if (rest.startsWith("/")) {
                format = rest.substring(1);
            } else {
                respond(out, 404, "text/plain; charset=utf-8", null, "Not Found".getBytes(StandardCharsets.UTF_8), "HEAD".equals(method));
                return;
            }
            String file;
            String ctype;
            String filename;
            if ("clash".equals(format) || "clash.yaml".equals(format) || "mihomo".equals(format)) {
                file = FILE_CLASH;
                ctype = "text/yaml; charset=utf-8";
                filename = "free-proxy-zh-clash.yaml";
            } else if ("singbox".equals(format) || "sing-box".equals(format) || "singbox.json".equals(format)) {
                file = FILE_SINGBOX;
                ctype = "application/json; charset=utf-8";
                filename = "free-proxy-zh-singbox.json";
            } else if ("links".equals(format) || "base64".equals(format) || "v2rayn".equals(format)
                    || "nekobox".equals(format)) {
                file = FILE_LINKS;
                ctype = "text/plain; charset=utf-8";
                filename = "free-proxy-zh-links.txt";
            } else if ("custom".equals(format) || "raw".equals(format) || "mine".equals(format)) {
                String[] raw = findCustomRaw();
                if (raw == null) {
                    respond(out, 404, "text/plain; charset=utf-8", null,
                            "尚未导入自定义配置".getBytes(StandardCharsets.UTF_8), "HEAD".equals(method));
                    return;
                }
                file = raw[0];
                ctype = raw[1];
                filename = raw[2];
            } else {
                respond(out, 404, "text/plain; charset=utf-8", null, "Not Found".getBytes(StandardCharsets.UTF_8), "HEAD".equals(method));
                return;
            }
            File f = new File(contentDir, file);
            if (!f.isFile()) {
                respond(out, 404, "text/plain; charset=utf-8", null, "订阅尚未生成".getBytes(StandardCharsets.UTF_8), "HEAD".equals(method));
                return;
            }
            byte[] body = readFile(f);
            respond(out, 200, ctype, filename, body, "HEAD".equals(method));
            return;
        }
        respond(out, 404, "text/plain; charset=utf-8", null, "Not Found".getBytes(StandardCharsets.UTF_8), "HEAD".equals(method));
    }

    /** 查找订阅目录里原样托管的用户配置，返回 {文件名, Content-Type, 下载文件名}。 */
    private String[] findCustomRaw() {
        File[] files = contentDir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            String name = f.getName();
            if (!name.startsWith("custom.") || !f.isFile() || f.length() == 0) continue;
            String ext = name.substring(name.indexOf('.') + 1).toLowerCase(Locale.ROOT);
            String ctype;
            String download;
            if ("json".equals(ext)) {
                ctype = "application/json; charset=utf-8";
                download = "my-custom-singbox.json";
            } else if ("yaml".equals(ext) || "yml".equals(ext)) {
                ctype = "text/yaml; charset=utf-8";
                download = "my-custom-clash.yaml";
            } else {
                ctype = "text/plain; charset=utf-8";
                download = "my-custom-config.txt";
            }
            return new String[]{name, ctype, download};
        }
        return null;
    }

    private static void respond(OutputStream out, int code, String contentType, String filename,
                                byte[] body, boolean headOnly) throws IOException {
        StringBuilder h = new StringBuilder();
        h.append("HTTP/1.1 ").append(code).append(' ').append(reason(code)).append("\r\n");
        h.append("Content-Type: ").append(contentType).append("\r\n");
        h.append("Content-Length: ").append(body.length).append("\r\n");
        if (filename != null) {
            h.append("Content-Disposition: attachment; filename=\"").append(filename).append("\"\r\n");
        }
        h.append("Cache-Control: no-store, no-cache, must-revalidate\r\n");
        h.append("Access-Control-Allow-Origin: *\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (!headOnly) out.write(body);
        out.flush();
    }

    private static String reason(int code) {
        switch (code) {
            case 200:
                return "OK";
            case 404:
                return "Not Found";
            case 405:
                return "Method Not Allowed";
            default:
                return "Error";
        }
    }

    private static byte[] readFile(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(4 * 1024 * 1024L, Math.max(64, f.length())));
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static String readLine(InputStream in, int max) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (buf.size() < max) {
            int b;
            try {
                b = in.read();
            } catch (SocketTimeoutException e) {
                break;
            }
            if (b < 0) break;
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        return new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
    }
}
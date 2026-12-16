package com.etc.freeproxylist;

import java.net.Socket;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * HTTPS 代理（到代理服务器本身走 TLS）使用的宽松 TLS 工具。
 * 免费代理证书通常自签名或域名不匹配，检测与连接时以加密通道建立成功为准。
 */
final class TlsHelper {

    private static volatile SSLSocketFactory factory;

    private TlsHelper() {
    }

    private static SSLSocketFactory factory() throws Exception {
        SSLSocketFactory f = factory;
        if (f == null) {
            synchronized (TlsHelper.class) {
                f = factory;
                if (f == null) {
                    TrustManager[] trustAll = new TrustManager[]{
                            new X509TrustManager() {
                                @Override
                                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                                }

                                @Override
                                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                                }

                                @Override
                                public X509Certificate[] getAcceptedIssuers() {
                                    return new X509Certificate[0];
                                }
                            }
                    };
                    SSLContext context = SSLContext.getInstance("TLS");
                    context.init(null, trustAll, new SecureRandom());
                    f = context.getSocketFactory();
                    factory = f;
                }
            }
        }
        return f;
    }

    static SSLSocket wrap(Socket raw, String host, int port, int readTimeoutMs) throws Exception {
        SSLSocket ssl = (SSLSocket) factory().createSocket(raw, host, port, true);
        ssl.setSoTimeout(readTimeoutMs);
        ssl.setTcpNoDelay(true);
        ssl.startHandshake();
        return ssl;
    }
}
package com.etc.freeproxylist;

import java.util.Locale;

/** 单条代理记录（字段与中文版 data.json 对应；自定义导入的节点可带账号密码）。 */
public class Proxy {
    public final String proxy;       // 完整代理地址，例如 socks5://1.2.3.4:1080
    public final String protocol;    // http / https / socks4 / socks5
    public final String ip;
    public final int port;
    public final boolean https;      // 是否支持访问 HTTPS 目标
    public final String anonym;      // 透明 / 匿名 / 高匿
    public final int score;
    public final String countryCode; // ISO 国家/地区代码
    public final String countryName; // 中文国家/地区名
    public final String city;        // 中文城市名（未知时为“未知”）
    public final String username;    // 自定义节点的代理账号，公开列表节点为 null
    public final String password;    // 自定义节点的代理密码，公开列表节点为 null
    public final String searchKey;   // 预生成的小写搜索串

    public Proxy(String proxy, String protocol, String ip, int port, boolean https,
                 String anonym, int score, String countryCode, String countryName, String city) {
        this(proxy, protocol, ip, port, https, anonym, score, countryCode, countryName, city, null, null);
    }

    public Proxy(String proxy, String protocol, String ip, int port, boolean https,
                 String anonym, int score, String countryCode, String countryName, String city,
                 String username, String password) {
        this.proxy = proxy;
        this.protocol = protocol;
        this.ip = ip;
        this.port = port;
        this.https = https;
        this.anonym = anonym;
        this.score = score;
        this.countryCode = countryCode;
        this.countryName = countryName;
        this.city = city;
        this.username = username == null || username.isEmpty() ? null : username;
        this.password = password == null ? null : password;
        this.searchKey = (proxy + " " + protocol + " " + ip + " " + port + " " + anonym + " "
                + city + " " + countryCode + " " + countryName
                + (this.username == null ? "" : " " + this.username)).toLowerCase(Locale.ROOT);
    }

    /** 是否带代理账号密码（自定义导入的私有代理常见）。 */
    public boolean hasCredentials() {
        return username != null;
    }

    /** 用于去重与订阅展示的稳定键。 */
    public String key() {
        StringBuilder sb = new StringBuilder();
        sb.append(protocol == null ? "" : protocol.toLowerCase(Locale.ROOT)).append("://");
        if (username != null) {
            sb.append(username).append(':').append(password == null ? "" : password).append('@');
        }
        sb.append(ip).append(':').append(port);
        return sb.toString();
    }

    public boolean matches(String lowerQuery) {
        return searchKey.contains(lowerQuery);
    }
}
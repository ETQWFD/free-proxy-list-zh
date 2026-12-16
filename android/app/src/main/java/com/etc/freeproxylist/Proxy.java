package com.etc.freeproxylist;

import java.util.Locale;

/** 单条代理记录（字段与中文版 data.json 对应）。 */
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
    public final String searchKey;   // 预生成的小写搜索串

    public Proxy(String proxy, String protocol, String ip, int port, boolean https,
                 String anonym, int score, String countryCode, String countryName, String city) {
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
        this.searchKey = (proxy + " " + protocol + " " + ip + " " + port + " " + anonym + " "
                + city + " " + countryCode + " " + countryName).toLowerCase(Locale.ROOT);
    }

    public boolean matches(String lowerQuery) {
        return searchKey.contains(lowerQuery);
    }
}
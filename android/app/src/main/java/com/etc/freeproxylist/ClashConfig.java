package com.etc.freeproxylist;

/**
 * 生成 Clash（mihomo）内核运行所需的 YAML 配置。
 *
 * 内核只启动 TUN 入站和 fake-ip DNS，所有 TCP 连接交给「PROXY」出站，
 * 而 PROXY 指向只监听 127.0.0.1 的 {@link LocalProxyRelay} SOCKS5 中继，
 * 由中继按当前选中节点的真实协议（HTTP/HTTPS/SOCKS4/SOCKS5）访问目标。
 */
final class ClashConfig {

    private ClashConfig() {
    }

    static String build(int relayPort, int dnsPort) {
        if (relayPort <= 0 || relayPort > 65535) {
            throw new IllegalArgumentException("本地中继端口无效");
        }
        if (dnsPort <= 0 || dnsPort > 65535) {
            throw new IllegalArgumentException("本地 DNS 端口无效");
        }
        return "# 免费代理列表 v1.5.0 · Clash（mihomo）内核自动生成配置\n"
                + "mixed-port: 0\n"
                + "allow-lan: false\n"
                + "bind-address: 127.0.0.1\n"
                + "mode: rule\n"
                + "log-level: warning\n"
                + "ipv6: false\n"
                + "unified-delay: true\n"
                + "tcp-concurrent: true\n"
                + "find-process-mode: off\n"
                + "profile:\n"
                + "  store-selected: false\n"
                + "  store-fake-ip: false\n"
                + "sniffer:\n"
                + "  enable: false\n"
                + "dns:\n"
                + "  enable: true\n"
                + "  listen: 127.0.0.1:" + dnsPort + "\n"
                + "  ipv6: false\n"
                + "  enhanced-mode: fake-ip\n"
                + "  fake-ip-range: 198.18.0.1/16\n"
                + "  fake-ip-filter:\n"
                + "    - '*.lan'\n"
                + "    - '*.local'\n"
                + "    - 'localhost.ptlogin2.qq.com'\n"
                + "  default-nameserver:\n"
                + "    - 223.5.5.5\n"
                + "    - 119.29.29.29\n"
                + "  nameserver:\n"
                + "    - https://1.1.1.1/dns-query#LOCALRELAY\n"
                + "    - https://8.8.8.8/dns-query#LOCALRELAY\n"
                + "    - tls://1.1.1.1:853#LOCALRELAY\n"
                + "proxies:\n"
                + "  - name: LOCALRELAY\n"
                + "    type: socks5\n"
                + "    server: 127.0.0.1\n"
                + "    port: " + relayPort + "\n"
                + "    udp: false\n"
                + "proxy-groups:\n"
                + "  - name: PROXY\n"
                + "    type: select\n"
                + "    proxies:\n"
                + "      - LOCALRELAY\n"
                + "rules:\n"
                + "  - IP-CIDR,127.0.0.0/8,DIRECT,no-resolve\n"
                + "  - IP-CIDR,10.0.0.0/8,DIRECT,no-resolve\n"
                + "  - IP-CIDR,172.16.0.0/12,DIRECT,no-resolve\n"
                + "  - IP-CIDR,192.168.0.0/16,DIRECT,no-resolve\n"
                + "  - IP-CIDR,169.254.0.0/16,DIRECT,no-resolve\n"
                + "  - NETWORK,UDP,REJECT\n"
                + "  - MATCH,PROXY\n";
    }
}
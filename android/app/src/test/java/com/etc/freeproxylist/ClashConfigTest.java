package com.etc.freeproxylist;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 验证 Clash 配置模板关键字段与端口校验。 */
public class ClashConfigTest {

    @Test
    public void configPointsToLocalRelayAndUsesFakeIp() {
        String yaml = ClashConfig.build(23456, 15353);
        assertTrue(yaml.contains("  - name: LOCALRELAY"));
        assertTrue(yaml.contains("    type: socks5"));
        assertTrue(yaml.contains("    server: 127.0.0.1"));
        assertTrue(yaml.contains("    port: 23456"));
        assertTrue(yaml.contains("  listen: 127.0.0.1:15353"));
        assertTrue(yaml.contains("  enhanced-mode: fake-ip"));
        assertTrue(yaml.contains("https://1.1.1.1/dns-query#LOCALRELAY"));
        assertTrue(yaml.contains("  - NETWORK,UDP,REJECT"));
        assertTrue(yaml.contains("  - MATCH,PROXY"));
        assertTrue(yaml.contains("IP-CIDR,192.168.0.0/16,DIRECT,no-resolve"));
    }

    @Test
    public void configEmbedsGivenPorts() {
        String yaml = ClashConfig.build(40001, 40002);
        assertTrue(yaml.contains("    port: 40001\n"));
        assertTrue(yaml.contains("  listen: 127.0.0.1:40002\n"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidRelayPort() {
        ClashConfig.build(0, 15353);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidDnsPort() {
        ClashConfig.build(23456, 70000);
    }
}
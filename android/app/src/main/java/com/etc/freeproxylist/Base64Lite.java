package com.etc.freeproxylist;

/** 极简 Base64 编码器：只用于 HTTP 代理 Basic 认证头，避免依赖 Android API 级别或测试桩。 */
final class Base64Lite {

    private static final char[] TABLE =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private Base64Lite() {
    }

    static String encode(byte[] data) {
        if (data == null || data.length == 0) return "";
        StringBuilder sb = new StringBuilder((data.length + 2) / 3 * 4);
        int i = 0;
        while (i + 2 < data.length) {
            int n = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8) | (data[i + 2] & 0xFF);
            sb.append(TABLE[(n >>> 18) & 0x3F]);
            sb.append(TABLE[(n >>> 12) & 0x3F]);
            sb.append(TABLE[(n >>> 6) & 0x3F]);
            sb.append(TABLE[n & 0x3F]);
            i += 3;
        }
        int remain = data.length - i;
        if (remain == 1) {
            int n = (data[i] & 0xFF) << 16;
            sb.append(TABLE[(n >>> 18) & 0x3F]);
            sb.append(TABLE[(n >>> 12) & 0x3F]);
            sb.append("==");
        } else if (remain == 2) {
            int n = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8);
            sb.append(TABLE[(n >>> 18) & 0x3F]);
            sb.append(TABLE[(n >>> 12) & 0x3F]);
            sb.append(TABLE[(n >>> 6) & 0x3F]);
            sb.append('=');
        }
        return sb.toString();
    }
}

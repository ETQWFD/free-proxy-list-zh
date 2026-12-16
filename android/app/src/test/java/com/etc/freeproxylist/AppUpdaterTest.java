package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AppUpdaterTest {

    @Test
    public void versionCodeFromName() {
        assertEquals(10100, AppUpdater.versionCodeFromName("v1.1.0"));
        assertEquals(10000, AppUpdater.versionCodeFromName("1.0.0"));
        assertEquals(20305, AppUpdater.versionCodeFromName("2.3.5-beta"));
        assertEquals(0, AppUpdater.versionCodeFromName("abc"));
    }

    @Test
    public void parsesVersionJsonAndRejectsForeignUrl() throws Exception {
        String json = "{\"versionCode\":10100,\"versionName\":\"1.1.0\","
                + "\"apkUrl\":\"https://github.com/ETQWFD/free-proxy-list-zh/releases/download/v1.1.0/free-proxy-list-zh-v1.1.0.apk\","
                + "\"sha256\":\"abc\",\"size\":4620974,\"notes\":\"测试更新\"}";
        AppUpdater.UpdateInfo info = AppUpdater.parseVersionJson(json);
        assertEquals(10100, info.versionCode);
        assertEquals("1.1.0", info.versionName);
        assertEquals("abc", info.sha256);
        assertEquals(4620974L, info.size);
        assertEquals("测试更新", info.notes);

        String bad = "{\"versionName\":\"9.9.9\",\"apkUrl\":\"https://evil.example.com/a.apk\"}";
        assertThrows(IllegalArgumentException.class, () -> AppUpdater.parseVersionJson(bad));
    }

    @Test
    public void parsesReleaseApiJson() throws Exception {
        String json = "{\"tag_name\":\"v1.1.0\",\"body\":\"修复若干问题\",\"assets\":["
                + "{\"name\":\"free-proxy-list-zh-v1.1.0.apk\",\"size\":5000000,"
                + "\"browser_download_url\":\"https://github.com/ETQWFD/free-proxy-list-zh/releases/download/v1.1.0/free-proxy-list-zh-v1.1.0.apk\"}]}";
        AppUpdater.UpdateInfo info = AppUpdater.parseReleaseJson(json);
        assertEquals(10100, info.versionCode);
        assertEquals("1.1.0", info.versionName);
        assertEquals(5000000L, info.size);
        assertEquals("修复若干问题", info.notes);
    }

    @Test
    public void sha256MatchesKnownDigest() throws Exception {
        File f = File.createTempFile("sha", ".bin");
        try {
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write("abc".getBytes(StandardCharsets.UTF_8));
            }
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                    AppUpdater.sha256(f));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }
}

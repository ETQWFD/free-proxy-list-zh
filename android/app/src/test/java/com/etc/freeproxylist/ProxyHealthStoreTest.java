package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ProxyHealthStoreTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void saveAndLoadKeepsResultsTimestampsAndRemoved() throws Exception {
        File dir = tmp.newFolder("health");
        Map<String, String> results = new HashMap<>();
        results.put("http://1.2.3.4:80", "延迟 123 ms");
        results.put("socks5://5.6.7.8:1080", "不可用：超时");
        results.put("http://9.9.9.9:8080", "检测中…");
        Map<String, Long> times = new HashMap<>();
        long now = 1_800_000_000_000L;
        times.put("http://1.2.3.4:80", now - 1000);
        times.put("socks5://5.6.7.8:1080", now - 5000);
        Set<String> removed = new HashSet<>();
        removed.add("socks5://5.6.7.8:1080");

        ProxyHealthStore.save(dir, "stamp-1", results, times, removed, now);

        ProxyHealthStore.Snapshot snap = ProxyHealthStore.load(dir, "stamp-1", now);
        assertEquals("stamp-1", snap.listStamp);
        assertEquals("延迟 123 ms", snap.results.get("http://1.2.3.4:80"));
        assertEquals("不可用：超时", snap.results.get("socks5://5.6.7.8:1080"));
        assertFalse("检测中占位不应落盘", snap.results.containsKey("http://9.9.9.9:8080"));
        assertEquals(now - 1000, snap.testedAt.get("http://1.2.3.4:80").longValue());
        assertTrue(snap.removed.contains("socks5://5.6.7.8:1080"));
    }

    @Test
    public void differentUpstreamStampReturnsEmptySnapshot() throws Exception {
        File dir = tmp.newFolder("health");
        Map<String, String> results = new HashMap<>();
        results.put("http://1.2.3.4:80", "延迟 50 ms");
        Set<String> removed = new HashSet<>();
        removed.add("http://5.6.7.8:80");
        ProxyHealthStore.save(dir, "stamp-old", results, null, removed, 1000L);

        ProxyHealthStore.Snapshot snap = ProxyHealthStore.load(dir, "stamp-new", 1000L);
        assertTrue(snap.results.isEmpty());
        assertTrue(snap.removed.isEmpty());
        assertEquals("", snap.listStamp);
    }

    @Test
    public void staleAliveResultsAreDroppedButDeadRemainRemoved() throws Exception {
        File dir = tmp.newFolder("health");
        long now = 1_800_000_000_000L;
        Map<String, String> results = new HashMap<>();
        results.put("http://alive-old:80", "延迟 88 ms");
        results.put("http://alive-new:80", "延迟 66 ms");
        results.put("http://dead:80", "不可用：超时");
        Map<String, Long> times = new HashMap<>();
        times.put("http://alive-old:80", now - ProxyHealthStore.ALIVE_MAX_AGE_MS - 1);
        times.put("http://alive-new:80", now - 60_000L);
        times.put("http://dead:80", now - 2 * 60 * 60 * 1000L);
        Set<String> removed = new HashSet<>();
        removed.add("http://dead:80");
        ProxyHealthStore.save(dir, "stamp", results, times, removed, now);

        ProxyHealthStore.Snapshot snap = ProxyHealthStore.load(dir, "stamp", now);
        assertFalse(snap.results.containsKey("http://alive-old:80"));
        assertEquals("延迟 66 ms", snap.results.get("http://alive-new:80"));
        assertEquals("不可用：超时", snap.results.get("http://dead:80"));
        assertTrue(snap.removed.contains("http://dead:80"));
    }

    @Test
    public void corruptedFileReturnsEmptySnapshot() throws Exception {
        File dir = tmp.newFolder("health");
        try (FileOutputStream out = new FileOutputStream(new File(dir, ProxyHealthStore.FILE_NAME))) {
            out.write("{not-json".getBytes(StandardCharsets.UTF_8));
        }
        ProxyHealthStore.Snapshot snap = ProxyHealthStore.load(dir, "stamp", 1000L);
        assertTrue(snap.results.isEmpty());
        assertTrue(snap.removed.isEmpty());
    }
}
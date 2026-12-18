package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 验证自定义节点的持久化、去重、删除与原样配置托管。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CustomNodesStoreTest {

    private Context app;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        CustomNodesStore.clear(app);
        CustomNodesStore.clearRaw(app);
    }

    private static Proxy node(String proto, String ip, int port) {
        return new Proxy(proto + "://" + ip + ":" + port, proto, ip, port, true,
                "自定义", 0, "ZZ", "自定义节点", "自定义配置");
    }

    @Test
    public void addLoadRemoveAndClear() {
        int total = CustomNodesStore.add(app, Arrays.asList(
                node("http", "1.1.1.1", 8080), node("socks5", "2.2.2.2", 1080)));
        assertEquals(2, total);
        List<Proxy> loaded = CustomNodesStore.load(app);
        assertEquals(2, loaded.size());
        assertEquals("http", loaded.get(0).protocol);

        // 重复导入同一节点不会增加
        assertEquals(2, CustomNodesStore.add(app, Arrays.asList(node("http", "1.1.1.1", 8080))));
        assertEquals(2, CustomNodesStore.load(app).size());

        assertTrue(CustomNodesStore.remove(app, node("http", "1.1.1.1", 8080).key()));
        assertEquals(1, CustomNodesStore.load(app).size());
        assertFalse(CustomNodesStore.remove(app, "socks5://9.9.9.9:1"));

        CustomNodesStore.clear(app);
        assertTrue(CustomNodesStore.load(app).isEmpty());
    }

    @Test
    public void credentialsSurviveRoundTrip() {
        Proxy p = new Proxy("socks5://u:p@3.3.3.3:1080", "socks5", "3.3.3.3", 1080, true,
                "自定义", 0, "ZZ", "自定义节点", "私有节点", "u", "p");
        CustomNodesStore.add(app, new ArrayList<>(Arrays.asList(p)));
        List<Proxy> loaded = CustomNodesStore.load(app);
        assertEquals(1, loaded.size());
        assertEquals("u", loaded.get(0).username);
        assertEquals("p", loaded.get(0).password);
        assertEquals("私有节点", loaded.get(0).city);
    }

    @Test
    public void rawConfigIsStoredAndClearable() {
        assertNull(CustomNodesStore.rawFile(app));
        CustomNodesStore.saveRaw(app, "proxies: []\n", "my-clash.yaml");
        assertNotNull(CustomNodesStore.rawFile(app));
        assertEquals("my-clash.yaml", CustomNodesStore.rawFileName(app));
        assertTrue(CustomNodesStore.rawFile(app).getName().endsWith(".yaml"));
        CustomNodesStore.clearRaw(app);
        assertNull(CustomNodesStore.rawFile(app));
    }

    @Test
    public void publicationMergesCustomNodesFirst() throws Exception {
        CustomNodesStore.add(app, Arrays.asList(node("socks5", "9.9.9.9", 1080)));
        List<Proxy> publicNodes = new ArrayList<>();
        publicNodes.add(node("http", "8.8.8.8", 8080));
        List<Proxy> merged = SubscriptionService.mergeCustomNodes(app, publicNodes);
        assertEquals(2, merged.size());
        assertEquals("9.9.9.9", merged.get(0).ip);

        SubscriptionService.publish(app, publicNodes);
        String clash = new String(java.nio.file.Files.readAllBytes(
                new java.io.File(SubscriptionService.contentDir(app),
                        LocalSubscriptionServer.FILE_CLASH).toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(clash.contains("9.9.9.9"));
        assertTrue(clash.contains("8.8.8.8"));
        CustomNodesStore.clear(app);
        CustomNodesStore.clearRaw(app);
    }
}
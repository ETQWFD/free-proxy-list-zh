package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BypassAppsStoreTest {

    private static Proxy proxy(String key, String country) {
        return new Proxy(key, "socks5", "1.2.3.4", 1080, false, "透明", 1,
                country, CountryNames.zh(country), "未知");
    }

    @Test
    public void saveLoadAndResolveDisallowedPackages() {
        Context ctx = ApplicationProvider.getApplicationContext();
        ctx.getSharedPreferences(ProxyVpnService.PREFS, Context.MODE_PRIVATE)
                .edit().remove(BypassAppsStore.KEY_BYPASS_APPS).commit();

        BypassAppsStore.save(ctx, new java.util.HashSet<>(
                java.util.Arrays.asList(" com.tencent.mm ", "", "com.example.cam", "com.tencent.mm")));
        Set<String> loaded = BypassAppsStore.load(ctx);
        assertEquals(2, loaded.size());
        assertTrue(loaded.contains("com.tencent.mm"));
        assertTrue(loaded.contains("com.example.cam"));

        List<String> disallowed = BypassAppsStore.resolveDisallowedPackages(
                "com.etc.freeproxylist", loaded);
        assertEquals(3, disallowed.size());
        assertEquals("com.etc.freeproxylist", disallowed.get(0));
        assertTrue(disallowed.contains("com.tencent.mm"));
        assertTrue(disallowed.contains("com.example.cam"));

        // 本应用包名重复时也只保留一次；空值被过滤
        List<String> dedup = BypassAppsStore.resolveDisallowedPackages(
                "com.etc.freeproxylist", new java.util.HashSet<>(
                        java.util.Arrays.asList("com.etc.freeproxylist", " ", null, "com.a")));
        assertEquals(2, dedup.size());
        assertEquals("com.etc.freeproxylist", dedup.get(0));
        assertEquals("com.a", dedup.get(1));
    }

    @Test
    public void listInstalledAppsExcludesOwnPackage() {
        Context ctx = ApplicationProvider.getApplicationContext();
        List<BypassAppsStore.AppInfo> apps = BypassAppsStore.listInstalledApps(ctx);
        assertNotNull(apps);
        for (BypassAppsStore.AppInfo info : apps) {
            assertFalse(ctx.getPackageName().equals(info.packageName));
        }
    }

    @Test
    public void userRegionNearbyOrderingForChinaAndDetectFallback() {
        Set<String> nearby = UserRegion.nearbyCountries("CN");
        assertTrue(nearby.contains("HK"));
        assertTrue(nearby.contains("JP"));
        assertTrue(nearby.contains("SG"));
        assertFalse(nearby.contains("CN"));
        assertFalse(nearby.contains("US"));

        String detected = UserRegion.detectCountry(ApplicationProvider.getApplicationContext());
        assertTrue(UserRegion.isValidCountryCode(detected));

        List<Proxy> nodes = new ArrayList<>();
        nodes.add(proxy("socks5://1.1.1.1:1080", "US"));
        nodes.add(proxy("socks5://2.2.2.2:1080", "JP"));
        nodes.add(proxy("socks5://3.3.3.3:1080", "CN"));
        nodes.add(proxy("socks5://4.4.4.4:1080", "GB"));
        List<Proxy> ordered = MainActivity.prioritizeNearby(nodes, "CN");
        assertEquals(4, ordered.size());
        assertEquals("CN", ordered.get(0).countryCode);
        // 第二名应为周边地区（HK/TW/JP/KR/SG 等），US/GB 排在最后
        assertEquals("JP", ordered.get(1).countryCode);
        assertTrue("US".equals(ordered.get(2).countryCode) || "GB".equals(ordered.get(2).countryCode));
        String third = ordered.get(2).countryCode;
        String fourth = ordered.get(3).countryCode;
        assertTrue(("US".equals(third) && "GB".equals(fourth))
                || ("GB".equals(third) && "US".equals(fourth)));
    }
}
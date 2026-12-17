package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainActivityTest {

    @Before
    public void skipAutomaticNetwork() {
        Context app = ApplicationProvider.getApplicationContext();
        long now = System.currentTimeMillis();
        app.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit()
                .putLong(MainActivity.KEY_LAST_SYNC_ATTEMPT, now)
                .putLong(MainActivity.KEY_LAST_UPDATE_CHECK, now)
                .remove(BypassAppsStore.KEY_BYPASS_APPS)
                .commit();
    }

    private static String fmt(int n) {
        return String.format(Locale.US, "%,d", n);
    }

    private static MainActivity launchLoaded() throws Exception {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        waitForData(activity, 30000);
        shadowOf(Looper.getMainLooper()).idle();
        return activity;
    }

    private static void waitForData(MainActivity activity, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (!activity.allProxies.isEmpty()
                    && activity.filtered.size() == activity.allProxies.size()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("等待代理数据加载超时，all=" + activity.allProxies.size()
                + " filtered=" + activity.filtered.size());
    }

    private static void waitForCondition(java.util.function.BooleanSupplier condition,
                                         long timeoutMs, String message) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(50);
        }
        throw new AssertionError(message);
    }

    private static int countProtocol(List<Proxy> list, String protocol) {
        int n = 0;
        for (Proxy p : list) {
            if (protocol.equals(p.protocol)) n++;
        }
        return n;
    }

    @Test
    public void loadsDataAndFiltersCorrectly() throws Exception {
        MainActivity activity = launchLoaded();
        List<Proxy> all = activity.allProxies;
        int total = all.size();
        assertTrue("内置数据应包含足够节点", total >= 13000);

        TextView tvResult = activity.findViewById(R.id.tvResult);
        TextView tvSubtitle = activity.findViewById(R.id.tvSubtitle);
        TextView chipBypass = activity.findViewById(R.id.chipBypass);
        RecyclerView rv = activity.findViewById(R.id.rvProxies);

        assertEquals("共 " + fmt(total) + " 条", tvResult.getText().toString());
        Set<String> countries = new HashSet<>();
        for (Proxy p : all) countries.add(p.countryCode);
        assertTrue(tvSubtitle.getText().toString().contains(countries.size() + " 个地区"));
        assertTrue(tvSubtitle.getText().toString().contains("更新于"));
        assertNotNull(rv.getAdapter());
        assertEquals(total, rv.getAdapter().getItemCount());
        assertEquals("应用黑名单", chipBypass.getText().toString());

        // 按 HTTP 协议筛选
        int httpCount = countProtocol(all, "http");
        activity.findViewById(R.id.cardHttp).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("共 " + fmt(httpCount) + " 条 / " + fmt(total), tvResult.getText().toString());
        assertEquals(httpCount, rv.getAdapter().getItemCount());

        // 再点一次取消协议筛选
        activity.findViewById(R.id.cardHttp).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(total, rv.getAdapter().getItemCount());

        // 按“高匿”筛选
        int eliteCount = 0;
        for (Proxy p : all) {
            if ("高匿".equals(p.anonym)) eliteCount++;
        }
        activity.findViewById(R.id.chipAnonElite).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("共 " + fmt(eliteCount) + " 条 / " + fmt(total), tvResult.getText().toString());

        // 重置
        activity.findViewById(R.id.btnReset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(total, rv.getAdapter().getItemCount());

        // 关键词搜索（中文国家/城市）
        EditText search = activity.findViewById(R.id.etSearch);
        search.setText("美国");
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(tvResult.getText().toString().contains("/ " + fmt(total)));
        assertTrue(rv.getAdapter().getItemCount() > 0 && rv.getAdapter().getItemCount() < total);

        // 按“仅 HTTPS”筛选
        activity.findViewById(R.id.btnReset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        int httpsSupported = 0;
        for (Proxy p : all) {
            if (p.https) httpsSupported++;
        }
        activity.findViewById(R.id.chipHttps).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("共 " + fmt(httpsSupported) + " 条 / " + fmt(total), tvResult.getText().toString());

        // 国家/地区选择弹窗可打开
        activity.findViewById(R.id.chipCountry).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        dialog.dismiss();

        // 关于弹窗可打开
        activity.findViewById(R.id.btnAbout).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(ShadowDialog.getLatestDialog());
        ShadowDialog.getLatestDialog().dismiss();

        // 收藏功能
        activity.findViewById(R.id.btnReset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        View firstItem = rv.getChildAt(0);
        if (firstItem != null) {
            TextView btnFav = firstItem.findViewById(R.id.btnFav);
            btnFav.performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("已收藏", btnFav.getText().toString());
        }

        // “仅可用”筛选：注入一条可用结果后应只剩 1 条
        activity.findViewById(R.id.btnReset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Proxy aliveProxy = activity.allProxies.get(0);
        activity.testResults.put(aliveProxy.proxy, "延迟 12 ms");
        activity.findViewById(R.id.chipAlive).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("共 1 条 / " + fmt(total), tvResult.getText().toString());
        assertEquals(1, rv.getAdapter().getItemCount());
        activity.findViewById(R.id.chipAlive).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(total, rv.getAdapter().getItemCount());

        // 点击“测活”会先弹出批量测活确认框（不实际发起网络检测）
        activity.findViewById(R.id.chipTestAll).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Dialog testDialog = ShadowDialog.getLatestDialog();
        assertNotNull(testDialog);
        testDialog.dismiss();
    }

    @Test
    public void qualityFilterSupportsPresetCustomAndInsufficientPrompt() throws Exception {
        MainActivity activity = launchLoaded();
        int total = activity.allProxies.size();
        TextView tvResult = activity.findViewById(R.id.tvResult);
        TextView chipQuality = activity.findViewById(R.id.chipQuality);

        // 注入 40 个真实测速可用结果：索引越大延迟越低（索引 39 为 105ms 最优）
        for (int i = 0; i < 40; i++) {
            Proxy p = activity.allProxies.get(i);
            activity.testResults.put(p.proxy, "延迟 " + (300 - i * 5) + " ms");
        }

        // 选择预设 Top 25：按真实延迟升序保留 25 个
        activity.findViewById(R.id.chipQuality).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Dialog qDialog = ShadowDialog.getLatestDialog();
        assertNotNull(qDialog);
        AlertDialog alert = (AlertDialog) qDialog;
        alert.getListView().performItemClick(null, 0, 0);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(25, activity.filtered.size());
        assertEquals(activity.allProxies.get(39).proxy, activity.filtered.get(0).proxy);
        assertTrue(activity.latencyMsOf(activity.filtered.get(0))
                <= activity.latencyMsOf(activity.filtered.get(24)));
        assertEquals("优质 Top 25：共 25 条", tvResult.getText().toString());
        assertTrue(chipQuality.getText().toString().contains("Top 25"));

        // 重置后优质筛选关闭
        activity.findViewById(R.id.btnReset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(total, activity.filtered.size());
        assertEquals("优质节点·数量", chipQuality.getText().toString());

        // 自定义数量 30
        activity.findViewById(R.id.chipQuality).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Dialog customList = ShadowDialog.getLatestDialog();
        ((AlertDialog) customList).getListView().performItemClick(null, 3, 3);
        shadowOf(Looper.getMainLooper()).idle();
        Dialog customDialog = ShadowDialog.getLatestDialog();
        EditText et = findEditText(customDialog);
        assertNotNull("自定义数量弹窗应有输入框", et);
        et.setText("30");
        ((AlertDialog) customDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(30, activity.filtered.size());
        assertEquals("优质 Top 30：共 30 条", tvResult.getText().toString());
        assertTrue(chipQuality.getText().toString().contains("Top 30"));

        // 选择 Top 100：当前只有 40 个真实可用，弹出「测速结果不足」提示（不点立即测速，避免发起网络）
        activity.findViewById(R.id.chipQuality).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 2, 2);
        shadowOf(Looper.getMainLooper()).idle();
        Dialog insufficient = ShadowDialog.getLatestDialog();
        TextView msg = insufficient.findViewById(android.R.id.message);
        assertNotNull(msg);
        assertTrue(msg.getText().toString().contains("不足目标 Top 100"));
        AlertDialog insufficientAlert = (AlertDialog) insufficient;
        assertTrue(insufficientAlert.getButton(DialogInterface.BUTTON_POSITIVE)
                .getText().toString().contains("立即测速并筛选"));
        insufficientAlert.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        // 负向按钮是「仅用现有 40 个」，点击后会以 Top 100 目标应用现有 40 个可用节点
        assertEquals(40, activity.filtered.size());
        assertEquals("优质 Top 100：共 40 条（可用不足）", tvResult.getText().toString());
    }

    @Test
    public void qualityFastScanStopsEarlyAndPrunesDead() throws Exception {
        MainActivity activity = launchLoaded();
        int total = activity.allProxies.size();
        TextView tvResult = activity.findViewById(R.id.tvResult);

        final AtomicInteger calls = new AtomicInteger();
        final AtomicInteger successes = new AtomicInteger();
        activity.batchChecker = (p, timeoutMs) -> {
            int n = calls.incrementAndGet();
            if (n % 3 == 0) return ProxyChecker.Result.failure("超时");
            int s = successes.incrementAndGet();
            if (s <= 25) return ProxyChecker.Result.success(100 + s);
            return ProxyChecker.Result.failure("超时");
        };

        activity.findViewById(R.id.chipQuality).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 0, 0);
        shadowOf(Looper.getMainLooper()).idle();
        Dialog prompt = ShadowDialog.getLatestDialog();
        assertNotNull(prompt);
        ((AlertDialog) prompt).getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        waitForCondition(() -> "优质 Top 25：共 25 条".equals(tvResult.getText().toString()),
                15000, "等待优质节点快速扫描完成超时，当前：" + tvResult.getText());
        assertEquals(25, activity.filtered.size());
        assertTrue("找到足够可用节点后应提前停止，实际检测 " + calls.get() + " 个",
                calls.get() < 200);
        assertTrue(activity.removedDead.size() > 0);
        assertEquals(total - activity.removedDead.size(), activity.activeTotal());
        for (String msg : activity.testResults.values()) {
            assertTrue("快速模式提前停止后不应残留「检测中…」", !"检测中…".equals(msg));
        }
    }

    @Test
    public void deadNodesArePrunedAndCanBeRestored() throws Exception {
        MainActivity activity = launchLoaded();
        int total = activity.allProxies.size();
        TextView tvResult = activity.findViewById(R.id.tvResult);

        Proxy dead = activity.allProxies.get(0);
        activity.testResults.put(dead.proxy, "不可用：超时");
        assertEquals(1, activity.pruneTestedDead());

        activity.findViewById(R.id.btnReset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(total - 1, activity.activeTotal());
        assertEquals(total - 1, activity.filtered.size());
        assertEquals("共 " + fmt(total - 1) + " 条", tvResult.getText().toString());

        activity.restoreRemovedNodes();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(total, activity.activeTotal());
        assertEquals(total, activity.filtered.size());
        assertFalse(activity.testResults.containsKey(dead.proxy));
    }

    @Test
    public void autoBestUsesCachedLowestLatencyImmediately() throws Exception {
        MainActivity activity = launchLoaded();
        final String[] activated = new String[1];
        activity.autoBestActivator = p -> activated[0] = p.proxy;

        Proxy slow = activity.allProxies.get(0);
        Proxy fast = activity.allProxies.get(1);
        activity.testResults.put(slow.proxy, "延迟 185 ms");
        activity.testResults.put(fast.proxy, "延迟 43 ms");

        activity.findViewById(R.id.chipAutoBest).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(fast.proxy, activated[0]);
        assertEquals(fast.proxy, activity.lastAutoPickedProxy);
    }

    @Test
    public void autoBestScansNearbyHttpsAndPicksLowestLatency() throws Exception {
        MainActivity activity = launchLoaded();
        final AtomicInteger calls = new AtomicInteger();
        activity.autoBestActivator = p -> activity.lastAutoPickedProxy = p.proxy;
        activity.batchChecker = (p, timeoutMs) -> {
            int n = calls.incrementAndGet();
            if (n <= 4) return ProxyChecker.Result.failure("超时");
            return ProxyChecker.Result.success(90 + (n % 7) * 15);
        };

        activity.findViewById(R.id.chipAutoBest).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        waitForCondition(() -> activity.lastAutoPickedProxy != null,
                15000, "等待自动选最近完成超时");
        assertNotNull(activity.lastAutoPickedProxy);
        Proxy picked = null;
        for (Proxy p : activity.allProxies) {
            if (p.proxy.equals(activity.lastAutoPickedProxy)) {
                picked = p;
                break;
            }
        }
        assertNotNull("自动选出的节点应来自当前代理列表", picked);
        assertTrue("自动选最近应在找到少量可用节点后提前停止，实际检测 " + calls.get(),
                calls.get() < 200);
        long pickedLatency = activity.latencyMsOf(picked);
        assertTrue(pickedLatency < Long.MAX_VALUE);
        for (Proxy p : activity.allProxies) {
            if (activity.isAlive(p)) {
                assertTrue("自动选出的节点应为真实延迟最低的可用节点",
                        pickedLatency <= activity.latencyMsOf(p));
            }
        }
        assertEquals("自动选最近", ((TextView) activity.findViewById(R.id.chipAutoBest)).getText().toString());
        assertTrue(activity.removedDead.size() > 0);
    }

    @Test
    public void bypassAppsDialogFiltersAddsAndPersistsSelection() throws Exception {
        MainActivity activity = launchLoaded();
        List<BypassAppsStore.AppInfo> apps = Arrays.asList(
                new BypassAppsStore.AppInfo("微信", "com.tencent.mm", false),
                new BypassAppsStore.AppInfo("演示相机", "com.example.camera", true));

        activity.showBypassAppsDialog(apps, Collections.singleton("com.example.camera"));
        shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        EditText filter = findEditText(dialog);
        assertNotNull("黑名单弹窗应有搜索框", filter);
        ListView lv = dialog.findViewById(android.R.id.list);
        assertNotNull(lv);
        assertEquals(2, lv.getAdapter().getCount());

        // 搜索过滤
        filter.setText("微信");
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, lv.getAdapter().getCount());

        // 点击勾选微信（搜索后显示列表第 0 项）
        View row = lv.getAdapter().getView(0, null, lv);
        lv.performItemClick(row, 0, 0);
        shadowOf(Looper.getMainLooper()).idle();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        Set<String> saved = BypassAppsStore.load(activity);
        assertTrue(saved.contains("com.tencent.mm"));
        assertTrue(saved.contains("com.example.camera"));
        assertEquals(2, saved.size());
        TextView chipBypass = activity.findViewById(R.id.chipBypass);
        assertEquals("黑名单 2", chipBypass.getText().toString());
        assertTrue(chipBypass.isSelected());

        // 清空选择并保存
        activity.showBypassAppsDialog(apps, saved);
        shadowOf(Looper.getMainLooper()).idle();
        AlertDialog clearDialog = (AlertDialog) ShadowDialog.getLatestDialog();
        clearDialog.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        clearDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(BypassAppsStore.load(activity).isEmpty());
        assertEquals("应用黑名单", chipBypass.getText().toString());
        assertFalse(chipBypass.isSelected());
    }

    private static EditText findEditText(Dialog dialog) {
        if (dialog == null) return null;
        View root = dialog.getWindow() == null ? null : dialog.getWindow().getDecorView();
        return findEditText(root);
    }

    private static EditText findEditText(View v) {
        if (v == null) return null;
        if (v instanceof EditText) return (EditText) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                EditText found = findEditText(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
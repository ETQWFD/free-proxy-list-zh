package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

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
                .commit();
    }

    private void waitForText(TextView tv, String expected, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (tv.getText().toString().contains(expected)) return;
            Thread.sleep(50);
        }
    }

    @Test
    public void loadsDataAndFiltersCorrectly() throws Exception {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();

        TextView tvResult = activity.findViewById(R.id.tvResult);
        TextView tvSubtitle = activity.findViewById(R.id.tvSubtitle);
        waitForText(tvResult, "13,002", 30000);
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals("共 13,002 条", tvResult.getText().toString());
        assertTrue(tvSubtitle.getText().toString().contains("146 个地区"));
        assertTrue(tvSubtitle.getText().toString().contains("更新于"));

        RecyclerView rv = activity.findViewById(R.id.rvProxies);
        assertNotNull(rv.getAdapter());
        assertEquals(13002, rv.getAdapter().getItemCount());

        // 按 HTTP 协议筛选
        activity.findViewById(R.id.cardHttp).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("共 4,191 条 / 13,002", tvResult.getText().toString());
        assertEquals(4191, rv.getAdapter().getItemCount());

        // 再点一次取消协议筛选
        activity.findViewById(R.id.cardHttp).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(13002, rv.getAdapter().getItemCount());

        // 按“高匿”筛选
        activity.findViewById(R.id.chipAnonElite).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("共 410 条 / 13,002", tvResult.getText().toString());

        // 重置
        activity.findViewById(R.id.btnReset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(13002, rv.getAdapter().getItemCount());

        // 关键词搜索（中文城市）
        EditText search = activity.findViewById(R.id.etSearch);
        search.setText("莫斯科");
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(tvResult.getText().toString().contains("/ 13,002"));
        assertTrue(rv.getAdapter().getItemCount() > 0 && rv.getAdapter().getItemCount() < 13002);

        // 按“仅 HTTPS”筛选
        activity.findViewById(R.id.btnReset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        activity.findViewById(R.id.chipHttps).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("共 1,054 条 / 13,002", tvResult.getText().toString());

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
        assertEquals("共 1 条 / 13,002", tvResult.getText().toString());
        assertEquals(1, rv.getAdapter().getItemCount());
        activity.findViewById(R.id.chipAlive).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(13002, rv.getAdapter().getItemCount());

        // 点击“测活”会先弹出批量测活确认框（不实际发起网络检测）
        activity.findViewById(R.id.chipTestAll).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Dialog testDialog = ShadowDialog.getLatestDialog();
        assertNotNull(testDialog);
        testDialog.dismiss();

        controller.destroy();
    }

    @Test
    public void qualityFilterSupportsPresetCustomAndInsufficientPrompt() throws Exception {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        TextView tvResult = activity.findViewById(R.id.tvResult);
        TextView chipQuality = activity.findViewById(R.id.chipQuality);
        waitForText(tvResult, "13,002", 30000);
        shadowOf(Looper.getMainLooper()).idle();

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
        androidx.appcompat.app.AlertDialog alert = (androidx.appcompat.app.AlertDialog) qDialog;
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
        assertEquals(13002, activity.filtered.size());
        assertEquals("优质节点·数量", chipQuality.getText().toString());

        // 自定义数量 30
        activity.findViewById(R.id.chipQuality).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Dialog customList = ShadowDialog.getLatestDialog();
        ((androidx.appcompat.app.AlertDialog) customList).getListView().performItemClick(null, 3, 3);
        shadowOf(Looper.getMainLooper()).idle();
        Dialog customDialog = ShadowDialog.getLatestDialog();
        EditText et = findEditText(customDialog);
        assertNotNull("自定义数量弹窗应有输入框", et);
        et.setText("30");
        ((androidx.appcompat.app.AlertDialog) customDialog)
                .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(30, activity.filtered.size());
        assertEquals("优质 Top 30：共 30 条", tvResult.getText().toString());
        assertTrue(chipQuality.getText().toString().contains("Top 30"));

        // 选择 Top 100：当前只有 40 个真实可用，弹出「测速结果不足」提示（不点立即测速，避免发起网络）
        activity.findViewById(R.id.chipQuality).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        ((androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog())
                .getListView().performItemClick(null, 2, 2);
        shadowOf(Looper.getMainLooper()).idle();
        Dialog insufficient = ShadowDialog.getLatestDialog();
        TextView msg = insufficient.findViewById(android.R.id.message);
        assertNotNull(msg);
        assertTrue(msg.getText().toString().contains("不足目标 Top 100"));
        androidx.appcompat.app.AlertDialog insufficientAlert = (androidx.appcompat.app.AlertDialog) insufficient;
        assertTrue(insufficientAlert.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                .getText().toString().contains("立即测速并筛选"));
        insufficientAlert.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        // 负向按钮是「仅用现有 40 个」，点击后会以 Top 100 目标应用现有 40 个可用节点
        assertEquals(40, activity.filtered.size());
        assertEquals("优质 Top 100：共 40 条（可用不足）", tvResult.getText().toString());

        controller.destroy();
    }

    @Test
    public void qualityFastScanStopsEarlyAndPrunesDead() throws Exception {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        TextView tvResult = activity.findViewById(R.id.tvResult);
        waitForText(tvResult, "13,002", 30000);
        shadowOf(Looper.getMainLooper()).idle();

        final java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger successes =
                new java.util.concurrent.atomic.AtomicInteger();
        activity.batchChecker = (p, timeoutMs) -> {
            int n = calls.incrementAndGet();
            if (n % 3 == 0) return ProxyChecker.Result.failure("超时");
            int s = successes.incrementAndGet();
            if (s <= 25) return ProxyChecker.Result.success(100 + s);
            return ProxyChecker.Result.failure("超时");
        };

        activity.findViewById(R.id.chipQuality).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        ((androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog())
                .getListView().performItemClick(null, 0, 0);
        shadowOf(Looper.getMainLooper()).idle();
        Dialog prompt = ShadowDialog.getLatestDialog();
        assertNotNull(prompt);
        ((androidx.appcompat.app.AlertDialog) prompt)
                .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        waitForText(tvResult, "优质 Top 25：", 15000);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(25, activity.filtered.size());
        assertEquals("优质 Top 25：共 25 条", tvResult.getText().toString());
        assertTrue("找到足够可用节点后应提前停止，实际检测 " + calls.get() + " 个",
                calls.get() < 200);
        assertTrue(activity.removedDead.size() > 0);
        assertEquals(13002 - activity.removedDead.size(), activity.activeTotal());
        for (String msg : activity.testResults.values()) {
            assertTrue("快速模式提前停止后不应残留「检测中…」", !"检测中…".equals(msg));
        }
        controller.destroy();
    }

    @Test
    public void deadNodesArePrunedAndCanBeRestored() throws Exception {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        TextView tvResult = activity.findViewById(R.id.tvResult);
        waitForText(tvResult, "13,002", 30000);
        shadowOf(Looper.getMainLooper()).idle();

        Proxy dead = activity.allProxies.get(0);
        activity.testResults.put(dead.proxy, "不可用：超时");
        assertEquals(1, activity.pruneTestedDead());

        activity.findViewById(R.id.btnReset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(13001, activity.activeTotal());
        assertEquals(13001, activity.filtered.size());
        assertEquals("共 13,001 条", tvResult.getText().toString());

        activity.restoreRemovedNodes();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(13002, activity.activeTotal());
        assertEquals(13002, activity.filtered.size());
        assertTrue(!activity.testResults.containsKey(dead.proxy));
        controller.destroy();
    }

    private static EditText findEditText(Dialog dialog) {
        if (dialog == null) return null;
        android.view.View root = dialog.getWindow() == null ? null : dialog.getWindow().getDecorView();
        return findEditText(root);
    }

    private static EditText findEditText(android.view.View v) {
        if (v == null) return null;
        if (v instanceof EditText) return (EditText) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                EditText found = findEditText(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
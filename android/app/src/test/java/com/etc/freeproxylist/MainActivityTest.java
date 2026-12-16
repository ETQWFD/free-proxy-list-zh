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
}
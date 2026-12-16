package com.etc.freeproxylist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/** 验证节点卡片右侧「启用代理/取消代理/连接中」按钮状态与回调。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ProxyAdapterTest {

    @Test
    public void enableButtonStatesAndCallback() {
        Context ctx = new ContextThemeWrapper(
                ApplicationProvider.getApplicationContext(), R.style.AppTheme);
        Proxy p = new Proxy("http://1.2.3.4:8080", "http", "1.2.3.4", 8080,
                false, "透明", 1, "US", "美国", "未知");
        List<Proxy> items = new ArrayList<>();
        items.add(p);
        Set<String> favs = new HashSet<>();
        Map<String, String> results = new HashMap<>();
        results.put(p.proxy, "不可用：超时");
        AtomicReference<Proxy> clicked = new AtomicReference<>();
        ProxyAdapter adapter = new ProxyAdapter(ctx, items, favs, results, new ProxyAdapter.Listener() {
            @Override
            public void onCopy(Proxy proxy) {
            }

            @Override
            public void onToggleFavorite(Proxy proxy, int position) {
            }

            @Override
            public void onTest(Proxy proxy) {
            }

            @Override
            public void onEnableProxy(Proxy proxy) {
                clicked.set(proxy);
            }
        });

        View view = LayoutInflater.from(ctx).inflate(R.layout.item_proxy, null, false);
        ProxyAdapter.VH holder = new ProxyAdapter.VH(view);
        adapter.onBindViewHolder(holder, 0);
        TextView btnEnable = view.findViewById(R.id.btnEnable);
        assertEquals("启用代理", btnEnable.getText().toString());
        btnEnable.performClick();
        assertEquals(p, clicked.get());

        adapter.setProxyStates(p.proxy, null);
        adapter.onBindViewHolder(holder, 0);
        assertEquals("取消代理", btnEnable.getText().toString());
        // 活动节点按钮直接回调，由 MainActivity 立即取消该节点代理（不弹确认框）
        clicked.set(null);
        btnEnable.performClick();
        assertEquals(p, clicked.get());

        adapter.setProxyStates(null, p.proxy);
        adapter.onBindViewHolder(holder, 0);
        assertEquals("连接中…", btnEnable.getText().toString());
        clicked.set(null);
        btnEnable.performClick();
        assertEquals("连接中时点击应被忽略", null, clicked.get());

        adapter.setProxyStates(null, null);
        adapter.onBindViewHolder(holder, 0);
        assertEquals("启用代理", btnEnable.getText().toString());
        TextView result = view.findViewById(R.id.tvTestResult);
        assertTrue(result.getText().toString().startsWith("不可用"));
    }
}
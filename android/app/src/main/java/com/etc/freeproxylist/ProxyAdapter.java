package com.etc.freeproxylist;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 代理列表项适配器。 */
public class ProxyAdapter extends RecyclerView.Adapter<ProxyAdapter.VH> {

    public interface Listener {
        void onCopy(Proxy p);

        void onToggleFavorite(Proxy p, int position);

        void onTest(Proxy p);

        /** 点击节点右侧「启用代理」，请求 VPN 授权并启用该节点。 */
        void onEnableProxy(Proxy p);
    }

    private final List<Proxy> items;
    private final Set<String> favorites;
    private final Map<String, String> testResults;
    private final Listener listener;
    private final float density;

    private String activeProxyKey;
    private String pendingProxyKey;

    public ProxyAdapter(Context context, List<Proxy> items, Set<String> favorites,
                        Map<String, String> testResults, Listener listener) {
        this.items = items;
        this.favorites = favorites;
        this.testResults = testResults;
        this.listener = listener;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    /** 更新当前已启用 / 正在启动的节点，刷新按钮状态。 */
    public void setProxyStates(String activeKey, String pendingKey) {
        this.activeProxyKey = activeKey;
        this.pendingProxyKey = pendingKey;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_proxy, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Proxy p = items.get(position);
        Context ctx = h.itemView.getContext();

        h.tvProto.setText(p.protocol.toUpperCase(Locale.ROOT));
        GradientDrawable badge = new GradientDrawable();
        badge.setShape(GradientDrawable.RECTANGLE);
        badge.setCornerRadius(6f * density);
        badge.setColor(protocolColor(ctx, p.protocol));
        h.tvProto.setBackground(badge);

        h.tvAddress.setText(p.ip + ":" + p.port);
        h.tvLocation.setText(p.countryName + " · " + p.city);
        h.tvFlags.setText(p.anonym + " · " + (p.https ? "支持 HTTPS" : "不支持 HTTPS"));
        h.tvScore.setText("评分 " + p.score);

        boolean fav = favorites.contains(p.proxy);
        h.btnFav.setText(fav ? R.string.fav_done : R.string.fav);
        h.btnFav.setTextColor(fav
                ? ContextCompat.getColor(ctx, R.color.warning)
                : ContextCompat.getColor(ctx, R.color.primary));

        String result = testResults.get(p.proxy);
        if (result == null) result = "";
        h.tvTestResult.setText(result);
        if (result.startsWith("延迟")) {
            h.tvTestResult.setTextColor(ContextCompat.getColor(ctx, R.color.success));
        } else if (result.startsWith("不可用") || result.startsWith("连接失败")) {
            h.tvTestResult.setTextColor(ContextCompat.getColor(ctx, R.color.danger));
        } else {
            h.tvTestResult.setTextColor(ContextCompat.getColor(ctx, R.color.text_muted));
        }

        boolean active = p.proxy.equals(activeProxyKey);
        boolean pending = p.proxy.equals(pendingProxyKey);
        int enableColor;
        if (active) {
            // 当前已启用的节点直接显示「取消代理」，点击后立即断开，不再弹二次确认
            h.btnEnable.setText(R.string.cancel_proxy);
            enableColor = ContextCompat.getColor(ctx, R.color.danger);
        } else if (pending) {
            h.btnEnable.setText(R.string.proxy_connecting);
            enableColor = ContextCompat.getColor(ctx, R.color.warning);
        } else {
            h.btnEnable.setText(R.string.enable_proxy);
            enableColor = ContextCompat.getColor(ctx, R.color.primary);
        }
        GradientDrawable enableBg = new GradientDrawable();
        enableBg.setShape(GradientDrawable.RECTANGLE);
        enableBg.setCornerRadius(9f * density);
        enableBg.setColor(enableColor);
        h.btnEnable.setBackground(enableBg);
        h.btnEnable.setAlpha(pending ? 0.75f : 1f);

        h.btnCopy.setOnClickListener(v -> listener.onCopy(p));
        h.btnFav.setOnClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            listener.onToggleFavorite(p, pos == RecyclerView.NO_POSITION ? position : pos);
        });
        h.btnTest.setOnClickListener(v -> listener.onTest(p));
        h.btnEnable.setOnClickListener(v -> {
            if (pending) return;
            listener.onEnableProxy(p);
        });
        h.card.setOnClickListener(v -> listener.onCopy(p));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private int protocolColor(Context ctx, String protocol) {
        switch (protocol) {
            case "http":
                return ContextCompat.getColor(ctx, R.color.primary);
            case "https":
                return ContextCompat.getColor(ctx, R.color.success);
            case "socks4":
                return ContextCompat.getColor(ctx, R.color.warning);
            case "socks5":
                return ContextCompat.getColor(ctx, R.color.purple);
            default:
                return ContextCompat.getColor(ctx, R.color.text_muted);
        }
    }

    static class VH extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final TextView tvProto;
        final TextView tvAddress;
        final TextView btnFav;
        final TextView tvLocation;
        final TextView tvFlags;
        final TextView btnCopy;
        final TextView btnTest;
        final TextView tvTestResult;
        final TextView tvScore;
        final TextView btnEnable;

        VH(@NonNull View itemView) {
            super(itemView);
            card = (MaterialCardView) itemView;
            tvProto = itemView.findViewById(R.id.tvProto);
            tvAddress = itemView.findViewById(R.id.tvAddress);
            btnFav = itemView.findViewById(R.id.btnFav);
            tvLocation = itemView.findViewById(R.id.tvLocation);
            tvFlags = itemView.findViewById(R.id.tvFlags);
            btnCopy = itemView.findViewById(R.id.btnCopy);
            btnTest = itemView.findViewById(R.id.btnTest);
            tvTestResult = itemView.findViewById(R.id.tvTestResult);
            tvScore = itemView.findViewById(R.id.tvScore);
            btnEnable = itemView.findViewById(R.id.btnEnable);
        }
    }
}
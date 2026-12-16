package com.etc.freeproxylist;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 免费代理列表（Proxifly 简体中文版）主界面。
 * 支持离线数据加载、协议/匿名度/国家/地区筛选、搜索、收藏、复制、
 * 连通性检测、导出分享，以及从中文数据仓库在线更新。
 */
public class MainActivity extends AppCompatActivity implements ProxyAdapter.Listener {

    private static final String PREFS = "proxy_prefs";
    private static final String KEY_FAVS = "favs";

    private static final String CDN_BASE =
            "https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/";
    private static final String RAW_BASE =
            "https://raw.githubusercontent.com/ETQWFD/free-proxy-list-zh/main/";
    private static final String REPO_URL = "https://github.com/ETQWFD/free-proxy-list-zh";

    private final List<Proxy> allProxies = new ArrayList<>();
    private final List<Proxy> filtered = new ArrayList<>();
    private final Set<String> favorites = new HashSet<>();
    private final Map<String, String> testResults = new ConcurrentHashMap<>();
    private final Set<String> testingNow = Collections.synchronizedSet(new HashSet<>());

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService netExecutor = Executors.newFixedThreadPool(4);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private EditText etSearch;
    private TextView tvSubtitle;
    private TextView tvResult;
    private TextView btnUpdate;
    private TextView btnAbout;
    private TextView btnCopyList;
    private TextView btnShare;
    private TextView btnReset;
    private TextView tvCountHttp;
    private TextView tvCountHttps;
    private TextView tvCountSocks4;
    private TextView tvCountSocks5;
    private View cardHttp;
    private View cardHttps;
    private View cardSocks4;
    private View cardSocks5;
    private TextView chipAnonAll;
    private TextView chipAnonTransparent;
    private TextView chipAnonAnonymous;
    private TextView chipAnonElite;
    private TextView chipHttps;
    private TextView chipFav;
    private TextView chipCountry;
    private RecyclerView rvProxies;
    private View emptyView;
    private View loadingView;

    private ProxyAdapter adapter;

    private String protocolFilter;   // null = 全部
    private String anonymityFilter;  // null = 全部
    private String countryFilter;    // 国家/地区代码，null = 全部
    private boolean httpsOnly;
    private boolean favOnly;
    private boolean dataReady;
    private boolean updating;
    private boolean dataFromOnline;
    private String dataTimestamp = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        setupWindow();
        setupList();
        loadFavorites();
        setupListeners();
        loadLocalData();
    }

    private void bindViews() {
        etSearch = findViewById(R.id.etSearch);
        tvSubtitle = findViewById(R.id.tvSubtitle);
        tvResult = findViewById(R.id.tvResult);
        btnUpdate = findViewById(R.id.btnUpdate);
        btnAbout = findViewById(R.id.btnAbout);
        btnCopyList = findViewById(R.id.btnCopyList);
        btnShare = findViewById(R.id.btnShare);
        btnReset = findViewById(R.id.btnReset);
        tvCountHttp = findViewById(R.id.tvCountHttp);
        tvCountHttps = findViewById(R.id.tvCountHttps);
        tvCountSocks4 = findViewById(R.id.tvCountSocks4);
        tvCountSocks5 = findViewById(R.id.tvCountSocks5);
        cardHttp = findViewById(R.id.cardHttp);
        cardHttps = findViewById(R.id.cardHttps);
        cardSocks4 = findViewById(R.id.cardSocks4);
        cardSocks5 = findViewById(R.id.cardSocks5);
        chipAnonAll = findViewById(R.id.chipAnonAll);
        chipAnonTransparent = findViewById(R.id.chipAnonTransparent);
        chipAnonAnonymous = findViewById(R.id.chipAnonAnonymous);
        chipAnonElite = findViewById(R.id.chipAnonElite);
        chipHttps = findViewById(R.id.chipHttps);
        chipFav = findViewById(R.id.chipFav);
        chipCountry = findViewById(R.id.chipCountry);
        rvProxies = findViewById(R.id.rvProxies);
        emptyView = findViewById(R.id.emptyView);
        loadingView = findViewById(R.id.loadingView);
    }

    private void setupWindow() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        WindowInsetsControllerCompat controller =
                new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(true);

        final View root = findViewById(R.id.root);
        final View header = findViewById(R.id.header);
        final int baseBottom = dp(20);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            header.setPadding(0, bars.top, 0, 0);
            rvProxies.setPadding(rvProxies.getPaddingLeft(), rvProxies.getPaddingTop(),
                    rvProxies.getPaddingRight(), baseBottom + bars.bottom);
            emptyView.setPadding(dp(24), 0, dp(24), bars.bottom);
            loadingView.setPadding(0, 0, 0, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void setupList() {
        rvProxies.setLayoutManager(new LinearLayoutManager(this));
        rvProxies.setHasFixedSize(true);
        rvProxies.setItemAnimator(null);
        adapter = new ProxyAdapter(this, filtered, favorites, testResults, this);
        rvProxies.setAdapter(adapter);
    }

    private void loadFavorites() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        Set<String> saved = sp.getStringSet(KEY_FAVS, null);
        if (saved != null) favorites.addAll(saved);
    }

    private void saveFavorites() {
        getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit().putStringSet(KEY_FAVS, new HashSet<>(favorites)).apply();
    }

    private void setupListeners() {
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (dataReady) applyFilters();
            }
        });
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard();
                if (dataReady) applyFilters();
                return true;
            }
            return false;
        });

        View.OnClickListener chipClick = v -> {
            int id = v.getId();
            if (id == R.id.chipAnonAll) {
                anonymityFilter = null;
            } else if (id == R.id.chipAnonTransparent) {
                anonymityFilter = "透明".equals(anonymityFilter) ? null : "透明";
            } else if (id == R.id.chipAnonAnonymous) {
                anonymityFilter = "匿名".equals(anonymityFilter) ? null : "匿名";
            } else if (id == R.id.chipAnonElite) {
                anonymityFilter = "高匿".equals(anonymityFilter) ? null : "高匿";
            } else if (id == R.id.chipHttps) {
                httpsOnly = !httpsOnly;
            } else if (id == R.id.chipFav) {
                favOnly = !favOnly;
            } else if (id == R.id.chipCountry) {
                showCountryDialog();
                return;
            }
            if (dataReady) applyFilters();
        };
        chipAnonAll.setOnClickListener(chipClick);
        chipAnonTransparent.setOnClickListener(chipClick);
        chipAnonAnonymous.setOnClickListener(chipClick);
        chipAnonElite.setOnClickListener(chipClick);
        chipHttps.setOnClickListener(chipClick);
        chipFav.setOnClickListener(chipClick);
        chipCountry.setOnClickListener(chipClick);

        View.OnClickListener protoClick = v -> {
            String p = null;
            if (v.getId() == R.id.cardHttp) p = "http";
            else if (v.getId() == R.id.cardHttps) p = "https";
            else if (v.getId() == R.id.cardSocks4) p = "socks4";
            else if (v.getId() == R.id.cardSocks5) p = "socks5";
            protocolFilter = p != null && p.equals(protocolFilter) ? null : p;
            if (dataReady) applyFilters();
        };
        cardHttp.setOnClickListener(protoClick);
        cardHttps.setOnClickListener(protoClick);
        cardSocks4.setOnClickListener(protoClick);
        cardSocks5.setOnClickListener(protoClick);

        btnUpdate.setOnClickListener(v -> startOnlineUpdate());
        btnAbout.setOnClickListener(v -> showAboutDialog());
        btnCopyList.setOnClickListener(v -> copyFilteredList());
        btnShare.setOnClickListener(v -> shareFilteredList());
        btnReset.setOnClickListener(v -> resetFilters());
        findViewById(R.id.btnResetEmpty).setOnClickListener(v -> resetFilters());
    }

    private void loadLocalData() {
        showLoading(true);
        ioExecutor.execute(() -> {
            try {
                ProxyStore.LoadResult result = ProxyStore.loadLocal(getApplicationContext());
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    onDataLoaded(result);
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    showLoading(false);
                    tvSubtitle.setText("数据加载失败：" + t.getMessage());
                    toast("加载内置数据失败，请重新安装应用");
                });
            }
        });
    }

    private void onDataLoaded(ProxyStore.LoadResult result) {
        allProxies.clear();
        allProxies.addAll(result.list);
        dataTimestamp = result.timestamp;
        dataFromOnline = result.fromOnline;
        dataReady = true;
        showLoading(false);
        updateStats();
        applyFilters();
    }

    private void showLoading(boolean loading) {
        loadingView.setVisibility(loading ? View.VISIBLE : View.GONE);
        if (loading) {
            rvProxies.setVisibility(View.GONE);
            emptyView.setVisibility(View.GONE);
        }
    }

    private void updateStats() {
        Map<String, Integer> protocolCounts = new HashMap<>();
        Set<String> countries = new HashSet<>();
        for (Proxy p : allProxies) {
            protocolCounts.merge(p.protocol, 1, Integer::sum);
            countries.add(p.countryCode);
        }
        tvCountHttp.setText(formatCount(protocolCounts.getOrDefault("http", 0)));
        tvCountHttps.setText(formatCount(protocolCounts.getOrDefault("https", 0)));
        tvCountSocks4.setText(formatCount(protocolCounts.getOrDefault("socks4", 0)));
        tvCountSocks5.setText(formatCount(protocolCounts.getOrDefault("socks5", 0)));

        String time = formatTime(dataTimestamp);
        String suffix = dataFromOnline ? " · 在线数据" : "";
        tvSubtitle.setText("更新于 " + time + " · 共 " + formatCount(allProxies.size())
                + " 条 · " + countries.size() + " 个地区" + suffix);
    }

    private void applyFilters() {
        if (!dataReady) return;
        String q = etSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        filtered.clear();
        for (Proxy p : allProxies) {
            if (protocolFilter != null && !protocolFilter.equals(p.protocol)) continue;
            if (anonymityFilter != null && !anonymityFilter.equals(p.anonym)) continue;
            if (countryFilter != null && !countryFilter.equals(p.countryCode)) continue;
            if (httpsOnly && !p.https) continue;
            if (favOnly && !favorites.contains(p.proxy)) continue;
            if (!q.isEmpty() && !p.matches(q)) continue;
            filtered.add(p);
        }
        adapter.notifyDataSetChanged();
        boolean empty = filtered.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        rvProxies.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            emptyView.setAlpha(1f);
        }
        tvResult.setText("共 " + formatCount(filtered.size()) + " 条"
                + (filtered.size() == allProxies.size() ? "" : " / " + formatCount(allProxies.size())));
        refreshChipStates();
    }

    private void refreshChipStates() {
        chipAnonAll.setSelected(anonymityFilter == null);
        chipAnonTransparent.setSelected("透明".equals(anonymityFilter));
        chipAnonAnonymous.setSelected("匿名".equals(anonymityFilter));
        chipAnonElite.setSelected("高匿".equals(anonymityFilter));
        chipHttps.setSelected(httpsOnly);
        chipFav.setSelected(favOnly);
        chipCountry.setSelected(countryFilter != null);
        chipCountry.setText(countryFilter == null ? "国家/地区" : "国家：" + CountryNames.zh(countryFilter));
        cardHttp.setSelected("http".equals(protocolFilter));
        cardHttps.setSelected("https".equals(protocolFilter));
        cardSocks4.setSelected("socks4".equals(protocolFilter));
        cardSocks5.setSelected("socks5".equals(protocolFilter));
    }

    private void resetFilters() {
        protocolFilter = null;
        anonymityFilter = null;
        countryFilter = null;
        httpsOnly = false;
        favOnly = false;
        etSearch.setText("");
        hideKeyboard();
        if (dataReady) applyFilters();
    }

    private void copyFilteredList() {
        if (filtered.isEmpty()) {
            toast("当前没有可复制的代理");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < filtered.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(filtered.get(i).proxy);
        }
        copyToClipboard(sb.toString(), "已复制 " + formatCount(filtered.size()) + " 条代理地址");
    }

    private void shareFilteredList() {
        if (filtered.isEmpty()) {
            toast("当前没有可导出的代理");
            return;
        }
        final List<String> lines = new ArrayList<>(filtered.size());
        for (Proxy p : filtered) lines.add(p.proxy);
        btnShare.setEnabled(false);
        ioExecutor.execute(() -> {
            try {
                File dir = new File(getCacheDir(), "export");
                if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建导出目录");
                String name = "proxy_list_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                        .format(new Date()) + ".txt";
                File outFile = new File(dir, name);
                StringBuilder sb = new StringBuilder();
                for (String line : lines) sb.append(line).append('\n');
                try (FileOutputStream out = new FileOutputStream(outFile)) {
                    out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                }
                Uri uri = FileProvider.getUriForFile(getApplicationContext(),
                        getPackageName() + ".files", outFile);
                mainHandler.post(() -> {
                    btnShare.setEnabled(true);
                    if (isFinishing() || isDestroyed()) return;
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.putExtra(Intent.EXTRA_SUBJECT, "免费代理列表（" + lines.size() + " 条）");
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivity(Intent.createChooser(send, "导出代理列表"));
                    } catch (Exception e) {
                        toast("没有可用于导出的应用");
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    btnShare.setEnabled(true);
                    toast("导出失败：" + e.getMessage());
                });
            }
        });
    }

    private void startOnlineUpdate() {
        if (updating) return;
        updating = true;
        btnUpdate.setText("更新中…");
        btnUpdate.setAlpha(0.65f);
        btnUpdate.setClickable(false);
        final String[] bases = {CDN_BASE, RAW_BASE};
        ioExecutor.execute(() -> {
            Exception last = null;
            for (String base : bases) {
                try {
                    String dataText = httpGet(base + "proxies/all/data.json");
                    List<Proxy> list = ProxyStore.parseArray(dataText);
                    if (list.isEmpty()) throw new IOException("返回数据为空");
                    String metaText = null;
                    try {
                        metaText = httpGet(base + "proxies/meta/data.json");
                    } catch (Exception ignored) {
                    }
                    String ts = metaText != null ? ProxyStore.parseTimestamp(metaText) : "";
                    if (ts.isEmpty()) {
                        ts = nowIso();
                        metaText = "{\"timestamp\":\"" + ts + "\"}";
                    }
                    ProxyStore.saveOnline(getApplicationContext(), dataText, metaText);
                    final ProxyStore.LoadResult result =
                            new ProxyStore.LoadResult(list, ts, true);
                    mainHandler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        finishUpdating();
                        onDataLoaded(result);
                        toast("已更新：" + formatCount(list.size()) + " 条代理");
                    });
                    return;
                } catch (Exception e) {
                    last = e;
                }
            }
            final String msg = last == null || last.getMessage() == null
                    ? "网络不可用" : last.getMessage();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                finishUpdating();
                toast("在线更新失败：" + msg + "，继续使用本地数据");
            });
        });
    }

    private void finishUpdating() {
        updating = false;
        btnUpdate.setText(R.string.update);
        btnUpdate.setAlpha(1f);
        btnUpdate.setClickable(true);
    }

    private String httpGet(String url) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "FreeProxyListZh/1.0 (Android)");
            conn.setRequestProperty("Accept", "application/json,text/plain,*/*");
            conn.setRequestProperty("Cache-Control", "no-cache");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream()) {
                return ProxyStore.readStream(in);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void showCountryDialog() {
        if (!dataReady) return;
        final Map<String, Integer> countMap = new HashMap<>();
        for (Proxy p : allProxies) countMap.merge(p.countryCode, 1, Integer::sum);
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(countMap.entrySet());
        entries.sort((a, b) -> {
            int c = Integer.compare(b.getValue(), a.getValue());
            if (c != 0) return c;
            return CountryNames.zh(a.getKey()).compareTo(CountryNames.zh(b.getKey()));
        });

        final List<String> allCodes = new ArrayList<>();
        final List<String> allLabels = new ArrayList<>();
        allCodes.add(null);
        allLabels.add("全部国家/地区（" + formatCount(allProxies.size()) + "）");
        for (Map.Entry<String, Integer> e : entries) {
            allCodes.add(e.getKey());
            allLabels.add(CountryNames.zh(e.getKey()) + "（" + formatCount(e.getValue()) + "）");
        }

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_country, null);
        final EditText etCountry = dialogView.findViewById(R.id.etCountrySearch);
        final ListView lv = dialogView.findViewById(R.id.lvCountries);
        final List<String> shownLabels = new ArrayList<>(allLabels);
        final List<String> shownCodes = new ArrayList<>(allCodes);
        final ArrayAdapter<String> countryAdapter = new ArrayAdapter<>(
                this, R.layout.item_country, android.R.id.text1, shownLabels);
        lv.setAdapter(countryAdapter);

        final AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle("选择国家/地区")
                .setView(dialogView)
                .setNegativeButton("取消", null)
                .create();

        etCountry.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String q = s.toString().trim().toLowerCase(Locale.ROOT);
                shownLabels.clear();
                shownCodes.clear();
                for (int i = 0; i < allLabels.size(); i++) {
                    String label = allLabels.get(i);
                    String code = allCodes.get(i);
                    if (q.isEmpty() || label.toLowerCase(Locale.ROOT).contains(q)
                            || (code != null && code.toLowerCase(Locale.ROOT).contains(q))) {
                        shownLabels.add(label);
                        shownCodes.add(code);
                    }
                }
                countryAdapter.notifyDataSetChanged();
            }
        });

        lv.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= shownCodes.size()) return;
            countryFilter = shownCodes.get(position);
            applyFilters();
            dialog.dismiss();
        });
        dialog.show();
    }

    private void showAboutDialog() {
        String version = "1.0.0";
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (info.versionName != null) version = info.versionName;
        } catch (Exception ignored) {
        }
        String msg = "版本：" + version + "（简体中文版）\n\n"
                + "这是 proxifly/free-proxy-list 的非官方简体中文安卓客户端，"
                + "使用原生 Java 编写，支持 Android 6.0 及以上，32 位 / 64 位设备通用。\n\n"
                + "数据来源：Proxifly Free Proxy List（github.com/proxifly/free-proxy-list），"
                + "遵循 GNU GPL-3.0 许可证。\n"
                + "当前数据时间：" + formatTime(dataTimestamp)
                + (dataFromOnline ? "（在线更新数据）" : "（内置离线数据）") + "\n"
                + "项目仓库：" + REPO_URL + "\n\n"
                + "免责声明：免费代理来自公开网络，其可用性、速度与隐私安全无法保证；"
                + "请勿用于登录账号、支付等敏感操作，并遵守所在地法律法规。";
        new MaterialAlertDialogBuilder(this)
                .setTitle("关于「免费代理列表」")
                .setMessage(msg)
                .setPositiveButton("确定", null)
                .show();
    }

    // ---------- ProxyAdapter.Listener ----------

    @Override
    public void onCopy(Proxy p) {
        copyToClipboard(p.proxy, "已复制：" + p.proxy);
    }

    @Override
    public void onToggleFavorite(Proxy p, int position) {
        if (favorites.contains(p.proxy)) {
            favorites.remove(p.proxy);
            toast("已取消收藏");
        } else {
            favorites.add(p.proxy);
            toast("已加入收藏");
        }
        saveFavorites();
        if (favOnly) {
            applyFilters();
        } else if (position >= 0 && position < filtered.size()) {
            adapter.notifyItemChanged(position);
        }
    }

    @Override
    public void onTest(Proxy p) {
        if (!testingNow.add(p.proxy)) return;
        testResults.put(p.proxy, "检测中…");
        adapter.notifyDataSetChanged();
        final String key = p.proxy;
        final String host = p.ip;
        final int port = p.port;
        netExecutor.execute(() -> {
            long start = System.nanoTime();
            boolean ok = false;
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), 4000);
                ok = true;
            } catch (Exception ignored) {
            }
            long ms = Math.max(0L, (System.nanoTime() - start) / 1_000_000L);
            testResults.put(key, ok ? "延迟 " + ms + " ms" : "连接失败");
            testingNow.remove(key);
            mainHandler.post(() -> {
                if (!isFinishing() && !isDestroyed()) adapter.notifyDataSetChanged();
            });
        });
    }

    // ---------- 工具方法 ----------

    private void copyToClipboard(String text, String toastMessage) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("代理地址", text));
            if (Build.VERSION.SDK_INT < 33) toast(toastMessage);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        View focus = getCurrentFocus();
        if (imm != null && focus != null) {
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String formatCount(int n) {
        return String.format(Locale.CHINA, "%,d", n);
    }

    private String formatTime(String ts) {
        if (ts == null || ts.isEmpty()) return "未知时间";
        try {
            String s = ts;
            if (s.length() >= 19) s = s.substring(0, 19);
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = in.parse(s);
            if (d == null) return ts;
            SimpleDateFormat out = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
            out.setTimeZone(TimeZone.getDefault());
            return out.format(d);
        } catch (Exception e) {
            return ts.length() >= 16 ? ts.substring(0, 16).replace('T', ' ') : ts;
        }
    }

    private String nowIso() {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return fmt.format(new Date());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ioExecutor.shutdownNow();
        netExecutor.shutdownNow();
        mainHandler.removeCallbacksAndMessages(null);
    }
}
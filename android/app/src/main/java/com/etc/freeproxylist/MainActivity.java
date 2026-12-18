package com.etc.freeproxylist;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 免费代理列表（Proxifly 简体中文版）主界面。
 * 节点数据每 5 分钟自动从原仓库 proxifly/free-proxy-list 拉取并中文化显示；
 * 软件自身更新从 ETQWFD/free-proxy-list-zh 检查并自动下载 APK 调起替换安装；
 * 支持真实 HTTPS 端到端测速、「仅可用」与按数量筛选优质节点（Top 25/50/100/自定义）；
 * 支持「自动选最近」优先本地区节点并用真实延迟选出最低延迟节点直接启用；
 * 支持应用代理黑名单（勾选的应用不经过 VPN，直接使用原网络）；
 * 点击节点右侧「启用代理」后通过 VpnService 授权启动 Clash（mihomo）内核，
 * 建立系统级全局代理并在通知栏显示「已锁定」，活动节点按钮直接点击即取消代理；
 * 支持一键生成 Clash Meta / sing-box / NekoBox 本地订阅链接并导出。
 */
public class MainActivity extends AppCompatActivity implements ProxyAdapter.Listener {

    static final String PREFS = "proxy_prefs";
    static final String KEY_FAVS = "favs";
    static final String KEY_LAST_SYNC_ATTEMPT = "last_sync_attempt";
    static final String KEY_LAST_UPDATE_CHECK = "last_update_check";
    static final String KEY_PROMPTED_VERSION = "prompted_update_code";
    static final String KEY_NOTIFICATION_ASKED = "notification_permission_asked";
    static final String KEY_BATTERY_ASKED = "battery_optimization_asked";

    static final long SYNC_INTERVAL_MS = 5 * 60 * 1000L;
    static final long UPDATE_CHECK_INTERVAL_MS = 12 * 60 * 60 * 1000L;
    private static final int BATCH_TIMEOUT_MS = 3000;
    private static final int SINGLE_TIMEOUT_MS = 6000;
    private static final int HEALTH_THREADS = 48;
    private static final int REQUEST_VPN_PERMISSION = 2001;
    private static final int REQUEST_NOTIFICATION_PERMISSION = 2002;
    private static final int REQUEST_BATTERY_OPTIMIZATION = 2003;
    private static final int REQUEST_IMPORT_CONFIG = 2004;
    static final int MAX_QUALITY_LIMIT = 500;
    /** 自动选最近：找到 3 个真实可用节点后提前停止，并从中选真实延迟最低的一个。 */
    static final int AUTO_BEST_MIN_ALIVE = 3;
    /** 每轮自动寻找最多检测的节点数，避免等待过久；未找到可再点一次继续扫描剩余节点。 */
    static final int AUTO_BEST_SCAN_LIMIT = 360;
    /** 已有测速结果中最低延迟不高于该值时直接启用，否则继续扫描寻找更低延迟节点。 */
    static final long AUTO_BEST_INSTANT_MS = 1200L;

    /** 原仓库（节点数据来源）。 */
    private static final String UPSTREAM_RAW_BASE =
            "https://raw.githubusercontent.com/proxifly/free-proxy-list/main/";
    private static final String UPSTREAM_CDN_BASE =
            "https://cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/";

    /** 本仓库（软件自身更新来源）。 */
    private static final String CDN_BASE =
            "https://cdn.jsdelivr.net/gh/ETQWFD/free-proxy-list-zh@main/";
    private static final String RAW_BASE =
            "https://raw.githubusercontent.com/ETQWFD/free-proxy-list-zh/main/";
    private static final String RELEASES_API =
            "https://api.github.com/repos/ETQWFD/free-proxy-list-zh/releases/latest";
    private static final String REPO_URL = "https://github.com/ETQWFD/free-proxy-list-zh";

    final List<Proxy> allProxies = new ArrayList<>();
    final List<Proxy> filtered = new ArrayList<>();
    final Set<String> favorites = new HashSet<>();
    final Map<String, String> testResults = new ConcurrentHashMap<>();
    final Map<String, Long> testedAt = new ConcurrentHashMap<>();
    /** 已通过真实测速确认失效并从列表移除的节点；同一批上游数据同步时不复活，上游时间戳更新后清空。 */
    final Set<String> removedDead = new HashSet<>();
    private final Set<String> testingNow = Collections.synchronizedSet(new HashSet<>());

    /** 批量测速执行器（默认走真实 ProxyChecker，测试可替换为本地模拟结果）。 */
    interface ProxyCheckRunner {
        ProxyChecker.Result check(Proxy p, int timeoutMs);
    }

    ProxyCheckRunner batchChecker = ProxyChecker::check;

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService netExecutor = Executors.newFixedThreadPool(4);
    private final ExecutorService healthExecutor = Executors.newFixedThreadPool(HEALTH_THREADS);
    private final ExecutorService downloadExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private EditText etSearch;
    private TextView tvSubtitle;
    private TextView tvResult;
    private TextView btnUpdate;
    private TextView btnAbout;
    private TextView tvVpnStatus;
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
    private TextView chipAlive;
    private TextView chipTestAll;
    private TextView chipQuality;
    private TextView chipAutoBest;
    private TextView chipBypass;
    private TextView btnSubscribe;
    private RecyclerView rvProxies;
    private View emptyView;
    private View loadingView;

    private ProxyAdapter adapter;

    private String protocolFilter;   // null = 全部
    private String anonymityFilter;  // null = 全部
    private String countryFilter;    // 国家/地区代码，null = 全部
    private boolean httpsOnly;
    private boolean favOnly;
    private boolean aliveOnly;
    // 优质节点筛选：0 表示关闭；大于 0 表示按真实延迟从低到高只保留前 qualityLimit 个可用节点
    private int qualityLimit;
    private int pendingQualityLimit;
    /** 是否正在执行「自动选最近」扫描，结束后自动启用延迟最低的可用节点。 */
    private boolean pendingAutoBest;
    private int bypassAppsCount;
    /** 测试可替换：实际应用里默认为 onEnableProxy(best)。 */
    interface AutoBestActivator {
        void activate(Proxy p);
    }
    AutoBestActivator autoBestActivator;
    String lastAutoPickedProxy;
    private boolean dataReady;
    private boolean updating;
    private boolean dataFromOnline;
    private String dataSource = ProxyStore.SOURCE_BUILTIN;
    private String dataTimestamp = "";
    private boolean resumed;

    // 批量测活状态
    private volatile boolean batchActive;
    private volatile int batchGeneration;
    private boolean batchRunning;
    private int batchTotal;
    private int batchTested;
    private int batchAlive;
    private boolean batchEarlyStopped;
    private int batchRemoved;

    // 软件更新状态
    private boolean checkingUpdate;
    private boolean downloadingApp;
    private AlertDialog downloadDialog;
    private ProgressBar downloadProgress;
    private TextView downloadStatus;
    private AppUpdater.UpdateInfo pendingUpdateAfterPermission;
    private File pendingInstallApk;

    // 全局代理 / Clash 内核状态
    private Proxy pendingProxyForVpn;
    private String pendingVpnProxyKey;
    private String activeVpnProxyKey;
    private boolean vpnReceiverRegistered;
    // 本地订阅状态
    private boolean subscriptionReceiverRegistered;
    private AlertDialog customDialog;
    private boolean pendingShowSubscriptionDialog;
    private final List<Proxy> lastSubscriptionNodes = new ArrayList<>();
    private final BroadcastReceiver subscriptionStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !SubscriptionService.ACTION_STATE.equals(intent.getAction())) return;
            boolean ready = intent.getBooleanExtra(SubscriptionService.EXTRA_READY, false);
            String error = intent.getStringExtra(SubscriptionService.EXTRA_ERROR);
            if (ready) {
                if (pendingShowSubscriptionDialog) {
                    pendingShowSubscriptionDialog = false;
                    showSubscriptionDialog();
                }
            } else if (error != null && !error.isEmpty()) {
                pendingShowSubscriptionDialog = false;
                toast("订阅服务启动失败：" + error);
            }
        }
    };
    private final BroadcastReceiver vpnStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !ProxyVpnService.ACTION_STATE.equals(intent.getAction())) return;
            boolean active = intent.getBooleanExtra(ProxyVpnService.EXTRA_ACTIVE, false);
            String error = intent.getStringExtra(ProxyVpnService.EXTRA_ERROR);
            if (active) {
                pendingProxyForVpn = null;
                pendingVpnProxyKey = null;
            } else if (error != null && !error.isEmpty()) {
                pendingProxyForVpn = null;
                pendingVpnProxyKey = null;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .remove(ProxyVpnService.KEY_VPN_ERROR).apply();
                toast(error.startsWith("VPN 已被") ? error : "代理启动失败：" + error);
            }
            refreshVpnState();
        }
    };

    private final Runnable periodicSyncRunnable = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            if (dataReady) syncUpstream(true);
            schedulePeriodicSync();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        setupWindow();
        setupList();
        loadFavorites();
        setupListeners();
        registerVpnReceiver();
        registerSubscriptionReceiver();
        loadLocalData();
    }

    private void bindViews() {
        etSearch = findViewById(R.id.etSearch);
        tvSubtitle = findViewById(R.id.tvSubtitle);
        tvResult = findViewById(R.id.tvResult);
        btnUpdate = findViewById(R.id.btnUpdate);
        btnAbout = findViewById(R.id.btnAbout);
        tvVpnStatus = findViewById(R.id.tvVpnStatus);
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
        chipAlive = findViewById(R.id.chipAlive);
        chipTestAll = findViewById(R.id.chipTestAll);
        chipQuality = findViewById(R.id.chipQuality);
        chipAutoBest = findViewById(R.id.chipAutoBest);
        chipBypass = findViewById(R.id.chipBypass);
        btnSubscribe = findViewById(R.id.btnSubscribe);
        rvProxies = findViewById(R.id.rvProxies);
        emptyView = findViewById(R.id.emptyView);
        loadingView = findViewById(R.id.loadingView);
        refreshBypassChip();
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
            } else if (id == R.id.chipAlive) {
                aliveOnly = !aliveOnly;
                if (dataReady) applyFilters();
                if (aliveOnly && aliveCount() == 0) {
                    toast("暂无可用检测结果，点击「测活」批量检测当前列表");
                }
                return;
            } else if (id == R.id.chipTestAll) {
                onBulkTestClick();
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
        chipAlive.setOnClickListener(chipClick);
        chipTestAll.setOnClickListener(chipClick);
        chipQuality.setOnClickListener(v -> {
            if (!dataReady) return;
            showQualityDialog();
        });
        chipAutoBest.setOnClickListener(v -> onAutoBestClick());
        chipBypass.setOnClickListener(v -> showBypassAppsDialog());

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

        btnUpdate.setOnClickListener(v -> startManualSync());
        btnAbout.setOnClickListener(v -> showAboutDialog());
        btnSubscribe.setOnClickListener(v -> startSubscriptionFlow());
        btnCopyList.setOnClickListener(v -> copyFilteredList());
        btnShare.setOnClickListener(v -> shareFilteredList());
        btnReset.setOnClickListener(v -> resetFilters());
        findViewById(R.id.btnResetEmpty).setOnClickListener(v -> resetFilters());
        // 顶部「已锁定」状态条与活动节点按钮一致：直接点击即取消代理，不再二次确认
        tvVpnStatus.setOnClickListener(v -> stopVpnService());
    }

    // ---------- 数据加载与同步 ----------

    private void loadLocalData() {
        showLoading(true);
        final Context app = getApplicationContext();
        ioExecutor.execute(() -> {
            try {
                ProxyStore.LoadResult result = ProxyStore.loadLocal(app);
                ProxyHealthStore.Snapshot snapshot = ProxyHealthStore.load(
                        app.getFilesDir(), result.timestamp, System.currentTimeMillis());
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    onDataLoaded(result, false, snapshot);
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

    private void onDataLoaded(ProxyStore.LoadResult result, boolean keepHealth) {
        onDataLoaded(result, keepHealth, null);
    }

    private void onDataLoaded(ProxyStore.LoadResult result, boolean keepHealth,
                              ProxyHealthStore.Snapshot diskSnapshot) {
        boolean firstLoad = !dataReady;
        boolean sameStamp = keepHealth && !dataTimestamp.isEmpty()
                && dataTimestamp.equals(result.timestamp);
        if (!sameStamp) {
            // 启动加载或上游数据时间戳变化：重置旧测速结果与淘汰名单，只采用与当前数据时间戳匹配的本机记录
            resetHealthState();
            if (diskSnapshot != null) {
                Set<String> keys = new HashSet<>();
                for (Proxy p : result.list) keys.add(p.proxy);
                for (Map.Entry<String, String> e : diskSnapshot.results.entrySet()) {
                    if (keys.contains(e.getKey())) testResults.put(e.getKey(), e.getValue());
                }
                for (Map.Entry<String, Long> e : diskSnapshot.testedAt.entrySet()) {
                    if (keys.contains(e.getKey())) testedAt.put(e.getKey(), e.getValue());
                }
                for (String key : diskSnapshot.removed) {
                    if (keys.contains(key)) removedDead.add(key);
                }
            }
        } else {
            // 每 5 分钟同步到同一批上游数据：保留最近真实测速结果与已淘汰名单，避免失效节点复活
            cancelBulkTest(false);
            Set<String> keys = new HashSet<>();
            for (Proxy p : result.list) keys.add(p.proxy);
            testResults.keySet().retainAll(keys);
            testedAt.keySet().retainAll(keys);
            removedDead.retainAll(keys);
            testingNow.retainAll(keys);
        }
        allProxies.clear();
        allProxies.addAll(result.list);
        dataTimestamp = result.timestamp;
        dataFromOnline = result.fromOnline;
        dataSource = result.source;
        dataReady = true;
        showLoading(false);
        updateStats();
        applyFilters();
        if (firstLoad) {
            schedulePeriodicSync();
            maybeAutoSync();
            mainHandler.postDelayed(this::maybeAutoCheckUpdate, 1200);
        }
    }

    private void schedulePeriodicSync() {
        mainHandler.removeCallbacks(periodicSyncRunnable);
        mainHandler.postDelayed(periodicSyncRunnable, SYNC_INTERVAL_MS);
    }

    private void maybeAutoSync() {
        long last = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getLong(KEY_LAST_SYNC_ATTEMPT, 0L);
        long now = System.currentTimeMillis();
        if (last <= 0 || now - last >= SYNC_INTERVAL_MS || now < last) {
            syncUpstream(true);
        }
    }

    private void startManualSync() {
        if (batchRunning) {
            toast("正在批量真实测速，请先停止或等待完成后再同步节点");
            return;
        }
        if (updating) {
            toast("正在同步节点，请稍候…");
            return;
        }
        syncUpstream(false);
    }

    /** 从原仓库 proxifly/free-proxy-list 拉取最新节点数据（每 5 分钟自动执行一次）。 */
    private void syncUpstream(boolean silent) {
        if (updating) return;
        // 批量真实测速期间不自动同步，避免刷新数据把正在进行的检测任务清掉
        if (batchRunning) return;
        updating = true;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putLong(KEY_LAST_SYNC_ATTEMPT, System.currentTimeMillis()).apply();
        btnUpdate.setText(R.string.syncing);
        btnUpdate.setAlpha(0.65f);
        btnUpdate.setClickable(false);
        final Context app = getApplicationContext();
        final String[] bases = {UPSTREAM_RAW_BASE, UPSTREAM_CDN_BASE};
        ioExecutor.execute(() -> {
            Exception last = null;
            for (String base : bases) {
                try {
                    String dataText = httpGet(base + "proxies/all/data.json");
                    List<Proxy> list = ProxyStore.parseArray(dataText, app);
                    if (list.isEmpty()) throw new IOException("返回数据为空");
                    String metaText = null;
                    try {
                        metaText = httpGet(base + "proxies/meta/data.json");
                    } catch (Exception ignored) {
                    }
                    String ts = metaText != null ? ProxyStore.parseTimestamp(metaText) : "";
                    if (ts.isEmpty()) ts = nowIso();
                    String cacheMeta = "{\"timestamp\":\"" + ts + "\",\"source\":\""
                            + ProxyStore.SOURCE_UPSTREAM + "\"}";
                    ProxyStore.saveOnline(app, dataText, cacheMeta);
                    final ProxyStore.LoadResult result = new ProxyStore.LoadResult(
                            list, ts, true, ProxyStore.SOURCE_UPSTREAM);
                    mainHandler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        finishUpdating();
                        onDataLoaded(result, true);
                        if (resumed) schedulePeriodicSync();
                        if (!silent) {
                            String deadNote = removedDead.isEmpty() ? ""
                                    : "，已保持移除 " + formatCount(removedDead.size()) + " 个失效节点";
                            toast("已从原仓库同步 " + formatCount(list.size()) + " 条节点" + deadNote);
                        }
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
                if (!silent) toast("节点同步失败：" + msg + "，继续使用本地数据");
            });
        });
    }

    private void finishUpdating() {
        updating = false;
        btnUpdate.setText(R.string.sync_now);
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
            conn.setRequestProperty("User-Agent", "FreeProxyListZh/1.6 (Android)");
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
        int active = 0;
        for (Proxy p : allProxies) {
            if (removedDead.contains(p.proxy)) continue;
            active++;
            protocolCounts.merge(p.protocol, 1, Integer::sum);
            countries.add(p.countryCode);
        }
        tvCountHttp.setText(formatCount(protocolCounts.getOrDefault("http", 0)));
        tvCountHttps.setText(formatCount(protocolCounts.getOrDefault("https", 0)));
        tvCountSocks4.setText(formatCount(protocolCounts.getOrDefault("socks4", 0)));
        tvCountSocks5.setText(formatCount(protocolCounts.getOrDefault("socks5", 0)));

        String time = formatTime(dataTimestamp);
        String deadNote = removedDead.isEmpty() ? ""
                : " · 已清理 " + formatCount(removedDead.size()) + " 个失效节点";
        tvSubtitle.setText(sourceLabel() + " · 更新于 " + time + " · 共 "
                + formatCount(active) + " 条 · " + countries.size() + " 个地区" + deadNote);
    }

    private String sourceLabel() {
        switch (dataSource) {
            case ProxyStore.SOURCE_UPSTREAM:
                return "原仓库同步 · 每5分钟自动";
            case ProxyStore.SOURCE_ONLINE:
                return "中文版仓库缓存";
            default:
                return "内置离线数据";
        }
    }

    // ---------- 筛选 ----------

    private boolean matchesBaseFilters(Proxy p, String q) {
        if (protocolFilter != null && !protocolFilter.equals(p.protocol)) return false;
        if (anonymityFilter != null && !anonymityFilter.equals(p.anonym)) return false;
        if (countryFilter != null && !countryFilter.equals(p.countryCode)) return false;
        if (httpsOnly && !p.https) return false;
        if (favOnly && !favorites.contains(p.proxy)) return false;
        if (!q.isEmpty() && !p.matches(q)) return false;
        return true;
    }

    private void applyFilters() {
        if (!dataReady) return;
        String q = etSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<Proxy> base = new ArrayList<>();
        for (Proxy p : allProxies) {
            if (removedDead.contains(p.proxy)) continue;
            if (!matchesBaseFilters(p, q)) continue;
            if (aliveOnly && !isAlive(p)) continue;
            base.add(p);
        }
        filtered.clear();
        if (qualityLimit > 0) {
            // 优质节点：在全部基础筛选结果中只取已通过真实测速的可用节点，按延迟升序（同延迟评分高、支持 HTTPS 优先）
            List<Proxy> qualified = new ArrayList<>();
            for (Proxy p : base) {
                if (isAlive(p)) qualified.add(p);
            }
            Collections.sort(qualified, new Comparator<Proxy>() {
                @Override
                public int compare(Proxy a, Proxy b) {
                    int c = Long.compare(latencyMsOf(a), latencyMsOf(b));
                    if (c != 0) return c;
                    c = Integer.compare(b.score, a.score);
                    if (c != 0) return c;
                    if (a.https != b.https) return a.https ? -1 : 1;
                    return a.proxy.compareTo(b.proxy);
                }
            });
            int take = Math.min(qualityLimit, qualified.size());
            filtered.addAll(qualified.subList(0, take));
        } else {
            filtered.addAll(base);
        }
        adapter.notifyDataSetChanged();
        boolean empty = filtered.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        rvProxies.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            emptyView.setAlpha(1f);
        }
        String bestNow = "";
        if (pendingAutoBest && batchRunning) {
            Proxy currentBest = findLowestLatency(collectActiveNodes(), true);
            if (currentBest != null) bestNow = " · 当前最佳 " + latencyMsOf(currentBest) + " ms";
        }
        if (pendingAutoBest && batchRunning) {
            tvResult.setText("正在自动寻找最近节点：已测 " + formatCount(batchTested)
                    + "/" + formatCount(batchTotal) + " · 已找到可用 " + formatCount(batchAlive)
                    + bestNow);
        } else if (pendingQualityLimit > 0 && batchRunning) {
            tvResult.setText("正在寻找可用优质节点：已找到 " + formatCount(filtered.size())
                    + " / Top " + pendingQualityLimit + " · 已测 " + formatCount(batchTested)
                    + "/" + formatCount(batchTotal));
        } else if (qualityLimit > 0) {
            tvResult.setText("优质 Top " + qualityLimit + "：共 " + formatCount(filtered.size()) + " 条"
                    + (filtered.size() < qualityLimit ? "（可用不足）" : ""));
        } else {
            int total = activeTotal();
            tvResult.setText("共 " + formatCount(filtered.size()) + " 条"
                    + (filtered.size() == total ? "" : " / " + formatCount(total)));
        }
        refreshChipStates();
    }

    /** 解析「延迟 123 ms」中的真实延迟数值；不是可用测速结果时返回 Long.MAX_VALUE。 */
    long latencyMsOf(Proxy p) {
        String r = testResults.get(p.proxy);
        if (r == null || !r.startsWith("延迟")) return Long.MAX_VALUE;
        long val = 0;
        boolean found = false;
        for (int i = 0; i < r.length(); i++) {
            char c = r.charAt(i);
            if (c >= '0' && c <= '9') {
                found = true;
                val = val * 10 + (c - '0');
                if (val > 1_000_000) break;
            } else if (found) {
                break;
            }
        }
        return found ? val : Long.MAX_VALUE;
    }

    private List<Proxy> collectBaseFiltered() {
        String q = etSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<Proxy> list = new ArrayList<>();
        for (Proxy p : allProxies) {
            if (removedDead.contains(p.proxy)) continue;
            if (matchesBaseFilters(p, q)) list.add(p);
        }
        return list;
    }

    private void refreshChipStates() {
        chipAnonAll.setSelected(anonymityFilter == null);
        chipAnonTransparent.setSelected("透明".equals(anonymityFilter));
        chipAnonAnonymous.setSelected("匿名".equals(anonymityFilter));
        chipAnonElite.setSelected("高匿".equals(anonymityFilter));
        chipHttps.setSelected(httpsOnly);
        chipFav.setSelected(favOnly);
        chipAlive.setSelected(aliveOnly);
        chipQuality.setSelected(qualityLimit > 0);
        chipQuality.setText(qualityLimit > 0 ? "优质 Top " + qualityLimit : getString(R.string.quality_filter));
        chipAutoBest.setSelected(pendingAutoBest);
        chipAutoBest.setText(pendingAutoBest ? "自动寻找中…" : getString(R.string.auto_best));
        chipBypass.setSelected(bypassAppsCount > 0);
        chipBypass.setText(bypassAppsCount > 0 ? "黑名单 " + bypassAppsCount : getString(R.string.app_bypass));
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
        aliveOnly = false;
        qualityLimit = 0;
        pendingQualityLimit = 0;
        etSearch.setText("");
        hideKeyboard();
        if (dataReady) applyFilters();
    }

    // ---------- 测活 / 可用筛选 ----------

    boolean isAlive(Proxy p) {
        String r = testResults.get(p.proxy);
        return r != null && r.startsWith("延迟");
    }

    private int aliveCount() {
        int n = 0;
        for (Proxy p : allProxies) {
            if (removedDead.contains(p.proxy)) continue;
            if (isAlive(p)) n++;
        }
        return n;
    }

    /** 当前列表有效节点总数（不含已清理的失效节点）。 */
    int activeTotal() {
        int n = 0;
        for (Proxy p : allProxies) {
            if (!removedDead.contains(p.proxy)) n++;
        }
        return n;
    }

    /** 把真实测速判定为「不可用：…」的节点从当前列表淘汰，返回本次新增移除数量。 */
    int pruneTestedDead() {
        int newly = 0;
        for (Map.Entry<String, String> e : testResults.entrySet()) {
            if (ProxyHealthStore.isDeadMessage(e.getValue())) {
                if (removedDead.add(e.getKey())) newly++;
            }
        }
        if (newly > 0) updateStats();
        return newly;
    }

    /** 持久化测速结果、测速时间与失效节点名单（文件写入在 ioExecutor 完成，不阻塞主线程）。 */
    private void persistHealthCache() {
        final Map<String, String> results = new HashMap<>(testResults);
        final Map<String, Long> times = new HashMap<>(testedAt);
        final Set<String> dead = new HashSet<>(removedDead);
        final String stamp = dataTimestamp;
        final Context app = getApplicationContext();
        ioExecutor.execute(() -> {
            try {
                ProxyHealthStore.save(app.getFilesDir(), stamp, results, times, dead,
                        System.currentTimeMillis());
            } catch (Exception ignored) {
            }
        });
    }

    /** 恢复被淘汰的失效节点（清掉失败记录，重新显示）。 */
    void restoreRemovedNodes() {
        if (removedDead.isEmpty()) {
            toast("当前没有被移除的失效节点");
            return;
        }
        int n = removedDead.size();
        removedDead.clear();
        Iterator<Map.Entry<String, String>> it = testResults.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> e = it.next();
            if (ProxyHealthStore.isDeadMessage(e.getValue())) {
                testedAt.remove(e.getKey());
                it.remove();
            }
        }
        updateStats();
        if (dataReady) applyFilters();
        persistHealthCache();
        toast("已恢复 " + formatCount(n) + " 个被移除的节点");
    }

    private void onBulkTestClick() {
        if (batchRunning) {
            cancelBulkTest(true);
            return;
        }
        pendingQualityLimit = 0;
        pendingAutoBest = false;
        final List<Proxy> targets = collectBaseFiltered();
        if (targets.isEmpty()) {
            toast("当前筛选结果为空，没有可检测的节点");
            return;
        }
        if (targets.size() <= 60) {
            startBulkTest(targets);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("批量测活（HTTPS 真实链路）")
                .setMessage("将逐一执行完整 HTTPS 端到端检测：连接代理 → 协议握手 → CONNECT/隧道到目标 443 → "
                        + "目标 TLS 握手 → 请求 204 探测地址并校验 HTTP 200/204（单个最长 3 秒）。"
                        + "HTTP 代理必须支持 CONNECT HTTPS 隧道，只支持普通 HTTP 的代理会显示不可用及原因。\n\n"
                        + "只有整条 HTTPS 链路成功才标记可用；延迟为真实端到端耗时（含代理握手、CONNECT、TLS 握手与首包响应），"
                        + "不再是 TCP 端口延迟。当前筛选出 " + formatCount(targets.size()) + " 个节点，节点较多时耗时较长，"
                        + "期间可再次点击「测活」停止。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开始测活", (d, w) -> startBulkTest(targets))
                .show();
    }

    private void startBulkTest(List<Proxy> targets) {
        startBulkTest(targets, 0);
    }

    /**
     * 真实 HTTPS 批量测速。使用固定数量工作线程循环领取任务，便于随时停止；
     * earlyStopAt > 0 时（优质节点快速寻找）一旦找到足够可用节点就停止领取剩余节点，
     * 不必等待整份列表测完，未测节点保持原样。
     */
    private void startBulkTest(List<Proxy> targets, final int earlyStopAt) {
        if (batchRunning || targets.isEmpty()) return;
        batchRunning = true;
        batchActive = true;
        final int gen = ++batchGeneration;
        batchTotal = targets.size();
        batchTested = 0;
        batchAlive = 0;
        batchEarlyStopped = false;
        batchRemoved = 0;
        chipTestAll.setSelected(true);
        chipTestAll.setText("停止 0/" + formatCount(batchTotal));
        final AtomicInteger next = new AtomicInteger(0);
        final AtomicInteger tested = new AtomicInteger(0);
        final AtomicInteger alive = new AtomicInteger(0);
        final AtomicInteger workersLeft = new AtomicInteger(0);
        final AtomicLong lastUi = new AtomicLong(0);
        final AtomicBoolean stopNew = new AtomicBoolean(false);
        final int workerCount = Math.min(HEALTH_THREADS, Math.max(1, targets.size()));
        final ProxyCheckRunner checker = batchChecker;
        workersLeft.set(workerCount);
        for (int w = 0; w < workerCount; w++) {
            healthExecutor.execute(() -> {
                try {
                    while (true) {
                        if (gen != batchGeneration || !batchActive || stopNew.get()) break;
                        int idx = next.getAndIncrement();
                        if (idx >= targets.size()) break;
                        Proxy p = targets.get(idx);
                        testResults.put(p.proxy, "检测中…");
                        ProxyChecker.Result checkResult = checker.check(p, BATCH_TIMEOUT_MS);
                        if (gen != batchGeneration || !batchActive) return;
                        boolean ok = checkResult.ok;
                        testResults.put(p.proxy, checkResult.message);
                        testedAt.put(p.proxy, System.currentTimeMillis());
                        int doneN = tested.incrementAndGet();
                        int aliveN = ok ? alive.incrementAndGet() : alive.get();
                        if (ok && earlyStopAt > 0 && aliveN >= earlyStopAt) {
                            if (stopNew.compareAndSet(false, true)) {
                                batchEarlyStopped = true;
                            }
                        }
                        long now = System.currentTimeMillis();
                        long prev = lastUi.get();
                        if (now - prev >= 250 && lastUi.compareAndSet(prev, now)) {
                            mainHandler.post(() -> updateBatchProgress(gen, doneN, aliveN, false));
                        }
                    }
                } finally {
                    int left = workersLeft.decrementAndGet();
                    if (left == 0) {
                        final int d = tested.get();
                        final int a = alive.get();
                        mainHandler.post(() -> {
                            if (gen == batchGeneration) {
                                batchTested = d;
                                batchAlive = a;
                                updateBatchProgress(gen, d, a, true);
                            }
                        });
                    }
                }
            });
        }
    }

    private void updateBatchProgress(int gen, int done, int alive, boolean finish) {
        if (gen != batchGeneration) return;
        batchTested = done;
        batchAlive = alive;
        if (finish) {
            finishBatch(gen);
            return;
        }
        chipTestAll.setText("停止 " + formatCount(done) + "/" + formatCount(batchTotal));
        // 边测边淘汰：已测得失效的节点立即从列表移除，不再等全部测完才清理
        int pruned = pruneTestedDead();
        if (pruned > 0) batchRemoved += pruned;
        if (pruned > 0 || aliveOnly || qualityLimit > 0 || pendingAutoBest) applyFilters();
        else adapter.notifyDataSetChanged();
    }

    private void finishBatch(int gen) {
        if (gen != batchGeneration) return;
        batchRunning = false;
        batchActive = false;
        clearTestingPlaceholders();
        chipTestAll.setSelected(false);
        chipTestAll.setText(R.string.bulk_test);
        int pendingLimit = pendingQualityLimit;
        pendingQualityLimit = 0;
        boolean autoBest = pendingAutoBest;
        pendingAutoBest = false;
        chipAutoBest.setSelected(false);
        chipAutoBest.setText(R.string.auto_best);
        // 真实测速判定失效的节点：从列表淘汰并持久化，避免反复显示一堆全红节点
        int newlyRemoved = pruneTestedDead();
        if (newlyRemoved > 0) batchRemoved += newlyRemoved;
        int removedThisBatch = batchRemoved;
        String deadNote = removedThisBatch > 0 ? "，已移除 " + formatCount(removedThisBatch) + " 个失效节点" : "";
        if (autoBest) {
            if (aliveOnly || qualityLimit > 0) applyFilters();
            else adapter.notifyDataSetChanged();
            Proxy best = findLowestLatency(collectActiveNodes(), true);
            if (best != null) {
                toast("自动优选完成：延迟 " + latencyMsOf(best) + " ms · " + best.countryName + " · "
                        + best.city + "，正在启用该节点" + deadNote);
                activateAutoBest(best);
            } else {
                toast("本轮暂未找到可用节点" + deadNote + "，请再点一次「自动选最近」继续寻找");
            }
            persistHealthCache();
            return;
        }
        if (pendingLimit > 0) {
            qualityLimit = pendingLimit;
            applyFilters();
            if (rvProxies != null) rvProxies.scrollToPosition(0);
            String modeNote = batchEarlyStopped
                    ? "（快速模式：已测 " + formatCount(batchTested) + "/" + formatCount(batchTotal)
                    + "，找到足够可用节点后自动停止）" : "";
            toast("真实测速完成：可用 " + formatCount(batchAlive) + " 个" + deadNote
                    + "；优质 Top " + pendingLimit + " 实际 " + formatCount(filtered.size()) + " 个" + modeNote);
            persistHealthCache();
            return;
        }
        if (aliveOnly || qualityLimit > 0) applyFilters();
        else adapter.notifyDataSetChanged();
        toast("HTTPS 真实测速完成：可用 " + formatCount(batchAlive) + " / 已测 "
                + formatCount(batchTested) + " 个" + deadNote + "（已通过完整 HTTPS 代理链路验证）");
        persistHealthCache();
    }

    private void cancelBulkTest(boolean notifyUser) {
        if (!batchRunning && !batchActive) return;
        batchActive = false;
        batchRunning = false;
        int pending = pendingQualityLimit;
        pendingQualityLimit = 0;
        boolean wasAuto = pendingAutoBest;
        pendingAutoBest = false;
        batchEarlyStopped = false;
        batchGeneration++;
        clearTestingPlaceholders();
        chipTestAll.setSelected(false);
        chipTestAll.setText(R.string.bulk_test);
        chipAutoBest.setSelected(false);
        chipAutoBest.setText(R.string.auto_best);
        if (notifyUser) {
            int newlyRemoved = pruneTestedDead();
            if (newlyRemoved > 0) batchRemoved += newlyRemoved;
            int removedThisBatch = batchRemoved;
            if (pending > 0) qualityLimit = pending;
            if (aliveOnly || qualityLimit > 0 || newlyRemoved > 0 || wasAuto) applyFilters();
            else adapter.notifyDataSetChanged();
            persistHealthCache();
            if (wasAuto) {
                toast("已停止自动寻找节点"
                        + (removedThisBatch > 0 ? "，并移除 " + formatCount(removedThisBatch) + " 个已测得失效节点" : ""));
            } else if (pending > 0) {
                toast("已停止测速，保留已找到的 " + formatCount(filtered.size()) + " 个可用节点");
            } else if (removedThisBatch > 0) {
                toast("已停止测活，并移除 " + formatCount(removedThisBatch) + " 个已测得失效节点");
            } else {
                toast("已停止测活");
            }
        }
    }

    private void clearTestingPlaceholders() {
        Iterator<Map.Entry<String, String>> it = testResults.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> e = it.next();
            if ("检测中…".equals(e.getValue())) it.remove();
        }
    }

    private void resetHealthState() {
        batchActive = false;
        batchRunning = false;
        batchGeneration++;
        batchEarlyStopped = false;
        batchRemoved = 0;
        testResults.clear();
        testedAt.clear();
        testingNow.clear();
        removedDead.clear();
        aliveOnly = false;
        qualityLimit = 0;
        pendingQualityLimit = 0;
        pendingAutoBest = false;
        if (chipTestAll != null) {
            chipTestAll.setSelected(false);
            chipTestAll.setText(R.string.bulk_test);
        }
        if (chipQuality != null) {
            chipQuality.setSelected(false);
            chipQuality.setText(R.string.quality_filter);
        }
        if (chipAutoBest != null) {
            chipAutoBest.setSelected(false);
            chipAutoBest.setText(R.string.auto_best);
        }
    }

    // ---------- 自动选最近 / 最低延迟节点 ----------

    /** 点击「自动选最近」：优先已有真实测速结果；没有则优先扫本地区/周边节点，找到可用节点后选延迟最低者并直接启用。 */
    void onAutoBestClick() {
        if (!dataReady) return;
        if (batchRunning) {
            if (pendingAutoBest) {
                cancelBulkTest(true);
                return;
            }
            toast("正在批量测速，请先停止或等待完成后再使用「自动选最近」");
            return;
        }
        final List<Proxy> active = collectActiveNodes();
        if (active.isEmpty()) {
            toast("当前没有有效节点，请先同步或恢复失效节点");
            return;
        }
        Proxy cached = findLowestLatency(active, true);
        if (cached != null && latencyMsOf(cached) <= AUTO_BEST_INSTANT_MS) {
            toast("已从真实测速结果选择最低延迟节点（" + latencyMsOf(cached) + " ms · "
                    + cached.countryName + " · " + cached.city + "），正在启用…");
            activateAutoBest(cached);
            return;
        }
        final String userCountry = UserRegion.detectCountry(this);
        List<Proxy> ordered = prioritizeNearby(active, userCountry);
        if (ordered.size() > AUTO_BEST_SCAN_LIMIT) {
            // 本地区及周边优先（75%），同时混入少量其他地区节点（25%），
            // 避免本地区节点大面积失效时一直找不到可用节点。
            int nearQuota = AUTO_BEST_SCAN_LIMIT * 3 / 4;
            List<Proxy> mixed = new ArrayList<>(AUTO_BEST_SCAN_LIMIT);
            mixed.addAll(ordered.subList(0, nearQuota));
            List<Proxy> rest = new ArrayList<>(ordered.subList(nearQuota, ordered.size()));
            Collections.shuffle(rest, new java.util.Random(System.nanoTime() ^ 0x5DEECE66DL));
            mixed.addAll(rest.subList(0, AUTO_BEST_SCAN_LIMIT - nearQuota));
            ordered = mixed;
        }
        if (ordered.isEmpty()) {
            toast("暂无可检测的节点");
            return;
        }
        pendingQualityLimit = 0;
        pendingAutoBest = true;
        batchTested = 0;
        batchAlive = 0;
        batchRemoved = 0;
        batchTotal = ordered.size();
        startBulkTest(ordered, AUTO_BEST_MIN_ALIVE);
        refreshChipStates();
        applyFilters();
        toast("正在自动寻找离你最近/延迟最低的节点（优先地区 " + userCountry
                + " 及周边，真实 HTTPS 测速，找到可用节点后自动选最低延迟并启用）…");
    }

    List<Proxy> collectActiveNodes() {
        List<Proxy> list = new ArrayList<>();
        for (Proxy p : allProxies) {
            if (!removedDead.contains(p.proxy)) list.add(p);
        }
        return list;
    }

    /** 按「同国家/地区 → 周边地区 → 其他」排序，同一档内随机打乱。 */
    static List<Proxy> prioritizeNearby(List<Proxy> source, String userCountry) {
        List<Proxy> same = new ArrayList<>();
        List<Proxy> nearby = new ArrayList<>();
        List<Proxy> rest = new ArrayList<>();
        String uc = userCountry == null ? "" : userCountry.trim().toUpperCase(Locale.ROOT);
        Set<String> nearCodes = UserRegion.nearbyCountries(uc);
        for (Proxy p : source) {
            String cc = p.countryCode == null ? "" : p.countryCode.toUpperCase(Locale.ROOT);
            if (!uc.isEmpty() && uc.equals(cc)) same.add(p);
            else if (nearCodes.contains(cc)) nearby.add(p);
            else rest.add(p);
        }
        long seed = System.nanoTime();
        Collections.shuffle(same, new java.util.Random(seed));
        Collections.shuffle(nearby, new java.util.Random(seed ^ 0x9E3779B97F4A7C15L));
        Collections.shuffle(rest, new java.util.Random(seed ^ 0xC2B2AE3D27D4EB4FL));
        List<Proxy> out = new ArrayList<>(same.size() + nearby.size() + rest.size());
        out.addAll(same);
        out.addAll(nearby);
        out.addAll(rest);
        return out;
    }

    /** 在给定节点中找真实延迟最低的节点（onlyAlive=true 时只考虑已通过真实 HTTPS 测速的节点）。 */
    Proxy findLowestLatency(List<Proxy> source, boolean onlyAlive) {
        Proxy best = null;
        long bestMs = Long.MAX_VALUE;
        for (Proxy p : source) {
            if (removedDead.contains(p.proxy)) continue;
            if (onlyAlive && !isAlive(p)) continue;
            long ms = latencyMsOf(p);
            if (ms == Long.MAX_VALUE) continue;
            if (best == null || ms < bestMs
                    || (ms == bestMs && p.score > best.score)
                    || (ms == bestMs && p.score == best.score && p.https && !best.https)
                    || (ms == bestMs && p.score == best.score && p.https == best.https
                    && p.proxy.compareTo(best.proxy) < 0)) {
                best = p;
                bestMs = ms;
            }
        }
        return best;
    }

    void activateAutoBest(Proxy best) {
        if (best == null) return;
        lastAutoPickedProxy = best.proxy;
        if (autoBestActivator != null) autoBestActivator.activate(best);
        else onEnableProxy(best);
    }

    // ---------- 优质节点筛选（数量：25 / 50 / 100 / 自定义） ----------

    private void showQualityDialog() {
        if (!dataReady) return;
        if (batchRunning) {
            toast("正在测速，请等待完成或先点击「测活」停止后再筛选优质节点");
            return;
        }
        final CharSequence[] items = {"Top 25 个优质节点", "Top 50 个优质节点", "Top 100 个优质节点", "自定义数量…"};
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle("筛选优质节点 · 数量")
                .setSingleChoiceItems(items, -1, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == 0) applyQualityLimit(25);
                    else if (which == 1) applyQualityLimit(50);
                    else if (which == 2) applyQualityLimit(100);
                    else showQualityCustomDialog();
                })
                .setNegativeButton("取消", null);
        if (qualityLimit > 0) {
            b.setNeutralButton("取消优质筛选", (d, w) -> {
                qualityLimit = 0;
                pendingQualityLimit = 0;
                applyFilters();
                toast("已取消优质节点筛选");
            });
        }
        b.show();
    }

    private void showQualityCustomDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        TextView tip = new TextView(this);
        tip.setText("按真实 HTTPS 测速延迟从低到高排序（同延迟时评分高、支持 HTTPS 优先）。\n"
                + "可用不足时会自动快速测速，找到目标数量立即停止；已测失效节点会自动移除。\n"
                + "输入需要保留的优质节点数量（1–" + MAX_QUALITY_LIMIT + "）：");
        tip.setTextSize(13);
        tip.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        box.addView(tip);
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setHint("例如 30");
        et.setText(qualityLimit > 0 ? String.valueOf(qualityLimit) : "30");
        et.setSelectAllOnFocus(true);
        box.addView(et);
        final AlertDialog customDialog = new MaterialAlertDialogBuilder(this)
                .setTitle("自定义优质节点数量")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", null)
                .create();
        customDialog.setOnShowListener(d -> customDialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    int n;
                    try {
                        n = Integer.parseInt(et.getText().toString().trim());
                    } catch (Exception e) {
                        toast("请输入 1–" + MAX_QUALITY_LIMIT + " 的整数");
                        return;
                    }
                    if (n < 1 || n > MAX_QUALITY_LIMIT) {
                        toast("请输入 1–" + MAX_QUALITY_LIMIT + " 的整数");
                        return;
                    }
                    customDialog.dismiss();
                    applyQualityLimit(n);
                }));
        customDialog.show();
    }

    /** 应用优质节点数量筛选；若当前基础筛选范围内已测可用节点不足，则询问是否立即真实测速后自动筛选。 */
    void applyQualityLimit(final int limit) {
        if (!dataReady) return;
        if (batchRunning) {
            toast("正在测速，请等待完成或先停止后再筛选");
            return;
        }
        pendingAutoBest = false;
        if (chipAutoBest != null) {
            chipAutoBest.setSelected(false);
            chipAutoBest.setText(R.string.auto_best);
        }
        final List<Proxy> targets = collectBaseFiltered();
        int available = 0;
        for (Proxy p : targets) {
            if (isAlive(p)) available++;
        }
        if (available >= limit) {
            pendingQualityLimit = 0;
            qualityLimit = limit;
            applyFilters();
            if (rvProxies != null) rvProxies.scrollToPosition(0);
            toast("已筛选出延迟最低的 " + formatCount(filtered.size()) + " 个优质节点");
            return;
        }
        if (targets.isEmpty()) {
            toast("当前筛选结果为空，没有可筛选的节点");
            return;
        }
        final int availableCount = available;
        String msg = "当前筛选范围共 " + formatCount(targets.size()) + " 个节点，最近已验证可用的有 "
                + formatCount(available) + " 个，不足目标 Top " + limit + "。\n\n"
                + "是否立即开始「快速寻找可用节点」：按真实 HTTPS 端到端测速检测未验证节点，"
                + "找到足够填补差额的可用节点后立即停止并显示结果（无需等待整份列表测完）；"
                + "已测失效节点会自动从列表移除，未测节点保留。\n\n"
                + "HTTP 代理需支持 CONNECT HTTPS 隧道，延迟为真实端到端耗时。";
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle("快速寻找可用节点")
                .setMessage(msg)
                .setPositiveButton("立即测速并筛选", (d, w) -> {
                    final List<Proxy> scanTargets = new ArrayList<>();
                    for (Proxy p : targets) {
                        if (!isAlive(p)) scanTargets.add(p);
                    }
                    if (scanTargets.isEmpty()) {
                        toast("当前没有需要继续检测的节点");
                        return;
                    }
                    Collections.shuffle(scanTargets, new java.util.Random(System.nanoTime()));
                    pendingQualityLimit = limit;
                    qualityLimit = limit;
                    final int need = Math.max(1, limit - availableCount);
                    batchTested = 0;
                    batchAlive = 0;
                    batchTotal = scanTargets.size();
                    startBulkTest(scanTargets, need);
                    applyFilters();
                    toast("开始真实 HTTPS 测速：找到 " + formatCount(need)
                            + " 个新的可用节点后立即显示优质 Top " + limit);
                });
        if (available > 0) {
            b.setNegativeButton("仅用现有 " + formatCount(available) + " 个", (d, w) -> {
                pendingQualityLimit = 0;
                qualityLimit = limit;
                applyFilters();
                if (rvProxies != null) rvProxies.scrollToPosition(0);
                toast("已按现有可用节点筛选（不足 " + limit + " 个）");
            });
        } else {
            b.setNegativeButton("取消", null);
        }
        b.show();
    }

    // ---------- 复制 / 导出 ----------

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

    // ---------- 一键订阅（Clash Meta / sing-box / NekoBox 通用） ----------

    private void registerSubscriptionReceiver() {
        if (subscriptionReceiverRegistered) return;
        ContextCompat.registerReceiver(this, subscriptionStateReceiver,
                new IntentFilter(SubscriptionService.ACTION_STATE), ContextCompat.RECEIVER_NOT_EXPORTED);
        subscriptionReceiverRegistered = true;
    }

    private void startSubscriptionFlow() {
        if (!dataReady) return;
        if (filtered.isEmpty() && CustomNodesStore.load(this).isEmpty()) {
            toast("当前没有可生成订阅的节点，请调整筛选条件或先导入自己的配置");
            return;
        }
        final List<Proxy> nodes = new ArrayList<>(filtered);
        if (nodes.size() > 500) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("订阅节点较多")
                    .setMessage("当前列表共有 " + formatCount(nodes.size()) + " 个节点，全部写入订阅会比较大，导入其他客户端也较慢。"
                            + "建议先用「优质节点·数量」筛选出 Top 25 / 50 / 100 个真实可用且延迟低的节点再生成订阅。\n\n"
                            + "仍要按当前全部 " + formatCount(nodes.size()) + " 个节点生成订阅吗？")
                    .setNegativeButton("先去筛选", (d, w) -> showQualityDialog())
                    .setPositiveButton("继续生成", (d, w) -> publishAndStartSubscription(nodes))
                    .show();
            return;
        }
        publishAndStartSubscription(nodes);
    }

    private void publishAndStartSubscription(final List<Proxy> nodes) {
        lastSubscriptionNodes.clear();
        lastSubscriptionNodes.addAll(nodes);
        btnSubscribe.setEnabled(false);
        ioExecutor.execute(() -> {
            try {
                SubscriptionService.publish(getApplicationContext(), nodes);
                mainHandler.post(() -> {
                    btnSubscribe.setEnabled(true);
                    if (isFinishing() || isDestroyed()) return;
                    if (SubscriptionService.isRunning() && SubscriptionService.currentPort() > 0) {
                        showSubscriptionDialog();
                    } else {
                        pendingShowSubscriptionDialog = true;
                        try {
                            Intent i = new Intent(this, SubscriptionService.class)
                                    .setAction(SubscriptionService.ACTION_START);
                            ContextCompat.startForegroundService(this, i);
                            toast("正在启动订阅服务并生成链接…");
                        } catch (Exception e) {
                            pendingShowSubscriptionDialog = false;
                            toast("无法启动订阅服务：" + e.getMessage());
                        }
                    }
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    btnSubscribe.setEnabled(true);
                    toast("生成订阅失败：" + (t.getMessage() == null ? "未知错误" : t.getMessage()));
                });
            }
        });
    }

    private void showSubscriptionDialog() {
        final int port = SubscriptionService.currentPort();
        if (port <= 0) {
            toast("订阅服务尚未就绪，请稍候重试");
            return;
        }
        final String token = SubscriptionService.token(this);
        final String baseLocal = "http://127.0.0.1:" + port + "/sub/" + token;
        String lanIp = findLanIp();
        final String baseLan = lanIp == null ? null : "http://" + lanIp + ":" + port + "/sub/" + token;

        final List<Proxy> nodes = new ArrayList<>(lastSubscriptionNodes);
        final List<Proxy> customNodes = CustomNodesStore.load(this);
        final List<Proxy> mergedNodes = SubscriptionService.mergeCustomNodes(this, nodes);
        final int total = mergedNodes.size();
        final int clashCount = SubscriptionBuilder.clashCompatibleCount(mergedNodes);
        final int clashSkipped = total - clashCount;

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(8), dp(20), dp(8));

        TextView summary = new TextView(this);
        String summaryText = "已发布 " + formatCount(total) + " 个节点到本地订阅服务"
                + (customNodes.isEmpty() ? "" : "（含自定义节点 " + formatCount(customNodes.size()) + " 个）") + "\n"
                + "Clash Meta / Mihomo：兼容 " + formatCount(clashCount) + " 个"
                + (clashSkipped > 0 ? "（自动跳过 Clash 不支持的 SOCKS4 节点 " + formatCount(clashSkipped) + " 个）" : "") + "\n"
                + "sing-box / NekoBox 通用：全部 " + formatCount(total) + " 个";
        if (clashCount == 0) {
            summaryText += "\n注意：当前节点全部为 SOCKS4，Clash 不兼容，请改用 sing-box 或通用链接。";
        }
        summary.setText(summaryText);
        summary.setTextSize(13);
        summary.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        summary.setLineSpacing(dp(2), 1f);
        root.addView(summary);

        TextView tip = new TextView(this);
        tip.setText("同一手机的其他客户端导入 → 用「本机」127.0.0.1 地址；\n"
                + "其他设备导入（需连同一个 Wi-Fi）→ 用「局域网」地址。"
                + (lanIp == null ? "\n当前未检测到局域网 IPv4 地址（可能未连接 Wi-Fi），仅本机地址可用，也可用底部按钮导出文件。" : "")
                + "\n链接仅在订阅服务运行期间有效（通知栏显示「订阅服务运行中」），导入完成后请点「停止订阅」或通知栏停止；停止订阅不会影响已启用的 VPN 代理。");
        tip.setTextSize(11.5f);
        tip.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        tip.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tipLp.topMargin = dp(8);
        root.addView(tip, tipLp);

        addCustomConfigSection(root, baseLocal, baseLan);

        addSubscriptionSection(root, "Clash Meta / Mihomo 订阅",
                "导入 Clash Meta、Clash Verge、Mihomo 等客户端（HTTP / HTTPS / SOCKS5，SOCKS4 自动跳过）：",
                baseLocal + "/clash", baseLan == null ? null : baseLan + "/clash");
        addSubscriptionSection(root, "sing-box 配置",
                "导入 sing-box 客户端（HTTP / HTTPS / SOCKS4 / SOCKS5 全协议支持）：",
                baseLocal + "/singbox", baseLan == null ? null : baseLan + "/singbox");
        addSubscriptionSection(root, "NekoBox / 通用 Base64 订阅",
                "分享链接列表整体 Base64，适配 NekoBox、v2rayN 等客户端（全协议支持）：",
                baseLocal + "/links", baseLan == null ? null : baseLan + "/links");

        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#EEF2F7"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(10);
        divLp.bottomMargin = dp(8);
        root.addView(divider, divLp);

        LinearLayout exportRow = new LinearLayout(this);
        exportRow.setOrientation(LinearLayout.HORIZONTAL);
        exportRow.addView(makeDialogAction("导出 Clash 文件", v -> shareSubscriptionFile("clash")));
        exportRow.addView(makeDialogAction("导出 sing-box 文件", v -> shareSubscriptionFile("singbox")));
        root.addView(exportRow);

        LinearLayout exportRow2 = new LinearLayout(this);
        exportRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams exportLp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        exportLp2.topMargin = dp(6);
        exportRow2.setLayoutParams(exportLp2);
        exportRow2.addView(makeDialogAction("导出 NekoBox 链接", v -> shareSubscriptionFile("links")));
        exportRow2.addView(makeDialogAction("导出我的配置", v -> shareSubscriptionFile("custom")));
        root.addView(exportRow2);

        scroll.addView(root);
        new MaterialAlertDialogBuilder(this)
                .setTitle("订阅链接 · 导入其他客户端")
                .setView(scroll)
                .setNeutralButton("停止订阅", (d, w) -> stopSubscriptionService())
                .setPositiveButton("关闭", null)
                .show();
    }

    private void addSubscriptionSection(LinearLayout parent, String title, String desc,
                                        String localUrl, String lanUrl) {
        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#EEF2F7"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(12);
        divLp.bottomMargin = dp(8);
        parent.addView(divider, divLp);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        parent.addView(t);

        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(11.5f);
        d.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(2);
        parent.addView(d, dLp);

        addSubscriptionUrlRow(parent, "本机", localUrl);
        if (lanUrl != null) addSubscriptionUrlRow(parent, "局域网", lanUrl);
    }

    private void addSubscriptionUrlRow(LinearLayout parent, String label, final String urlText) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(5);
        row.setLayoutParams(rowLp);

        TextView tag = new TextView(this);
        tag.setText(label);
        tag.setTextSize(11);
        tag.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        tag.setMinWidth(dp(44));
        row.addView(tag);

        TextView url = new TextView(this);
        url.setText(urlText);
        url.setTextSize(11);
        url.setTypeface(Typeface.MONOSPACE);
        url.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        url.setTextIsSelectable(true);
        LinearLayout.LayoutParams urlLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        urlLp.setMargins(0, 0, dp(8), 0);
        row.addView(url, urlLp);

        TextView copy = makeDialogAction("复制", v -> copyToClipboard(urlText, "已复制订阅链接"));
        row.addView(copy);
        parent.addView(row);
    }

    private TextView makeDialogAction(String text, View.OnClickListener listener) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(ContextCompat.getColor(this, R.color.primary));
        tv.setBackgroundResource(R.drawable.bg_small_btn);
        tv.setPadding(dp(11), dp(6), dp(11), dp(6));
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(8), 0);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void stopSubscriptionService() {
        try {
            if (SubscriptionService.isRunning()) {
                Intent i = new Intent(this, SubscriptionService.class)
                        .setAction(SubscriptionService.ACTION_STOP);
                startService(i);
            } else {
                stopService(new Intent(this, SubscriptionService.class));
            }
            toast("已停止订阅服务");
        } catch (Exception e) {
            stopService(new Intent(this, SubscriptionService.class));
            toast("停止订阅服务失败：" + e.getMessage());
        }
    }

    private void shareSubscriptionFile(final String format) {
        ioExecutor.execute(() -> {
            try {
                File dir = new File(getCacheDir(), "export");
                if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建导出目录");
                File src;
                String outName;
                String mime;
                String subject;
                if ("clash".equals(format)) {
                    src = new File(SubscriptionService.contentDir(this), LocalSubscriptionServer.FILE_CLASH);
                    outName = "free-proxy-zh-clash.yaml";
                    mime = "text/plain";
                    subject = "Clash Meta 订阅";
                } else if ("singbox".equals(format)) {
                    src = new File(SubscriptionService.contentDir(this), LocalSubscriptionServer.FILE_SINGBOX);
                    outName = "free-proxy-zh-singbox.json";
                    mime = "application/json";
                    subject = "sing-box 订阅";
                } else if ("links".equals(format)) {
                    src = new File(SubscriptionService.contentDir(this), LocalSubscriptionServer.FILE_LINKS);
                    outName = "free-proxy-zh-links.txt";
                    mime = "text/plain";
                    subject = "NekoBox / 通用 Base64 订阅";
                } else {
                    src = CustomNodesStore.rawFile(this);
                    if (src == null) throw new IOException("尚未导入自定义配置");
                    outName = "my-" + CustomNodesStore.rawFileName(this);
                    mime = "text/plain";
                    subject = "我的自定义配置";
                }
                if (!src.isFile() || src.length() == 0) throw new IOException("订阅文件尚未生成");
                File out = new File(dir, outName);
                try (InputStream in = new java.io.FileInputStream(src);
                     FileOutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buf)) != -1) os.write(buf, 0, n);
                }
                Uri uri = FileProvider.getUriForFile(getApplicationContext(),
                        getPackageName() + ".files", out);
                final String subjectText = subject + "（" + lastSubscriptionNodes.size() + " 个公开节点 + "
                        + CustomNodesStore.load(this).size() + " 个自定义节点）";
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType(mime);
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.putExtra(Intent.EXTRA_SUBJECT, subjectText);
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivity(Intent.createChooser(send, "导出 " + subject));
                    } catch (Exception e) {
                        toast("没有可用于导出的应用");
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> toast("导出订阅失败：" + e.getMessage()));
            }
        });
    }

    // ---------- 自定义内核 / 节点配置导入 ----------

    /** 订阅弹窗里的自定义配置区块：导入、管理、原样配置链接。 */
    private void addCustomConfigSection(LinearLayout parent, String baseLocal, String baseLan) {
        List<Proxy> custom = CustomNodesStore.load(this);
        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#EEF2F7"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(12);
        divLp.bottomMargin = dp(8);
        parent.addView(divider, divLp);

        TextView t = new TextView(this);
        t.setText("自定义内核 / 节点（可选）");
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        parent.addView(t);

        TextView d = new TextView(this);
        d.setText("导入你自己的 Clash(mihomo) YAML、sing-box JSON 或分享链接，解析出的节点会排在订阅最前面；"
                + "原文件同时原样托管到 /custom，方便你直接给自己的客户端使用。当前已有 "
                + custom.size() + " 个自定义节点。");
        d.setTextSize(11.5f);
        d.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
        d.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(2);
        parent.addView(d, dLp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(6);
        row.setLayoutParams(rowLp);
        row.addView(makeDialogAction("导入我的配置", v -> importCustomConfig()));
        TextView manage = makeDialogAction("管理自定义节点", v -> showCustomNodesDialog());
        row.addView(manage);
        parent.addView(row);

        if (CustomNodesStore.rawFile(this) != null) {
            addSubscriptionUrlRow(parent, "原样配置", baseLocal + "/custom");
        }
    }

    /** 打开系统文件选择器，导入 yaml / json / txt 配置。 */
    private void importCustomConfig() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "text/plain", "text/yaml", "application/x-yaml", "application/yaml",
                    "application/json", "application/octet-stream"});
            startActivityForResult(intent, REQUEST_IMPORT_CONFIG);
        } catch (Exception e) {
            toast("无法打开文件选择器：" + e.getMessage());
        }
    }

    private String queryDisplayName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String n = c.getString(idx);
                    if (n != null && !n.trim().isEmpty()) return n.trim();
                }
            }
        } catch (Throwable ignored) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "custom.yaml" : last;
    }

    private String readUriText(Uri uri, int maxBytes) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("无法读取文件");
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            int total = 0;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) throw new IOException("文件超过 " + (maxBytes / 1024 / 1024) + " MB");
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void onConfigFilePicked(final Uri uri) {
        final String name = queryDisplayName(uri);
        toast("正在解析配置…");
        ioExecutor.execute(() -> {
            try {
                String text = readUriText(uri, 4 * 1024 * 1024);
                if (text.trim().isEmpty()) throw new IOException("文件内容为空");
                ConfigImporter.Result result = ConfigImporter.parse(text);
                CustomNodesStore.saveRaw(MainActivity.this, text, name);
                int total = CustomNodesStore.add(MainActivity.this, result.nodes);
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    StringBuilder msg = new StringBuilder(result.summary());
                    msg.append("\n自定义节点总数：").append(total).append(" 个");
                    msg.append("\n原配置已保存，可通过订阅链接 /custom 原样下载。");
                    if (result.nodes.isEmpty()) {
                        msg.append("\n\n提示：本应用内置内核只支持 HTTP / HTTPS / SOCKS4 / SOCKS5 节点，"
                                + "ss / vmess / trojan / hysteria 等协议无法在本机启用，但原文件仍可交给对应客户端使用。");
                    }
                    new MaterialAlertDialogBuilder(MainActivity.this)
                            .setTitle("导入完成")
                            .setMessage(msg.toString())
                            .setNegativeButton("关闭", null)
                            .setNeutralButton("管理节点", (d, w) -> showCustomNodesDialog())
                            .setPositiveButton("重新生成订阅", (d, w) -> {
                                republishSubscription();
                                toast("已把自定义节点并入订阅");
                            })
                            .show();
                });
            } catch (Throwable e) {
                mainHandler.post(() -> toast("导入失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage())));
            }
        });
    }

    /** 自定义节点管理：查看、启用、删除、清空。 */
    private void showCustomNodesDialog() {
        final List<Proxy> list = CustomNodesStore.load(this);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(8), dp(20), dp(8));

        TextView tip = new TextView(this);
        tip.setText(list.isEmpty()
                ? "还没有自定义节点。点下方「导入配置」选择 Clash YAML、sing-box JSON 或分享链接文件。"
                : "共 " + list.size() + " 个自定义节点，可直接启用代理，也会自动并入订阅。");
        tip.setTextSize(12);
        tip.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        tip.setLineSpacing(dp(2), 1f);
        root.addView(tip);

        for (final Proxy p : list) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(8);
            row.setLayoutParams(rowLp);

            TextView info = new TextView(this);
            info.setText(p.protocol.toUpperCase(Locale.ROOT) + "  " + p.ip + ":" + p.port
                    + "\n" + (p.city == null ? "自定义配置" : p.city));
            info.setTextSize(11.5f);
            info.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(info, infoLp);

            row.addView(makeDialogAction("启用", v -> {
                dismissCustomDialog();
                onEnableProxy(p);
            }));
            row.addView(makeDialogAction("删除", v -> {
                CustomNodesStore.remove(MainActivity.this, p.key());
                dismissCustomDialog();
                showCustomNodesDialog();
                republishSubscription();
            }));
            root.addView(row);
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(12);
        actions.setLayoutParams(actionsLp);
        actions.addView(makeDialogAction("导入配置", v -> {
            dismissCustomDialog();
            importCustomConfig();
        }));
        if (!list.isEmpty()) {
            actions.addView(makeDialogAction("清空全部", v -> new MaterialAlertDialogBuilder(this)
                    .setTitle("清空自定义节点")
                    .setMessage("将删除全部自定义节点和已保存的原配置，确定继续吗？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("清空", (d, w) -> {
                        CustomNodesStore.clear(this);
                        CustomNodesStore.clearRaw(this);
                        dismissCustomDialog();
                        showCustomNodesDialog();
                        republishSubscription();
                    })
                    .show()));
        }
        root.addView(actions);

        scroll.addView(root);
        customDialog = new MaterialAlertDialogBuilder(this)
                .setTitle("自定义节点")
                .setView(scroll)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void dismissCustomDialog() {
        if (customDialog != null && customDialog.isShowing()) {
            customDialog.dismiss();
        }
        customDialog = null;
    }

    /** 重新把当前列表 + 自定义节点写入订阅文件（订阅服务运行中时立即生效）。 */
    private void republishSubscription() {
        final List<Proxy> snapshot = new ArrayList<>(lastSubscriptionNodes);
        ioExecutor.execute(() -> {
            try {
                SubscriptionService.publish(getApplicationContext(), snapshot);
            } catch (Throwable ignored) {
            }
        });
    }

    /** 获取当前 Wi-Fi / 局域网 IPv4 地址（无可用地址返回 null）。 */
    private String findLanIp() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                Network n = cm.getActiveNetwork();
                if (n != null) {
                    LinkProperties lp = cm.getLinkProperties(n);
                    if (lp != null) {
                        for (LinkAddress la : lp.getLinkAddresses()) {
                            InetAddress a = la.getAddress();
                            if (a instanceof Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) {
                                return a.getHostAddress();
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ---------- 软件自身更新 ----------

    private void maybeAutoCheckUpdate() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        long last = sp.getLong(KEY_LAST_UPDATE_CHECK, 0L);
        long now = System.currentTimeMillis();
        if (last > 0 && now >= last && now - last < UPDATE_CHECK_INTERVAL_MS) return;
        checkAppUpdate(true, false);
    }

    private void checkAppUpdate(boolean auto, boolean userTriggered) {
        if (checkingUpdate) {
            if (userTriggered) toast("正在检查更新…");
            return;
        }
        checkingUpdate = true;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply();
        if (userTriggered) toast("正在检查更新…");
        netExecutor.execute(() -> {
            AppUpdater.UpdateInfo info = null;
            String err = null;
            final String[] bases = {RAW_BASE, CDN_BASE};
            for (String base : bases) {
                try {
                    info = AppUpdater.parseVersionJson(httpGet(base + "version.json"));
                    break;
                } catch (Exception e) {
                    err = e.getMessage();
                }
            }
            if (info == null) {
                try {
                    info = AppUpdater.parseReleaseJson(httpGet(RELEASES_API));
                } catch (Exception e) {
                    err = e.getMessage();
                }
            }
            final AppUpdater.UpdateInfo found = info;
            final String fetchErr = err;
            mainHandler.post(() -> {
                checkingUpdate = false;
                if (isFinishing() || isDestroyed()) return;
                if (found != null) {
                    if (found.versionCode > currentVersionCode()) {
                        int prompted = getSharedPreferences(PREFS, MODE_PRIVATE)
                                .getInt(KEY_PROMPTED_VERSION, 0);
                        if (!auto || prompted != found.versionCode) {
                            if (auto) {
                                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                        .putInt(KEY_PROMPTED_VERSION, found.versionCode).apply();
                            }
                            promptUpdate(found);
                        }
                    } else if (userTriggered) {
                        toast("当前已是最新版本 v" + currentVersionName());
                    }
                } else if (userTriggered) {
                    toast("检查更新失败：" + (fetchErr == null ? "网络不可用" : fetchErr));
                }
            });
        });
    }

    private void promptUpdate(final AppUpdater.UpdateInfo info) {
        StringBuilder msg = new StringBuilder();
        if (!info.notes.isEmpty()) msg.append(info.notes).append("\n\n");
        if (info.size > 0) {
            msg.append("安装包大小：").append(AppUpdater.humanSize(info.size)).append("\n");
        }
        msg.append("更新来源：ETQWFD/free-proxy-list-zh\n")
                .append("下载完成后会自动调起系统安装并覆盖旧版本（需允许安装未知应用）。");
        new MaterialAlertDialogBuilder(this)
                .setTitle("发现新版本 v" + info.versionName)
                .setMessage(msg.toString())
                .setNegativeButton("稍后", null)
                .setPositiveButton("下载并安装", (d, w) -> requestInstallAndDownload(info))
                .show();
    }

    private boolean hasInstallPermission() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || getPackageManager().canRequestPackageInstalls();
    }

    private void requestInstallAndDownload(AppUpdater.UpdateInfo info) {
        if (!hasInstallPermission()) {
            pendingUpdateAfterPermission = info;
            toast("请允许「" + getString(R.string.app_name) + "」安装未知应用，返回后自动开始下载");
            openInstallPermissionSettings();
            return;
        }
        startDownloadUpdate(info);
    }

    private void openInstallPermissionSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            toast("无法打开安装权限设置：" + e.getMessage());
        }
    }

    private void startDownloadUpdate(final AppUpdater.UpdateInfo info) {
        if (downloadingApp) {
            toast("正在下载更新…");
            return;
        }
        downloadingApp = true;
        showDownloadDialog(info);
        final Context app = getApplicationContext();
        downloadExecutor.execute(() -> {
            File dir = new File(getCacheDir(), "updates");
            if (!dir.exists() && !dir.mkdirs()) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    downloadingApp = false;
                    dismissDownloadDialog();
                    toast("更新下载失败：无法创建更新目录");
                });
                return;
            }
            File tmp = new File(dir, "update-" + info.versionCode + ".apk.tmp");
            File outFile = new File(dir, "update-" + info.versionCode + ".apk");
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(info.apkUrl).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "FreeProxyListZh/1.6 (Android)");
                conn.setRequestProperty("Accept", "application/vnd.android.package-archive,*/*");
                conn.setRequestProperty("Cache-Control", "no-cache");
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
                long total = conn.getContentLengthLong();
                if (total <= 0) total = info.size;
                long done = 0;
                long lastPost = 0;
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[32 * 1024];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        done += n;
                        long now = System.currentTimeMillis();
                        if (now - lastPost >= 250) {
                            lastPost = now;
                            final long d = done;
                            final long t = total;
                            mainHandler.post(() -> updateDownloadProgress(d, t));
                        }
                    }
                    out.flush();
                    try {
                        out.getFD().sync();
                    } catch (IOException ignored) {
                    }
                }
                if (total > 0 && done != total) {
                    throw new IOException("下载不完整");
                }
                if (!info.sha256.isEmpty()) {
                    String actual = AppUpdater.sha256(tmp);
                    if (!info.sha256.equalsIgnoreCase(actual)) {
                        throw new IOException("安装包校验失败（SHA-256 不匹配）");
                    }
                }
                if (outFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.delete();
                }
                if (!tmp.renameTo(outFile)) throw new IOException("无法保存安装包");
                final File finalApk = outFile;
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    downloadingApp = false;
                    dismissDownloadDialog();
                    toast("更新下载完成，正在调起安装…");
                    launchApkInstaller(finalApk);
                });
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                final String msg = e.getMessage() == null ? "网络错误" : e.getMessage();
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    downloadingApp = false;
                    dismissDownloadDialog();
                    toast("更新下载失败：" + msg);
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private void showDownloadDialog(AppUpdater.UpdateInfo info) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        box.setPadding(pad, dp(8), pad, 0);
        downloadStatus = new TextView(this);
        downloadStatus.setText("正在连接下载服务器…");
        downloadStatus.setTextColor(getResources().getColor(R.color.text_secondary, getTheme()));
        downloadStatus.setTextSize(13f);
        downloadProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        downloadProgress.setMax(100);
        downloadProgress.setIndeterminate(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.addView(downloadStatus);
        box.addView(downloadProgress, lp);
        downloadDialog = new MaterialAlertDialogBuilder(this)
                .setTitle("正在下载更新 v" + info.versionName)
                .setView(box)
                .setCancelable(false)
                .create();
        downloadDialog.show();
    }

    private void updateDownloadProgress(long done, long total) {
        if (downloadDialog == null || !downloadDialog.isShowing()) return;
        if (downloadProgress != null) {
            downloadProgress.setIndeterminate(false);
            int pct = total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
            downloadProgress.setProgress(pct);
        }
        if (downloadStatus != null) {
            String text = AppUpdater.humanSize(done) + " / " + AppUpdater.humanSize(total);
            if (total > 0) text += "（" + Math.min(100, done * 100 / total) + "%）";
            downloadStatus.setText(text);
        }
    }

    private void dismissDownloadDialog() {
        try {
            if (downloadDialog != null && downloadDialog.isShowing()) downloadDialog.dismiss();
        } catch (Exception ignored) {
        }
        downloadDialog = null;
        downloadProgress = null;
        downloadStatus = null;
    }

    private void launchApkInstaller(File apk) {
        if (apk == null || !apk.isFile()) {
            toast("安装包不存在，请重新检查更新");
            return;
        }
        if (!hasInstallPermission()) {
            pendingInstallApk = apk;
            toast("请允许安装未知应用，返回后自动继续安装");
            openInstallPermissionSettings();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("无法调起系统安装程序：" + e.getMessage());
        }
    }

    private int currentVersionCode() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (Exception e) {
            return 1;
        }
    }

    private String currentVersionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (info.versionName != null) return info.versionName;
        } catch (Exception ignored) {
        }
        return "1.0.0";
    }

    // ---------- 弹窗 ----------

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
        String version = currentVersionName();
        String msg = "版本：" + version + "（简体中文版）\n\n"
                + "节点数据：每 5 分钟自动从原仓库 proxifly/free-proxy-list 拉取最新节点并中文化显示；"
                + "切回应用时若距上次同步超过 5 分钟会立即同步。\n"
                + "真实测速：点击单条「检测」或「测活」，会执行完整 HTTPS 端到端检测——连接代理 → 协议握手"
                + "（HTTP 代理 CONNECT 443 / HTTPS 代理先 TLS 再 CONNECT / SOCKS4 / SOCKS5）→ 与目标站点完成 TLS 握手"
                + "→ 请求 204 并校验 HTTP 200/204；HTTP 代理必须支持 CONNECT HTTPS 隧道。延迟为含握手、隧道、TLS 与首包的真实耗时。\n"
                + "优质节点：点击「优质节点·数量」可按真实测速延迟从低到高筛选 Top 25 / 50 / 100 或自定义数量；"
                + "可用结果不足时自动开启快速模式：只检测尚未验证的节点，找到足够可用节点立即停止并显示，不必等待全部测完。\n"
                + "自动选最近：点击「自动选最近」优先扫描你所在地区及周边地区节点（真实 HTTPS 测速），"
                + "找到可用节点后自动选出真实延迟最低的一个并直接发起启用代理；若已有近期真实测速结果，"
                + "会直接启用其中延迟最低的节点，无需等待重新测速。\n"
                + "应用代理黑名单：点击「应用黑名单」可搜索并勾选不经过 VPN 的应用，这些应用会直接使用手机原本网络；"
                + "支持添加/移除、保存后若代理正在运行会自动重启 VPN 立即生效；本应用自身始终不经过 VPN 以避免回环。\n"
                + "淘汰失效节点：批量测速（含优质节点快速检测）判定不可用的节点会自动从列表移除并持久化，"
                + "每 5 分钟重新同步同一批原仓库数据时不会复活；子标题与顶部协议统计只计算有效节点，"
                + "原仓库数据时间戳更新后自动清空旧记录重新验证。重启后只信任最近 30 分钟内的可用测速结果。\n"
                + "一键订阅：点击「订阅」把当前筛选结果发布为本地订阅链接，支持 Clash Meta / Mihomo（完整 YAML：DNS、"
                + "节点选择 / 自动测速 / 故障转移与国内直连规则）、sing-box（完整 JSON：混合入站 + TUN 入站 + 自动测速）"
                + "与 NekoBox / 通用 Base64 链接，也可导出文件分享；链接仅在订阅服务运行期间有效，导入后可停止。\n"
                + "导入我的配置：订阅弹窗里点「导入我的配置」，可选择自己的 Clash(mihomo) YAML、sing-box JSON 或分享链接文件，"
                + "解析出的 HTTP / HTTPS / SOCKS4 / SOCKS5 节点会排在订阅最前面，可在「管理自定义节点」里直接启用或删除；"
                + "原始配置文件同时原样托管到 /custom 链接，方便交给对应内核的客户端直接使用。\n"
                + "全局代理：点击节点右侧「启用代理」，按引导授予通知权限、忽略电池优化（后台运行）与系统 VPN 授权后，"
                + "由内置 mihomo 1.19.35（Clash Meta 内核）接管全局流量，通知栏常驻「已锁定」；"
                + "活动节点按钮会变成红色「取消代理」，直接点击即可立即断开，顶部状态条与通知栏也可直接取消，无需二次确认。\n"
                + "软件更新：自动检查本仓库 ETQWFD/free-proxy-list-zh 的 version.json，"
                + "发现新版本后自动下载 APK 并调起系统安装替换。\n\n"
                + "当前数据：" + sourceLabel() + " · " + formatTime(dataTimestamp) + "\n"
                + "项目仓库：" + REPO_URL + "\n\n"
                + "内核与数据来源：mihomo（GPL-3.0）、Proxifly Free Proxy List"
                + "（github.com/proxifly/free-proxy-list，GNU GPL-3.0）；原生 Java + Go 编写，支持 Android 6.0 及以上。\n"
                + "免责声明：免费代理来自公开网络，其可用性、速度与隐私安全无法保证；"
                + "请勿用于登录账号、支付等敏感操作，并遵守所在地法律法规。";
        new MaterialAlertDialogBuilder(this)
                .setTitle("关于「免费代理列表」")
                .setMessage(msg)
                .setNegativeButton("关闭", null)
                .setNeutralButton("恢复失效节点", (d, w) -> restoreRemovedNodes())
                .setPositiveButton("检查更新", (d, w) -> checkAppUpdate(false, true))
                .show();
    }

    // ---------- 应用代理黑名单（不代理指定应用，直接使用原网络） ----------

    private void refreshBypassChip() {
        bypassAppsCount = BypassAppsStore.load(this).size();
        if (chipBypass == null) return;
        chipBypass.setSelected(bypassAppsCount > 0);
        chipBypass.setText(bypassAppsCount > 0 ? "黑名单 " + bypassAppsCount : getString(R.string.app_bypass));
    }

    private void showBypassAppsDialog() {
        final Context app = getApplicationContext();
        final Set<String> selectedSnapshot = BypassAppsStore.load(app);
        ioExecutor.execute(() -> {
            List<BypassAppsStore.AppInfo> apps = BypassAppsStore.listInstalledApps(app);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                showBypassAppsDialog(apps, selectedSnapshot);
            });
        });
    }

    void showBypassAppsDialog(final List<BypassAppsStore.AppInfo> apps, Set<String> initialSelected) {
        final Set<String> selected = new HashSet<>(initialSelected == null
                ? Collections.emptySet() : initialSelected);
        final List<BypassAppsStore.AppInfo> all = new ArrayList<>();
        if (apps != null) all.addAll(apps);
        final List<BypassAppsStore.AppInfo> shown = new ArrayList<>();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(6), dp(20), dp(2));

        final EditText etFilter = new EditText(this);
        etFilter.setHint("搜索应用名称或包名");
        etFilter.setSingleLine(true);
        etFilter.setInputType(InputType.TYPE_CLASS_TEXT);
        box.addView(etFilter);

        final TextView tvSummary = new TextView(this);
        tvSummary.setTextSize(12);
        tvSummary.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        tvSummary.setPadding(0, dp(6), 0, dp(6));
        box.addView(tvSummary);

        final ListView lv = new ListView(this);
        lv.setId(android.R.id.list);
        lv.setDivider(null);
        lv.setChoiceMode(ListView.CHOICE_MODE_NONE);
        int listHeight = Math.min(dp(420), Math.max(dp(220),
                (int) (getResources().getDisplayMetrics().heightPixels * 0.42f)));
        box.addView(lv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, listHeight));

        final BaseAdapter appAdapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return shown.size();
            }

            @Override
            public Object getItem(int position) {
                return shown.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                CheckedTextView tv;
                if (convertView instanceof CheckedTextView) {
                    tv = (CheckedTextView) convertView;
                } else {
                    tv = (CheckedTextView) LayoutInflater.from(MainActivity.this)
                            .inflate(android.R.layout.simple_list_item_multiple_choice, parent, false);
                }
                BypassAppsStore.AppInfo info = shown.get(position);
                tv.setText(info.label + "  ·  " + info.packageName);
                tv.setChecked(selected.contains(info.packageName));
                tv.setTextSize(14);
                tv.setPadding(dp(6), dp(10), dp(6), dp(10));
                return tv;
            }
        };

        final Runnable updateSummary = () -> {
            String base = "已选 " + selected.size() + " 个应用不经过 VPN，直接使用手机原本网络；"
                    + "保存后若代理正在运行会自动重启使黑名单立即生效。";
            if (all.isEmpty()) {
                base += "\n暂未读取到可勾选的应用（可点击「清空选择」清除已有黑名单）。";
            }
            tvSummary.setText(base);
        };

        final Runnable refilter = () -> {
            String q = etFilter.getText().toString().trim().toLowerCase(Locale.ROOT);
            shown.clear();
            for (BypassAppsStore.AppInfo info : all) {
                if (q.isEmpty()
                        || info.label.toLowerCase(Locale.ROOT).contains(q)
                        || info.packageName.toLowerCase(Locale.ROOT).contains(q)) {
                    shown.add(info);
                }
            }
            appAdapter.notifyDataSetChanged();
        };

        lv.setAdapter(appAdapter);
        lv.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= shown.size()) return;
            BypassAppsStore.AppInfo info = shown.get(position);
            if (!selected.remove(info.packageName)) selected.add(info.packageName);
            if (view instanceof CheckedTextView) {
                ((CheckedTextView) view).setChecked(selected.contains(info.packageName));
            } else {
                appAdapter.notifyDataSetChanged();
            }
            updateSummary.run();
        });
        etFilter.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                refilter.run();
            }
        });

        refilter.run();
        updateSummary.run();

        final AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle("代理黑名单 · 不代理的应用")
                .setView(box)
                .setNegativeButton("取消", null)
                .setNeutralButton("清空选择", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                selected.clear();
                appAdapter.notifyDataSetChanged();
                updateSummary.run();
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                dialog.dismiss();
                applyBypassApps(selected);
            });
        });
        dialog.show();
    }

    /** 保存应用黑名单；若全局代理正在运行则用当前节点自动重启 VPN 使黑名单立即生效。 */
    void applyBypassApps(Set<String> selected) {
        BypassAppsStore.save(this, selected);
        refreshBypassChip();
        boolean running = ProxyVpnService.isRunning();
        String activeKey = running ? ProxyVpnService.activeProxyKey(this) : null;
        int count = bypassAppsCount;
        if (!running || activeKey == null) {
            toast(count == 0 ? "已清空应用黑名单，下次启用代理时全部应用走代理"
                    : "已保存 " + count + " 个不代理的应用，下次启用代理时直接使用原网络");
            return;
        }
        Proxy active = findProxyByKey(activeKey);
        if (active == null) {
            toast("应用黑名单已保存，重新启用代理后生效");
            return;
        }
        toast("应用黑名单已保存，正在重启代理使其立即生效…");
        startVpnServiceForProxy(active);
    }

    private Proxy findProxyByKey(String key) {
        if (key == null) return null;
        for (Proxy p : allProxies) {
            if (key.equals(p.proxy)) return p;
        }
        return null;
    }

    // ---------- 全局代理（Clash 内核 + VpnService） ----------

    private void registerVpnReceiver() {
        if (vpnReceiverRegistered) return;
        ContextCompat.registerReceiver(this, vpnStateReceiver,
                new IntentFilter(ProxyVpnService.ACTION_STATE), ContextCompat.RECEIVER_NOT_EXPORTED);
        vpnReceiverRegistered = true;
    }

    /** 根据服务运行状态刷新顶部「已锁定」状态条与节点按钮。 */
    private void refreshVpnState() {
        boolean running = ProxyVpnService.isRunning();
        if (!running) {
            ProxyVpnService.clearStaleStateIfNotRunning(this);
        }
        String active = running ? ProxyVpnService.activeProxyKey(this) : null;
        activeVpnProxyKey = active;
        if (tvVpnStatus != null) {
            if (active != null) {
                String label = ProxyVpnService.activeProxyLabel(this);
                tvVpnStatus.setText("已锁定 · 全局代理运行中"
                        + (label.isEmpty() ? "" : " · " + label) + "（点击取消代理）");
                tvVpnStatus.setVisibility(View.VISIBLE);
            } else {
                tvVpnStatus.setVisibility(View.GONE);
            }
        }
        if (adapter != null) {
            adapter.setProxyStates(active, active == null ? pendingVpnProxyKey : null);
        }
    }

    private void consumeVpnErrorIfAny() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        String err = sp.getString(ProxyVpnService.KEY_VPN_ERROR, null);
        if (err != null && !err.isEmpty()) {
            sp.edit().remove(ProxyVpnService.KEY_VPN_ERROR).apply();
            toast("代理启动失败：" + err);
        }
    }

    @Override
    public void onEnableProxy(Proxy p) {
        // 当前活动节点：直接取消该节点的代理，不再弹二次确认框
        if (ProxyVpnService.isRunning() && p.proxy.equals(ProxyVpnService.activeProxyKey(this))) {
            stopVpnService();
            return;
        }
        pendingProxyForVpn = p;
        pendingVpnProxyKey = p.proxy;
        if (adapter != null) {
            adapter.setProxyStates(ProxyVpnService.isRunning()
                    ? ProxyVpnService.activeProxyKey(this) : null, pendingVpnProxyKey);
        }
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
                && !getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_NOTIFICATION_ASKED, false)) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(KEY_NOTIFICATION_ASKED, true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATION_PERMISSION);
            return;
        }
        requestVpnPermissionAndStart(p);
    }

    /**
     * 启用代理前的特殊权限引导：先申请关闭电池优化（后台保活，整个安装只主动询问一次，拒绝也会继续），
     * 再申请系统 VPN 授权；通知权限在 onEnableProxy 里先处理。
     */
    private void requestVpnPermissionAndStart(Proxy p) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !isIgnoringBatteryOptimizations()) {
            SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
            if (!sp.getBoolean(KEY_BATTERY_ASKED, false)) {
                sp.edit().putBoolean(KEY_BATTERY_ASKED, true).apply();
                try {
                    Intent bi = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName()));
                    if (bi.resolveActivity(getPackageManager()) != null) {
                        startActivityForResult(bi, REQUEST_BATTERY_OPTIMIZATION);
                        return;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        proceedToVpnPermission(p);
    }

    private boolean isIgnoringBatteryOptimizations() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return true;
        }
    }

    private void proceedToVpnPermission(Proxy p) {
        Intent prepare;
        try {
            prepare = VpnService.prepare(this);
        } catch (Exception e) {
            pendingProxyForVpn = null;
            pendingVpnProxyKey = null;
            refreshVpnState();
            toast("无法请求系统 VPN 权限：" + e.getMessage());
            return;
        }
        if (prepare != null) {
            try {
                startActivityForResult(prepare, REQUEST_VPN_PERMISSION);
            } catch (Exception e) {
                pendingProxyForVpn = null;
                pendingVpnProxyKey = null;
                refreshVpnState();
                toast("无法打开系统 VPN 授权页面：" + e.getMessage());
            }
            return;
        }
        startVpnServiceForProxy(p);
    }

    private void startVpnServiceForProxy(Proxy p) {
        pendingProxyForVpn = p;
        pendingVpnProxyKey = p.proxy;
        if (adapter != null) {
            adapter.setProxyStates(ProxyVpnService.isRunning()
                    ? ProxyVpnService.activeProxyKey(this) : null, pendingVpnProxyKey);
        }
        String label = p.protocol.toUpperCase(Locale.ROOT) + " " + p.ip + ":" + p.port
                + " · " + p.countryName + " · " + p.city;
        Intent i = new Intent(this, ProxyVpnService.class)
                .setAction(ProxyVpnService.ACTION_START)
                .putExtra(ProxyVpnService.EXTRA_PROXY, p.proxy)
                .putExtra(ProxyVpnService.EXTRA_PROTOCOL, p.protocol)
                .putExtra(ProxyVpnService.EXTRA_IP, p.ip)
                .putExtra(ProxyVpnService.EXTRA_PORT, p.port)
                .putExtra(ProxyVpnService.EXTRA_LABEL, label)
                .putExtra(ProxyVpnService.EXTRA_USER, p.username)
                .putExtra(ProxyVpnService.EXTRA_PASS, p.password);
        try {
            ContextCompat.startForegroundService(this, i);
            boolean noNotification = Build.VERSION.SDK_INT >= 33
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED;
            toast(noNotification
                    ? "正在启用节点…（未开启通知权限，状态栏不会显示「已锁定」）"
                    : "正在启动 Clash 内核并启用该节点…");
            final String requestedKey = p.proxy;
            mainHandler.postDelayed(() -> {
                if (requestedKey.equals(pendingVpnProxyKey) && !ProxyVpnService.isRunning()) {
                    pendingVpnProxyKey = null;
                    pendingProxyForVpn = null;
                    refreshVpnState();
                    toast("代理启动超时，请重试或查看系统通知");
                }
            }, 15_000L);
        } catch (Exception e) {
            pendingProxyForVpn = null;
            pendingVpnProxyKey = null;
            refreshVpnState();
            toast("无法启动代理服务：" + e.getMessage());
        }
    }

    private void stopVpnService() {
        final String stoppingKey = activeVpnProxyKey;
        pendingProxyForVpn = null;
        pendingVpnProxyKey = null;
        activeVpnProxyKey = null;
        if (adapter != null) adapter.setProxyStates(null, null);
        if (tvVpnStatus != null) tvVpnStatus.setVisibility(View.GONE);
        try {
            if (ProxyVpnService.isRunning()) {
                Intent i = new Intent(this, ProxyVpnService.class)
                        .setAction(ProxyVpnService.ACTION_STOP);
                startService(i);
                toast("正在取消该节点的代理…");
                // 兜底：若 1.5 秒后同一节点仍处于运行态，直接销毁服务（onDestroy 会同步关闭 TUN/内核）。
                mainHandler.postDelayed(() -> {
                    if (ProxyVpnService.isRunning()
                            && stoppingKey != null
                            && stoppingKey.equals(ProxyVpnService.activeProxyKey(MainActivity.this))) {
                        stopService(new Intent(MainActivity.this, ProxyVpnService.class));
                        refreshVpnState();
                    }
                }, 1500L);
            } else {
                stopService(new Intent(this, ProxyVpnService.class));
                ProxyVpnService.clearStaleStateIfNotRunning(this);
                refreshVpnState();
                toast("代理已停止");
            }
        } catch (Exception e) {
            stopService(new Intent(this, ProxyVpnService.class));
            refreshVpnState();
            toast("取消代理失败：" + e.getMessage());
        }
    }

    /** 用户返回键退出或划掉任务关闭程序时，停止所有前台服务并撤销 VPN，避免后台残留。 */
    private void stopBackgroundServicesOnExit() {
        Context app = getApplicationContext();
        try {
            if (ProxyVpnService.isRunning()) {
                app.startService(new Intent(app, ProxyVpnService.class)
                        .setAction(ProxyVpnService.ACTION_STOP));
            } else {
                app.stopService(new Intent(app, ProxyVpnService.class));
            }
            ProxyVpnService.clearStaleStateIfNotRunning(app);
        } catch (Exception ignored) {
        }
        try {
            if (SubscriptionService.isRunning()) {
                app.startService(new Intent(app, SubscriptionService.class)
                        .setAction(SubscriptionService.ACTION_STOP));
            } else {
                app.stopService(new Intent(app, SubscriptionService.class));
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_IMPORT_CONFIG) {
            Uri uri = (data == null || resultCode != RESULT_OK) ? null : data.getData();
            if (uri != null) onConfigFilePicked(uri);
            return;
        }
        if (requestCode == REQUEST_BATTERY_OPTIMIZATION) {
            if (resultCode != RESULT_OK && !isIgnoringBatteryOptimizations()) {
                toast("未关闭电池优化，代理仍可使用，但后台长时间运行可能被系统限制");
            }
            Proxy target = pendingProxyForVpn;
            if (target != null) proceedToVpnPermission(target);
            else {
                pendingVpnProxyKey = null;
                refreshVpnState();
            }
            return;
        }
        if (requestCode != REQUEST_VPN_PERMISSION) return;
        Proxy target = pendingProxyForVpn;
        if (resultCode == RESULT_OK && target != null) {
            startVpnServiceForProxy(target);
        } else {
            pendingProxyForVpn = null;
            pendingVpnProxyKey = null;
            refreshVpnState();
            toast("未授予 VPN 权限，无法启用该节点代理");
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_NOTIFICATION_PERMISSION) return;
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            toast("未开启通知权限：代理仍可使用，但状态栏不会显示「已锁定」");
        }
        Proxy target = pendingProxyForVpn;
        if (target != null) {
            requestVpnPermissionAndStart(target);
        } else {
            pendingVpnProxyKey = null;
            refreshVpnState();
        }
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
        if (batchRunning) {
            toast("正在批量测活，请稍候或先停止再单条检测");
            return;
        }
        if (!testingNow.add(p.proxy)) return;
        testResults.put(p.proxy, "检测中…");
        adapter.notifyDataSetChanged();
        final String key = p.proxy;
        netExecutor.execute(() -> {
            ProxyChecker.Result result = ProxyChecker.check(p, SINGLE_TIMEOUT_MS);
            testResults.put(key, result.message);
            testedAt.put(key, System.currentTimeMillis());
            testingNow.remove(key);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (aliveOnly) applyFilters();
                else adapter.notifyDataSetChanged();
                persistHealthCache();
            });
        });
    }

    // ---------- 生命周期 ----------

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (pendingUpdateAfterPermission != null && hasInstallPermission()) {
            AppUpdater.UpdateInfo info = pendingUpdateAfterPermission;
            pendingUpdateAfterPermission = null;
            startDownloadUpdate(info);
        } else if (pendingInstallApk != null && hasInstallPermission()) {
            File apk = pendingInstallApk;
            pendingInstallApk = null;
            launchApkInstaller(apk);
        }
        refreshVpnState();
        consumeVpnErrorIfAny();
        if (dataReady) {
            schedulePeriodicSync();
            maybeAutoSync();
            maybeAutoCheckUpdate();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        mainHandler.removeCallbacks(periodicSyncRunnable);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        boolean exiting = isFinishing();
        if (exiting) {
            stopBackgroundServicesOnExit();
        }
        super.onDestroy();
        if (vpnReceiverRegistered) {
            try {
                unregisterReceiver(vpnStateReceiver);
            } catch (Exception ignored) {
            }
            vpnReceiverRegistered = false;
        }
        if (subscriptionReceiverRegistered) {
            try {
                unregisterReceiver(subscriptionStateReceiver);
            } catch (Exception ignored) {
            }
            subscriptionReceiverRegistered = false;
        }
        dismissDownloadDialog();
        mainHandler.removeCallbacksAndMessages(null);
        ioExecutor.shutdownNow();
        netExecutor.shutdownNow();
        healthExecutor.shutdownNow();
        downloadExecutor.shutdownNow();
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
}
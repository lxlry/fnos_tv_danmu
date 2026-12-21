package com.fntv.app;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.core.content.ContextCompat;
import com.fntv.app.api.FnApiManager;
import com.fntv.app.api.model.*;
import com.fntv.app.util.SimpleImageLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class HomeActivity extends AppCompatActivity {

    private View tabMovies, tabLibrary, tabSettings;
    private TextView tvHomeTitle;
    private View panelMovies, panelLibrary, panelSettings;
    private LinearLayout moviesContainer, libraryContainer;
    private TextView tvMoviesLoading, tvLibraryLoading, tvLibraryEmpty;
    private EditText etSearch;
    private Button btnSearchQr;
    private TextView tvLibraryPageTitle;
    private boolean isSearching = false;
    /** 点开搜索时所在的标签。返回时回到这一页，而不是媒体库。 */
    private int searchEntryTab = -1;
    private TextView tvSettingUsername, tvSettingServer, tvDecoderValue, tvDanmuUrl;
    private Button btnLogout, btnFeedback, btnSwitchAccount;
    private UpdateManager updateManager;
    private RelativeLayout rlDecoderSetting, rlDanmuSetting, rlSeekStep, rlBufferTime;
    private TextView tvSeekStepValue, tvBufferTimeValue;

    private int currentTab = 0;
    private final List<MediaDbItem> mediaLibraries = new ArrayList<>();
    private boolean showingOverview = true;
    /** 正在切栏目或清掉当前页内容。这段时间焦点乱跳不能再触发切页。 */
    private boolean tabSwitching;
    private boolean showingEpisodes = false;
    private boolean loadingPreviews = false;
    private int previewGeneration = 0;
    private boolean overviewLoading = false;
    private boolean homeRefreshRequested = false;
    private androidx.swiperefreshlayout.widget.SwipeRefreshLayout homeSwipeRefresh;
    private androidx.swiperefreshlayout.widget.SwipeRefreshLayout librarySwipeRefresh;
    private boolean pageRefreshRequested = false;
    /** 当前已经画在屏幕上的内容。刷新回来若一致，就不再拆掉重画。 */
    private String shownContinueKey;
    private final Map<String, String> shownPreviewKeys = new HashMap<>();
    private String shownLivePreviewKey;
    private String shownOverviewLibsKey;
    private String shownBrowseKey;
    private String shownLibListKey;
    private String shownLiveGridKey;
    private String shownSearchKey;
    private boolean continueLoading = false;
    private boolean continueRefreshPending = false;
    private int recordWaitTicks = 0;
    private boolean liveLoading = false;

    // 媒体库浏览排序状态
    private String currentBrowseGuid;
    private String currentBrowseTitle;
    private LinearLayout currentBrowseContainer;
    private TextView currentBrowseLoading;
    private int libSortColumnIndex = 0; // 0添加日期 1发行日期 2标题 3评分
    private int libSortOrderIndex = 1;  // 0=升序, 1=降序
    private static final String[] LIB_SORT_LABELS = {"按添加日期", "按发行日期", "按标题", "按评分"};
    private static final String[] LIB_SORT_COLUMNS = {"create_time", "release_date", "sort_title", "vote_average"};

    private FnApiManager apiManager;
    private String baseUrl = "";
    private SharedPreferences prefs;
    private static final String PREF_DECODER = "decoder_mode";

    private long t0;
    private boolean overviewBuilt = false;
    private List<PlayListItem> cachedContinueWatching;
    private final List<PlayListItem> cachedCarousel = new ArrayList<>();
    private boolean carouselLoaded;
    private View heroRoot;
    private HeroPager heroPager;
    private TextView heroMeta;
    private TextView heroTitle;
    private TextView heroOverview;
    private ImageView heroLogo;
    private TextView heroPlay;
    private TextView heroMore;
    private LinearLayout heroDots;
    private View bannerShade;
    private int bannerCanvasColor;
    private int detailCanvasColor;
    private View detailFade;
    private final List<View> detailTinted = new ArrayList<>();
    private final Map<String, String> genreNames = new HashMap<>();
    private boolean genreNamesRequested;
    private final List<ImageView> heroImages = new ArrayList<>();
    private ImageView heroCloneFirst;
    private ImageView heroCloneLast;
    private int heroIndex;
    private String heroBoundStamp;
    private boolean heroHold;
    private boolean heroTouchHold;
    private static final long HERO_INTERVAL_MS = 8000;
    private final Handler heroHandler = new Handler(Looper.getMainLooper());
    private final Runnable heroTick = new Runnable() {
        @Override public void run() { advanceHero(); }
    };
    private List<PlayListItem> cachedLivePreview;
    private int cachedLiveTotal;
    private long backPressedTime = 0;

    private int statusBarHeight() {
        int res = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (res > 0) return getResources().getDimensionPixelSize(res);
        return 0;
    }

    private int appliedTopInset = -1;

    private void liftTopBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        }
        applyTopInset(measureTopInset());
        View root = findViewById(R.id.pageRoot);
        if (root == null) return;
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            int top = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.statusBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout()).top;
            if (top <= 0) top = insets.getSystemWindowInsetTop();
            applyTopInset(Math.max(top, measureTopInset()));
            return insets;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(root);
        root.post(() -> applyTopInset(measureTopInset()));
    }

    /** 状态栏和挖孔里取更大的那个，避免顶栏还被压住一截。 */
    private int measureTopInset() {
        int top = Math.max(statusBarHeight(), dp(28));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            android.view.WindowInsets insets = getWindow().getDecorView().getRootWindowInsets();
            if (insets != null) {
                top = Math.max(top, insets.getSystemWindowInsetTop());
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && insets.getDisplayCutout() != null) {
                    top = Math.max(top, insets.getDisplayCutout().getSafeInsetTop());
                }
            }
        }
        android.graphics.Rect frame = new android.graphics.Rect();
        getWindow().getDecorView().getWindowVisibleDisplayFrame(frame);
        if (frame.top > 0 && frame.top <= dp(96)) top = Math.max(top, frame.top);
        return top;
    }

    private void applyTopInset(int inset) {
        if (inset <= 0 || inset <= appliedTopInset) return;
        appliedTopInset = inset;
        growTopBar(R.id.moviesHeader, 52, inset);
        growTopBar(R.id.tvLibraryPageTitle, 56, inset);
        growTopBar(R.id.settingsHeader, 56, inset);
        growTopBar(R.id.libBrowseBar, 52, inset);
        sizeImmersiveHero();
    }

    private void growTopBar(int id, int baseDp, int inset) {
        View bar = findViewById(id);
        if (bar == null || bar.getLayoutParams() == null) return;
        bar.setPadding(bar.getPaddingLeft(), inset, bar.getPaddingRight(), bar.getPaddingBottom());
        bar.getLayoutParams().height = dp(baseDp) + inset;
    }

    private static String clock(long seconds) {
        if (seconds < 0) seconds = 0;
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        if (hours > 0) {
            return String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, secs);
        }
        return String.format(java.util.Locale.US, "%d:%02d", minutes, secs);
    }

    private int color(int resId) {
        return ContextCompat.getColor(this, resId);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // 横竖屏切换时保存的页面状态
    private String savedBrowseGuid, savedBrowseTitle;
    /** 从某个片库点进在线线路墙时，返回要回到的那一层。 */
    private String onlineLineParentGuid, onlineLineParentTitle;
    private List<PlayListItem> savedBrowseList;
    private PlayListItem savedDetailItem;
    private PlayInfoResponse savedDetailInfo;
    private boolean browseFromLibrary;
    private String savedLiveChannelTitle;
    private boolean showingHistory;
    private int[] savedMoviesPad;
    private View lastContentFocus;
    private boolean homeEntryFocused;
    private boolean initialFocusPlaced;
    private boolean headerFocusedByUser;
    /** 离开首页时，滚动位置落在第几个区块、以及区块顶部之上的偏移。-1 表示不用恢复。 */
    private int pendingHomeAnchor = -1;
    private int pendingHomeAnchorOffset;
    /** 从首页进媒体库时摘下的概览。返回时原样放回，避免重画导致滚动对不上。 */
    private ParkedPage homeOverviewPark;
    private android.view.ViewTreeObserver.OnPreDrawListener homeScrollPin;
    private String lastFocusSectionTag;
    private int lastFocusIndexInSection;
    /** 离开前那一项的 guid，列表重画后仍能对上同一张卡片。 */
    private String lastFocusGuid;
    private boolean holdRememberedFocus;
    /** 继续观看重画时焦点会被拆掉，画完后要回到原来那一张。 */
    private boolean pendingContinueFocusRestore;
    private String pendingContinueFocusGuid;
    private int pendingContinueFocusIndex;
    private Button detailPlayBtn;
    private TextView detailOverview;
    private ViewGroup detailSeasonRow;
    private ViewGroup detailChipRow;
    private ViewGroup detailRangeRow;
    private View detailRangeScroll;
    private TextView detailEpCount;
    private ViewGroup detailEpisodeBox;
    private LinearLayout detailEpisodeHost;
    private TextView detailSeasonLine;
    private ViewGroup detailCastRow;
    private View detailMediaBtn;
    private LinearLayout detailFileSlot;
    private int detailExtrasToken;
    private boolean detailMetaReady;
    private boolean detailMetaLoading;
    private final List<Runnable> detailMetaWaiters = new ArrayList<>();
    private final Map<String, String> iso6391 = new HashMap<>();
    private final Map<String, String> iso6392 = new HashMap<>();
    private final List<AuthDirList.AuthDir> authDirs = new ArrayList<>();
    private boolean showingSeasonEpisodes;
    private PlayListItem detailOpenedSeason;
    private List<PlayListItem> detailSeasons;
    private PlayListItem detailPlayTarget;
    /** 进详情前收起的那一页。返回时原样放回，焦点仍在点开的那一项。 */
    private ParkedPage detailReturn;
    private boolean showingPerson;
    private final List<PersonFrame> personStack = new ArrayList<>();
    private View pendingReturnFocus;
    private String pendingReturnGuid;
    private LinearLayout pendingReturnContainer;
    private int pendingReturnScrollY = -1;
    private boolean suppressBrowseAutoFocus;
    private static final int EPISODE_PAGE = 30;
    /** 进程刚启动，或整个应用退到后台后再回来，才自动检查更新。 */
    private static boolean pendingLaunchCheck = true;

    /** 离开列表进详情时，把这一页的子视图先摘下来。 */
    private static class ParkedPage {
        LinearLayout container;
        final List<View> children = new ArrayList<>();
        int scrollY;
        int tab;
        boolean overview;
        View focus;
        String focusGuid;
        int width;
        ParkedPage under;
    }

    @Override

    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (showingPerson && !personStack.isEmpty()) {
            renderPerson(personStack.get(personStack.size() - 1));
        } else if (savedDetailItem != null) {
            restoreDetailPage();
        } else if (savedBrowseList != null) {
            if (browseFromLibrary) { renderBrowseGrid(savedBrowseList, savedBrowseTitle); } else { renderGridInContainer(savedBrowseList, savedBrowseTitle, moviesContainer); }
        } else if (currentTab == 1 && savedBrowseGuid != null) {
            browseItemsInContainer(savedBrowseGuid, savedBrowseTitle,
                    libraryContainer, tvLibraryLoading);
        } else if (showingHistory) {
            showWatchHistory();
        } else if (currentTab == 0) {
            loadingPreviews = false;
            overviewBuilt = false;
            showOverview();
            loadAllPreviews();
            refreshContinueAfterPlayback();
            loadLiveChannels();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyTopInset(measureTopInset());
    }

    @Override

    protected void onCreate(Bundle savedInstanceState) {
        t0 = System.currentTimeMillis();
        super.onCreate(savedInstanceState);
        SessionGuard.attach(this);
        setContentView(R.layout.activity_home);

        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(color(R.color.bg_dark));
        }

        prefs = getSharedPreferences("fntv_prefs", MODE_PRIVATE);
        apiManager = FnApiManager.getInstance();
        baseUrl = prefs.getString("host", "").replaceAll("/+$", "");
        // 切换账号后单例里可能还是旧服务器/token，一律按 prefs 重新对齐
        if (!baseUrl.isEmpty()) {
            apiManager.updateBaseUrl(baseUrl);
        }
        apiManager.setAccessCode(prefs.getString("access_code", ""));
        String token = prefs.getString("auth_token", "");
        if (token.isEmpty()) apiManager.setToken(null);
        else {
            apiManager.setToken(token);
            SessionGuard.onLogin();
        }
        // 切换服务器时清空观看记录
        String lastHost = prefs.getString("last_host", "");
        if (!lastHost.equals(baseUrl) && !lastHost.isEmpty()) {
            prefs.edit().remove("watch_history").putString("last_host", baseUrl).apply();
        } else if (lastHost.isEmpty() && !baseUrl.isEmpty()) {
            prefs.edit().putString("last_host", baseUrl).apply();
        }
        initViews();
        liftTopBars();
        setupTabs();
        setupSettings();
        setupLogout();
        updateManager.setup();
        setupFeedback();
        setupSearch();
        setupTvFocus();
        applyTvHomeChrome();

        switchTab(0);
        tvMoviesLoading.setVisibility(View.VISIBLE);
        tvMoviesLoading.setText("正在加载媒体库...");
        loadOverview();
    }


    private void initViews() {
        tabMovies = findViewById(R.id.tabMovies);
        tabLibrary = findViewById(R.id.tabLibrary);
        tabSettings = findViewById(R.id.tabSettings);
        panelMovies = findViewById(R.id.panelMovies);
        panelLibrary = findViewById(R.id.panelLibrary);
        panelSettings = findViewById(R.id.panelSettings);
        tvHomeTitle = findViewById(R.id.tvHomeTitle);
        moviesContainer = findViewById(R.id.moviesGridContainer);
        if (moviesContainer != null && moviesContainer.getParent() instanceof HomeScrollView) {
            ((HomeScrollView) moviesContainer.getParent()).setScrollYListener(new HomeScrollView.ScrollYListener() {
                @Override public void onScrollY(int y) { applyHeaderBackdrop(y); }
            });
        }
        if (panelMovies != null) {
            panelMovies.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (heroRoot == null || heroRoot.getLayoutParams() == null) return;
                int height = bannerHeight();
                if (height > 0 && heroRoot.getLayoutParams().height != height) {
                    heroRoot.getLayoutParams().height = height;
                    heroRoot.requestLayout();
                }
            });
        }
        savedMoviesPad = new int[] {
                moviesContainer.getPaddingLeft(),
                moviesContainer.getPaddingTop(),
                moviesContainer.getPaddingRight(),
                moviesContainer.getPaddingBottom()
        };
        libraryContainer = findViewById(R.id.libraryGridContainer);
        etSearch = findViewById(R.id.etSearch);
        btnSearchQr = findViewById(R.id.btnSearchQr);
        tvLibraryPageTitle = findViewById(R.id.tvLibraryPageTitle);
        tvMoviesLoading = findViewById(R.id.tvMoviesLoading);
        tvLibraryLoading = findViewById(R.id.tvLibraryLoading);
        tvLibraryEmpty = findViewById(R.id.tvLibraryEmpty);
        tvSettingUsername = findViewById(R.id.tvSettingUsername);
        tvSettingServer = findViewById(R.id.tvSettingServer);
        tvDecoderValue = findViewById(R.id.tvDecoderValue);
        btnLogout = findViewById(R.id.btnLogout);
        btnSwitchAccount = findViewById(R.id.btnSwitchAccount);
        Button btnCheckUpdate = findViewById(R.id.btnCheckUpdate);
        updateManager = new UpdateManager(this, btnCheckUpdate, BuildConfig.VERSION_CODE);
        btnFeedback = findViewById(R.id.btnFeedback);
        rlDecoderSetting = findViewById(R.id.rlDecoderSetting);
        rlDanmuSetting = findViewById(R.id.rlDanmuSetting);
        rlSeekStep = findViewById(R.id.rlSeekStep);
        tvSeekStepValue = findViewById(R.id.tvSeekStepValue);
        rlBufferTime = findViewById(R.id.rlBufferTime);
        tvBufferTimeValue = findViewById(R.id.tvBufferTimeValue);
        tvDanmuUrl = findViewById(R.id.tvDanmuUrl);
        tvSettingServer.setText(prefs.getString("host", ""));

        androidx.swiperefreshlayout.widget.SwipeRefreshLayout homeSwipe = findViewById(R.id.homeSwipeRefresh);
        if (homeSwipe != null) {
            homeSwipeRefresh = homeSwipe;
            homeSwipe.setColorSchemeColors(color(R.color.text_primary));
            homeSwipe.setProgressBackgroundColorSchemeColor(color(R.color.bg_card));
            homeSwipe.setOnRefreshListener(this::refreshCurrentPage);
            homeSwipe.setProgressViewOffset(false, dp(72), dp(128));
            syncHomeSwipe();
        }
        androidx.swiperefreshlayout.widget.SwipeRefreshLayout librarySwipe = findViewById(R.id.librarySwipeRefresh);
        if (librarySwipe != null) {
            librarySwipeRefresh = librarySwipe;
            librarySwipe.setColorSchemeColors(color(R.color.text_primary));
            librarySwipe.setProgressBackgroundColorSchemeColor(color(R.color.bg_card));
            librarySwipe.setOnRefreshListener(this::refreshCurrentPage);
            syncHomeSwipe();
        }
        View btnLibBack = findViewById(R.id.btnLibBack);
        if (btnLibBack != null) btnLibBack.setOnClickListener(v -> restoreHomeOverview());
        View btnLibBrowseBack = findViewById(R.id.btnLibBrowseBack);
        if (btnLibBrowseBack != null) btnLibBrowseBack.setOnClickListener(v -> loadMediaLibraries());
        View btnLibBrowseSearch = findViewById(R.id.btnLibBrowseSearch);
        if (btnLibBrowseSearch != null) {
            btnLibBrowseSearch.setOnClickListener(v -> {
                if (etSearch != null) {
                    showLibrarySearchBox(true);
                    etSearch.post(this::focusLibrarySearch);
                }
            });
        }
        View btnHomeRefresh = findViewById(R.id.btnHomeRefresh);
        if (btnHomeRefresh != null) {
            btnHomeRefresh.setOnClickListener(v -> refreshCurrentPage());
        }
        View btnHomeHistory = findViewById(R.id.btnHomeHistory);
        if (btnHomeHistory != null) {
            btnHomeHistory.setOnClickListener(v -> openWatchHistory());
        }
        View btnHomeSearch = findViewById(R.id.btnHomeSearch);
        if (btnHomeSearch != null) {
            btnHomeSearch.setOnClickListener(v -> {
                int fromTab = currentTab;
                switchTab(1);
                searchEntryTab = fromTab;
                loadMediaLibraries();
                if (etSearch != null) etSearch.post(this::focusLibrarySearch);
            });
        }

        TextView tvVersion = findViewById(R.id.tvVersionName);
        try {
            tvVersion.setText("FN TV v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        } catch (Exception ignored) {}
    }


    // ======================== Tab ========================

    @Override

    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            pendingLaunchCheck = true;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        SessionGuard.attach(this);
        if (tvSettingUsername != null) refreshAccountSummary();
        if (updateManager != null) updateManager.setInForeground(true);
        if (updateManager != null && pendingLaunchCheck) {
            pendingLaunchCheck = false;
            updateManager.checkOnLaunch();
        } else if (updateManager != null) {
            updateManager.showPendingPrompt();
        }
        syncHeroTimer();
        if (savedDetailItem != null) {
            restoreDetailPage();
        } else if (currentTab == 0 && !mediaLibraries.isEmpty() && overviewBuilt && showingOverview) {
            loadingPreviews = false;
            if (findContinueWatchingBox() == null) {
                showOverview();
                loadAllPreviews();
                loadLiveChannels();
            }
            refreshContinueAfterPlayback();
        } else if (currentTab == 0 && !overviewBuilt && showingOverview && !overviewLoading) {
            loadOverview();
        }
        if (isTelevision() && moviesContainer != null) {
            runBeforeDraw(moviesContainer, this::restoreTvFocusAfterReturn);
        }
    }

    /** 从播放器或其他页面回到首页时，焦点经常先落在刷新上，这里把它放回离开前的那一项。 */
    private void restoreTvFocusAfterReturn() {
        if (!isTelevision() || currentTab != 0 || !showingOverview) return;
        View focused = getCurrentFocus();
        if (isUsableFocus(focused) && isInCurrentPanel(focused) && !isHomeHeader(focused)) return;
        if (headerFocusedByUser && isHomeHeader(focused)) return;
        restoreRememberedContentFocus();
    }

    @Override
    protected void onPause() {
        heroHandler.removeCallbacks(heroTick);
        stopHeroDotFill();
        if (updateManager != null) updateManager.setInForeground(false);
        super.onPause();
    }


    private void setupTabs() {
        tabMovies.setOnClickListener(v -> openTab(0, true));
        tabLibrary.setOnClickListener(v -> openTab(1, true));
        tabSettings.setOnClickListener(v -> openTab(2, true));
        if (!isTelevision()) return;
        View.OnFocusChangeListener onTabFocus = (v, hasFocus) -> {
            if (!hasFocus || tabSwitching) return;
            if (v == tabMovies) openTab(0, false);
            else if (v == tabLibrary) openTab(1, false);
            else if (v == tabSettings) openTab(2, false);
        };
        tabMovies.setOnFocusChangeListener(onTabFocus);
        tabLibrary.setOnFocusChangeListener(onTabFocus);
        tabSettings.setOnFocusChangeListener(onTabFocus);
    }

    /** 底部栏目。电视上焦点移入即切换；已在影视页时再点一次刷新当前页，进了子页再点则回到首页。 */
    private void openTab(int index, boolean fromClick) {
        if (tabSwitching) return;
        if (index == 0 && currentTab == 0 && !showingOverview) {
            if (fromClick) restoreHomeOverview();
            return;
        }
        if (currentTab == index) {
            if (fromClick && index == 0) refreshCurrentPage();
            else if (fromClick && index == 1) loadMediaLibraries();
            return;
        }
        if (fromClick) tickTabSwitch(index);
        switchTab(index);
        if (index == 1) loadMediaLibraries();
    }

    /** 点到底栏另一个栏目时轻震一下。 */
    private void tickTabSwitch(int index) {
        View tab = index == 1 ? tabLibrary : index == 2 ? tabSettings : tabMovies;
        if (tab == null) return;
        int effect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                ? HapticFeedbackConstants.CONTEXT_CLICK
                : HapticFeedbackConstants.KEYBOARD_TAP;
        tab.performHapticFeedback(effect);
    }


    private void switchTab(int index) {
        if (tabSwitching) return;
        tabSwitching = true;
        try {
        int prevTab = currentTab;
        if (prevTab == 0 && index != 0) captureHomeScroll();
        currentTab = index;
        searchEntryTab = -1;
        // 从媒体库切换到其他标签时清除搜索状态
        if (prevTab == 1 && isSearching) clearSearch();
        // 切换标签时清除保存的页面状态，防止横竖屏切回时错误恢复
        savedBrowseList = null; savedBrowseGuid = null;
        tabMovies.setSelected(index == 0);
        tabLibrary.setSelected(index == 1);
        tabSettings.setSelected(index == 2);
        boolean backToHome = index == 0 && prevTab != 0 && !showingOverview;
        setDetailChrome(index == 0 && savedDetailItem != null && !showingOverview && !backToHome);
        View tab = index == 1 ? tabLibrary : index == 2 ? tabSettings : tabMovies;
        if (!isTelevision() && tab != null) tab.requestFocus();
        panelMovies.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        panelLibrary.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        panelSettings.setVisibility(index == 2 ? View.VISIBLE : View.GONE);
        if (backToHome) restoreHomeOverview();
        refreshTabFocusTargets();
        syncHomeSwipe();
        if (isTelevision()) placeTvTabFocus(index);
        applyHomeCanvas();
        } finally {
            tabSwitching = false;
        }
    }

    /** 电视把设置和刷新放在标题栏右侧，不显示底部胶囊。 */
    private void applyTvHomeChrome() {
        if (!isTelevision()) return;
        View tabBar = findViewById(R.id.tabBar);
        if (tabBar != null) tabBar.setVisibility(View.GONE);
        if (savedMoviesPad != null) savedMoviesPad[3] = dp(16);
        if (libraryContainer != null) {
            libraryContainer.setPadding(libraryContainer.getPaddingLeft(),
                    libraryContainer.getPaddingTop(), libraryContainer.getPaddingRight(), dp(16));
        }
        View refresh = findViewById(R.id.btnHomeRefresh);
        if (refresh != null) refresh.setVisibility(View.VISIBLE);
        View settings = findViewById(R.id.btnHomeSettings);
        View search = findViewById(R.id.btnHomeSearch);
        if (settings != null) {
            settings.setVisibility(View.VISIBLE);
            settings.setOnClickListener(v -> openTab(2, true));
        }
        if (search != null && settings != null) {
            RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) search.getLayoutParams();
            lp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT, 0);
            lp.addRule(RelativeLayout.LEFT_OF, R.id.btnHomeSettings);
            lp.rightMargin = dp(8);
            search.setLayoutParams(lp);
        }
        if (tvHomeTitle != null) {
            RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) tvHomeTitle.getLayoutParams();
            lp.rightMargin = dp(196);
            tvHomeTitle.setLayoutParams(lp);
        }
    }

    private void placeTvTabFocus(int index) {
        if (index == 2) {
            View first = btnSwitchAccount != null ? btnSwitchAccount : rlDecoderSetting;
            if (first != null) first.post(() -> {
                if (currentTab == 2 && isUsableFocus(first)) first.requestFocus();
            });
            return;
        }
        if (index != 0) return;
        View settingsBtn = findViewById(R.id.btnHomeSettings);
        if (settingsBtn == null) return;
        settingsBtn.post(() -> {
            if (currentTab != 0 || !showingOverview) return;
            View focused = getCurrentFocus();
            if (isUsableFocus(focused) && isInCurrentPanel(focused) && !isHomeHeader(focused)) return;
            if (headerFocusedByUser && isHomeHeader(focused)) return;
            if (restoreRememberedContentFocus()) return;
            if (isUsableFocus(settingsBtn)) settingsBtn.requestFocus();
        });
    }

    private void refreshTabFocusTargets() {
        if (currentTab == 2) {
            wireSettingsFocus();
        } else if (currentTab == 1) {
            if (savedBrowseGuid != null || isSearching) {
                wireBrowseGrid(libraryContainer);
            } else {
                wireLibraryList();
            }
        } else if (showingOverview) {
            wireOverviewFocus();
        } else if (savedDetailItem != null) {
            wireDetailNav();
        } else if (moviesContainer != null) {
            wireBrowseGrid(moviesContainer);
        }
    }

    /** 手机可下拉刷新当前页。详情页关掉，避免把页面刷走。 */
    private void syncHomeSwipe() {
        boolean phone = !isTelevision();
        boolean movies = phone && currentTab == 0 && savedDetailItem == null
                && (showingOverview || savedBrowseGuid != null || savedLiveChannelTitle != null
                || showingHistory);
        if (homeSwipeRefresh != null) {
            homeSwipeRefresh.setEnabled(movies);
            if (!movies) homeSwipeRefresh.setRefreshing(false);
        }
        boolean library = phone && currentTab == 1 && savedDetailItem == null;
        if (librarySwipeRefresh != null) {
            librarySwipeRefresh.setEnabled(library);
            if (!library) librarySwipeRefresh.setRefreshing(false);
        }
    }

    private void finishHomeSwipe() {
        if (homeSwipeRefresh != null) homeSwipeRefresh.setRefreshing(false);
        if (librarySwipeRefresh != null) librarySwipeRefresh.setRefreshing(false);
        syncHomeSwipe();
    }

    private void markPageRefresh() {
        pageRefreshRequested = true;
    }

    private void noteListRefreshDone(boolean ok) {
        if (!pageRefreshRequested) return;
        pageRefreshRequested = false;
        AppToast.show(this, ok ? "已刷新" : "刷新失败");
        finishHomeSwipe();
    }

    /** 人已经离开这一页时，收起刷新，不再改当前画面。 */
    private void abandonPageRefresh() {
        if (!pageRefreshRequested) return;
        pageRefreshRequested = false;
        finishHomeSwipe();
    }

    /** 刷新当前这一页：首页、某个媒体库，或直播列表。 */
    private void refreshCurrentPage() {
        if (apiManager.getApi() == null || savedDetailItem != null) {
            finishHomeSwipe();
            return;
        }
        if (currentTab == 1) {
            if (isSearching && etSearch != null && etSearch.getText().length() > 0) {
                markPageRefresh();
                performSearch(etSearch.getText().toString().trim());
                return;
            }
            if (savedBrowseGuid != null) {
                markPageRefresh();
                reFetchLibraryItems();
                return;
            }
            markPageRefresh();
            loadMediaLibraries();
            return;
        }
        if (!showingOverview && savedBrowseGuid != null) {
            markPageRefresh();
            reFetchLibraryItems();
            return;
        }
        if (!showingOverview && savedLiveChannelTitle != null) {
            markPageRefresh();
            browseLiveChannels();
            return;
        }
        if (showingHistory) {
            markPageRefresh();
            showWatchHistory();
            return;
        }
        refreshHome();
    }

    /** 重新拉取首页：继续观看、媒体库和各库预览。 */
    private void refreshHome() {
        if (apiManager.getApi() == null || overviewLoading) {
            finishHomeSwipe();
            return;
        }
        homeRefreshRequested = true;
        loadingPreviews = false;
        savedDetailItem = null;
        savedDetailInfo = null;
        showingEpisodes = false;
        showingSeasonEpisodes = false;
        loadOverview();
    }

    /** 回到影视首页概览（保留已加载的媒体库，并恢复继续观看） */
    private void restoreHomeOverview() {
        detailReturn = null;
        pendingReturnFocus = null;
        pendingReturnGuid = null;
        pendingReturnContainer = null;
        savedDetailItem = null;
        savedDetailInfo = null;
        showingEpisodes = false;
        showingSeasonEpisodes = false;
        detailOpenedSeason = null;
        detailSeasons = null;
        if (mediaLibraries.isEmpty()) {
            homeOverviewPark = null;
            loadOverview();
            return;
        }
        if (reattachHomeOverview()) {
            loadAllPreviews();
            refreshContinueAfterPlayback();
            loadLiveChannels();
            applyMoviesChrome();
            syncHeroTimer();
            return;
        }
        loadingPreviews = false;
        showOverview();
        loadAllPreviews();
        refreshContinueAfterPlayback();
        loadLiveChannels();
    }


    // ==================== 影视概览 ====================


    private void loadOverview() {
        if (overviewLoading) return;
        if (apiManager.getApi() == null) return;
        overviewLoading = true;
        final boolean quiet = homeRefreshRequested && overviewBuilt && showingOverview
                && moviesContainer != null && moviesContainer.getChildCount() > 0;
        Log.d("Overview", "loadOverview start  t=" + (System.currentTimeMillis() - t0) + "ms");
        showingOverview = true;
        loadingPreviews = false;
        if (!quiet) {
            overviewBuilt = false;
            tvMoviesLoading.setVisibility(View.VISIBLE);
        }
        // 不依赖媒体库名单，和名单并行请求，回来时能直接画上
        loadContinueWatching();
        loadLiveChannels();
        loadCarousel();

        final int[] retryCount = {1};
        apiManager.getApi().getMediaDbList().enqueue(new Callback<ApiResponse<List<MediaDbItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<MediaDbItem>>> call,
                                   Response<ApiResponse<List<MediaDbItem>>> response) {
                String bodyStr = response.body() != null ? "code=" + response.body().code + " msg=" + response.body().msg + " data=" + (response.body().data != null ? response.body().data.size() + "条" : "null") : "nullBody";
                Log.d("Overview", "getMediaDbList resp code=" + response.code() + " " + bodyStr + " t=" + (System.currentTimeMillis() - t0) + "ms");
                if (response.body() != null && response.body().code != 0) {
                    try { Log.w("Overview", "错误响应: " + new com.google.gson.Gson().toJson(response.body())); } catch (Exception ignored) {}
                }
                Integer apiCode = response.body() != null ? response.body().code : null;
                if (SessionGuard.isAuthFailure(response.code(), apiCode) && retryCount[0] > 0) {
                    retryCount[0]--;
                    Log.d("Overview", "Auth Failed，重试中...");
                    call.clone().enqueue(this);
                    return;
                }
                overviewLoading = false;
                if (SessionGuard.isAuthFailure(response.code(), apiCode)) {
                    tvMoviesLoading.setVisibility(View.GONE);
                    finishHomeSwipe();
                    SessionGuard.expire();
                    return;
                }
                if (response.isSuccessful() && response.body() != null && response.body().code == 0
                        && response.body().data != null && !response.body().data.isEmpty()) {
                    if (savedDetailItem != null || !showingOverview) {
                        if (homeRefreshRequested) {
                            homeRefreshRequested = false;
                            finishHomeSwipe();
                        }
                        return;
                    }
                    List<MediaDbItem> next = new ArrayList<>(response.body().data);
                    String stamp = libsStamp(next);
                    boolean same = quiet && stamp.equals(shownOverviewLibsKey);
                    mediaLibraries.clear();
                    mediaLibraries.addAll(next);
                    Log.d("Overview", "loaded " + mediaLibraries.size() + " libraries");
                    if (!same) {
                        shownOverviewLibsKey = stamp;
                        showOverview();
                    }
                    loadAllPreviews();
                    if (homeRefreshRequested) {
                        homeRefreshRequested = false;
                        AppToast.show(HomeActivity.this, "已刷新");
                    }
                    finishHomeSwipe();
                } else {
                    tvMoviesLoading.setVisibility(View.GONE);
                    if (homeRefreshRequested) {
                        homeRefreshRequested = false;
                        AppToast.show(HomeActivity.this, "刷新失败");
                    }
                    finishHomeSwipe();
                }
            }
            @Override
            public void onFailure(Call<ApiResponse<List<MediaDbItem>>> call, Throwable t) {
                overviewLoading = false;
                tvMoviesLoading.setVisibility(View.GONE);
                if (homeRefreshRequested) {
                    homeRefreshRequested = false;
                    AppToast.show(HomeActivity.this, "刷新失败");
                }
                finishHomeSwipe();
                Log.e("Overview", "getMediaDbList onFailure: " + t.getMessage() + " t=" + (System.currentTimeMillis() - t0) + "ms");
            }
        });
    }

    /** 构建概览 */

    private void showOverview() {
        tvMoviesLoading.setVisibility(View.GONE);
        savedDetailItem = null; savedDetailInfo = null; savedBrowseList = null; savedBrowseGuid = null;
        setDetailChrome(false);
        clearLibraryBrowseHeader();
        savedLiveChannelTitle = null;
        showingHistory = false;
        showingEpisodes = false;
        parkFocusOutside(moviesContainer);
        homeOverviewPark = null;
        moviesContainer.removeAllViews();
        shownContinueKey = null;
        shownPreviewKeys.clear();
        shownLivePreviewKey = null;
        shownOverviewLibsKey = libsStamp(mediaLibraries);
        showingOverview = true;
        overviewBuilt = true;
        homeEntryFocused = false;
        initialFocusPlaced = false;
        headerFocusedByUser = false;
        pendingContinueFocusRestore = false;
        pendingContinueFocusGuid = null;
        holdRememberedFocus = false;
        detailPlayBtn = null;
        detailOverview = null;
        detailSeasonRow = null;
        detailChipRow = null;
        detailRangeRow = null;
        detailRangeScroll = null;
        detailEpCount = null;
        detailEpisodeBox = null;
        detailEpisodeHost = null;
        detailCastRow = null;
        detailMediaBtn = null;
        detailFileSlot = null;
        detailExtrasToken++;
        showingPerson = false;
        personStack.clear();

        LinearLayout continueWatchingBox = new LinearLayout(this);
        continueWatchingBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        continueWatchingBox.setOrientation(LinearLayout.VERTICAL);
        continueWatchingBox.setTag("continue_watching");
        moviesContainer.addView(buildHomeHero());
        moviesContainer.addView(continueWatchingBox);
        if (cachedContinueWatching != null && !cachedContinueWatching.isEmpty()) {
            addContinueWatchingApi(continueWatchingBox, cachedContinueWatching, 0);
        }
        LinearLayout libRowBox = new LinearLayout(this);
        libRowBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        libRowBox.setOrientation(LinearLayout.VERTICAL);
        libRowBox.setTag("lib_shortcuts");
        libRowBox.addView(makeLibShortcutRow(isTelevision()));
        moviesContainer.addView(libRowBox);
        ensureGenreNames();

        for (MediaDbItem lib : mediaLibraries) {
            LinearLayout headerRow = makeLibHeader(lib.guid, lib.title, 0);
            moviesContainer.addView(headerRow);
            LinearLayout previewBox = new LinearLayout(this);
            previewBox.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            previewBox.setOrientation(LinearLayout.VERTICAL);
            previewBox.setTag("preview_" + lib.guid);
            TextView previewLoading = new TextView(this);
            previewLoading.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            previewLoading.setPadding(dp(8), dp(4), dp(8), dp(8));
            previewLoading.setText("加载中...");
            previewLoading.setTextColor(color(R.color.text_hint));
            previewLoading.setTextSize(13);
            previewBox.addView(previewLoading);
            moviesContainer.addView(previewBox);
            moviesContainer.addView(makeSpacer(dp(8)));
        }

        if (pendingHomeAnchor >= 0) {
            initialFocusPlaced = true;
            homeEntryFocused = true;
        }
        if (moviesContainer.getChildCount() == 0) {
            TextView e = new TextView(this);
            e.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 120));
            e.setGravity(Gravity.CENTER);
            e.setText("暂无影视内容");
            e.setTextColor(color(R.color.text_hint));
            e.setTextSize(14);
            moviesContainer.addView(e);
        }
        if (cachedLivePreview != null && !cachedLivePreview.isEmpty()) {
            fillLiveChannelPreview(cachedLivePreview, cachedLiveTotal);
        }
        syncHomeSwipe();
        wireOverviewFocus();
        applyMoviesChrome();
        if (!cachedCarousel.isEmpty()) bindHeroContent();
        syncHeroTimer();
        applyPendingHomeScroll();
        ScrollView overviewScroller = moviesScroller();
        if (overviewScroller != null && pendingHomeAnchor < 0) {
            overviewScroller.post(() -> overviewScroller.scrollTo(0, 0));
        }
    }

    /** 加载各媒体库预览 */

    private void loadAllPreviews() {
        if (loadingPreviews) return;
        loadingPreviews = true;
        final int generation = ++previewGeneration;
        for (final MediaDbItem lib : mediaLibraries) {
            final String guid = lib.guid;
            apiManager.getApi().getItemList(ItemListRequest.browseLibrary(guid))
                .enqueue(new Callback<ApiResponse<ItemListResponse>>() {
                @Override
                public void onResponse(Call<ApiResponse<ItemListResponse>> call,
                                       Response<ApiResponse<ItemListResponse>> response) {
                    if (generation != previewGeneration || !showingOverview) return;
                    if (!response.isSuccessful() || response.body() == null || response.body().code != 0
                            || response.body().data == null || response.body().data.list == null
                            || response.body().data.list.isEmpty()) {
                        clearPreview(guid);
                        return;
                    }
                    // 取前6个填到预览容器
                    List<PlayListItem> items = response.body().data.list;
                    if (items.size() > 20) items = items.subList(0, 20);
                    fillLibShortcutFallback(guid, items.get(0));
                    fillPreview(guid, items);
                    applyPendingHomeScroll();
                }
                @Override public void onFailure(Call<ApiResponse<ItemListResponse>> call, Throwable t) {
                    if (generation != previewGeneration || !showingOverview) return;
                    clearPreview(guid);
                }
            });
        }
    }

    /** 没有片子时收起这一栏。留下视图，下次有内容再展开，不用整页重画。 */
    private void clearPreview(String libGuid) {
        if (moviesContainer == null || !setPreviewBlockVisible(libGuid, false)) return;
        shownPreviewKeys.remove(libGuid);
        for (int i = 0; i < moviesContainer.getChildCount(); i++) {
            View v = moviesContainer.getChildAt(i);
            if (v instanceof LinearLayout && ("preview_" + libGuid).equals(v.getTag())) {
                ((LinearLayout) v).removeAllViews();
                break;
            }
        }
        if (showingOverview) wireOverviewFocus();
        applyPendingHomeScroll();
    }

    /** 预览、它上面的标题、下面的间隔一起显示或收起。已经是这个状态就返回 false。 */
    private boolean setPreviewBlockVisible(String libGuid, boolean visible) {
        int vis = visible ? View.VISIBLE : View.GONE;
        for (int i = 0; i < moviesContainer.getChildCount(); i++) {
            View v = moviesContainer.getChildAt(i);
            if (!(v instanceof LinearLayout) || !("preview_" + libGuid).equals(v.getTag())) continue;
            if (v.getVisibility() == vis) return false;
            if (i > 0 && "lib_header".equals(moviesContainer.getChildAt(i - 1).getTag())) {
                moviesContainer.getChildAt(i - 1).setVisibility(vis);
            }
            v.setVisibility(vis);
            if (i + 1 < moviesContainer.getChildCount()) {
                View next = moviesContainer.getChildAt(i + 1);
                if (next.getTag() == null && !(next instanceof LinearLayout)) next.setVisibility(vis);
            }
            return true;
        }
        return false;
    }

    /** 填充预览卡片。和屏幕上一致就不动，避免海报重新加载时闪一下。 */

    private void fillPreview(String libGuid, List<PlayListItem> items) {
        for (int i = 0; i < moviesContainer.getChildCount(); i++) {
            View v = moviesContainer.getChildAt(i);
            if (v instanceof LinearLayout && ("preview_" + libGuid).equals(v.getTag())) {
                LinearLayout box = (LinearLayout) v;
                String stamp = listStamp(items);
                if (stamp.equals(shownPreviewKeys.get(libGuid)) && box.getChildCount() > 0
                        && box.getVisibility() == View.VISIBLE) break;
                shownPreviewKeys.put(libGuid, stamp);
                setPreviewBlockVisible(libGuid, true);
                box.removeAllViews();
                populateGrid(box, items);
                wireOverviewFocus();
                if (pendingReturnGuid != null) box.post(this::applyReturnFocus);
                break;
            }
        }
    }

    /** 媒体库标题。高亮只包住名字，点击进入该库。 */

    private LinearLayout makeLibHeader(String libGuid, String libTitle, int count) {
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams headerLp = (LinearLayout.LayoutParams) headerRow.getLayoutParams();
        headerLp.topMargin = dp(10);
        headerLp.bottomMargin = dp(2);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setMinimumHeight(dp(40));
        headerRow.setId(View.generateViewId());
        headerRow.setTag("lib_header");
        headerRow.setFocusable(true);
        headerRow.setBackgroundResource(R.drawable.bg_text_action);
        headerRow.setOnClickListener(v -> browseItems(libGuid, libTitle));

        TextView header = new TextView(this);
        header.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        header.setText(libTitle);
        header.setTextColor(color(R.color.text_primary));
        header.setTextSize(16);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        headerRow.addView(header);

        ImageView arrow = new ImageView(this);
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        arrowLp.leftMargin = dp(1);
        arrow.setLayoutParams(arrowLp);
        arrow.setImageResource(R.drawable.ic_chevron_right_bold);
        arrow.setColorFilter(color(R.color.text_primary));
        headerRow.addView(arrow);
        headerRow.setOnFocusChangeListener((v, hasFocus) -> {
            int c = hasFocus ? color(R.color.border_focused) : color(R.color.text_primary);
            header.setTextColor(c);
            arrow.setColorFilter(c);
        });
        return headerRow;
    }

    private HorizontalScrollView makeHsv() {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hsv.setHorizontalScrollBarEnabled(false);
        TvFocus.asScroller(hsv);
        return hsv;
    }

    private HorizontalScrollView makeLibShortcutRow(boolean wide) {
        HorizontalScrollView hsv = makeHsv();
        hsv.setPadding(0, dp(4), 0, dp(8));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(4), 0, dp(4), 0);

        int cardW = wide ? dp(210) : dp(168);
        int cardH = wide ? dp(118) : dp(104);
        for (int i = 0; i < mediaLibraries.size(); i++) {
            MediaDbItem lib = mediaLibraries.get(i);
            View tile = makeLibShortcutCard(lib);
            tile.setId(View.generateViewId());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, cardH);
            lp.setMargins(dp(6), 0, dp(6), 0);
            tile.setLayoutParams(lp);
            row.addView(tile);
        }
        hsv.addView(row);
        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(hsv, 0));
        return hsv;
    }

    private View makeLibShortcutCard(MediaDbItem lib) {
        FrameLayout tile = new FrameLayout(this);
        tile.setBackgroundResource(R.drawable.bg_lib_tile);
        tile.setPadding(dp(3), dp(3), dp(3), dp(3));
        tile.setFocusable(true);
        tile.setTag("lib_tile_" + lib.guid);
        tile.setOnClickListener(v -> browseItems(lib.guid, lib.title));

        RoundedImageView img = new RoundedImageView(this);
        img.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        img.setCornerRadius(14);
        img.setBackgroundColor(color(R.color.bg_poster));
        String poster = makePosterUrl(lib.getFirstPoster());
        if (poster != null) loadLibCover(img, poster);
        tile.addView(img);

        View scrim = new View(this);
        FrameLayout.LayoutParams scrimLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        scrimLp.gravity = Gravity.BOTTOM;
        scrim.setLayoutParams(scrimLp);
        scrim.setBackgroundResource(R.drawable.bg_scrim);
        tile.addView(scrim);

        String category = lib.category == null ? "" : lib.category.trim();
        boolean hasCategory = !category.isEmpty();
        TextView name = new TextView(this);
        FrameLayout.LayoutParams nameLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.gravity = Gravity.BOTTOM;
        nameLp.setMargins(dp(10), 0, dp(10), hasCategory ? dp(22) : dp(8));
        name.setLayoutParams(nameLp);
        name.setText(lib.title != null ? lib.title : "");
        name.setTextColor(color(R.color.text_white));
        name.setTextSize(14);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(name);
        if (hasCategory) {
            TextView cat = new TextView(this);
            FrameLayout.LayoutParams catLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            catLp.gravity = Gravity.BOTTOM;
            catLp.setMargins(dp(10), 0, dp(10), dp(6));
            cat.setLayoutParams(catLp);
            cat.setText(category.toUpperCase(java.util.Locale.US));
            cat.setTextColor(0x8CFFFFFF);
            cat.setTextSize(10);
            cat.setSingleLine(true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) cat.setLetterSpacing(0.12f);
            tile.addView(cat);
        }
        return tile;
    }

    /** 媒体库没设封面时，用该库第一条片子的图。已有封面则不动。 */
    private void fillLibShortcutFallback(String libGuid, PlayListItem first) {
        if (libGuid == null || first == null || moviesContainer == null) return;
        for (MediaDbItem lib : mediaLibraries) {
            if (libGuid.equals(lib.guid) && lib.getFirstPoster() != null) return;
        }
        String url = makeImageUrl(first.backdropPath(), 640);
        if (url == null) return;
        View tile = findViewWithTagDeep(moviesContainer, "lib_tile_" + libGuid);
        if (!(tile instanceof ViewGroup) || ((ViewGroup) tile).getChildCount() == 0) return;
        View img = ((ViewGroup) tile).getChildAt(0);
        if (!(img instanceof ImageView)) return;
        Object tag = img.getTag();
        if (tag instanceof String && ((String) tag).startsWith("http")) return;
        loadLibCover((ImageView) img, url);
    }

    private void loadLibCover(ImageView img, String url) {
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        img.setTag(url);
        SimpleImageLoader.load(url, img, apiManager.getClient(), () -> fitLibCoverTile(img));
    }

    /** 卡片高度不变，宽度跟着图片比例走，整张图都留在卡片里。 */
    private void fitLibCoverTile(ImageView img) {
        if (!(img.getParent() instanceof View)) return;
        View tile = (View) img.getParent();
        if (!(tile.getLayoutParams() instanceof LinearLayout.LayoutParams)) return;
        android.graphics.drawable.Drawable drawable = img.getDrawable();
        int imageW = drawable == null ? 0 : drawable.getIntrinsicWidth();
        int imageH = drawable == null ? 0 : drawable.getIntrinsicHeight();
        if (imageW <= 0 || imageH <= 0) return;
        int innerH = tile.getLayoutParams().height - tile.getPaddingTop() - tile.getPaddingBottom();
        if (innerH <= 0) return;
        int width = Math.round(innerH * (imageW / (float) imageH))
                + tile.getPaddingLeft() + tile.getPaddingRight();
        width = Math.max(dp(96), Math.min(dp(280), width));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) tile.getLayoutParams();
        if (lp.width == width) return;
        lp.width = width;
        tile.requestLayout();
    }

    private View findViewWithTagDeep(ViewGroup root, Object tag) {
        if (tag.equals(root.getTag())) return root;
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            if (tag.equals(c.getTag())) return c;
            if (c instanceof ViewGroup) {
                View found = findViewWithTagDeep((ViewGroup) c, tag);
                if (found != null) return found;
            }
        }
        return null;
    }


    /** 三端 banner 都贴到屏幕上沿，高度约半屏。 */
    private boolean useImmersiveHero() {
        return true;
    }

    /** 顶栏以下放一张 16:9。整块下移一截，图片再向上伸出同样的距离盖住顶栏。 */
    private int bannerHeight() {
        int space = panelMovies != null && panelMovies.getHeight() > 0
                ? panelMovies.getHeight()
                : getResources().getDisplayMetrics().heightPixels;
        int width = getResources().getDisplayMetrics().widthPixels;
        if (savedMoviesPad != null) width -= savedMoviesPad[0] + savedMoviesPad[2];
        int image = Math.round(Math.max(width, 0) * 9f / 16f);
        int height = topBarHeight() + image;
        int cap = Math.round(space * 0.72f);
        if (cap > 0 && height > cap) height = cap;
        return Math.max(topBarHeight() + dp(120), height);
    }

    private int topBarHeight() {
        View header = findViewById(R.id.moviesHeader);
        if (header != null && header.getHeight() > 0) return header.getHeight();
        return dp(52) + statusBarHeight();
    }

    private void applyMoviesChrome() {
        if (moviesContainer == null || savedMoviesPad == null) return;
        View header = findViewById(R.id.moviesHeader);
        boolean headerShown = header != null && header.getVisibility() == View.VISIBLE;
        boolean bleed = headerShown && showingOverview && currentTab == 0;
        if (!headerShown) {
            moviesContainer.setPadding(0, 0, 0, savedMoviesPad[3]);
        } else if (bleed) {
            moviesContainer.setPadding(savedMoviesPad[0], 0, savedMoviesPad[2], savedMoviesPad[3]);
            sizeImmersiveHero();
        } else {
            moviesContainer.setPadding(savedMoviesPad[0], topBarHeight(),
                    savedMoviesPad[2], savedMoviesPad[3]);
        }
        ScrollView scroller = moviesScroller();
        applyHeaderBackdrop(scroller == null ? 0 : scroller.getScrollY());
        applyHomeCanvas();
    }

    /** banner 在顶栏后面时顶栏透明；滚到列表后用当前 banner 色垫底。 */
    private void applyHeaderBackdrop(int scrollY) {
        View header = findViewById(R.id.moviesHeader);
        if (header == null || header.getVisibility() != View.VISIBLE) return;
        boolean clear = showingOverview && currentTab == 0;
        if (clear) {
            int span = heroRoot != null && heroRoot.getHeight() > 0
                    ? heroRoot.getHeight() - dp(72) : dp(48);
            clear = scrollY < Math.max(dp(48), span);
        }
        int solid = homeCanvasColor();
        header.setBackgroundColor(clear ? Color.TRANSPARENT : solid);
        if (tvHomeTitle != null) {
            if (clear) tvHomeTitle.setShadowLayer(dp(4), 0, dp(1), 0xCC000000);
            else tvHomeTitle.setShadowLayer(0, 0, 0, 0);
        }
    }

    private void sizeImmersiveHero() {
        if (heroRoot == null || panelMovies == null) return;
        panelMovies.post(() -> {
            if (heroRoot == null) return;
            int height = bannerHeight();
            if (height <= 0 || heroRoot.getLayoutParams() == null) return;
            if (heroRoot.getLayoutParams().height != height) {
                heroRoot.getLayoutParams().height = height;
                heroRoot.requestLayout();
            }
            placeHeroImage(height);
        });
    }

    /** 整块下移的距离。图片用同样的距离向上伸出，继续观看和我的媒体留在下移后的位置。 */
    private int heroBleed() {
        return dp(56);
    }

    private void placeHeroImage(int heroHeight) {
        if (heroPager == null || !(heroPager.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams pagerLp = (FrameLayout.LayoutParams) heroPager.getLayoutParams();
        int bleed = heroBleed();
        int imageHeight = Math.max(heroHeight, 0) + bleed;
        if (pagerLp.topMargin == -bleed && pagerLp.height == imageHeight) return;
        pagerLp.topMargin = -bleed;
        pagerLp.height = imageHeight;
        heroPager.requestLayout();
    }

    private int homeCanvasColor() {
        if (savedDetailItem != null && detailCanvasColor != 0) return detailCanvasColor;
        if (currentTab == 0 && showingOverview && savedDetailItem == null && bannerCanvasColor != 0) {
            return bannerCanvasColor;
        }
        return color(R.color.bg_dark);
    }

    private void applyHomeCanvas() {
        View root = findViewById(R.id.pageRoot);
        if (root != null) root.setBackgroundColor(homeCanvasColor());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            int nav = savedDetailItem != null && detailCanvasColor != 0
                    ? detailCanvasColor : color(R.color.bg_dark);
            getWindow().setNavigationBarColor(nav);
        }
        paintBannerShade();
    }

    /** 详情页用背景图取样色铺满下半页，并让海报底部渐变接到这个颜色。 */
    private void beginDetailCanvas(View fade) {
        detailCanvasColor = 0;
        detailFade = fade;
        detailTinted.clear();
        applyHomeCanvas();
    }

    private void trackDetailSurface(View surface) {
        if (surface == null) return;
        detailTinted.add(surface);
        surface.setBackgroundColor(detailCanvasColor != 0 ? detailCanvasColor : color(R.color.bg_dark));
    }

    private void paintDetailCanvas() {
        int color = detailCanvasColor != 0 ? detailCanvasColor : color(R.color.bg_dark);
        if (detailFade != null) {
            detailFade.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00000000, withAlpha(color, 0x99), color}));
        }
        for (View surface : detailTinted) {
            if (surface != null) surface.setBackgroundColor(color);
        }
        applyHomeCanvas();
    }

    private void loadDetailBackdrop(ImageView image, String url) {
        if (image == null || url == null) return;
        SimpleImageLoader.load(url, image, apiManager.getClient(), () -> {
            if (savedDetailItem == null || !(image.getDrawable() instanceof BitmapDrawable)) return;
            Bitmap bitmap = ((BitmapDrawable) image.getDrawable()).getBitmap();
            if (bitmap == null || bitmap.isRecycled()) return;
            detailCanvasColor = sampleBannerColor(bitmap);
            paintDetailCanvas();
        });
    }

    private void paintBannerShade() {
        if (bannerShade == null) return;
        int page = homeCanvasColor();
        bannerShade.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{page, withAlpha(page, 0xCC), 0x00000000}));
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    private void publishBannerCanvas(int sampled) {
        bannerCanvasColor = sampled;
        applyHomeCanvas();
        ScrollView scroller = moviesScroller();
        applyHeaderBackdrop(scroller == null ? 0 : scroller.getScrollY());
    }

    /** 取画面靠下一段的平均色，再压暗，保证白字能读。 */
    private int sampleBannerColor(Bitmap bitmap) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        if (w <= 0 || h <= 0) return color(R.color.bg_dark);
        int y0 = (int) (h * 0.72f);
        int step = Math.max(1, Math.min(w, h) / 32);
        long r = 0;
        long g = 0;
        long b = 0;
        long n = 0;
        for (int y = y0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int pixel = bitmap.getPixel(x, y);
                r += Color.red(pixel);
                g += Color.green(pixel);
                b += Color.blue(pixel);
                n++;
            }
        }
        if (n == 0) return color(R.color.bg_dark);
        int rr = (int) (r / n);
        int gg = (int) (g / n);
        int bb = (int) (b / n);
        double lum = 0.2126 * rr + 0.7152 * gg + 0.0722 * bb;
        float damp = lum > 140 ? 0.42f : 0.72f;
        return Color.rgb(Math.round(rr * damp), Math.round(gg * damp), Math.round(bb * damp));
    }

    private void sampleCurrentBanner() {
        if (heroIndex < 0 || heroIndex >= heroImages.size()) return;
        ImageView image = heroImages.get(heroIndex);
        if (image == null || !(image.getDrawable() instanceof BitmapDrawable)) return;
        Bitmap bitmap = ((BitmapDrawable) image.getDrawable()).getBitmap();
        if (bitmap == null || bitmap.isRecycled()) return;
        publishBannerCanvas(sampleBannerColor(bitmap));
    }

    /** 这次进程里抽定的 8 部。刷新不重抽，进程被杀掉或切换账号后才清空。 */
    private static List<PlayListItem> sessionCarousel;
    private static boolean sessionCarouselLoading;
    private static int sessionCarouselEpoch;

    public static void clearSessionCarousel() {
        sessionCarouselEpoch++;
        sessionCarousel = null;
        sessionCarouselLoading = false;
    }

    private void loadCarousel() {
        if (apiManager.getApi() == null) return;
        if (sessionCarousel != null) {
            showCarousel(sessionCarousel, false);
            return;
        }
        if (sessionCarouselLoading) return;
        sessionCarouselLoading = true;
        final int epoch = sessionCarouselEpoch;
        apiManager.getApi().getItemList(ItemListRequest.carouselSample(1, 1))
                .enqueue(new Callback<ApiResponse<ItemListResponse>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<ItemListResponse>> call,
                                           Response<ApiResponse<ItemListResponse>> response) {
                        if (epoch != sessionCarouselEpoch) return;
                        int total = 0;
                        if (response.isSuccessful() && response.body() != null && response.body().code == 0
                                && response.body().data != null) {
                            total = response.body().data.total;
                            if (total <= 0 && response.body().data.list != null) {
                                total = response.body().data.list.size();
                            }
                        }
                        if (total <= 0) {
                            finishSessionCarousel(new ArrayList<PlayListItem>());
                            return;
                        }
                        if (total <= 8) {
                            fetchCarouselPage(epoch, 1, total);
                            return;
                        }
                        fetchCarouselPages(epoch, pickCarouselPages(total, 8));
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<ItemListResponse>> call, Throwable t) {
                        if (epoch != sessionCarouselEpoch) return;
                        sessionCarouselLoading = false;
                        carouselLoaded = true;
                        if (cachedCarousel.isEmpty() && heroRoot != null) {
                            heroRoot.setVisibility(View.GONE);
                        }
                    }
                });
    }

    private int[] pickCarouselPages(int total, int count) {
        java.util.LinkedHashSet<Integer> chosen = new java.util.LinkedHashSet<>();
        java.util.Random random = new java.util.Random();
        while (chosen.size() < count) chosen.add(1 + random.nextInt(total));
        int[] pages = new int[count];
        int i = 0;
        for (int page : chosen) pages[i++] = page;
        return pages;
    }

    private void fetchCarouselPage(final int epoch, int page, int pageSize) {
        apiManager.getApi().getItemList(ItemListRequest.carouselSample(page, pageSize))
                .enqueue(new Callback<ApiResponse<ItemListResponse>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<ItemListResponse>> call,
                                           Response<ApiResponse<ItemListResponse>> response) {
                        if (epoch != sessionCarouselEpoch) return;
                        finishSessionCarousel(takeCarouselItems(response, 8));
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<ItemListResponse>> call, Throwable t) {
                        if (epoch != sessionCarouselEpoch) return;
                        sessionCarouselLoading = false;
                        carouselLoaded = true;
                    }
                });
    }

    private void fetchCarouselPages(final int epoch, int[] pages) {
        final List<PlayListItem> gathered = new ArrayList<>();
        final int[] left = {pages.length};
        for (int page : pages) {
            apiManager.getApi().getItemList(ItemListRequest.carouselSample(page, 1))
                    .enqueue(new Callback<ApiResponse<ItemListResponse>>() {
                        @Override
                        public void onResponse(Call<ApiResponse<ItemListResponse>> call,
                                               Response<ApiResponse<ItemListResponse>> response) {
                            if (epoch != sessionCarouselEpoch) return;
                            for (PlayListItem item : takeCarouselItems(response, 1)) {
                                if (!carouselContains(gathered, item.guid)) gathered.add(item);
                            }
                            if (--left[0] == 0) finishSessionCarousel(gathered);
                        }

                        @Override
                        public void onFailure(Call<ApiResponse<ItemListResponse>> call, Throwable t) {
                            if (epoch != sessionCarouselEpoch) return;
                            if (--left[0] == 0) {
                                if (gathered.isEmpty()) {
                                    sessionCarouselLoading = false;
                                    carouselLoaded = true;
                                } else {
                                    finishSessionCarousel(gathered);
                                }
                            }
                        }
                    });
        }
    }

    private List<PlayListItem> takeCarouselItems(Response<ApiResponse<ItemListResponse>> response, int limit) {
        List<PlayListItem> next = new ArrayList<>();
        if (response == null || !response.isSuccessful() || response.body() == null
                || response.body().code != 0 || response.body().data == null
                || response.body().data.list == null) {
            return next;
        }
        for (PlayListItem item : response.body().data.list) {
            if (item == null || item.guid == null || item.guid.isEmpty()) continue;
            if (item.title == null || item.title.isEmpty()) continue;
            if (!"Movie".equals(item.type) && !"TV".equals(item.type)) continue;
            next.add(item);
            if (next.size() >= limit) break;
        }
        return next;
    }

    private boolean carouselContains(List<PlayListItem> list, String guid) {
        for (PlayListItem item : list) {
            if (guid.equals(item.guid)) return true;
        }
        return false;
    }

    private void finishSessionCarousel(List<PlayListItem> items) {
        java.util.Collections.shuffle(items);
        sessionCarousel = new ArrayList<>(items);
        sessionCarouselLoading = false;
        showCarousel(sessionCarousel, true);
    }

    private void showCarousel(List<PlayListItem> items, boolean enrich) {
        carouselLoaded = true;
        List<PlayListItem> next = items == null
                ? new ArrayList<PlayListItem>()
                : new ArrayList<PlayListItem>(items);
        // 片子和顺序没变就留着当前画面。详情补全会改评分、年份、海报，不能据此整页重画。
        boolean sameSlides = heroBoundStamp != null
                && sameCarousel(cachedCarousel, next)
                && heroImages.size() == next.size()
                && heroRoot != null
                && heroPager != null;
        cachedCarousel.clear();
        cachedCarousel.addAll(next);
        if (sameSlides) {
            heroBoundStamp = listStamp(cachedCarousel);
            syncHeroTimer();
            return;
        }
        if (showingOverview && heroRoot != null) bindHeroContent();
        if (enrich) {
            for (PlayListItem item : next) enrichCarouselItem(item);
        }
        syncHeroTimer();
    }

    /** 轮播是否还是这一组片子、这一顺序。 */
    private static boolean sameCarousel(List<PlayListItem> current, List<PlayListItem> next) {
        if (current == null || next == null || current.size() != next.size()) return false;
        for (int i = 0; i < current.size(); i++) {
            PlayListItem left = current.get(i);
            PlayListItem right = next.get(i);
            if (left == null || right == null || left.guid == null || !left.guid.equals(right.guid)) {
                return false;
            }
        }
        return true;
    }

    private void enrichCarouselItem(final PlayListItem item) {
        if (item == null || item.guid == null || apiManager.getApi() == null) return;
        java.util.Map<String, String> body = new java.util.HashMap<>();
        body.put("item_guid", item.guid);
        apiManager.getApi().getPlayInfo(body).enqueue(new Callback<ApiResponse<PlayInfoResponse>>() {
            @Override
            public void onResponse(Call<ApiResponse<PlayInfoResponse>> call,
                                   Response<ApiResponse<PlayInfoResponse>> response) {
                if (!cachedCarousel.contains(item)) return;
                if (!response.isSuccessful() || response.body() == null || response.body().code != 0
                        || response.body().data == null || response.body().data.item == null) return;
                PlayInfoResponse.ItemInfo detail = response.body().data.item;
                if (detail.overview != null && !detail.overview.isEmpty()) item.overview = detail.overview;
                if (detail.voteAverage != null && !detail.voteAverage.isEmpty()) {
                    item.voteAverage = detail.voteAverage;
                }
                if (detail.releaseDate != null && !detail.releaseDate.isEmpty()) {
                    item.releaseDate = detail.releaseDate;
                }
                if (detail.airDate != null && !detail.airDate.isEmpty()) item.airDate = detail.airDate;
                if (detail.poster != null && !detail.poster.isEmpty()) item.poster = detail.poster;
                if (detail.posters != null && !detail.posters.isEmpty()) item.posters = detail.posters;
                if (detail.backdrops != null && !detail.backdrops.isEmpty()) item.backdrops = detail.backdrops;
                if (detail.logos != null) item.logos = detail.logos;
                if (detail.genres != null && !detail.genres.isEmpty()) item.genreIds = detail.genres;
                if (showingOverview) reloadHeroImage(item);
            }

            @Override
            public void onFailure(Call<ApiResponse<PlayInfoResponse>> call, Throwable t) { }
        });
    }

    private View buildHomeHero() {
        heroImages.clear();
        heroBoundStamp = null;
        heroIndex = 0;
        heroPlay = null;
        heroMore = null;

        FrameLayout frame = new FrameLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, bannerHeight());
        if (savedMoviesPad != null) {
            lp.leftMargin = -savedMoviesPad[0];
            lp.rightMargin = -savedMoviesPad[2];
        }
        lp.topMargin = heroBleed();
        frame.setClipChildren(false);
        frame.setClipToPadding(false);
        frame.setLayoutParams(lp);
        frame.setTag("home_hero");
        frame.setFocusable(true);
        frame.setClickable(true);
        frame.setOnClickListener(v -> openHeroDetail());
        fillHeroFrame(frame);
        heroRoot = frame;
        if (carouselLoaded && cachedCarousel.isEmpty()) heroRoot.setVisibility(View.GONE);
        return frame;
    }

    private void fillHeroFrame(FrameLayout frame) {
        frame.setBackgroundColor(color(R.color.bg_poster));
        heroPager = new HeroPager(this);
        FrameLayout.LayoutParams pagerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, bannerHeight() + heroBleed());
        pagerLp.topMargin = -heroBleed();
        heroPager.setLayoutParams(pagerLp);
        heroPager.setListener(new HeroPager.Listener() {
            @Override
            public void onPageSettled(int index) {
                if (index == heroIndex) return;
                showHeroIndex(index, false);
                syncHeroTimer();
            }

            @Override
            public void onUserHold(boolean hold) {
                heroTouchHold = hold;
                syncHeroTimer();
            }

            @Override
            public void onTap() {
                openHeroDetail();
            }
        });
        frame.addView(heroPager);

        bannerShade = new View(this);
        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(132));
        bottomLp.gravity = Gravity.BOTTOM;
        bannerShade.setLayoutParams(bottomLp);
        frame.addView(bannerShade);
        paintBannerShade();

        LinearLayout info = new LinearLayout(this);
        FrameLayout.LayoutParams infoLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.gravity = Gravity.BOTTOM;
        info.setLayoutParams(infoLp);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER_HORIZONTAL);
        info.setPadding(dp(28), dp(12), dp(28), dp(20));

        heroLogo = new ImageView(this);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56));
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        heroLogo.setLayoutParams(logoLp);
        heroLogo.setAdjustViewBounds(true);
        heroLogo.setMaxWidth(dp(280));
        heroLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        info.addView(heroLogo);

        heroTitle = new TextView(this);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(4);
        heroTitle.setLayoutParams(titleLp);
        heroTitle.setGravity(Gravity.CENTER);
        heroTitle.setTextColor(color(R.color.text_white));
        heroTitle.setTextSize(26);
        heroTitle.setTypeface(Typeface.DEFAULT_BOLD);
        heroTitle.setMaxLines(2);
        heroTitle.setEllipsize(TextUtils.TruncateAt.END);
        heroTitle.setShadowLayer(dp(6), 0, dp(2), 0xCC000000);
        info.addView(heroTitle);

        heroMeta = new TextView(this);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = dp(8);
        heroMeta.setLayoutParams(metaLp);
        heroMeta.setGravity(Gravity.CENTER);
        heroMeta.setTextColor(0xE6FFFFFF);
        heroMeta.setTextSize(13);
        info.addView(heroMeta);

        heroOverview = new TextView(this);
        LinearLayout.LayoutParams overLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        overLp.topMargin = dp(8);
        heroOverview.setLayoutParams(overLp);
        heroOverview.setGravity(Gravity.CENTER);
        heroOverview.setTextColor(0xB3FFFFFF);
        heroOverview.setTextSize(13);
        heroOverview.setMaxLines(3);
        heroOverview.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(heroOverview);

        heroDots = new LinearLayout(this);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dotsLp.topMargin = dp(12);
        dotsLp.gravity = Gravity.CENTER_HORIZONTAL;
        heroDots.setLayoutParams(dotsLp);
        heroDots.setOrientation(LinearLayout.HORIZONTAL);
        heroDots.setGravity(Gravity.CENTER);
        info.addView(heroDots);

        frame.addView(info);

        View ring = new View(this);
        ring.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ring.setBackgroundResource(R.drawable.bg_hero_focus);
        ring.setVisibility(View.INVISIBLE);
        frame.setOnFocusChangeListener((v, hasFocus) -> {
            ring.setVisibility(hasFocus ? View.VISIBLE : View.INVISIBLE);
            noteHeroFocus();
        });
        frame.addView(ring);
    }

    private void openHeroDetail() {
        PlayListItem item = currentHeroItem();
        if (item != null) showDetail(item);
    }

    private TextView makeHeroButton(boolean primary, boolean compact) {
        TextView button = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(compact ? 36 : 48));
        button.setLayoutParams(lp);
        button.setMinWidth(dp(compact ? (primary ? 96 : 72) : (primary ? 132 : 96)));
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(compact ? 14 : 22), 0, dp(compact ? 14 : 22), 0);
        button.setFocusable(true);
        button.setClickable(true);
        button.setTextSize(compact ? 13 : 15);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setBackgroundResource(primary ? R.drawable.bg_hero_play : R.drawable.bg_hero_more);
        button.setTextColor(primary ? 0xFF10141C : color(R.color.text_white));
        return button;
    }

    private void bindHeroContent() {
        if (heroRoot == null) return;
        if (cachedCarousel.isEmpty()) {
            heroRoot.setVisibility(View.GONE);
            heroBoundStamp = "";
            heroImages.clear();
            if (heroPager != null) heroPager.setPages(new ArrayList<View>());
            syncHeroTimer();
            return;
        }
        heroRoot.setVisibility(View.VISIBLE);
        String stamp = listStamp(cachedCarousel);
        if (stamp.equals(heroBoundStamp) && heroImages.size() == cachedCarousel.size()) {
            showHeroIndex(heroIndex, false);
            return;
        }
        heroBoundStamp = stamp;
        heroIndex = 0;
        rebuildHeroPages();
        showHeroIndex(0, false);
        sizeImmersiveHero();
        syncHeroTimer();
    }

    private void rebuildHeroPages() {
        heroImages.clear();
        heroCloneFirst = null;
        heroCloneLast = null;
        List<View> pages = new ArrayList<>();
        for (PlayListItem item : cachedCarousel) {
            ImageView image = makeHeroStill(item);
            heroImages.add(image);
            pages.add(image);
        }
        boolean loop = pages.size() > 1;
        if (loop) {
            heroCloneLast = makeHeroStill(cachedCarousel.get(cachedCarousel.size() - 1));
            heroCloneFirst = makeHeroStill(cachedCarousel.get(0));
            pages.add(0, heroCloneLast);
            pages.add(heroCloneFirst);
        }
        if (heroPager != null) heroPager.setPages(pages, loop);
    }

    private ImageView makeHeroStill(PlayListItem item) {
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundColor(color(R.color.bg_poster));
        String url = makeImageUrl(item.backdropPath(), 1280);
        if (url != null) {
            image.setTag(url);
            loadHeroStill(image, url);
        }
        return image;
    }

    private void reloadHeroImage(PlayListItem item) {
        int index = cachedCarousel.indexOf(item);
        if (index < 0 || index >= heroImages.size()) return;
        String url = makeImageUrl(item.backdropPath(), 1280);
        applyHeroStill(heroImages.get(index), url);
        if (index == 0) applyHeroStill(heroCloneFirst, url);
        if (index == heroImages.size() - 1) applyHeroStill(heroCloneLast, url);
        if (index == heroIndex) bindHeroTexts(item);
    }

    private PlayListItem currentHeroItem() {
        if (heroIndex < 0 || heroIndex >= cachedCarousel.size()) return null;
        return cachedCarousel.get(heroIndex);
    }

    private void showHeroIndex(int index, boolean scroll) {
        int count = cachedCarousel.size();
        if (count == 0) return;
        heroIndex = (index % count + count) % count;
        bindHeroTexts(cachedCarousel.get(heroIndex));
        updateHeroDots();
        sampleCurrentBanner();
        if (scroll && heroPager != null) heroPager.scrollToPage(heroIndex, true);
    }

    private void applyHeroStill(ImageView image, String url) {
        if (image == null || url == null || url.equals(image.getTag())) return;
        image.setTag(url);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        loadHeroStill(image, url);
    }

    private void loadHeroStill(ImageView image, String url) {
        SimpleImageLoader.load(url, image, apiManager.getClient(), () -> {
            if (heroIndex >= 0 && heroIndex < heroImages.size() && heroImages.get(heroIndex) == image) {
                sampleCurrentBanner();
            }
        });
    }

    /** 竖屏卡片固定 16:9，和横图一样铺满裁切。 */
    private void lockPortraitHeroCard(View card) {
        card.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = v.getWidth();
            if (width <= 0 || v.getLayoutParams() == null) return;
            int height = Math.round(width * 9f / 16f);
            if (v.getLayoutParams().height == height) return;
            v.getLayoutParams().height = height;
            v.requestLayout();
        });
    }

    private void bindHeroTexts(PlayListItem item) {
        if (item == null || heroMeta == null) return;
        String year = itemYear(item);
        String rating = itemRating(item);
        String genres = genreLine(item);
        SpannableStringBuilder meta = new SpannableStringBuilder();
        if (!rating.isEmpty()) {
            meta.append("★ ");
            int start = meta.length();
            meta.append(rating);
            meta.setSpan(new ForegroundColorSpan(0xFF3DDC97), start, meta.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        appendHeroMeta(meta, year);
        appendHeroMeta(meta, genres);
        heroMeta.setText(meta);
        heroMeta.setVisibility(meta.length() == 0 ? View.GONE : View.VISIBLE);

        String title = item.tvTitle != null && !item.tvTitle.isEmpty() ? item.tvTitle
                : (item.title != null ? item.title : "");
        heroTitle.setText(title);
        String logo = makeImageUrl(item.logoPath(), 640);
        if (logo != null) {
            heroLogo.setVisibility(View.VISIBLE);
            heroTitle.setVisibility(View.GONE);
            if (!logo.equals(heroLogo.getTag())) {
                heroLogo.setTag(logo);
                heroLogo.setMaxWidth(dp(280));
                SimpleImageLoader.load(logo, heroLogo, apiManager.getClient());
            }
        } else {
            heroLogo.setVisibility(View.GONE);
            heroLogo.setTag(null);
            heroLogo.setImageDrawable(null);
            heroTitle.setVisibility(View.VISIBLE);
        }
        String overview = item.overview == null ? "" : item.overview.trim();
        heroOverview.setText(overview);
        heroOverview.setVisibility(overview.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void appendHeroMeta(SpannableStringBuilder meta, String part) {
        if (part == null || part.isEmpty()) return;
        if (meta.length() > 0) meta.append("  |  ");
        meta.append(part);
    }

    private String genreLine(PlayListItem item) {
        if (item.genreIds == null || item.genreIds.isEmpty() || genreNames.isEmpty()) return "";
        StringBuilder line = new StringBuilder();
        for (Integer id : item.genreIds) {
            if (id == null) continue;
            String name = genreNames.get(String.valueOf(id));
            if (name == null || name.isEmpty()) continue;
            if (line.length() > 0) line.append(',');
            line.append(name);
        }
        return line.toString();
    }

    /** 类型名称走现有 tag 接口。对不上或接口没有，banner 上就留空。 */
    private void ensureGenreNames() {
        if (genreNamesRequested || apiManager.getApi() == null) return;
        genreNamesRequested = true;
        requestGenreTag("genre", true);
    }

    private void requestGenreTag(final String name, final boolean allowFallback) {
        apiManager.getApi().getTag(name, "zh-CN").enqueue(new Callback<ApiResponse<List<TagEntry>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<TagEntry>>> call,
                                   Response<ApiResponse<List<TagEntry>>> response) {
                boolean got = response.isSuccessful() && response.body() != null
                        && response.body().code == 0 && response.body().data != null
                        && !response.body().data.isEmpty();
                if (got) {
                    readTagMap(response.body().data, genreNames);
                    refreshHeroTexts();
                    return;
                }
                if (allowFallback) requestGenreTag("genres", false);
            }

            @Override
            public void onFailure(Call<ApiResponse<List<TagEntry>>> call, Throwable t) {
                if (allowFallback) requestGenreTag("genres", false);
            }
        });
    }

    private void refreshHeroTexts() {
        PlayListItem item = currentHeroItem();
        if (item != null && showingOverview && heroMeta != null) bindHeroTexts(item);
    }

    private void updateHeroDots() {
        if (heroDots == null) return;
        int count = cachedCarousel.size();
        if (heroDots.getChildCount() != count) {
            heroDots.removeAllViews();
            for (int i = 0; i < count; i++) {
                HeroProgressDot dot = new HeroProgressDot(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(7), dp(7));
                lp.leftMargin = dp(3);
                lp.rightMargin = dp(3);
                dot.setLayoutParams(lp);
                heroDots.addView(dot);
            }
        }
        for (int i = 0; i < heroDots.getChildCount(); i++) {
            View child = heroDots.getChildAt(i);
            if (!(child instanceof HeroProgressDot)) continue;
            HeroProgressDot dot = (HeroProgressDot) child;
            boolean on = i == heroIndex;
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) dot.getLayoutParams();
            lp.width = on ? dp(18) : dp(7);
            dot.setLayoutParams(lp);
            dot.setActive(on);
        }
        heroDots.setVisibility(count > 1 ? View.VISIBLE : View.GONE);
    }

    private void startHeroDotFill() {
        stopHeroDotFill();
        if (heroDots == null || heroIndex < 0 || heroIndex >= heroDots.getChildCount()) return;
        View child = heroDots.getChildAt(heroIndex);
        if (child instanceof HeroProgressDot) {
            ((HeroProgressDot) child).startFill(HERO_INTERVAL_MS);
        }
    }

    private void stopHeroDotFill() {
        if (heroDots == null) return;
        for (int i = 0; i < heroDots.getChildCount(); i++) {
            View child = heroDots.getChildAt(i);
            if (child instanceof HeroProgressDot) {
                ((HeroProgressDot) child).stopFill(true);
            }
        }
    }

    private boolean heroSeriesLaunching;

    private void playHeroItem(PlayListItem item) {
        if (item == null || item.guid == null) return;
        if ("Movie".equals(item.type) || "Video".equals(item.type)) {
            launchPlayer(item.guid, item.title,
                    item.tvTitle != null ? item.tvTitle : "",
                    item.episodeNumber,
                    item.coverPath() != null ? item.coverPath() : "",
                    item.getCategoryLabel(),
                    item.ts, item.duration, item.parentGuid);
            return;
        }
        if ("TV".equals(item.type)) {
            playHeroSeries(item);
            return;
        }
        showDetail(item);
    }

    /** 剧集：有进度就从进度播，没有就从第一集开头播。 */
    private void playHeroSeries(final PlayListItem series) {
        if (heroSeriesLaunching || apiManager.getApi() == null) return;
        heroSeriesLaunching = true;
        java.util.Map<String, String> body = new java.util.HashMap<>();
        body.put("item_guid", series.guid);
        apiManager.getApi().getPlayInfo(body).enqueue(new Callback<ApiResponse<PlayInfoResponse>>() {
            @Override
            public void onResponse(Call<ApiResponse<PlayInfoResponse>> call,
                                   Response<ApiResponse<PlayInfoResponse>> response) {
                PlayInfoResponse info = response.isSuccessful() && response.body() != null
                        && response.body().code == 0 ? response.body().data : null;
                if (info != null && info.ts > 0 && info.item != null
                        && info.item.guid != null && !info.item.guid.isEmpty()
                        && !info.item.guid.equals(series.guid)) {
                    heroSeriesLaunching = false;
                    long dur = info.item.duration > 0 ? info.item.duration
                            : (info.item.runtime > 0 ? info.item.runtime * 60L : 0);
                    String tv = info.item.tvTitle != null && !info.item.tvTitle.isEmpty()
                            ? info.item.tvTitle
                            : (series.tvTitle != null && !series.tvTitle.isEmpty()
                            ? series.tvTitle : series.title);
                    String poster = info.item.poster != null && !info.item.poster.isEmpty()
                            ? info.item.poster
                            : (series.coverPath() != null ? series.coverPath() : "");
                    launchPlayer(info.item.guid, info.item.title, tv == null ? "" : tv,
                            info.item.episodeNumber, poster, series.getCategoryLabel(),
                            info.ts, dur, info.parentGuid);
                    return;
                }
                playHeroFirstEpisode(series);
            }

            @Override
            public void onFailure(Call<ApiResponse<PlayInfoResponse>> call, Throwable t) {
                playHeroFirstEpisode(series);
            }
        });
    }

    private void playHeroFirstEpisode(final PlayListItem series) {
        apiManager.getApi().getSeasonList(series.guid).enqueue(new Callback<ApiResponse<List<PlayListItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<PlayListItem>>> call,
                                   Response<ApiResponse<List<PlayListItem>>> response) {
                List<PlayListItem> seasons = response.isSuccessful() && response.body() != null
                        && response.body().code == 0 ? response.body().data : null;
                PlayListItem season = firstPlayableSeason(seasons);
                if (season == null || season.guid == null) {
                    heroSeriesLaunching = false;
                    AppToast.show(HomeActivity.this, "没有可播放的剧集");
                    return;
                }
                apiManager.getApi().getEpisodeList(season.guid).enqueue(new Callback<ApiResponse<List<PlayListItem>>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<List<PlayListItem>>> call,
                                           Response<ApiResponse<List<PlayListItem>>> response) {
                        heroSeriesLaunching = false;
                        List<PlayListItem> episodes = response.isSuccessful() && response.body() != null
                                && response.body().code == 0 ? response.body().data : null;
                        PlayListItem episode = firstPlayableEpisode(episodes);
                        if (episode == null || episode.guid == null) {
                            AppToast.show(HomeActivity.this, "没有可播放的剧集");
                            return;
                        }
                        long dur = episode.duration > 0 ? episode.duration
                                : (episode.runtime > 0 ? episode.runtime * 60L : 0);
                        String tv = episode.tvTitle != null && !episode.tvTitle.isEmpty()
                                ? episode.tvTitle
                                : (series.tvTitle != null && !series.tvTitle.isEmpty()
                                ? series.tvTitle : series.title);
                        String poster = episode.coverPath() != null ? episode.coverPath()
                                : (series.coverPath() != null ? series.coverPath() : "");
                        launchPlayer(episode.guid, episode.title, tv == null ? "" : tv,
                                episode.episodeNumber, poster, series.getCategoryLabel(),
                                0, dur, episode.parentGuid != null ? episode.parentGuid : season.guid);
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<List<PlayListItem>>> call, Throwable t) {
                        heroSeriesLaunching = false;
                        AppToast.show(HomeActivity.this, "剧集加载失败");
                    }
                });
            }

            @Override
            public void onFailure(Call<ApiResponse<List<PlayListItem>>> call, Throwable t) {
                heroSeriesLaunching = false;
                AppToast.show(HomeActivity.this, "剧集加载失败");
            }
        });
    }

    private PlayListItem firstPlayableSeason(List<PlayListItem> seasons) {
        if (seasons == null || seasons.isEmpty()) return null;
        PlayListItem best = null;
        for (PlayListItem season : seasons) {
            if (season == null || season.guid == null || season.guid.isEmpty()) continue;
            if (season.seasonNumber <= 0 || isSpecialSeason(season)) continue;
            if (best == null || season.seasonNumber < best.seasonNumber) best = season;
        }
        if (best != null) return best;
        for (PlayListItem season : seasons) {
            if (season != null && season.guid != null && !season.guid.isEmpty()) return season;
        }
        return null;
    }

    private PlayListItem firstPlayableEpisode(List<PlayListItem> episodes) {
        if (episodes == null || episodes.isEmpty()) return null;
        PlayListItem best = null;
        for (PlayListItem episode : episodes) {
            if (episode == null || episode.guid == null || episode.guid.isEmpty()) continue;
            if (best == null) {
                best = episode;
                continue;
            }
            int number = episode.episodeNumber > 0 ? episode.episodeNumber : Integer.MAX_VALUE;
            int bestNumber = best.episodeNumber > 0 ? best.episodeNumber : Integer.MAX_VALUE;
            if (number < bestNumber) best = episode;
        }
        return best;
    }

    /** 焦点在 banner 上时，左右键切页。方向键在焦点层就被消化。 */
    private boolean onHeroEdgeKey(View focused, int keyCode) {
        if (!showingOverview || currentTab != 0 || cachedCarousel.size() < 2) return false;
        if (focused != heroRoot) return false;
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            showHeroIndex(heroIndex - 1, true);
            syncHeroTimer();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            showHeroIndex(heroIndex + 1, true);
            syncHeroTimer();
            return true;
        }
        return false;
    }

    private void noteHeroFocus() {
        if (heroRoot == null) return;
        heroRoot.post(() -> {
            View focused = getCurrentFocus();
            boolean hold = focused == heroRoot;
            if (heroHold == hold) return;
            heroHold = hold;
            syncHeroTimer();
        });
    }

    private void advanceHero() {
        if (!showingOverview || currentTab != 0 || cachedCarousel.size() < 2
                || heroHold || heroTouchHold) {
            return;
        }
        showHeroIndex(heroIndex + 1, true);
        syncHeroTimer();
    }

    private void syncHeroTimer() {
        heroHandler.removeCallbacks(heroTick);
        stopHeroDotFill();
        if (showingOverview && currentTab == 0 && cachedCarousel.size() > 1
                && !heroHold && !heroTouchHold) {
            heroHandler.postDelayed(heroTick, HERO_INTERVAL_MS);
            startHeroDotFill();
        }
    }



    private String makePosterUrl(String path) {
        return makeImageUrl(path, 400);
    }

    private String makeImageUrl(String path, int width) {
        if (path == null || path.isEmpty()) {
            Log.d("PosterUrl", "path is null/empty");
            return null;
        }
        if (path.startsWith("http://") || path.startsWith("https://")) {
            return appendWidth(path, width);
        }
        // 在线库海报已经是 /v/api/v1/sys/img/online/...，再加前缀会裂图
        if (path.startsWith("/v/")) {
            return appendWidth(baseUrl + path, width);
        }
        String p = path.startsWith("/") ? path : "/" + path;
        String fullUrl = baseUrl + "/v/api/v1/sys/img" + p + "?w=" + width;
        Log.d("PosterUrl", "poster=" + path + " -> " + fullUrl);
        return fullUrl;
    }

    private static String appendWidth(String url, int width) {
        if (url.contains("w=")) return url;
        return url + (url.contains("?") ? "&" : "?") + "w=" + width;
    }

    private void setDetailChrome(boolean detail) {
        if (!detail) {
            detailCanvasColor = 0;
            detailFade = null;
            detailTinted.clear();
        }
        View header = findViewById(R.id.moviesHeader);
        if (header != null) header.setVisibility(detail ? View.GONE : View.VISIBLE);
        applyMoviesChrome();
    }


    // ==================== 继续观看 ====================


    private void addContinueWatchingApi(LinearLayout cont, List<PlayListItem> items, int viewAllId) {
        if (items == null || items.isEmpty()) {
            hideContinueWatching(cont);
            return;
        }
        String stamp = listStamp(items);
        if (stamp.equals(shownContinueKey) && cont.getChildCount() > 0) return;
        shownContinueKey = stamp;
        armContinueFocusRestore(cont);
        cont.removeAllViews();
        cont.setVisibility(View.VISIBLE);

        TextView h = new TextView(this);
        h.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        h.setPadding(dp(4), dp(2), dp(4), dp(8));
        h.setText("继续观看");
        h.setTextColor(color(R.color.text_secondary));
        h.setTextSize(14);
        cont.addView(h);

        HorizontalScrollView hsv = makeHsv();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(4), 0, dp(4), dp(8));

        int cardW = Math.round(getResources().getDisplayMetrics().widthPixels * 0.34f);
        cardW = Math.max(dp(148), Math.min(dp(210), cardW));
        for (PlayListItem item : items) {
            View card = makeContinueCard(item, cardW);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(6), 0, dp(6), 0);
            card.setLayoutParams(lp);
            row.addView(card);
        }

        hsv.addView(row);
        cont.addView(hsv);

        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(hsv, 0));
        if (pendingContinueFocusRestore) scheduleContinueFocusRestore(0);
        if (showingOverview) wireOverviewFocus();
    }

    /** 顶栏时钟：离开首页，把全部播放记录排成海报墙。 */
    private void openWatchHistory() {
        if (moviesContainer == null) return;
        if (!showingHistory) {
            savedDetailItem = null;
            savedDetailInfo = null;
            showingEpisodes = false;
            showingSeasonEpisodes = false;
            if (showingOverview) {
                captureHomeScroll();
                homeOverviewPark = detachPage(moviesContainer, null);
            } else {
                parkFocusOutside(moviesContainer);
                moviesContainer.removeAllViews();
            }
            showingOverview = false;
            showingHistory = true;
            savedBrowseGuid = null;
            savedBrowseList = null;
            savedBrowseTitle = null;
            savedLiveChannelTitle = null;
            applyMoviesChrome();
            syncHeroTimer();
            syncHomeSwipe();
        }
        showWatchHistory();
    }

    private void showWatchHistory() {
        if (moviesContainer == null || apiManager.getApi() == null) return;
        showingHistory = true;
        showingOverview = false;
        showLibraryBrowseHeader(moviesContainer, "观看历史");
        moviesContainer.removeAllViews();
        TextView loading = new TextView(this);
        loading.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120)));
        loading.setGravity(Gravity.CENTER);
        loading.setText("加载观看历史...");
        loading.setTextColor(color(R.color.text_hint));
        loading.setTextSize(14);
        moviesContainer.addView(loading);
        apiManager.getApi().getPlayList().enqueue(new Callback<ApiResponse<List<PlayListItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<PlayListItem>>> call,
                                   Response<ApiResponse<List<PlayListItem>>> response) {
                if (!showingHistory || showingOverview || savedDetailItem != null) {
                    abandonPageRefresh();
                    return;
                }
                boolean ok = response.isSuccessful() && response.body() != null && response.body().code == 0;
                List<PlayListItem> list = ok && response.body().data != null
                        ? response.body().data : null;
                if (list != null) cachedContinueWatching = new ArrayList<>(list);
                renderWatchHistoryGrid(list);
                noteListRefreshDone(ok);
            }

            @Override
            public void onFailure(Call<ApiResponse<List<PlayListItem>>> call, Throwable t) {
                if (!showingHistory || showingOverview || savedDetailItem != null) {
                    abandonPageRefresh();
                    return;
                }
                renderWatchHistoryGrid(cachedContinueWatching);
                noteListRefreshDone(false);
            }
        });
    }

    private void renderWatchHistoryGrid(List<PlayListItem> list) {
        if (moviesContainer == null || !showingHistory) return;
        moviesContainer.removeAllViews();
        showLibraryBrowseHeader(moviesContainer, "观看历史");
        if (list == null || list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(120)));
            empty.setGravity(Gravity.CENTER);
            empty.setText("暂无观看历史");
            empty.setTextColor(color(R.color.text_hint));
            empty.setTextSize(14);
            moviesContainer.addView(empty);
            wireBrowseGrid(moviesContainer);
            return;
        }
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int contentW = screenW;
        if (savedMoviesPad != null) contentW -= savedMoviesPad[0] + savedMoviesPad[2];
        int cardW = Math.round(screenW * 0.34f);
        cardW = Math.max(dp(148), Math.min(dp(210), cardW));
        int cols = Math.max(1, contentW / (cardW + dp(12)));
        for (int idx = 0; idx < list.size(); idx += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(4), 0, dp(4), 0);
            int inRow = Math.min(cols, list.size() - idx);
            for (int c = 0; c < inRow; c++) {
                PlayListItem item = list.get(idx + c);
                View card = makeContinueCard(item, cardW);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(dp(6), 0, dp(6), 0);
                card.setLayoutParams(lp);
                row.addView(card);
            }
            moviesContainer.addView(row);
            moviesContainer.addView(makeSpacer(dp(12)));
        }
        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(moviesContainer, 0));
        wireBrowseGrid(moviesContainer);
    }

    private String continueMainTitle(PlayListItem item) {
        if (item.tvTitle != null && !item.tvTitle.isEmpty()) return item.tvTitle;
        return item.title != null ? item.title : "";
    }

    private String continueSubTitle(PlayListItem item) {
        if (item.seasonNumber < 0 && item.episodeNumber <= 0) return "";
        if (item.seasonNumber == 0 && item.episodeNumber <= 0) return "";
        StringBuilder sb = new StringBuilder();
        if (item.seasonNumber == 0 && item.episodeNumber > 0) {
            sb.append("特别篇");
        } else if (item.seasonNumber > 0) {
            sb.append("第").append(item.seasonNumber).append("季");
        }
        if (item.episodeNumber > 0) {
            if (sb.length() > 0) sb.append(" ");
            sb.append("第").append(item.episodeNumber).append("集");
        }
        return sb.toString();
    }

    private View makeContinueCard(PlayListItem item, int cardW) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_poster_card);
        card.setPadding(dp(2), dp(2), dp(2), dp(2));
        card.setFocusable(true);

        FrameLayout shot = new FrameLayout(this);
        shot.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(cardW * 9f / 16f)));

        RoundedImageView poster = new RoundedImageView(this);
        poster.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setCornerRadius(12);
        poster.setBackgroundColor(color(R.color.bg_poster));
        String imgUrl = makePosterUrl(item.coverPath());
        if (imgUrl != null) poster.setTag(imgUrl);
        shot.addView(poster);

        AppCompatImageView play = new AppCompatImageView(this);
        FrameLayout.LayoutParams playLp = new FrameLayout.LayoutParams(dp(32), dp(32));
        playLp.gravity = Gravity.CENTER;
        play.setLayoutParams(playLp);
        play.setImageResource(R.drawable.ic_player_play);
        play.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable playBg = new GradientDrawable();
        playBg.setShape(GradientDrawable.OVAL);
        playBg.setColor(0xB3000000);
        play.setBackground(playBg);
        shot.addView(play);

        if (item.duration > 0) {
            TextView time = new TextView(this);
            FrameLayout.LayoutParams timeLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            timeLp.gravity = Gravity.BOTTOM | Gravity.LEFT;
            timeLp.setMargins(dp(8), 0, dp(8), dp(10));
            time.setLayoutParams(timeLp);
            time.setText(clock(item.ts) + " / " + clock(item.duration));
            time.setTextColor(color(R.color.text_white));
            time.setTextSize(11);
            time.setShadowLayer(dp(3), 0, dp(1), 0xCC000000);
            shot.addView(time);

            int pct = Math.max(0, Math.min(100, (int) (item.ts * 100 / item.duration)));
            LinearLayout pBar = new LinearLayout(this);
            FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
            barLp.gravity = Gravity.BOTTOM;
            pBar.setLayoutParams(barLp);
            pBar.setOrientation(LinearLayout.HORIZONTAL);
            pBar.setWeightSum(100);
            View fill = new View(this);
            fill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, pct));
            fill.setBackgroundColor(0xFFFFFFFF);
            pBar.addView(fill);
            View rest = new View(this);
            rest.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100 - pct));
            rest.setBackgroundColor(0x66FFFFFF);
            pBar.addView(rest);
            shot.addView(pBar);
        }
        card.addView(shot);

        final TextView title = new TextView(this);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(8);
        title.setLayoutParams(titleLp);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(14);
        title.setTextColor(color(R.color.text_primary));
        title.setText(continueMainTitle(item));
        card.addView(title);

        String sub = continueSubTitle(item);
        if (!sub.isEmpty()) {
            TextView subTv = new TextView(this);
            subTv.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            subTv.setSingleLine(true);
            subTv.setTextSize(12);
            subTv.setTextColor(color(R.color.text_hint));
            subTv.setPadding(0, dp(2), 0, 0);
            subTv.setText(sub);
            card.addView(subTv);
        }

        final PlayListItem fi = item;
        card.setTag(item);
        card.setOnClickListener(v -> launchPlayer(fi.guid, fi.title, fi.tvTitle != null ? fi.tvTitle : "",
                fi.episodeNumber, fi.poster, fi.getCategoryLabel(),
                fi.ts, fi.duration, fi.parentGuid));
        return card;
    }

    private LinearLayout findContinueWatchingBox() {
        if (moviesContainer == null) return null;
        for (int i = 0; i < moviesContainer.getChildCount(); i++) {
            View v = moviesContainer.getChildAt(i);
            if (v instanceof LinearLayout && "continue_watching".equals(v.getTag())) {
                return (LinearLayout) v;
            }
        }
        return null;
    }

    private void hideContinueWatching(LinearLayout box) {
        if (box == null) return;
        shownContinueKey = null;
        if (box.getChildCount() == 0 && box.getVisibility() == View.GONE) return;
        armContinueFocusRestore(box);
        box.removeAllViews();
        box.setVisibility(View.GONE);
        if (pendingContinueFocusRestore) {
            pendingContinueFocusRestore = false;
            pendingContinueFocusGuid = null;
            holdRememberedFocus = false;
        }
        if (showingOverview) wireOverviewFocus();
    }

    private int firstLibHeaderId() {
        for (int j = 0; j < moviesContainer.getChildCount(); j++) {
            View cv = moviesContainer.getChildAt(j);
            if ("lib_header".equals(cv.getTag()) && cv.getId() > 0) return cv.getId();
        }
        return -1;
    }

    /** 播放记录还在上报时先等它完成，再拉继续观看，避免列表早于记录返回。 */
    private void refreshContinueAfterPlayback() {
        if (PlayerActivity.hasPendingRecord() && recordWaitTicks < 20) {
            recordWaitTicks++;
            moviesContainer.postDelayed(this::refreshContinueAfterPlayback, 400);
            return;
        }
        recordWaitTicks = 0;
        loadContinueWatching();
    }

    private void loadContinueWatching() {
        if (apiManager.getApi() == null) return;
        if (continueLoading) {
            continueRefreshPending = true;
            return;
        }
        continueLoading = true;
        apiManager.getApi().getPlayList().enqueue(new Callback<ApiResponse<List<PlayListItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<PlayListItem>>> call,
                                   Response<ApiResponse<List<PlayListItem>>> response) {
                continueLoading = false;
                List<PlayListItem> list = (response.isSuccessful() && response.body() != null
                        && response.body().code == 0) ? response.body().data : null;
                if (list != null && !list.isEmpty()) {
                    cachedContinueWatching = new ArrayList<>(list);
                } else if (response.isSuccessful() && response.body() != null && response.body().code == 0) {
                    cachedContinueWatching = null;
                }
                if (showingOverview) {
                    LinearLayout box = findContinueWatchingBox();
                    if (box != null) {
                        if (cachedContinueWatching == null || cachedContinueWatching.isEmpty()) {
                            hideContinueWatching(box);
                        } else {
                            addContinueWatchingApi(box, cachedContinueWatching, firstLibHeaderId());
                        }
                    }
                }
                if (continueRefreshPending) {
                    continueRefreshPending = false;
                    loadContinueWatching();
                }
            }
            @Override
            public void onFailure(Call<ApiResponse<List<PlayListItem>>> call, Throwable t) {
                continueLoading = false;
                if (showingOverview) {
                    LinearLayout box = findContinueWatchingBox();
                    if (box != null && cachedContinueWatching != null && !cachedContinueWatching.isEmpty()
                            && box.getChildCount() == 0) {
                        addContinueWatchingApi(box, cachedContinueWatching, firstLibHeaderId());
                    }
                }
                if (continueRefreshPending) {
                    continueRefreshPending = false;
                    loadContinueWatching();
                }
            }
        });
    }


    private void setFocusDownInContainer(ViewGroup group, int targetId) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            if (v.isFocusable()) {
                v.setNextFocusDownId(targetId);
            }
            if (v instanceof ViewGroup) {
                setFocusDownInContainer((ViewGroup) v, targetId);
            }
        }
    }


    // ==================== 横向滚动卡片 ====================


    private void populateGrid(LinearLayout cont, List<PlayListItem> items) {
        HorizontalScrollView hsv = makeHsv();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(4), 0, dp(4), dp(8));

        for (int i = 0; i < items.size(); i++) {
            View card = makeItemCard(items.get(i));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(128), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(6), 0, dp(6), 0);
            card.setLayoutParams(lp);
            row.addView(card);
        }

        hsv.addView(row);
        cont.addView(hsv);

        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(hsv, 0));
    }

    private String itemCardSub(PlayListItem item) {
        if (item != null && item.isPerson()) return "演员";
        if (item != null && ("TV".equals(item.type) || "Episode".equals(item.type))) {
            int seasons = item.localNumberOfSeasons > 0 ? item.localNumberOfSeasons : item.numberOfSeasons;
            int episodes = item.localNumberOfEpisodes > 0 ? item.localNumberOfEpisodes : item.numberOfEpisodes;
            if (seasons > 1) return "共" + seasons + "季";
            if (episodes > 0) return "共" + episodes + "集";
            if (seasons == 1) return "共1季";
        }
        return itemYear(item);
    }

    private String itemYear(PlayListItem item) {
        String d = item.airDate;
        if (d == null || d.isEmpty()) d = item.releaseDate;
        if (d != null && d.length() >= 4 && Character.isDigit(d.charAt(0))) return d.substring(0, 4);
        return "";
    }

    private String itemResolution(PlayListItem item) {
        if (item.mediaStream == null || item.mediaStream.resolutions == null
                || item.mediaStream.resolutions.isEmpty()) return "";
        String raw = item.mediaStream.resolutions.get(0);
        if (raw == null) return "";
        String u = raw.toUpperCase();
        if (u.contains("2160") || u.contains("4K") || u.contains("UHD")) return "4K";
        if (u.contains("1440") || u.contains("2K")) return "2K";
        if (u.contains("1080")) return "1080";
        if (u.contains("720")) return "720";
        return raw.length() > 6 ? "" : raw;
    }

    private String itemRating(PlayListItem item) {
        if (item.voteAverage == null || item.voteAverage.isEmpty()) return "";
        try {
            float v = Float.parseFloat(item.voteAverage);
            if (v <= 0) return "";
            return String.format(java.util.Locale.US, "%.1f", v);
        } catch (NumberFormatException ignored) {
            return "";
        }
    }

    private TextView makeOverlayBadge(String text, int gravity) {
        TextView tv = new TextView(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = gravity;
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        tv.setLayoutParams(lp);
        tv.setText(text);
        tv.setTextColor(color(R.color.text_white));
        tv.setTextSize(10);
        tv.setPadding(dp(6), dp(2), dp(6), dp(2));
        tv.setBackgroundResource(R.drawable.bg_badge);
        return tv;
    }

    /** 竖版海报卡片：图 + 角标 + 标题/年份 */

    private View makeItemCard(PlayListItem item) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_poster_card);
        card.setPadding(dp(2), dp(2), dp(2), dp(2));
        card.setFocusable(true);

        FrameLayout posterBox = new FrameLayout(this);
        posterBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(186)));

        RoundedImageView iv = new RoundedImageView(this);
        iv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(color(R.color.bg_poster));
        iv.setCornerRadius(10);
        String imgUrl = makePosterUrl(item.coverPath());
        if (imgUrl != null) iv.setTag(imgUrl);
        posterBox.addView(iv);

        String rating = itemRating(item);
        if (!rating.isEmpty()) {
            posterBox.addView(makeOverlayBadge(rating, Gravity.TOP | Gravity.RIGHT));
        }
        String res = itemResolution(item);
        if (!res.isEmpty()) {
            posterBox.addView(makeOverlayBadge(res, Gravity.BOTTOM | Gravity.RIGHT));
        }
        card.addView(posterBox);

        final TextView title = new TextView(this);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(8);
        title.setLayoutParams(titleLp);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(13);
        title.setTextColor(color(R.color.text_primary));
        title.setText(item.cardTitle());
        card.addView(title);

        String sub = itemCardSub(item);
        if (!sub.isEmpty()) {
            TextView subTv = new TextView(this);
            subTv.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            subTv.setTextSize(12);
            subTv.setTextColor(color(R.color.text_hint));
            subTv.setPadding(0, dp(2), 0, 0);
            subTv.setText(sub);
            card.addView(subTv);
        }

        card.setOnFocusChangeListener((v, hasFocus) -> title.setSelected(hasFocus));
        card.setTag(item);
        card.setOnClickListener(v -> onItemClick((PlayListItem) card.getTag()));
        return card;
    }


    private void onItemClick(PlayListItem item) {
        if (showingPerson) showingPerson = false;
        if (item != null && item.isPerson()) {
            openSearchedPerson(item);
            return;
        }
        if (isOnlineLineFolder(item)) {
            openOnlineLines(item);
            return;
        }
        showDetail(item);
    }

    /** 扩展把在线片收成线路文件夹，guid 以这个前缀开头。本地目录不是这种 guid。 */
    private boolean isOnlineLineFolder(PlayListItem item) {
        return item != null && item.guid != null
                && item.guid.startsWith("fnmedia-line-folder:");
    }

    /** 在线片先出线路海报墙。点某一条线路后再走原来的详情页。 */
    private void openOnlineLines(PlayListItem item) {
        if (savedBrowseGuid != null && !savedBrowseGuid.startsWith("fnmedia-line-folder:")) {
            onlineLineParentGuid = savedBrowseGuid;
            onlineLineParentTitle = savedBrowseTitle;
        } else if (savedBrowseGuid == null) {
            onlineLineParentGuid = null;
            onlineLineParentTitle = null;
        }
        String title = item.title != null && !item.title.isEmpty() ? item.title : "选择线路";
        if (currentTab == 1 && libraryContainer != null) {
            browseItemsInContainer(item.guid, title, libraryContainer, tvLibraryLoading);
        } else {
            browseItems(item.guid, title);
        }
    }


    // ==================== 查看全部 ====================


    private void browseItems(String ancestorGuid, String title) {
        browseItemsInContainer(ancestorGuid, title, moviesContainer, tvMoviesLoading);
    }

    private void browseItemsInContainer(String ancestorGuid, String title,
                                        LinearLayout container, TextView loadingView) {
        Log.d("Overview", "browseItems: guid=" + ancestorGuid + " title=" + title);
        final boolean samePage = ancestorGuid != null && ancestorGuid.equals(savedBrowseGuid)
                && container != null && container.getChildCount() > 0 && savedDetailItem == null
                && (container != moviesContainer || !showingOverview);
        savedDetailItem = null; savedDetailInfo = null;
        showingEpisodes = false;
        setDetailChrome(false);
        savedBrowseGuid = ancestorGuid; savedBrowseTitle = title;
        browseFromLibrary = (container == libraryContainer);
        if (browseFromLibrary) {
            showLibrarySearchBox(false);
            if (tvLibraryPageTitle != null) tvLibraryPageTitle.setVisibility(View.GONE);
        }
        if (container == moviesContainer) {
            if (showingOverview) {
                captureHomeScroll();
                homeOverviewPark = detachPage(moviesContainer, null);
            }
            showingOverview = false;
            applyMoviesChrome();
            syncHeroTimer();
            syncHomeSwipe();
        }

        // 存储当前浏览上下文，排序变化时用于重新加载
        currentBrowseGuid = ancestorGuid;
        currentBrowseTitle = title;
        currentBrowseContainer = container;
        currentBrowseLoading = loadingView;

        if (!samePage) {
            parkFocusOutside(container);
            container.removeAllViews();
            loadingView.setVisibility(View.VISIBLE);
        }

        int sortIdx = libSortColumnIndex;
        if (sortIdx < 0 || sortIdx >= LIB_SORT_COLUMNS.length) sortIdx = 0;
        final String sortColumn = LIB_SORT_COLUMNS[sortIdx];
        final String sortType = libSortOrderIndex == 0 ? "ASC" : "DESC";
        ItemListRequest request = new ItemListRequest(ancestorGuid,
                Arrays.asList("Movie", "TV", "Directory", "Video"),
                true, sortColumn, sortType, 50);
        apiManager.getApi().getItemList(request)
                .enqueue(new Callback<ApiResponse<ItemListResponse>>() {
            @Override
            public void onResponse(Call<ApiResponse<ItemListResponse>> call,
                                   Response<ApiResponse<ItemListResponse>> response) {
                if (!stillBrowsing(ancestorGuid, container)) {
                    abandonPageRefresh();
                    return;
                }
                loadingView.setVisibility(View.GONE);
                Log.d("Overview", "browseItems response code=" + response.code());
                boolean ok = response.isSuccessful() && response.body() != null && response.body().code == 0;
                if (!ok) {
                    if (!samePage) showBrowseEmpty(container);
                    noteListRefreshDone(false);
                    return;
                }
                List<PlayListItem> list = response.body().data != null ? response.body().data.list : null;
                int total = response.body().data != null ? response.body().data.total : 0;
                String stamp = ancestorGuid + "|" + sortColumn + "|" + sortType + "|" + total + "|" + listStamp(list);
                if (samePage && stamp.equals(shownBrowseKey)) {
                    noteListRefreshDone(true);
                    return;
                }
                if (samePage) {
                    parkFocusOutside(container);
                    container.removeAllViews();
                }
                shownBrowseKey = stamp;
                if (list != null && !list.isEmpty()) {
                    savedBrowseList = list;
                    Log.d("Overview", "browseItems: got " + list.size() + " items, total=" + total);
                    showLibraryBrowseHeader(container, title);
                    renderLibraryGrid(container, list, total);
                } else {
                    savedBrowseList = list != null ? list : new ArrayList<PlayListItem>();
                    showBrowseEmpty(container);
                }
                noteListRefreshDone(true);
            }
            @Override
            public void onFailure(Call<ApiResponse<ItemListResponse>> call, Throwable t) {
                if (!stillBrowsing(ancestorGuid, container)) {
                    abandonPageRefresh();
                    return;
                }
                loadingView.setVisibility(View.GONE);
                noteListRefreshDone(false);
            }
        });
    }

    private boolean stillBrowsing(String guid, LinearLayout container) {
        if (guid == null || !guid.equals(savedBrowseGuid) || container != currentBrowseContainer) return false;
        if (savedDetailItem != null) return false;
        if (container == moviesContainer && showingOverview) return false;
        if (container == libraryContainer && isSearching) return false;
        return true;
    }

    private void showBrowseEmpty(LinearLayout container) {
        TextView e = new TextView(this);
        e.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 120));
        e.setGravity(Gravity.CENTER);
        e.setText("暂无内容");
        e.setTextColor(color(R.color.text_hint));
        e.setTextSize(14);
        container.addView(e);
    }

    /** 从缓存数据重绘浏览网格（横竖屏切换时调用） */

    private void renderBrowseGrid(List<PlayListItem> list, String title) {
        renderGridInContainer(list, title, libraryContainer);
    }

    /** 在指定容器中绘制缓存网格 */

    private void renderGridInContainer(List<PlayListItem> list, String title, LinearLayout container) {
        container.removeAllViews();
        showLibraryBrowseHeader(container, title);
        renderLibraryGrid(container, list, list == null ? 0 : list.size());
    }

    private void showLibraryBrowseHeader(LinearLayout container, String title) {
        String name = title == null ? "" : title;
        if (container == moviesContainer) {
            View back = findViewById(R.id.btnLibBack);
            View refresh = findViewById(R.id.btnHomeRefresh);
            View history = findViewById(R.id.btnHomeHistory);
            if (back != null) back.setVisibility(View.VISIBLE);
            if (refresh != null) refresh.setVisibility(View.GONE);
            if (history != null) history.setVisibility(View.GONE);
            View logo = findViewById(R.id.ivHomeLogo);
            if (logo != null) logo.setVisibility(View.GONE);
            if (tvHomeTitle != null) {
                tvHomeTitle.setText(name);
                tvHomeTitle.setGravity(Gravity.CENTER);
                android.widget.RelativeLayout.LayoutParams lp =
                        (android.widget.RelativeLayout.LayoutParams) tvHomeTitle.getLayoutParams();
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.leftMargin = dp(48);
                lp.rightMargin = dp(isTelevision() ? 104 : 56);
                lp.addRule(android.widget.RelativeLayout.RIGHT_OF, 0);
                lp.addRule(android.widget.RelativeLayout.CENTER_VERTICAL, 0);
                lp.addRule(android.widget.RelativeLayout.ALIGN_PARENT_BOTTOM);
                lp.bottomMargin = dp(13);
                tvHomeTitle.setLayoutParams(lp);
            }
            return;
        }
        View bar = findViewById(R.id.libBrowseBar);
        TextView browseTitle = findViewById(R.id.tvLibBrowseTitle);
        if (bar != null) bar.setVisibility(View.VISIBLE);
        if (browseTitle != null) browseTitle.setText(name);
    }

    private void clearLibraryBrowseHeader() {
        View back = findViewById(R.id.btnLibBack);
        View refresh = findViewById(R.id.btnHomeRefresh);
        View history = findViewById(R.id.btnHomeHistory);
        if (back != null) back.setVisibility(View.GONE);
        if (refresh != null) refresh.setVisibility(isTelevision() ? View.VISIBLE : View.GONE);
        if (history != null) history.setVisibility(View.VISIBLE);
        View logo = findViewById(R.id.ivHomeLogo);
        if (logo != null) logo.setVisibility(View.VISIBLE);
        if (tvHomeTitle != null) {
            tvHomeTitle.setText("肥牛播放器");
            tvHomeTitle.setGravity(Gravity.CENTER_VERTICAL);
            android.widget.RelativeLayout.LayoutParams lp =
                    (android.widget.RelativeLayout.LayoutParams) tvHomeTitle.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.leftMargin = dp(8);
            lp.rightMargin = dp(isTelevision() ? 196 : 108);
            lp.bottomMargin = dp(13);
            lp.addRule(android.widget.RelativeLayout.CENTER_VERTICAL, 0);
            lp.addRule(android.widget.RelativeLayout.ALIGN_PARENT_BOTTOM);
            lp.addRule(android.widget.RelativeLayout.RIGHT_OF, R.id.ivHomeLogo);
            tvHomeTitle.setLayoutParams(lp);
        }
        View bar = findViewById(R.id.libBrowseBar);
        if (bar != null) bar.setVisibility(View.GONE);
    }

    private void renderLibraryGrid(LinearLayout container, List<PlayListItem> list, int total) {
        container.addView(makeLibraryToolRow(total));
        if (list == null || list.isEmpty()) return;
        float density = getResources().getDisplayMetrics().density;
        int cols = Math.max(3, (int) (getResources().getDisplayMetrics().widthPixels / (120 * density)));
        int posterH = (getResources().getDisplayMetrics().widthPixels / cols) * 3 / 2;
        for (int idx = 0; idx < list.size(); idx += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOrientation(LinearLayout.HORIZONTAL);
            int inRow = Math.min(cols, list.size() - idx);
            for (int c = 0; c < cols && idx + c < list.size(); c++) {
                View card = makeLibraryPoster(list.get(idx + c), posterH);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                lp.leftMargin = dp(4);
                lp.rightMargin = dp(4);
                card.setLayoutParams(lp);
                row.addView(card);
            }
            for (int e = inRow; e < cols; e++) {
                View spacer = new View(this);
                spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1));
                row.addView(spacer);
            }
            container.addView(row);
            container.addView(makeSpacer(dp(14)));
        }
        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(container, 0));
        wireBrowseGrid(container);
    }

    // ==================== 媒体库排序筛选 ====================

    /** 使用当前排序重新加载媒体库内容 */
    private void reFetchLibraryItems() {
        if (currentBrowseGuid == null || currentBrowseContainer == null) return;
        browseItemsInContainer(currentBrowseGuid, currentBrowseTitle,
                currentBrowseContainer, currentBrowseLoading);
    }

    private View makeLibraryToolRow(int total) {
        LinearLayout bar = new LinearLayout(this);
        bar.setTag("lib_sort_bar");
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(6), dp(8), dp(10));
        int sortIdx = libSortColumnIndex;
        if (sortIdx < 0 || sortIdx >= LIB_SORT_LABELS.length) sortIdx = 0;
        LinearLayout sort = new LinearLayout(this);
        sort.setOrientation(LinearLayout.HORIZONTAL);
        sort.setGravity(Gravity.CENTER_VERTICAL);
        sort.setFocusable(true);
        sort.setClickable(true);
        sort.setBackgroundResource(R.drawable.bg_text_action);
        sort.setPadding(dp(8), dp(6), dp(4), dp(6));
        TextView sortLabel = new TextView(this);
        sortLabel.setText(LIB_SORT_LABELS[sortIdx]);
        sortLabel.setTextColor(color(R.color.text_secondary));
        sortLabel.setTextSize(14);
        sort.addView(sortLabel);
        AppCompatImageView sortArrow = new AppCompatImageView(this);
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        arrowLp.leftMargin = dp(2);
        sortArrow.setLayoutParams(arrowLp);
        sortArrow.setImageResource(R.drawable.ic_chevron_down);
        sortArrow.setContentDescription("排序");
        sort.addView(sortArrow);
        sort.setOnClickListener(v -> showLibrarySortSheet());
        bar.addView(sort);
        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1));
        bar.addView(gap);
        TextView count = new TextView(this);
        count.setText(String.valueOf(Math.max(total, 0)));
        count.setTextColor(color(R.color.text_primary));
        count.setTextSize(13);
        count.setGravity(Gravity.CENTER);
        count.setMinWidth(dp(36));
        count.setPadding(dp(8), dp(4), dp(8), dp(4));
        count.setBackgroundResource(R.drawable.bg_count_pill);
        bar.addView(count);
        return bar;
    }

    /** 从底部拉出排序。点当前项切换升降序，点其他项切换排序字段。 */
    private void showLibrarySortSheet() {
        final android.app.Dialog dialog = new android.app.Dialog(this);
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundResource(R.drawable.bg_sort_sheet);
        sheet.setPadding(dp(12), dp(20), dp(12), dp(28));

        TextView title = new TextView(this);
        title.setText("排序");
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(color(R.color.text_primary));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(2), 0, dp(14));
        sheet.addView(title);

        int current = libSortColumnIndex;
        if (current < 0 || current >= LIB_SORT_LABELS.length) current = 0;
        View focusTarget = null;
        for (int i = 0; i < LIB_SORT_LABELS.length; i++) {
            final int index = i;
            boolean selected = i == current;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(52));
            row.setPadding(dp(12), dp(8), dp(12), dp(8));
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackgroundResource(R.drawable.bg_text_action);

            TextView name = new TextView(this);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            name.setLayoutParams(nameLp);
            name.setText(LIB_SORT_LABELS[i]);
            name.setTextSize(16);
            name.setTextColor(color(selected ? R.color.text_primary : R.color.text_hint));
            row.addView(name);

            if (selected) {
                TextView order = new TextView(this);
                order.setText(libSortOrderIndex == 0 ? "升序排序" : "降序排序");
                order.setTextSize(15);
                order.setTextColor(color(R.color.text_primary));
                row.addView(order);
                AppCompatImageView arrow = new AppCompatImageView(this);
                LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(dp(16), dp(16));
                arrowLp.leftMargin = dp(4);
                arrow.setLayoutParams(arrowLp);
                arrow.setImageResource(R.drawable.ic_chevron_down);
                if (libSortOrderIndex == 0) arrow.setRotation(180f);
                row.addView(arrow);
                focusTarget = row;
            }

            row.setOnClickListener(v -> {
                if (index == libSortColumnIndex) {
                    libSortOrderIndex = libSortOrderIndex == 0 ? 1 : 0;
                } else {
                    libSortColumnIndex = index;
                }
                dialog.dismiss();
                reFetchLibraryItems();
            });
            sheet.addView(row);
        }

        dialog.setContentView(sheet);
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setGravity(Gravity.BOTTOM);
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setWindowAnimations(android.R.style.Animation_InputMethod);
        }
        dialog.show();
        if (focusTarget != null) focusTarget.requestFocus();
    }

    private View makeLibraryPoster(PlayListItem item, int posterH) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_poster_card);
        card.setPadding(dp(2), dp(2), dp(2), dp(2));
        card.setFocusable(true);

        FrameLayout posterBox = new FrameLayout(this);
        posterBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, posterH));
        RoundedImageView iv = new RoundedImageView(this);
        iv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(color(R.color.bg_poster));
        iv.setCornerRadius(12);
        String imgUrl = makePosterUrl(item.coverPath());
        if (imgUrl != null) iv.setTag(imgUrl);
        posterBox.addView(iv);

        String rating = itemRating(item);
        if (!rating.isEmpty()) {
            TextView badge = makeOverlayBadge(rating, Gravity.TOP | Gravity.RIGHT);
            badge.setBackgroundResource(R.drawable.bg_rating_badge);
            badge.setTextColor(0xFF8BE38A);
            posterBox.addView(badge);
        }
        String res = itemResolution(item);
        if (!res.isEmpty()) posterBox.addView(makeOverlayBadge(res, Gravity.BOTTOM | Gravity.RIGHT));
        card.addView(posterBox);

        TextView title = new TextView(this);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(6);
        title.setLayoutParams(titleLp);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(13);
        title.setTextColor(color(R.color.text_primary));
        title.setText(item.title != null ? item.title : "未知");
        card.addView(title);

        String year = itemYear(item);
        if (!year.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(year);
            sub.setTextSize(12);
            sub.setTextColor(color(R.color.text_hint));
            sub.setPadding(0, dp(2), 0, 0);
            card.addView(sub);
        }
        card.setOnFocusChangeListener((v, hasFocus) -> {
            title.setSelected(hasFocus);
            title.setTextColor(hasFocus ? color(R.color.border_focused) : color(R.color.text_primary));
        });
        card.setTag(item);
        card.setOnClickListener(v -> onItemClick((PlayListItem) card.getTag()));
        return card;
    }

    /** 构建排序筛选栏 */
    private LinearLayout makeLibSortFilterBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundResource(R.drawable.bg_input);
        bar.setPadding(16, 18, 16, 18);

        // 排序方式标签
        TextView sortLabel = new TextView(this);
        sortLabel.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sortLabel.setGravity(Gravity.CENTER_VERTICAL);
        sortLabel.setText("排序方式: ");
        sortLabel.setTextColor(color(R.color.text_secondary));
        sortLabel.setTextSize(13);
        bar.addView(sortLabel);

        // 排序列选择按钮
        Button sortColumnBtn = new Button(this);
        sortColumnBtn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, 78));
        sortColumnBtn.setBackgroundResource(R.drawable.bg_btn_primary);
        String[] colLabels = {"添加日期", "发行日期"};
        sortColumnBtn.setText(colLabels[libSortColumnIndex] + " ▾");
        sortColumnBtn.setTextColor(color(R.color.text_primary));
        sortColumnBtn.setTextSize(12);
        sortColumnBtn.setFocusable(true);
        sortColumnBtn.setPadding(14, 0, 14, 0);
        sortColumnBtn.setOnFocusChangeListener((v, hasFocus) -> {
            v.setScaleX(hasFocus ? 1.08f : 1.0f);
            v.setScaleY(hasFocus ? 1.08f : 1.0f);
        });
        final Button colBtnRef = sortColumnBtn;
        sortColumnBtn.setOnClickListener(v ->
                new android.app.AlertDialog.Builder(this)
                        .setTitle("排序方式")
                        .setSingleChoiceItems(colLabels, libSortColumnIndex,
                                (dialog, which) -> {
                                    libSortColumnIndex = which;
                                    colBtnRef.setText(colLabels[which] + " ▾");
                                    dialog.dismiss();
                                    reFetchLibraryItems();
                                })
                        .setNegativeButton("取消", null)
                        .show()
        );
        bar.addView(sortColumnBtn);

        // 弹性间隔
        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        bar.addView(spacer);

        // 顺序标签
        TextView orderLabel = new TextView(this);
        orderLabel.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        orderLabel.setGravity(Gravity.CENTER_VERTICAL);
        orderLabel.setText("顺序: ");
        orderLabel.setTextColor(color(R.color.text_secondary));
        orderLabel.setTextSize(13);
        bar.addView(orderLabel);

        // 排序顺序选择按钮
        Button sortOrderBtn = new Button(this);
        sortOrderBtn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, 78));
        sortOrderBtn.setBackgroundResource(R.drawable.bg_btn_primary);
        String[] orderLabels = {"升序", "降序"};
        sortOrderBtn.setText(orderLabels[libSortOrderIndex] + " ▾");
        sortOrderBtn.setTextColor(color(R.color.text_primary));
        sortOrderBtn.setTextSize(12);
        sortOrderBtn.setFocusable(true);
        sortOrderBtn.setPadding(14, 0, 14, 0);
        sortOrderBtn.setOnFocusChangeListener((v, hasFocus) -> {
            v.setScaleX(hasFocus ? 1.08f : 1.0f);
            v.setScaleY(hasFocus ? 1.08f : 1.0f);
        });
        final Button orderBtnRef = sortOrderBtn;
        sortOrderBtn.setOnClickListener(v ->
                new android.app.AlertDialog.Builder(this)
                        .setTitle("排序顺序")
                        .setSingleChoiceItems(orderLabels, libSortOrderIndex,
                                (dialog, which) -> {
                                    libSortOrderIndex = which;
                                    orderBtnRef.setText(orderLabels[which] + " ▾");
                                    dialog.dismiss();
                                    reFetchLibraryItems();
                                })
                        .setNegativeButton("取消", null)
                        .show()
        );
        bar.addView(sortOrderBtn);

        return bar;
    }

    /** 启动播放器 */
    private void launchPlayer(String guid, String title, String tvTitle, int epNum,
                              String poster, String cat, long ts, long dur) {
        launchPlayer(guid, title, tvTitle, epNum, poster, cat, ts, dur, null);
    }

    private void launchPlayer(String guid, String title, String tvTitle, int epNum,
                              String poster, String cat, long ts, long dur, String parentGuid) {
        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("guid", guid);
        intent.putExtra("title", title);
        intent.putExtra("tv_title", tvTitle);
        intent.putExtra("episode_number", epNum);
        intent.putExtra("poster", poster);
        intent.putExtra("category", cat);
        intent.putExtra("ts", ts);
        intent.putExtra("duration", dur);
        if (parentGuid != null) intent.putExtra("parent_guid", parentGuid);
        startActivity(intent);
    }


    private TextView makeMetaChip(String text) {
        TextView tv = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        tv.setLayoutParams(lp);
        tv.setText(text);
        tv.setTextColor(color(R.color.text_primary));
        tv.setTextSize(12);
        tv.setPadding(dp(10), dp(4), dp(10), dp(4));
        tv.setBackgroundResource(R.drawable.bg_meta_chip);
        tv.setSingleLine(true);
        return tv;
    }

    private TextView makeSectionLabel(String text) {
        TextView h = new TextView(this);
        h.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        h.setPadding(0, dp(4), 0, dp(8));
        h.setText(text);
        h.setTextColor(color(R.color.text_secondary));
        h.setTextSize(13);
        return h;
    }

    private String formatRuntimeLabel(long sec) {
        if (sec <= 0) return "";
        long m = (sec + 30) / 60;
        if (m < 60) return m + "分钟";
        long h = m / 60;
        long rm = m % 60;
        return rm > 0 ? h + "小时" + rm + "分钟" : h + "小时";
    }

    private String detailYear(PlayInfoResponse info, PlayListItem item) {
        String date = null;
        if (info.item != null && info.item.releaseDate != null && !info.item.releaseDate.isEmpty()) {
            date = info.item.releaseDate;
        } else if (info.item != null && info.item.airDate != null && !info.item.airDate.isEmpty()) {
            date = info.item.airDate;
        } else {
            date = item.airDate;
        }
        if (date != null && date.length() >= 4 && Character.isDigit(date.charAt(0))) {
            return date.substring(0, 4);
        }
        return "";
    }

    private String detailResolution(PlayInfoResponse info, PlayListItem item) {
        List<String> res = null;
        if (info.item != null && info.item.mediaStream != null) res = info.item.mediaStream.resolutions;
        if ((res == null || res.isEmpty()) && item.mediaStream != null) res = item.mediaStream.resolutions;
        if (res == null || res.isEmpty() || res.get(0) == null) return "";
        String raw = res.get(0);
        String u = raw.toUpperCase();
        if (u.contains("2160") || u.contains("4K") || u.contains("UHD")) return "4K";
        if (u.contains("1440") || u.contains("2K")) return "2K";
        if (u.contains("1080")) return "1080P";
        if (u.contains("720")) return "720P";
        return raw.length() > 8 ? "" : raw;
    }

    private String detailAudio(PlayInfoResponse info) {
        if (info.item == null || info.item.mediaStream == null
                || info.item.mediaStream.audioType == null
                || info.item.mediaStream.audioType.isEmpty()) return "";
        String a = info.item.mediaStream.audioType.get(0);
        if (a == null) return "";
        return a.length() > 18 ? a.substring(0, 18) : a;
    }

    // ==================== 详情页（getPlayInfo → 按类型展示） ====================



    private void showDetail(PlayListItem item) {
        if (item != null && item.isPerson()) {
            openSearchedPerson(item);
            return;
        }
        parkDetailOrigin(item);
        showingOverview = false;
        showingEpisodes = false;
        showingSeasonEpisodes = false;
        detailExtrasToken++;
        revealTab(0);
        syncHomeSwipe();
        setDetailChrome(true);
        syncHeroTimer();
        moviesContainer.removeAllViews();
        TextView loading = new TextView(this);
        loading.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(140)));
        loading.setGravity(Gravity.CENTER);
        loading.setText("加载中...");
        loading.setTextColor(color(R.color.text_hint));
        loading.setTextSize(14);
        moviesContainer.addView(loading);

        Map<String, String> body = new HashMap<>();
        body.put("item_guid", item.guid);
        apiManager.getApi().getPlayInfo(body).enqueue(new Callback<ApiResponse<PlayInfoResponse>>() {
            @Override
            public void onResponse(Call<ApiResponse<PlayInfoResponse>> call,
                                   Response<ApiResponse<PlayInfoResponse>> response) {
                tvMoviesLoading.setVisibility(View.GONE);
                if (!response.isSuccessful() || response.body() == null || response.body().code != 0
                        || response.body().data == null) {
                    // 搜索里的人物有时不带 type，播放详情会失败。能查到人物档案就进人物页。
                    probePerson(item);
                    return;
                }
                buildDetailPage(item, response.body().data);
            }
            @Override
            public void onFailure(Call<ApiResponse<PlayInfoResponse>> call, Throwable t) {
                tvMoviesLoading.setVisibility(View.GONE);
                AppToast.show(HomeActivity.this, "网络错误: " + t.getMessage());
            }
        });
    }

    /** 构建详情页（飞牛影视风格：背景图 + 海报叠字 + 标签 + 剧集横滑） */
    private void buildDetailPage(PlayListItem item, PlayInfoResponse info) {
        moviesContainer.removeAllViews();
        savedDetailItem = item;
        savedDetailInfo = info;
        showingEpisodes = false;
        detailPlayBtn = null;
        detailOverview = null;
        detailSeasonRow = null;
        detailChipRow = null;
        detailRangeRow = null;
        detailRangeScroll = null;
        detailEpCount = null;
        detailEpisodeBox = null;
        detailEpisodeHost = null;
        detailCastRow = null;
        detailMediaBtn = null;
        detailFileSlot = null;
        setDetailChrome(true);

        boolean land = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;

        String epTitle = info.item != null && info.item.title != null ? info.item.title : item.title;
        String series = info.item != null && info.item.tvTitle != null ? info.item.tvTitle : "";
        if (series.isEmpty() && item.tvTitle != null) series = item.tvTitle;
        int epNum = info.item != null ? info.item.episodeNumber : item.episodeNumber;
        int seasonNum = info.item != null ? info.item.seasonNumber : item.seasonNumber;

        String typeStr = info.type != null ? info.type : item.type;
        String typeLabel = "电影";
        if ("Episode".equals(typeStr) || "TV".equals(typeStr)) typeLabel = "剧集";
        else if ("Video".equals(typeStr)) typeLabel = "视频";
        boolean isSeries = "TV".equals(typeStr) || "Episode".equals(typeStr);
        if (isSeries) {
            buildSeriesHub(item, info);
            return;
        }

        String mainTitle = !series.isEmpty() ? series : (epTitle != null ? epTitle : "");
        if (item.guid != null && item.guid.startsWith("fnmedia-line-item:")
                && item.title != null && !item.title.isEmpty()) {
            mainTitle = item.title;
        }
        String subTitle = "";
        if (isSeries) {
            StringBuilder sub = new StringBuilder();
            if (seasonNum > 0) sub.append("第").append(seasonNum).append("季");
            if (epNum > 0) {
                if (sub.length() > 0) sub.append(" ");
                sub.append("第").append(epNum).append("集");
            }
            if (epTitle != null && !epTitle.isEmpty() && !epTitle.equals(mainTitle)) {
                if (sub.length() > 0) sub.append(" · ");
                sub.append(epTitle);
            }
            subTitle = sub.toString();
        }

        String voteRaw = item.voteAverage;
        if ((voteRaw == null || voteRaw.isEmpty()) && info.item != null) voteRaw = info.item.voteAverage;
        String voteLabel = null;
        if (voteRaw != null && !voteRaw.isEmpty() && !voteRaw.equals("0") && !voteRaw.equals("0.0")) {
            try {
                float v = Float.parseFloat(voteRaw);
                if (v > 0) voteLabel = String.format(java.util.Locale.US, "%.1f", v);
            } catch (NumberFormatException ignored) {}
        }

        int runtime = info.item != null ? info.item.runtime : item.runtime;
        long rawDur = info.item != null && info.item.duration > 0 ? info.item.duration : 0;
        if (rawDur <= 0 && runtime > 0) rawDur = runtime * 60L;
        if (rawDur <= 0) rawDur = item.duration;
        final long pDur = rawDur;
        final long pTs = info.ts > 0 ? info.ts : (item.ts > 0 ? item.ts : 0);
        final int progressPct = pDur > 0 ? Math.max(0, Math.min(100, (int) (pTs * 100 / pDur))) : 0;
        final String pGuid = item.guid;
        final String pTitle = item.title;
        final String pTV = !series.isEmpty() ? series : "";
        final String pPoster = item.poster;
        final String pCat = item.getCategoryLabel();
        final int pEp = item.episodeNumber;
        final String pParentGuid = info.parentGuid != null && !info.parentGuid.isEmpty()
                ? info.parentGuid : item.parentGuid;

        String backdropPath = info.getBackdropPath();
        if (backdropPath == null) backdropPath = item.poster;
        String posterPath = info.getPosterPath();
        if (posterPath == null) posterPath = item.poster;
        String backdropUrl = makeImageUrl(backdropPath, 800);
        String posterUrl = makeImageUrl(posterPath, 400);

        int posterW = dp(land ? 168 : 120);
        int posterH = posterW * 3 / 2;
        int heroH = posterH + dp(56);

        FrameLayout hero = new FrameLayout(this);
        hero.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heroH));
        hero.setBackgroundColor(color(R.color.bg_poster));
        hero.setClipChildren(false);
        hero.setClipToPadding(false);

        ImageView backdrop = new ImageView(this);
        backdrop.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setBackgroundColor(color(R.color.bg_poster));
        hero.addView(backdrop);

        View dim = new View(this);
        dim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dim.setBackgroundColor(0x66000000);
        hero.addView(dim);

        View fade = new View(this);
        fade.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fade.setBackgroundResource(R.drawable.bg_detail_fade);
        hero.addView(fade);
        beginDetailCanvas(fade);
        loadDetailBackdrop(backdrop, backdropUrl);

        LinearLayout heroRow = new LinearLayout(this);
        FrameLayout.LayoutParams rowLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.gravity = Gravity.BOTTOM;
        heroRow.setLayoutParams(rowLp);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);
        heroRow.setGravity(Gravity.BOTTOM);
        heroRow.setPadding(dp(16), dp(12), dp(16), dp(16));

        RoundedImageView poster = new RoundedImageView(this);
        poster.setLayoutParams(new LinearLayout.LayoutParams(posterW, posterH));
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(color(R.color.bg_card));
        poster.setCornerRadius(10);
        if (posterUrl != null) {
            SimpleImageLoader.load(posterUrl, poster, apiManager.getClient());
        }
        heroRow.addView(poster);

        LinearLayout infoCol = new LinearLayout(this);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        infoLp.leftMargin = dp(16);
        infoCol.setLayoutParams(infoLp);
        infoCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleBig = new TextView(this);
        titleBig.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        titleBig.setText(mainTitle.trim());
        titleBig.setTextColor(color(R.color.text_white));
        titleBig.setTextSize(land ? 26 : 20);
        titleBig.setTypeface(Typeface.DEFAULT_BOLD);
        titleBig.setMaxLines(2);
        titleBig.setEllipsize(TextUtils.TruncateAt.END);
        titleBig.setShadowLayer(6, 0, 1, 0xCC000000);
        infoCol.addView(titleBig);

        String original = info.item != null ? info.item.originalTitle : null;
        if (original != null && !original.isEmpty() && !original.equals(mainTitle)) {
            TextView origTv = new TextView(this);
            origTv.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            origTv.setPadding(0, dp(2), 0, 0);
            origTv.setText(original);
            origTv.setTextColor(color(R.color.text_hint));
            origTv.setTextSize(13);
            origTv.setSingleLine(true);
            origTv.setEllipsize(TextUtils.TruncateAt.END);
            infoCol.addView(origTv);
        }

        if (!subTitle.isEmpty()) {
            TextView subTv = new TextView(this);
            subTv.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            subTv.setPadding(0, dp(4), 0, 0);
            subTv.setText(subTitle);
            subTv.setTextColor(color(R.color.text_secondary));
            subTv.setTextSize(13);
            subTv.setSingleLine(true);
            subTv.setEllipsize(TextUtils.TruncateAt.END);
            infoCol.addView(subTv);
        }

        HorizontalScrollView chipScroll = makeHsv();
        LinearLayout.LayoutParams chipScrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipScrollLp.topMargin = dp(10);
        chipScroll.setLayoutParams(chipScrollLp);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        chips.addView(makeMetaChip(typeLabel));
        String year = detailYear(info, item);
        if (!year.isEmpty()) chips.addView(makeMetaChip(year));
        if (voteLabel != null) {
            TextView score = makeMetaChip(voteLabel);
            score.setTextColor(color(R.color.rating_gold));
            chips.addView(score);
        }
        String runtimeLabel = formatRuntimeLabel(pDur);
        if (!runtimeLabel.isEmpty()) chips.addView(makeMetaChip(runtimeLabel));
        String resLabel = detailResolution(info, item);
        if (!resLabel.isEmpty()) chips.addView(makeMetaChip(resLabel));
        String audioLabel = detailAudio(info);
        if (!audioLabel.isEmpty()) chips.addView(makeMetaChip(audioLabel));
        chipScroll.addView(chips);
        infoCol.addView(chipScroll);

        Button playBtn = new Button(this);
        playBtn.setId(View.generateViewId());
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
        playLp.topMargin = dp(14);
        playBtn.setLayoutParams(playLp);
        playBtn.setMinWidth(dp(148));
        playBtn.setPadding(dp(22), 0, dp(22), 0);
        playBtn.setBackgroundResource(R.drawable.bg_btn_primary);
        playBtn.setFocusable(true);
        playBtn.setGravity(Gravity.CENTER);
        playBtn.setAllCaps(false);
        playBtn.setTextColor(color(R.color.text_white));
        playBtn.setTextSize(16);
        playBtn.setTypeface(Typeface.DEFAULT_BOLD);
        if (isSeries && epNum > 0) playBtn.setText("第" + epNum + "集");
        else playBtn.setText(pTs > 0 ? "继续播放" : "播放");
        playBtn.setOnClickListener(v -> {
            Object tag = playBtn.getTag();
            long finalDur = tag instanceof Long ? (Long) tag : pDur;
            launchPlayer(pGuid, pTitle, pTV, pEp, pPoster, pCat, pTs, finalDur, pParentGuid);
        });
        infoCol.addView(playBtn);

        if (pTs > 0) {
            LinearLayout progRow = new LinearLayout(this);
            LinearLayout.LayoutParams progRowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            progRowLp.topMargin = dp(8);
            progRow.setLayoutParams(progRowLp);
            progRow.setOrientation(LinearLayout.VERTICAL);

            LinearLayout pBar = new LinearLayout(this);
            pBar.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
            pBar.setOrientation(LinearLayout.HORIZONTAL);
            pBar.setWeightSum(100);
            View fill = new View(this);
            fill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, progressPct));
            fill.setBackgroundColor(color(R.color.colorPrimary));
            pBar.addView(fill);
            View rest = new View(this);
            rest.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100 - progressPct));
            rest.setBackgroundColor(color(R.color.progress_track));
            pBar.addView(rest);
            progRow.addView(pBar);

            TextView progTv = new TextView(this);
            progTv.setPadding(0, dp(4), 0, 0);
            progTv.setTextSize(12);
            progTv.setTextColor(color(R.color.text_hint));
            progTv.setText(formatDuration(pTs) + " / " + formatDuration(pDur));
            progRow.addView(progTv);
            infoCol.addView(progRow);
        }

        heroRow.addView(infoCol);
        hero.addView(heroRow);
        moviesContainer.addView(hero);

        LinearLayout below = newDetailBelow();

        String overview = info.item != null && info.item.overview != null
                ? info.item.overview : item.overview;
        if (overview != null && !overview.isEmpty()) {
            below.addView(makeSectionLabel("简介"));
            final TextView ov = new TextView(this);
            ov.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            ov.setText(overview);
            ov.setTextColor(color(R.color.text_secondary));
            ov.setTextSize(14);
            ov.setLineSpacing(6, 1);
            ov.setMaxLines(4);
            ov.setEllipsize(TextUtils.TruncateAt.END);
            ov.setFocusable(true);
            ov.setOnClickListener(v -> {
                boolean collapsed = ov.getMaxLines() == 4;
                ov.setMaxLines(collapsed ? Integer.MAX_VALUE : 4);
                ov.setEllipsize(collapsed ? null : TextUtils.TruncateAt.END);
            });
            ov.setOnFocusChangeListener((v, hasFocus) ->
                    ov.setTextColor(hasFocus ? color(R.color.text_primary) : color(R.color.text_secondary)));
            detailOverview = ov;
            below.addView(ov);
            below.addView(makeSpacer(dp(12)));
        }

        attachDetailExtras(below, item.guid, item.guid, info);

        if (isSeries && item.guid != null && !item.guid.isEmpty()) {
            LinearLayout seasonsBox = new LinearLayout(this);
            seasonsBox.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            seasonsBox.setOrientation(LinearLayout.VERTICAL);
            below.addView(seasonsBox);
            loadSeasons(seasonsBox, item.guid, item, playBtn, pTs, seasonNum, pParentGuid);
        }

        moviesContainer.addView(below);
        detailPlayBtn = playBtn;
        detailSeasonRow = null;
        detailChipRow = null;
        detailRangeRow = null;
        detailRangeScroll = null;
        detailEpCount = null;
        detailEpisodeBox = null;
        detailEpisodeHost = null;
        wireDetailNav();
        playBtn.post(playBtn::requestFocus);
    }

    /** 加载剧集列表并按季分组 */
    private void loadEpisodes(final LinearLayout content, final String parentGuid, final PlayListItem item,
                              final Button playBtn, final long pTs, final String historyEpGuid) {
        apiManager.getApi().getEpisodeList(parentGuid).enqueue(new Callback<ApiResponse<List<PlayListItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<PlayListItem>>> call,
                                   Response<ApiResponse<List<PlayListItem>>> response) {
                if (!response.isSuccessful() || response.body() == null || response.body().code != 0
                        || response.body().data == null || response.body().data.isEmpty()) return;
                List<PlayListItem> episodes = response.body().data;
                showSeasons(content, episodes, item);
                // 从剧集列表找到历史记录对应的那一集，用它的精确时长覆盖按钮
                if (historyEpGuid != null) {
                    for (PlayListItem ep : episodes) {
                        if (ep.guid.equals(historyEpGuid) && ep.duration > 0) {
                            long epDur = ep.duration;
                            Log.d("Detail", "剧集列表匹配到历史剧集, 时长: " + formatDuration(epDur));
                            playBtn.setText("▶  继续播放\n" + formatDuration(pTs) + " / " + formatDuration(epDur));
                            // 通过 setTag 把修正后的时长传给点击监听
                            playBtn.setTag(epDur);
                            break;
                        }
                    }
                }
            }
            @Override public void onFailure(Call<ApiResponse<List<PlayListItem>>> call, Throwable t) {}
        });
    }

    private void restoreDetailPage() {
        if (showingSeasonEpisodes && detailOpenedSeason != null && detailSeasons != null
                && savedDetailItem != null && savedDetailInfo != null) {
            showSeasonEpisodePage(detailOpenedSeason, detailSeasons);
            return;
        }
        showingSeasonEpisodes = false;
        buildDetailPage(savedDetailItem, savedDetailInfo);
    }

    /** 剧集详情第一级：大标题、播放按钮、季海报。点季卡片再进选集。 */
    private void buildSeriesHub(PlayListItem item, PlayInfoResponse info) {
        showingSeasonEpisodes = false;
        detailOpenedSeason = null;
        detailSeasons = null;
        detailPlayTarget = null;
        detailSeasonLine = null;

        boolean land = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        String series = info.item != null && info.item.tvTitle != null ? info.item.tvTitle : "";
        if (series.isEmpty() && item.tvTitle != null) series = item.tvTitle;
        String epTitle = info.item != null && info.item.title != null ? info.item.title : item.title;
        String mainTitle = !series.isEmpty() ? series : (epTitle != null ? epTitle : "");
        if (item.guid != null && item.guid.startsWith("fnmedia-line-item:")
                && item.title != null && !item.title.isEmpty()) {
            mainTitle = item.title;
        }
        int epNum = info.item != null ? info.item.episodeNumber : item.episodeNumber;
        int seasonNum = info.item != null ? info.item.seasonNumber : item.seasonNumber;

        String backdropPath = info.getBackdropPath();
        if (backdropPath == null) backdropPath = item.poster;
        String backdropUrl = makeImageUrl(backdropPath, 800);

        int heroH = dp(land ? 240 : 210);
        FrameLayout hero = new FrameLayout(this);
        hero.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heroH));
        hero.setBackgroundColor(color(R.color.bg_poster));

        ImageView backdrop = new ImageView(this);
        backdrop.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(backdrop);

        View fade = new View(this);
        fade.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fade.setBackgroundResource(R.drawable.bg_detail_fade);
        hero.addView(fade);
        beginDetailCanvas(fade);
        loadDetailBackdrop(backdrop, backdropUrl);

        LinearLayout titleBox = new LinearLayout(this);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.gravity = Gravity.BOTTOM;
        titleBox.setLayoutParams(titleLp);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(20), dp(12), dp(20), dp(18));

        TextView titleBig = new TextView(this);
        titleBig.setText(mainTitle.trim());
        titleBig.setTextColor(color(R.color.text_white));
        titleBig.setTextSize(land ? 34 : 30);
        titleBig.setTypeface(Typeface.DEFAULT_BOLD);
        titleBig.setMaxLines(2);
        titleBig.setEllipsize(TextUtils.TruncateAt.END);
        titleBig.setShadowLayer(8, 0, 2, 0xCC000000);
        titleBox.addView(titleBig);

        String meta = seriesMetaLine(info, item);
        if (!meta.isEmpty()) {
            TextView metaTv = new TextView(this);
            metaTv.setPadding(0, dp(8), 0, 0);
            metaTv.setText(meta);
            metaTv.setTextColor(color(R.color.text_secondary));
            metaTv.setTextSize(13);
            metaTv.setSingleLine(true);
            metaTv.setEllipsize(TextUtils.TruncateAt.END);
            titleBox.addView(metaTv);
        }
        hero.addView(titleBox);
        moviesContainer.addView(hero);

        LinearLayout below = newDetailBelow();
        Button playBtn = makeSeriesPlayButton(seasonPlayText(seasonNum, epNum, info.ts > 0 || item.ts > 0));
        below.addView(playBtn);
        addDetailOverview(below, info, item);

        String parent = info.parentGuid != null && !info.parentGuid.isEmpty()
                ? info.parentGuid : item.parentGuid;

        LinearLayout seasonsBox = new LinearLayout(this);
        seasonsBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        seasonsBox.setOrientation(LinearLayout.VERTICAL);
        below.addView(seasonsBox);
        moviesContainer.addView(below);

        detailPlayBtn = playBtn;
        long pTs = info.ts > 0 ? info.ts : (item.ts > 0 ? item.ts : 0);
        loadSeasons(seasonsBox, item.guid, item, playBtn, pTs, seasonNum, parent);
        wireDetailNav();
        playBtn.post(playBtn::requestFocus);
    }

    private String seriesMetaLine(PlayInfoResponse info, PlayListItem item) {
        List<String> parts = new ArrayList<>();
        parts.add("影视剧");
        String year = detailYear(info, item);
        if (!year.isEmpty()) parts.add(year);
        if (info.item != null && info.item.productionCountries != null) {
            StringBuilder countries = new StringBuilder();
            for (String c : info.item.productionCountries) {
                if (c == null || c.trim().isEmpty()) continue;
                if (countries.length() > 0) countries.append("·");
                countries.append(c.trim());
            }
            if (countries.length() > 0) parts.add(countries.toString());
        }
        StringBuilder line = new StringBuilder();
        for (String p : parts) {
            if (line.length() > 0) line.append(" / ");
            line.append(p);
        }
        return line.toString();
    }

    private String seasonPlayText(int seasonNum, int epNum, boolean resume) {
        if (seasonNum == 0 && epNum > 0) return "特别篇 集 " + epNum;
        if (seasonNum > 0 && epNum > 0) return "季 " + seasonNum + " 集 " + epNum;
        if (epNum > 0) return "第" + epNum + "集";
        return resume ? "继续播放" : "播放";
    }

    /** 第 0 季和特别篇都显示为特别篇。 */
    private String seasonLabel(PlayListItem season) {
        if (season == null) return "";
        if (season.seasonNumber == 0 || isSpecialSeason(season)) return "特别篇";
        return "第" + season.seasonNumber + "季";
    }

    private boolean isSpecialSeason(PlayListItem season) {
        String title = season.title == null ? "" : season.title.trim();
        String lower = title.toLowerCase();
        return title.contains("特别") || title.contains("特典") || title.contains("番外")
                || lower.contains("special") || lower.equals("sp")
                || lower.contains("ova") || lower.contains("oad");
    }

    private Button makeSeriesPlayButton(String text) {
        Button playBtn = new Button(this);
        playBtn.setId(View.generateViewId());
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
        playLp.topMargin = dp(4);
        playLp.bottomMargin = dp(12);
        playBtn.setLayoutParams(playLp);
        playBtn.setMinWidth(dp(168));
        playBtn.setPadding(dp(22), 0, dp(22), 0);
        playBtn.setBackgroundResource(R.drawable.bg_btn_primary);
        playBtn.setFocusable(true);
        playBtn.setGravity(Gravity.CENTER);
        playBtn.setAllCaps(false);
        playBtn.setTextColor(color(R.color.text_white));
        playBtn.setTextSize(16);
        playBtn.setTypeface(Typeface.DEFAULT_BOLD);
        playBtn.setText(text);
        playBtn.setOnClickListener(v -> launchCurrentDetail());
        return playBtn;
    }

    private void launchCurrentDetail() {
        PlayListItem item = detailPlayTarget != null ? detailPlayTarget : savedDetailItem;
        if (item == null) return;
        long dur = item.duration > 0 ? item.duration : (item.runtime > 0 ? item.runtime * 60L : 0);
        if (detailPlayBtn != null && detailPlayBtn.getTag() instanceof Long) {
            dur = (Long) detailPlayBtn.getTag();
        }
        long ts = 0;
        if (detailPlayTarget == null && savedDetailInfo != null && savedDetailInfo.ts > 0) {
            ts = savedDetailInfo.ts;
        } else if (item.ts > 0) {
            ts = item.ts;
        }
        String tv = item.tvTitle != null && !item.tvTitle.isEmpty() ? item.tvTitle : "";
        launchPlayer(item.guid, item.title, tv, item.episodeNumber, item.poster,
                item.getCategoryLabel(), ts, dur, item.parentGuid);
    }

    private LinearLayout newDetailBelow() {
        LinearLayout below = new LinearLayout(this);
        below.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        below.setOrientation(LinearLayout.VERTICAL);
        below.setPadding(dp(16), dp(8), dp(16), dp(28));
        trackDetailSurface(below);
        return below;
    }

    private void addDetailOverview(LinearLayout below, PlayInfoResponse info, PlayListItem item) {
        String overview = info.item != null && info.item.overview != null
                ? info.item.overview : item.overview;
        if (overview == null || overview.isEmpty()) return;
        final TextView ov = new TextView(this);
        ov.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ov.setText(overview);
        ov.setTextColor(color(R.color.text_secondary));
        ov.setTextSize(14);
        ov.setLineSpacing(6, 1);
        ov.setMaxLines(3);
        ov.setEllipsize(TextUtils.TruncateAt.END);
        ov.setFocusable(true);
        ov.setOnClickListener(v -> {
            boolean collapsed = ov.getMaxLines() == 3;
            ov.setMaxLines(collapsed ? Integer.MAX_VALUE : 3);
            ov.setEllipsize(collapsed ? null : TextUtils.TruncateAt.END);
        });
        ov.setOnFocusChangeListener((v, hasFocus) ->
                ov.setTextColor(hasFocus ? color(R.color.text_primary) : color(R.color.text_secondary)));
        detailOverview = ov;
        below.addView(ov);
        below.addView(makeSpacer(dp(14)));
    }

    /** 剧集详情第二级：某一季的海报、简介和选集。 */
    private void showSeasonEpisodePage(PlayListItem season, List<PlayListItem> seasons) {
        if (savedDetailItem == null || savedDetailInfo == null || season == null) return;
        showingSeasonEpisodes = true;
        detailOpenedSeason = season;
        detailSeasons = seasons;
        detailPlayTarget = null;
        PlayListItem item = savedDetailItem;
        PlayInfoResponse info = savedDetailInfo;

        moviesContainer.removeAllViews();
        detailPlayBtn = null;
        detailOverview = null;
        detailSeasonRow = null;
        detailChipRow = null;
        detailRangeRow = null;
        detailRangeScroll = null;
        detailEpCount = null;
        detailEpisodeBox = null;
        detailEpisodeHost = null;
        detailSeasonLine = null;
        detailCastRow = null;
        detailMediaBtn = null;
        detailFileSlot = null;
        setDetailChrome(true);

        boolean land = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        String series = info.item != null && info.item.tvTitle != null ? info.item.tvTitle : "";
        if (series.isEmpty() && item.tvTitle != null) series = item.tvTitle;
        String mainTitle = !series.isEmpty() ? series
                : (item.title != null ? item.title : "");
        int sn = season.seasonNumber;
        String year = season.airDate != null && season.airDate.length() >= 4
                ? season.airDate.substring(0, 4) : detailYear(info, item);
        String rating = itemRating(season);
        if (rating.isEmpty() && info.item != null) {
            PlayListItem voteHolder = new PlayListItem();
            voteHolder.voteAverage = info.item.voteAverage;
            rating = itemRating(voteHolder);
        }

        String posterPath = season.poster != null && !season.poster.isEmpty()
                ? season.poster : info.getPosterPath();
        if (posterPath == null) posterPath = item.poster;
        String backdropPath = info.getBackdropPath();
        if (backdropPath == null) backdropPath = posterPath;

        int posterW = dp(land ? 132 : 108);
        int posterH = posterW * 3 / 2;
        FrameLayout hero = new FrameLayout(this);
        hero.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, posterH + dp(48)));
        hero.setBackgroundColor(color(R.color.bg_poster));

        ImageView backdrop = new ImageView(this);
        backdrop.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(backdrop);
        String backdropUrl = makeImageUrl(backdropPath, 800);

        View dim = new View(this);
        dim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dim.setBackgroundColor(0x88000000);
        hero.addView(dim);
        View fade = new View(this);
        fade.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fade.setBackgroundResource(R.drawable.bg_detail_fade);
        hero.addView(fade);
        beginDetailCanvas(fade);
        loadDetailBackdrop(backdrop, backdropUrl);

        LinearLayout heroRow = new LinearLayout(this);
        FrameLayout.LayoutParams rowLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.gravity = Gravity.BOTTOM;
        heroRow.setLayoutParams(rowLp);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);
        heroRow.setGravity(Gravity.CENTER_VERTICAL);
        heroRow.setPadding(dp(16), dp(12), dp(16), dp(16));

        RoundedImageView poster = new RoundedImageView(this);
        poster.setLayoutParams(new LinearLayout.LayoutParams(posterW, posterH));
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setCornerRadius(8);
        poster.setBackgroundColor(color(R.color.bg_card));
        String posterUrl = makeImageUrl(posterPath, 400);
        if (posterUrl != null) SimpleImageLoader.load(posterUrl, poster, apiManager.getClient());
        heroRow.addView(poster);

        LinearLayout infoCol = new LinearLayout(this);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        infoLp.leftMargin = dp(14);
        infoCol.setLayoutParams(infoLp);
        infoCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleBig = new TextView(this);
        titleBig.setText(mainTitle.trim());
        titleBig.setTextColor(color(R.color.text_white));
        titleBig.setTextSize(land ? 26 : 22);
        titleBig.setTypeface(Typeface.DEFAULT_BOLD);
        titleBig.setMaxLines(2);
        titleBig.setEllipsize(TextUtils.TruncateAt.END);
        infoCol.addView(titleBig);

        TextView seasonLine = new TextView(this);
        seasonLine.setPadding(0, dp(6), 0, 0);
        seasonLine.setText(seasonLabel(season));
        seasonLine.setTextColor(color(R.color.text_secondary));
        seasonLine.setTextSize(14);
        infoCol.addView(seasonLine);
        detailSeasonLine = seasonLine;

        if (!rating.isEmpty() || !year.isEmpty()) {
            TextView extra = new TextView(this);
            extra.setPadding(0, dp(4), 0, 0);
            extra.setTextColor(color(R.color.rating_gold));
            extra.setTextSize(13);
            extra.setText((rating.isEmpty() ? "" : rating) + (year.isEmpty() ? "" : (rating.isEmpty() ? "" : "   ") + year));
            if (rating.isEmpty()) extra.setTextColor(color(R.color.text_secondary));
            infoCol.addView(extra);
        }
        heroRow.addView(infoCol);
        hero.addView(heroRow);
        moviesContainer.addView(hero);

        LinearLayout below = newDetailBelow();
        int sameSeasonEp = item.seasonNumber == sn ? item.episodeNumber : 0;
        Button playBtn = makeSeriesPlayButton(sameSeasonEp > 0 ? "第" + sameSeasonEp + "集" : "播放");
        below.addView(playBtn);
        addDetailOverview(below, info, item);

        LinearLayout epBox = prepareEpisodeSection(below);
        if (seasons != null && seasons.size() > 1 && detailRangeScroll != null) {
            below.addView(makeSeasonTabRow(seasons, season, epBox, item, playBtn, 0),
                    below.indexOfChild(detailRangeScroll));
        }
        attachDetailExtras(below, season.guid, null, info);
        moviesContainer.addView(below);
        detailPlayBtn = playBtn;
        long pTs = info.ts > 0 ? info.ts : item.ts;
        fillSeasonEpisodes(epBox, season.guid, item, playBtn, pTs, 1, sn);
        wireDetailNav();
        playBtn.post(playBtn::requestFocus);
    }

    /** 加载季列表。有季卡片时只展示季，点进后再看集。 */
    private void loadSeasons(final LinearLayout content, final String itemGuid, final PlayListItem item,
                              final Button playBtn, final long pTs, final int preferSeason,
                              final String fallbackSeasonGuid) {
        apiManager.getApi().getSeasonList(itemGuid).enqueue(new Callback<ApiResponse<List<PlayListItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<PlayListItem>>> call,
                                   Response<ApiResponse<List<PlayListItem>>> response) {
                if (showingSeasonEpisodes) return;
                if (savedDetailItem == null || item.guid == null || !item.guid.equals(savedDetailItem.guid)) return;
                List<PlayListItem> seasons = (response.isSuccessful() && response.body() != null
                        && response.body().code == 0) ? response.body().data : null;
                if (seasons == null || seasons.isEmpty()) {
                    if (fallbackSeasonGuid != null && !fallbackSeasonGuid.isEmpty()) {
                        LinearLayout epBox = prepareEpisodeSection(content);
                        attachDetailExtras(content, fallbackSeasonGuid, null, savedDetailInfo);
                        fillSeasonEpisodes(epBox, fallbackSeasonGuid, item, playBtn, pTs, 1, preferSeason);
                    }
                    return;
                }

                PlayListItem selected = seasons.get(0);
                for (PlayListItem s : seasons) {
                    if (s.seasonNumber == preferSeason) {
                        selected = s;
                        break;
                    }
                }
                detailSeasons = seasons;
                content.addView(makeSeasonPosterRow(seasons, selected));
                wireDetailNav();
            }
            @Override             public void onFailure(Call<ApiResponse<List<PlayListItem>>> call, Throwable t) {
                if (showingSeasonEpisodes) return;
                if (fallbackSeasonGuid != null && !fallbackSeasonGuid.isEmpty()
                        && savedDetailItem != null && item.guid != null
                        && item.guid.equals(savedDetailItem.guid)) {
                    LinearLayout epBox = prepareEpisodeSection(content);
                    attachDetailExtras(content, fallbackSeasonGuid, null, savedDetailInfo);
                    fillSeasonEpisodes(epBox, fallbackSeasonGuid, item, playBtn, pTs, 1, preferSeason);
                }
            }
        });
    }

    private LinearLayout newEpisodeBox() {
        LinearLayout epBox = new LinearLayout(this);
        epBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        epBox.setOrientation(LinearLayout.VERTICAL);
        return epBox;
    }

    private TextView makePlainLabel(String text) {
        TextView h = new TextView(this);
        h.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        h.setPadding(0, dp(10), 0, dp(8));
        h.setText(text);
        h.setTextColor(color(R.color.text_primary));
        h.setTextSize(15);
        return h;
    }

    private void applySeriesPlayLabel(Button playBtn, int seasonCount, int seasonNum, int epNum) {
        if (playBtn == null || epNum <= 0) return;
        if (seasonCount > 1 && seasonNum > 0) playBtn.setText("季 " + seasonNum + " 集 " + epNum);
        else playBtn.setText("第" + epNum + "集");
    }

    /** 选集标题、分段条和剧集横滑区。分段条插在标题和剧集之间。 */
    private LinearLayout prepareEpisodeSection(LinearLayout content) {
        LinearLayout header = new LinearLayout(this);
        header.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(8), 0, dp(6));

        TextView title = new TextView(this);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        title.setText("选集");
        title.setTextColor(color(R.color.text_primary));
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title);

        TextView count = new TextView(this);
        count.setTextColor(color(R.color.text_secondary));
        count.setTextSize(14);
        header.addView(count);
        detailEpCount = count;
        content.addView(header);

        HorizontalScrollView rangeScroll = makeHsv();
        LinearLayout.LayoutParams rangeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rangeLp.bottomMargin = dp(8);
        rangeScroll.setLayoutParams(rangeLp);
        rangeScroll.setVisibility(View.GONE);
        LinearLayout rangeBar = new LinearLayout(this);
        rangeBar.setOrientation(LinearLayout.HORIZONTAL);
        rangeBar.setGravity(Gravity.CENTER_VERTICAL);
        rangeBar.setMinimumHeight(dp(40));
        rangeBar.setBackgroundResource(R.drawable.bg_episode_range_bar);
        rangeBar.setPadding(dp(4), 0, dp(4), 0);
        rangeScroll.addView(rangeBar);
        content.addView(rangeScroll);
        detailRangeScroll = rangeScroll;
        detailRangeRow = rangeBar;

        LinearLayout epBox = newEpisodeBox();
        content.addView(epBox);
        detailEpisodeHost = epBox;
        detailEpisodeBox = epBox;
        return epBox;
    }

    private View makeSeasonPosterRow(List<PlayListItem> seasons, PlayListItem selected) {
        HorizontalScrollView hsv = makeHsv();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, dp(4));
        final List<View> cards = new ArrayList<>();
        for (final PlayListItem season : seasons) {
            View card = makeSeasonPosterCard(season);
            card.setOnClickListener(v -> showSeasonEpisodePage(season, seasons));
            cards.add(card);
            row.addView(card);
        }
        hsv.addView(row);
        detailSeasonRow = row;
        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(hsv, 0));
        return hsv;
    }

    private View makeSeasonPosterCard(PlayListItem season) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(112), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(12);
        card.setLayoutParams(lp);

        FrameLayout shot = new FrameLayout(this);
        shot.setLayoutParams(new LinearLayout.LayoutParams(dp(112), dp(158)));
        shot.setBackgroundResource(R.drawable.bg_season_poster);
        shot.setDuplicateParentStateEnabled(true);
        shot.setPadding(dp(2), dp(2), dp(2), dp(2));

        RoundedImageView poster = new RoundedImageView(this);
        poster.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setCornerRadius(8);
        poster.setBackgroundColor(color(R.color.bg_poster));
        String img = makePosterUrl(season.poster);
        if (img != null) poster.setTag(img);
        shot.addView(poster);

        String rating = itemRating(season);
        if (!rating.isEmpty()) shot.addView(makeOverlayBadge(rating, Gravity.TOP | Gravity.LEFT));
        String res = shortResolution(season);
        if (!res.isEmpty()) shot.addView(makeOverlayBadge(res, Gravity.BOTTOM | Gravity.RIGHT));
        card.addView(shot);

        TextView name = new TextView(this);
        name.setPadding(0, dp(6), 0, 0);
        name.setText(seasonLabel(season));
        name.setTextColor(color(R.color.text_primary));
        name.setTextSize(14);
        name.setGravity(Gravity.CENTER);
        card.addView(name);

        int eps = season.localNumberOfEpisodes > 0 ? season.localNumberOfEpisodes : season.numberOfEpisodes;
        String year = season.airDate != null && season.airDate.length() >= 4 ? season.airDate.substring(0, 4) : "";
        String sub = "";
        if (eps > 0) sub = "共" + eps + "集";
        if (!year.isEmpty()) sub = sub.isEmpty() ? year : sub + " · " + year;
        if (!sub.isEmpty()) {
            TextView meta = new TextView(this);
            meta.setText(sub);
            meta.setTextColor(color(R.color.text_hint));
            meta.setTextSize(12);
            meta.setGravity(Gravity.CENTER);
            meta.setPadding(0, dp(2), 0, 0);
            card.addView(meta);
        }
        card.setTag(season.guid);
        return card;
    }

    private View makeSeasonTabRow(List<PlayListItem> seasons, PlayListItem selected,
                                  LinearLayout epBox, PlayListItem item, Button playBtn, long pTs) {
        HorizontalScrollView hsv = makeHsv();
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsvLp.bottomMargin = dp(6);
        hsv.setLayoutParams(hsvLp);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final List<TextView> tabs = new ArrayList<>();
        for (int i = 0; i < seasons.size(); i++) {
            final PlayListItem season = seasons.get(i);
            if (i > 0) {
                TextView slash = new TextView(this);
                slash.setText("  /  ");
                slash.setTextColor(color(R.color.text_hint));
                slash.setTextSize(14);
                row.addView(slash);
            }
            TextView tab = new TextView(this);
            tab.setText(seasonLabel(season));
            tab.setTextSize(15);
            tab.setPadding(dp(4), dp(6), dp(4), dp(6));
            tab.setFocusable(true);
            tab.setClickable(true);
            tab.setTag(season.guid);
            boolean on = season.guid != null && season.guid.equals(selected.guid);
            styleSeasonTab(tab, on);
            tab.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) tab.setTextColor(color(R.color.border_focused));
                else styleSeasonTab(tab, tab.isSelected());
            });
            tab.setOnClickListener(v -> {
                for (TextView t : tabs) styleSeasonTab(t, false);
                styleSeasonTab(tab, true);
                detailOpenedSeason = season;
                int sn = season.seasonNumber;
                if (detailSeasonLine != null) detailSeasonLine.setText(seasonLabel(season));
                applySeriesPlayLabel(playBtn, 1, sn, item.episodeNumber);
                fillSeasonEpisodes(epBox, season.guid, item, playBtn, pTs, 1, sn);
            });
            tabs.add(tab);
            row.addView(tab);
        }
        hsv.addView(row);
        detailChipRow = row;
        return hsv;
    }

    private void styleSeasonTabs(PlayListItem season) {
        if (detailChipRow == null || season == null) return;
        for (int i = 0; i < detailChipRow.getChildCount(); i++) {
            View child = detailChipRow.getChildAt(i);
            if (child instanceof TextView && child.getTag() instanceof String) {
                styleSeasonTab((TextView) child, season.guid != null && season.guid.equals(child.getTag()));
            }
        }
        if (detailSeasonRow != null) {
            for (int i = 0; i < detailSeasonRow.getChildCount(); i++) {
                detailSeasonRow.getChildAt(i).setSelected(false);
            }
        }
    }

    private void styleSeasonTab(TextView tab, boolean selected) {
        tab.setSelected(selected);
        tab.setTextColor(selected ? color(R.color.colorPrimary) : color(R.color.text_secondary));
        tab.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private void fillSeasonEpisodes(final LinearLayout epBox, final String seasonGuid,
                                    final PlayListItem item, final Button playBtn, final long pTs,
                                    final int seasonCount, final int seasonNum) {
        if (epBox == null || seasonGuid == null || seasonGuid.isEmpty()) return;
        epBox.removeAllViews();
        TextView loading = new TextView(this);
        loading.setTextColor(color(R.color.text_hint));
        loading.setTextSize(13);
        loading.setText("加载剧集...");
        epBox.addView(loading);
        if (detailRangeScroll != null) detailRangeScroll.setVisibility(View.GONE);
        if (detailRangeRow != null) detailRangeRow.setVisibility(View.GONE);

        apiManager.getApi().getEpisodeList(seasonGuid).enqueue(new Callback<ApiResponse<List<PlayListItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<PlayListItem>>> call,
                                   Response<ApiResponse<List<PlayListItem>>> response) {
                if (savedDetailItem == null || item.guid == null || !item.guid.equals(savedDetailItem.guid)) return;
                epBox.removeAllViews();
                if (!response.isSuccessful() || response.body() == null || response.body().code != 0
                        || response.body().data == null || response.body().data.isEmpty()) {
                    TextView empty = new TextView(HomeActivity.this);
                    empty.setText("暂无剧集");
                    empty.setTextColor(color(R.color.text_hint));
                    empty.setTextSize(13);
                    epBox.addView(empty);
                    if (detailEpCount != null) detailEpCount.setText("");
                    return;
                }
                final List<PlayListItem> episodes = response.body().data;
                if (detailEpCount != null) detailEpCount.setText("共" + episodes.size() + " >");
                int currentPage = 0;
                int currentEp = item.episodeNumber;
                for (int i = 0; i < episodes.size(); i++) {
                    PlayListItem ep = episodes.get(i);
                    if (ep.guid != null && ep.guid.equals(item.guid)) {
                        currentPage = episodePageOf(ep, i);
                        currentEp = episodeDisplayNumber(ep, i);
                        break;
                    }
                }
                PlayListItem pick = episodes.get(0);
                for (PlayListItem ep : episodes) {
                    if (ep.guid != null && item.guid != null && ep.guid.equals(item.guid)) {
                        pick = ep;
                        break;
                    }
                }
                if (showingSeasonEpisodes) {
                    detailPlayTarget = pick;
                    if (pick.episodeNumber > 0) currentEp = pick.episodeNumber;
                }
                applySeriesPlayLabel(playBtn, showingSeasonEpisodes ? 1 : seasonCount, seasonNum, currentEp);
                buildEpisodeRanges(epBox, episodes, currentPage, item, playBtn);
                showEpisodePage(epBox, episodes, currentPage, item, playBtn);
            }
            @Override public void onFailure(Call<ApiResponse<List<PlayListItem>>> call, Throwable t) {
                if (savedDetailItem == null || item.guid == null || !item.guid.equals(savedDetailItem.guid)) return;
                epBox.removeAllViews();
                TextView err = new TextView(HomeActivity.this);
                err.setText("剧集加载失败");
                err.setTextColor(color(R.color.text_hint));
                err.setTextSize(13);
                epBox.addView(err);
            }
        });
    }

    private void buildEpisodeRanges(final LinearLayout epBox, final List<PlayListItem> episodes,
                                    final int currentPage, final PlayListItem item, final Button playBtn) {
        if (detailRangeRow == null || !(detailRangeRow instanceof LinearLayout)) return;
        LinearLayout bar = (LinearLayout) detailRangeRow;
        bar.removeAllViews();
        int pages = Math.max(1, (episodeMaxNumber(episodes) + EPISODE_PAGE - 1) / EPISODE_PAGE);
        if (pages <= 1 || detailRangeScroll == null) {
            if (detailRangeScroll != null) detailRangeScroll.setVisibility(View.GONE);
            bar.setVisibility(View.GONE);
            return;
        }
        detailRangeScroll.setVisibility(View.VISIBLE);
        bar.setVisibility(View.VISIBLE);
        int maxNum = episodeMaxNumber(episodes);
        final List<TextView> chips = new ArrayList<>();
        final int[] pageHolder = {currentPage};
        for (int p = 0; p < pages; p++) {
            int start = p * EPISODE_PAGE + 1;
            int end = Math.min((p + 1) * EPISODE_PAGE, maxNum);
            TextView chip = new TextView(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            chip.setLayoutParams(lp);
            chip.setMinWidth(dp(72));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), 0, dp(12), 0);
            chip.setText(start + "-" + end);
            chip.setTextSize(13);
            chip.setFocusable(true);
            chip.setBackgroundResource(R.drawable.bg_episode_chip);
            final int page = p;
            chip.setOnClickListener(v -> selectEpisodeRange(chips, pageHolder, page, epBox, episodes, item, playBtn));
            chip.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus && isTelevision()) {
                    selectEpisodeRange(chips, pageHolder, page, epBox, episodes, item, playBtn);
                }
            });
            chips.add(chip);
            bar.addView(chip);
        }
        styleEpisodeRangeChips(chips, currentPage);
    }

    private void selectEpisodeRange(List<TextView> chips, int[] pageHolder, int page,
                                    LinearLayout epBox, List<PlayListItem> episodes,
                                    PlayListItem item, Button playBtn) {
        if (pageHolder[0] == page) return;
        pageHolder[0] = page;
        styleEpisodeRangeChips(chips, page);
        showEpisodePage(epBox, episodes, page, item, playBtn);
    }

    private boolean isTelevision() {
        int mode = getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_TYPE_MASK;
        if (mode == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION) return true;
        return getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    private void styleEpisodeRangeChips(List<TextView> chips, int page) {
        for (int i = 0; i < chips.size(); i++) {
            TextView chip = chips.get(i);
            boolean on = i == page;
            chip.setSelected(on);
            chip.setTextColor(on ? color(R.color.text_primary) : color(R.color.text_secondary));
        }
    }

    private void showEpisodePage(LinearLayout epBox, List<PlayListItem> episodes, int page,
                                 PlayListItem item, Button playBtn) {
        epBox.removeAllViews();
        HorizontalScrollView hsv = makeHsv();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(2), 0, dp(4));
        View currentView = null;
        for (int i = 0; i < episodes.size(); i++) {
            PlayListItem ep = episodes.get(i);
            if (episodePageOf(ep, i) != page) continue;
            boolean current = ep.guid != null && ep.guid.equals(item.guid);
            View card = makeDetailEpisodeCard(ep, i, current);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    dp(200), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(12);
            card.setLayoutParams(lp);
            row.addView(card);
            if (current) {
                currentView = card;
                if (ep.duration > 0 && playBtn != null) playBtn.setTag(ep.duration);
            }
        }
        hsv.addView(row);
        epBox.addView(hsv);
        detailEpisodeBox = row;
        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(hsv, 0));
        if (currentView != null) {
            View target = currentView;
            target.post(() -> target.requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0, Math.max(target.getWidth(), 1), Math.max(target.getHeight(), 1)),
                    false));
        }
        wireDetailNav();
    }

    private int episodeDisplayNumber(PlayListItem ep, int index) {
        return ep.episodeNumber > 0 ? ep.episodeNumber : index + 1;
    }

    private int episodePageOf(PlayListItem ep, int index) {
        return Math.max(0, (episodeDisplayNumber(ep, index) - 1) / EPISODE_PAGE);
    }

    private int episodeMaxNumber(List<PlayListItem> episodes) {
        int max = episodes.size();
        for (int i = 0; i < episodes.size(); i++) {
            max = Math.max(max, episodeDisplayNumber(episodes.get(i), i));
        }
        return Math.max(1, max);
    }

    private String shortResolution(PlayListItem item) {
        if (item == null || item.mediaStream == null || item.mediaStream.resolutions == null
                || item.mediaStream.resolutions.isEmpty() || item.mediaStream.resolutions.get(0) == null) {
            return "";
        }
        String u = item.mediaStream.resolutions.get(0).toUpperCase();
        if (u.contains("2160") || u.contains("4K") || u.contains("UHD")) return "4K";
        if (u.contains("1080")) return "1080";
        if (u.contains("720")) return "720";
        return "";
    }

    private String formatDurationWords(long sec) {
        if (sec <= 0) return "";
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        if (h > 0) return h + "小时" + m + "分钟" + s + "秒";
        if (m > 0) return m + "分钟" + s + "秒";
        return s + "秒";
    }

    private View makeDetailEpisodeCard(PlayListItem ep, int index, boolean isCurrent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_poster_card);
        card.setPadding(dp(2), dp(2), dp(2), dp(2));
        card.setFocusable(true);

        FrameLayout shot = new FrameLayout(this);
        shot.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(112)));

        RoundedImageView poster = new RoundedImageView(this);
        poster.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setCornerRadius(8);
        poster.setBackgroundColor(color(R.color.bg_poster));
        String imgUrl = makePosterUrl(ep.poster);
        if (imgUrl != null) poster.setTag(imgUrl);
        shot.addView(poster);

        String res = shortResolution(ep);
        if (!res.isEmpty()) shot.addView(makeOverlayBadge(res, Gravity.BOTTOM | Gravity.RIGHT));

        if (ep.duration > 0 && ep.ts > 0) {
            int pct = Math.max(0, Math.min(100, (int) (ep.ts * 100 / ep.duration)));
            if (pct > 0) {
                LinearLayout pBar = new LinearLayout(this);
                FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
                barLp.gravity = Gravity.BOTTOM;
                pBar.setLayoutParams(barLp);
                pBar.setOrientation(LinearLayout.HORIZONTAL);
                pBar.setWeightSum(100);
                View fill = new View(this);
                fill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, pct));
                fill.setBackgroundColor(color(R.color.colorPrimary));
                pBar.addView(fill);
                View rest = new View(this);
                rest.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100 - pct));
                rest.setBackgroundColor(color(R.color.progress_track));
                pBar.addView(rest);
                shot.addView(pBar);
            }
        }
        card.addView(shot);

        int num = episodeDisplayNumber(ep, index);
        String name = ep.title != null ? ep.title : "";
        TextView title = new TextView(this);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(6);
        title.setLayoutParams(titleLp);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(color(R.color.text_primary));
        title.setText(name.isEmpty() ? String.valueOf(num) : num + "." + name);
        card.addView(title);

        if (ep.overview != null && !ep.overview.isEmpty()) {
            TextView ov = new TextView(this);
            ov.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            ov.setText(ep.overview);
            ov.setTextColor(color(R.color.text_hint));
            ov.setTextSize(12);
            ov.setMaxLines(2);
            ov.setEllipsize(TextUtils.TruncateAt.END);
            ov.setPadding(0, dp(2), 0, 0);
            card.addView(ov);
        }

        long durSec = ep.duration > 0 ? ep.duration : (ep.runtime > 0 ? ep.runtime * 60L : 0);
        String durText = formatDurationWords(durSec);
        if (!durText.isEmpty()) {
            TextView dur = new TextView(this);
            dur.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            dur.setTextSize(12);
            dur.setTextColor(color(R.color.text_secondary));
            dur.setPadding(0, dp(2), 0, 0);
            dur.setText(durText);
            card.addView(dur);
        }

        final String eg = ep.guid;
        final String et = ep.title;
        final String eTV = ep.tvTitle != null ? ep.tvTitle : "";
        final int eEp = ep.episodeNumber;
        final String epPo = ep.poster;
        final String epCa = ep.getCategoryLabel();
        final long epTs = ep.ts > 0 ? ep.ts : 0;
        final long epDu = ep.duration;
        final String epPG = ep.parentGuid;
        card.setOnClickListener(v -> launchPlayer(eg, et, eTV, eEp, epPo, epCa, epTs, epDu, epPG));
        return card;
    }

    /** 加载某季的剧集列表（点击季后调用，直接显示剧集） */
    private void loadEpisodesForSeason(String seasonGuid, int seasonNumber, PlayListItem original) {
        showingEpisodes = true;
        setDetailChrome(true);
        moviesContainer.setPadding(dp(16), dp(8), dp(16), dp(16));
        moviesContainer.removeAllViews();
        TextView h = new TextView(this);
        h.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        h.setPadding(dp(4), dp(12), dp(4), dp(12));
        h.setText(seasonNumber == 0 ? "特别篇" : "第 " + seasonNumber + " 季");
        h.setTextColor(color(R.color.text_primary));
        h.setTextSize(18);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        moviesContainer.addView(h);

        apiManager.getApi().getEpisodeList(seasonGuid).enqueue(new Callback<ApiResponse<List<PlayListItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<PlayListItem>>> call,
                                   Response<ApiResponse<List<PlayListItem>>> response) {
                if (!response.isSuccessful() || response.body() == null || response.body().code != 0
                        || response.body().data == null || response.body().data.isEmpty()) return;
                for (PlayListItem ep : response.body().data) {
                    moviesContainer.addView(makeEpisodeItem(ep, ep.guid.equals(original.guid)));
                    moviesContainer.addView(makeSpacer(dp(8)));
                }
                new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(moviesContainer, 0));
            }
            @Override public void onFailure(Call<ApiResponse<List<PlayListItem>>> call, Throwable t) {}
        });
    }

    /** 显示季列表 */

    private void showSeasons(LinearLayout content, List<PlayListItem> episodes, PlayListItem item) {
        Map<Integer, List<PlayListItem>> map = new HashMap<>();
        for (PlayListItem ep : episodes) {
            int sn = ep.seasonNumber;
            if (!map.containsKey(sn)) map.put(sn, new ArrayList<PlayListItem>());
            map.get(sn).add(ep);
        }

        TextView h = new TextView(this);
        h.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        h.setPadding(0, 14, 0, 14);
        h.setText("选择剧集");
        h.setTextColor(color(R.color.text_primary));
        h.setTextSize(22);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(h);

        List<Integer> nums = new ArrayList<>(map.keySet());
        java.util.Collections.sort(nums);
        for (final int sn : nums) {
            final List<PlayListItem> eps = map.get(sn);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setBackgroundResource(R.drawable.bg_media_card);
            card.setPadding(16, 18, 16, 18);
            card.setFocusable(true);
            card.setMinimumHeight(56);

            LinearLayout tc = new LinearLayout(this);
            tc.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            tc.setOrientation(LinearLayout.VERTICAL);
            tc.setGravity(Gravity.CENTER_VERTICAL);
            TextView st = new TextView(this); st.setTextSize(16); st.setTextColor(color(R.color.text_primary));
            st.setText("第 " + sn + " 季"); tc.addView(st);
            TextView ss = new TextView(this); ss.setTextSize(12); ss.setTextColor(color(R.color.text_hint));
            ss.setText(eps.size() + " 集"); tc.addView(ss);
            card.addView(tc);

            TextView ar = new TextView(this);
            ar.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            ar.setText(">"); ar.setTextColor(color(R.color.text_hint)); ar.setTextSize(20);
            ar.setGravity(Gravity.CENTER); ar.setPadding(8, 0, 0, 0);
            card.addView(ar);

            card.setOnClickListener(v -> showEpisodes(eps, sn, sn == 1 ? item : item));
            content.addView(card);
            content.addView(makeSpacer(6));
        }
    }

    /** 显示某季剧集 */

    private void showEpisodes(List<PlayListItem> eps, int sn, PlayListItem original) {
        showingEpisodes = true;
        setDetailChrome(true);
        moviesContainer.setPadding(dp(16), dp(8), dp(16), dp(16));
        moviesContainer.removeAllViews();

        TextView h = new TextView(this);
        h.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        h.setPadding(dp(4), dp(12), dp(4), dp(12));
        h.setText("第 " + sn + " 季");
        h.setTextColor(color(R.color.text_primary));
        h.setTextSize(18);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        moviesContainer.addView(h);

        for (PlayListItem ep : eps) {
            moviesContainer.addView(makeEpisodeItem(ep, ep.guid.equals(original.guid)));
            moviesContainer.addView(makeSpacer(dp(8)));
        }
        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(moviesContainer, 0));
        List<View> cards = TvFocus.collectVisibleFocusables(moviesContainer);
        TvFocus.bindChain(cards);
        if (!cards.isEmpty()) {
            bindTabBar(TvFocus.listOf(cards.get(0)), TvFocus.listOf(cards.get(cards.size() - 1)));
        }
        TvFocus.sealAll(cards);
    }

    /** 剧集条目卡片 */

    private View makeEpisodeItem(PlayListItem ep, boolean isCurrent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackgroundResource(R.drawable.bg_poster_card);
        card.setPadding(dp(2), dp(2), dp(2), dp(2));
        card.setFocusable(true);
        card.setGravity(Gravity.CENTER_VERTICAL);

        final String eg = ep.guid;
        final String et = ep.title;
        final String eTV = ep.tvTitle != null ? ep.tvTitle : "";
        final int eEp = ep.episodeNumber;
        final String epPo = ep.poster;
        final String epCa = ep.getCategoryLabel();
        final long epTs = ep.ts > 0 ? ep.ts : 0;
        final long epDu = ep.duration;
        final String epPG = ep.parentGuid;
        card.setOnClickListener(v -> launchPlayer(eg, et, eTV, eEp, epPo, epCa, epTs, epDu, epPG));

        FrameLayout shot = new FrameLayout(this);
        shot.setLayoutParams(new LinearLayout.LayoutParams(dp(128), dp(72)));
        RoundedImageView still = new RoundedImageView(this);
        still.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        still.setScaleType(ImageView.ScaleType.CENTER_CROP);
        still.setCornerRadius(8);
        still.setBackgroundColor(color(R.color.bg_poster));
        String imgUrl = makePosterUrl(ep.poster);
        if (imgUrl != null) still.setTag(imgUrl);
        shot.addView(still);
        int pct = ep.duration > 0 ? Math.max(0, Math.min(100, (int) (ep.ts * 100 / ep.duration))) : 0;
        if (pct > 0) {
            LinearLayout pBar = new LinearLayout(this);
            FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
            barLp.gravity = Gravity.BOTTOM;
            pBar.setLayoutParams(barLp);
            pBar.setOrientation(LinearLayout.HORIZONTAL);
            pBar.setWeightSum(100);
            View fill = new View(this);
            fill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, pct));
            fill.setBackgroundColor(color(R.color.colorPrimary));
            pBar.addView(fill);
            View rest = new View(this);
            rest.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100 - pct));
            rest.setBackgroundColor(color(R.color.progress_track));
            pBar.addView(rest);
            shot.addView(pBar);
        }
        card.addView(shot);

        LinearLayout infoCol = new LinearLayout(this);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        infoLp.leftMargin = dp(12);
        infoCol.setLayoutParams(infoLp);
        infoCol.setOrientation(LinearLayout.VERTICAL);

        TextView epTitle = new TextView(this);
        epTitle.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        epTitle.setTextSize(15);
        epTitle.setTextColor(isCurrent ? color(R.color.colorAccent) : color(R.color.text_primary));
        epTitle.setSingleLine(true);
        epTitle.setEllipsize(TextUtils.TruncateAt.END);
        epTitle.setText(ep.title != null ? ep.title : "未知");
        infoCol.addView(epTitle);

        StringBuilder sub = new StringBuilder();
        if (ep.episodeNumber > 0) sub.append("第").append(ep.episodeNumber).append("集");
        if (ep.duration > 0) {
            if (sub.length() > 0) sub.append("  ·  ");
            sub.append(formatRuntimeLabel(ep.duration));
        }
        if (isCurrent) {
            if (sub.length() > 0) sub.append("  ·  ");
            sub.append("当前");
        } else if (ep.watched == 1) {
            if (sub.length() > 0) sub.append("  ·  ");
            sub.append("已看");
        }
        if (sub.length() > 0) {
            TextView subTv = new TextView(this);
            subTv.setPadding(0, dp(4), 0, 0);
            subTv.setTextSize(12);
            subTv.setTextColor(color(R.color.text_hint));
            subTv.setText(sub.toString());
            infoCol.addView(subTv);
        }
        card.addView(infoCol);
        return card;
    }


    // ==================== 媒体库 Tab ====================


    private void loadMediaLibraries() {
        isSearching = false;
        final boolean keepPage = libraryListOnScreen();
        View browseBar = findViewById(R.id.libBrowseBar);
        if (browseBar != null) browseBar.setVisibility(View.GONE);
        showLibrarySearchBox(true);
        if (tvLibraryPageTitle != null) tvLibraryPageTitle.setVisibility(View.VISIBLE);
        if (!keepPage) {
            clearContainer(libraryContainer, tvLibraryLoading, tvLibraryEmpty);
            tvLibraryLoading.setVisibility(View.VISIBLE);
        }

        final int[] retryCount = {1};
        apiManager.getApi().getMediaDbList().enqueue(new Callback<ApiResponse<List<MediaDbItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<MediaDbItem>>> call,
                                   Response<ApiResponse<List<MediaDbItem>>> response) {
                Integer apiCode = response.body() != null ? response.body().code : null;
                if (SessionGuard.isAuthFailure(response.code(), apiCode) && retryCount[0] > 0) {
                    retryCount[0]--;
                    Log.d("Home", "Auth Failed，重试中...");
                    call.clone().enqueue(this);
                    return;
                }
                if (savedBrowseGuid != null || isSearching || currentTab != 1) {
                    abandonPageRefresh();
                    return;
                }
                tvLibraryLoading.setVisibility(View.GONE);
                if (SessionGuard.isAuthFailure(response.code(), apiCode)) {
                    abandonPageRefresh();
                    SessionGuard.expire();
                    return;
                }
                if (response.isSuccessful() && response.body() != null && response.body().code == 0
                        && response.body().data != null && !response.body().data.isEmpty()) {
                    List<MediaDbItem> filteredLibs = new ArrayList<>(response.body().data);
                    String stamp = libsStamp(filteredLibs);
                    mediaLibraries.clear();
                    mediaLibraries.addAll(filteredLibs);
                    if (keepPage && stamp.equals(shownLibListKey)) {
                        loadLibraryCounts(filteredLibs);
                        noteListRefreshDone(true);
                        return;
                    }
                    shownLibListKey = stamp;
                    populateLibGrid(libraryContainer, filteredLibs);
                    noteListRefreshDone(true);
                    return;
                }
                if (!keepPage) tvLibraryEmpty.setVisibility(View.VISIBLE);
                noteListRefreshDone(false);
            }
            @Override
            public void onFailure(Call<ApiResponse<List<MediaDbItem>>> call, Throwable t) {
                if (savedBrowseGuid != null || isSearching || currentTab != 1) {
                    abandonPageRefresh();
                    return;
                }
                tvLibraryLoading.setVisibility(View.GONE);
                if (!keepPage) {
                    tvLibraryEmpty.setText("加载失败: " + t.getMessage());
                    tvLibraryEmpty.setVisibility(View.VISIBLE);
                }
                noteListRefreshDone(false);
            }
        });
    }

    // ==================== 搜索 ====================

    private void setupSearch() {
        if (etSearch == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            // 电视遥控器移到搜索框时不弹键盘；手机第一次点就要能输入
            etSearch.setShowSoftInputOnFocus(!isTelevision());
        }
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_GO
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                submitLibrarySearch();
                return true;
            }
            return false;
        });
        // 点搜索框是去改字。框里已经有上次的关键词时，不能再当成一次新搜索把键盘收掉。
        etSearch.setOnClickListener(v -> focusLibrarySearch());
        etSearch.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && searchEntryTab < 0) searchEntryTab = currentTab;
            if (hasFocus && !isTelevision()) v.post(this::showLibraryKeyboard);
        });
        etSearch.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            boolean center = keyCode == KeyEvent.KEYCODE_DPAD_CENTER;
            boolean enter = keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER;
            if (!center && !enter) return false;
            // 键盘已经开着时，回车才是提交；否则这次是在点搜索框，把键盘叫出来改字。
            if (enter && isSearchImeOpen()) {
                submitLibrarySearch();
                return true;
            }
            focusLibrarySearch();
            return true;
        });
        if (btnSearchQr != null) {
            btnSearchQr.setOnClickListener(v -> QrInput.show(this, etSearch, "搜索"));
        }
        showLibrarySearchBox(etSearch.getVisibility() == View.VISIBLE);
    }

    /** 搜索框和旁边的扫码按钮一起显示。扫码只在电视端出现。 */
    private void showLibrarySearchBox(boolean show) {
        if (etSearch != null) etSearch.setVisibility(show ? View.VISIBLE : View.GONE);
        if (btnSearchQr != null) {
            btnSearchQr.setVisibility(show && isTelevision() ? View.VISIBLE : View.GONE);
        }
    }

    private long lastSearchImeAt;
    private boolean searchImeVisible;

    private void focusLibrarySearch() {
        if (etSearch == null || etSearch.getVisibility() != View.VISIBLE) return;
        if (!etSearch.isFocused()) etSearch.requestFocus();
        showLibraryKeyboard();
    }

    private void showLibraryKeyboard() {
        if (etSearch == null) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastSearchImeAt < 800) return;
        lastSearchImeAt = now;
        searchImeVisible = true;
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm == null) return;
        // 搜索提交时是显式关掉输入法。SHOW_IMPLICIT 在这之后会被系统丢掉，要点一下必须显式再打开。
        imm.showSoftInput(etSearch, 0);
    }

    private boolean isSearchImeOpen() {
        if (etSearch != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.view.WindowInsets insets = etSearch.getRootWindowInsets();
            if (insets != null) {
                return insets.isVisible(android.view.WindowInsets.Type.ime());
            }
        }
        return searchImeVisible;
    }

    private void submitLibrarySearch() {
        String q = etSearch.getText().toString().trim();
        if (q.isEmpty()) {
            focusLibrarySearch();
            return;
        }
        performSearch(q);
        hideKeyboard();
    }

    private void hideKeyboard() {
        if (etSearch == null) return;
        searchImeVisible = false;
        lastSearchImeAt = 0;
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
    }

    /** 离开搜索，回到点开搜索框之前的那一页。 */
    private void leaveSearch() {
        int entry = searchEntryTab;
        searchEntryTab = -1;
        if (etSearch != null && etSearch.isFocused()) {
            hideKeyboard();
            etSearch.clearFocus();
        }
        boolean wasSearching = isSearching;
        if (wasSearching) {
            isSearching = false;
            if (etSearch != null) {
                etSearch.setText("");
                showLibrarySearchBox(true);
            }
        }
        if (entry >= 0 && entry != currentTab) {
            revealTab(entry);
            if (wasSearching) loadMediaLibraries();
            if (entry == 0) {
                View searchBtn = findViewById(R.id.btnHomeSearch);
                if (searchBtn != null && searchBtn.getVisibility() == View.VISIBLE) {
                    searchBtn.post(searchBtn::requestFocus);
                }
            }
            return;
        }
        if (wasSearching) loadMediaLibraries();
    }

    /** 只切可见页，不重置首页正在看的列表或详情。 */
    private void revealTab(int index) {
        currentTab = index;
        panelMovies.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        panelLibrary.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        panelSettings.setVisibility(index == 2 ? View.VISIBLE : View.GONE);
        tabMovies.setSelected(index == 0);
        tabLibrary.setSelected(index == 1);
        tabSettings.setSelected(index == 2);
        setDetailChrome(index == 0 && savedDetailItem != null && !showingOverview);
        refreshTabFocusTargets();
    }

    private void performSearch(String query) {
        if (query.isEmpty()) {
            clearSearch();
            return;
        }
        final boolean samePage = pageRefreshRequested && isSearching
                && libraryContainer != null && libraryContainer.getChildCount() > 0;
        isSearching = true;
        if (!samePage) {
            libraryContainer.removeAllViews();
            tvLibraryLoading.setVisibility(View.VISIBLE);
            tvLibraryLoading.setText("搜索中...");
        }

        SearchHelper.search(apiManager, query, new SearchHelper.SearchCallback() {
            @Override
            public void onResults(List<PlayListItem> results) {
                if (!stillSearching(query)) {
                    abandonPageRefresh();
                    return;
                }
                tvLibraryLoading.setVisibility(View.GONE);
                String stamp = query + "|" + listStamp(results);
                if (samePage && stamp.equals(shownSearchKey)) {
                    noteListRefreshDone(true);
                    return;
                }
                shownSearchKey = stamp;
                showSearchResults(results);
                noteListRefreshDone(true);
            }

            @Override
            public void onEmpty() {
                if (!stillSearching(query)) {
                    abandonPageRefresh();
                    return;
                }
                tvLibraryLoading.setVisibility(View.GONE);
                String stamp = query + "|empty";
                if (samePage && stamp.equals(shownSearchKey)) {
                    noteListRefreshDone(true);
                    return;
                }
                shownSearchKey = stamp;
                showSearchEmpty();
                noteListRefreshDone(true);
            }

            @Override
            public void onError(String msg) {
                if (!stillSearching(query)) {
                    abandonPageRefresh();
                    return;
                }
                tvLibraryLoading.setVisibility(View.GONE);
                if (!samePage) {
                    tvLibraryEmpty.setText(msg);
                    tvLibraryEmpty.setVisibility(View.VISIBLE);
                }
                noteListRefreshDone(false);
            }
        });
    }

    private boolean stillSearching(String query) {
        return isSearching && etSearch != null && query.equals(etSearch.getText().toString().trim());
    }

    private void showSearchResults(List<PlayListItem> results) {
        libraryContainer.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        int cols = Math.max(3, (int) (getResources().getDisplayMetrics().widthPixels / (130 * density)));
        for (int idx = 0; idx < results.size(); idx += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOrientation(LinearLayout.HORIZONTAL);
            int inRow = Math.min(cols, results.size() - idx);
            for (int c = 0; c < cols && idx + c < results.size(); c++) {
                PlayListItem item = results.get(idx + c);
                View card = makeItemCard(item);
                if (card instanceof ViewGroup) {
                    View ch = ((ViewGroup) card).getChildAt(0);
                    if (ch != null) {
                        int posterH = Math.min(dp(280), (int) (getResources().getDisplayMetrics().widthPixels / cols * 1.5));
                        ch.setLayoutParams(new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, posterH));
                    }
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                lp.rightMargin = 6;
                lp.leftMargin = 6;
                card.setLayoutParams(lp);
                row.addView(card);
            }
            for (int e = inRow; e < cols; e++) {
                View spacer = new View(this);
                spacer.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
                row.addView(spacer);
            }
            libraryContainer.addView(row);
            libraryContainer.addView(makeSpacer(12));
        }
        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(libraryContainer, 0));
        wireBrowseGrid(libraryContainer);
    }

    private void showSearchEmpty() {
        libraryContainer.removeAllViews();
        TextView empty = new TextView(this);
        empty.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 120));
        empty.setGravity(Gravity.CENTER);
        empty.setText("搜索无结果");
        empty.setTextColor(color(R.color.text_hint));
        empty.setTextSize(14);
        libraryContainer.addView(empty);
    }

    private void clearSearch() {
        if (isSearching) {
            isSearching = false;
            if (etSearch != null) {
                etSearch.setText("");
                showLibrarySearchBox(true);
            }
            loadMediaLibraries();
        }
    }

    private void populateLibGrid(LinearLayout cont, List<MediaDbItem> libs) {
        clearContainer(cont, tvLibraryLoading, tvLibraryEmpty);
        cont.addView(makeLibSectionTitle("媒体库"));
        LinearLayout group = new LinearLayout(this);
        group.setTag("lib_list");
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackgroundResource(R.drawable.bg_lib_group);
        group.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        for (int i = 0; i < libs.size(); i++) {
            if (i > 0) group.addView(makeLibDivider());
            group.addView(makeLibRow(libs.get(i)));
        }
        cont.addView(group);
        wireLibraryList();
        loadLibraryCounts(libs);
    }

    private TextView makeLibSectionTitle(String text) {
        TextView title = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(8);
        lp.leftMargin = dp(4);
        title.setLayoutParams(lp);
        title.setText(text);
        title.setTextColor(color(R.color.text_secondary));
        title.setTextSize(13);
        return title;
    }

    private View makeLibDivider() {
        View line = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.leftMargin = dp(18);
        lp.rightMargin = dp(18);
        line.setLayoutParams(lp);
        line.setBackgroundColor(color(R.color.lib_divider));
        return line;
    }

    /** 电影用胶片图标，其余（影视剧 / 动漫 / 综艺等）用电视图标。 */
    private boolean isMovieLibrary(MediaDbItem lib) {
        String category = lib.category == null ? "" : lib.category.trim();
        if ("movie".equalsIgnoreCase(category) || "movies".equalsIgnoreCase(category)
                || "电影".equals(category)) return true;
        String title = lib.title == null ? "" : lib.title;
        return title.contains("电影");
    }

    private View makeLibRow(MediaDbItem lib) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(18), dp(8), dp(16), dp(8));
        row.setFocusable(true);

        AppCompatImageView icon = new AppCompatImageView(this);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(26), dp(26)));
        icon.setImageResource(isMovieLibrary(lib) ? R.drawable.ic_lib_movie : R.drawable.ic_lib_tv);
        row.addView(icon);

        TextView title = new TextView(this);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.leftMargin = dp(10);
        title.setLayoutParams(titleLp);
        title.setText(lib.title != null ? lib.title : "");
        title.setTextColor(color(R.color.text_primary));
        title.setTextSize(17);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.55f));
        title.setPadding(dp(8), dp(4), dp(8), dp(4));
        title.setBackgroundResource(R.drawable.bg_text_action);
        title.setDuplicateParentStateEnabled(true);
        row.addView(title);

        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1));
        row.addView(spacer);

        TextView count = new TextView(this);
        count.setTag(libCountTag(lib.guid));
        count.setTextColor(color(R.color.lib_count));
        count.setTextSize(16);
        count.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(count);

        AppCompatImageView chevron = new AppCompatImageView(this);
        LinearLayout.LayoutParams chevronLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        chevronLp.leftMargin = dp(10);
        chevron.setLayoutParams(chevronLp);
        chevron.setImageResource(R.drawable.ic_chevron_right);
        row.addView(chevron);

        row.setTag(lib);
        row.setOnClickListener(v -> {
            MediaDbItem m = (MediaDbItem) row.getTag();
            browseItemsInContainer(m.guid, m.title, libraryContainer, tvLibraryLoading);
        });
        return row;
    }

    /** 媒体库列表正显示在这一页上，再进来时不必先清空。 */
    private boolean libraryListOnScreen() {
        return libraryContainer != null && shownLibListKey != null
                && savedBrowseGuid == null && !isSearching
                && hasTaggedChild(libraryContainer, "lib_list");
    }

    private static String libCountTag(String guid) {
        return "lib_count_" + guid;
    }

    /** 右侧数字：优先媒体库汇总，缺的再按列表 total 补。 */
    private void loadLibraryCounts(List<MediaDbItem> libs) {
        final List<MediaDbItem> snapshot = new ArrayList<>(libs);
        apiManager.getApi().getMediaDbSum().enqueue(new Callback<ApiResponse<Map<String, Integer>>>() {
            @Override
            public void onResponse(Call<ApiResponse<Map<String, Integer>>> call,
                                   Response<ApiResponse<Map<String, Integer>>> response) {
                Map<String, Integer> sums = null;
                if (response.isSuccessful() && response.body() != null
                        && response.body().code == 0 && response.body().data != null) {
                    sums = response.body().data;
                }
                for (MediaDbItem lib : snapshot) {
                    Integer n = lookupLibraryCount(sums, lib);
                    if (n != null) applyLibraryCount(lib.guid, n);
                    else fetchLibraryTotal(lib.guid);
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<Map<String, Integer>>> call, Throwable t) {
                for (MediaDbItem lib : snapshot) fetchLibraryTotal(lib.guid);
            }
        });
    }

    private Integer lookupLibraryCount(Map<String, Integer> sums, MediaDbItem lib) {
        if (sums == null || sums.isEmpty() || lib == null || lib.guid == null) return null;
        if (sums.containsKey(lib.guid)) return sums.get(lib.guid);
        if (lib.category != null && sums.containsKey(lib.category)) return sums.get(lib.category);
        return null;
    }

    private void fetchLibraryTotal(String guid) {
        if (guid == null) return;
        ItemListRequest request = new ItemListRequest(guid,
                Arrays.asList("Movie", "TV", "Directory", "Video"),
                true, "create_time", "DESC", 1);
        apiManager.getApi().getItemList(request)
                .enqueue(new Callback<ApiResponse<ItemListResponse>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<ItemListResponse>> call,
                                           Response<ApiResponse<ItemListResponse>> response) {
                        if (!response.isSuccessful() || response.body() == null
                                || response.body().code != 0 || response.body().data == null) {
                            return;
                        }
                        applyLibraryCount(guid, response.body().data.total);
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<ItemListResponse>> call, Throwable t) {}
                });
    }

    private void applyLibraryCount(String guid, int total) {
        if (isFinishing() || libraryContainer == null || guid == null) return;
        View v = libraryContainer.findViewWithTag(libCountTag(guid));
        if (v instanceof TextView) {
            TextView count = (TextView) v;
            String text = String.valueOf(total);
            if (!text.contentEquals(count.getText())) count.setText(text);
        }
    }


    // ==================== 设置 ====================


    private void setupSettings() {
        refreshAccountSummary();
        if (btnSwitchAccount != null) btnSwitchAccount.setOnClickListener(v -> switchAccount());
        String d = prefs.getString(PREF_DECODER, "hardware");
        tvDecoderValue.setText("hardware".equals(d) ? "硬解" : "软解");
        rlDecoderSetting.setOnClickListener(v -> toggleDecoder());

        // 弹幕服务器
        String danmuUrl = prefs.getString("danmu_url", "");
        if (danmuUrl.isEmpty()) {
            String host = prefs.getString("host", "");
            host = host.replaceAll("^https?://", "").replaceAll("/.*$", "").replaceAll(":\\d+$", "");
            danmuUrl = "http://" + host + ":9321";
        }
        tvDanmuUrl.setText(danmuUrl);
        rlDanmuSetting.setOnClickListener(v -> showSettingInput(
                "弹幕服务器地址",
                "例如 http://192.168.1.1:9321",
                tvDanmuUrl.getText().toString(),
                android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI,
                "重置",
                false,
                value -> {
                    if (!value.isEmpty()) {
                        prefs.edit().putString("danmu_url", value).apply();
                        tvDanmuUrl.setText(value);
                    }
                },
                () -> {
                    prefs.edit().remove("danmu_url").apply();
                    String host = prefs.getString("host", "");
                    host = host.replaceAll("^https?://", "").replaceAll("/.*$", "").replaceAll(":\\d+$", "");
                    tvDanmuUrl.setText("http://" + host + ":9321");
                }));

        // 快进退步长
        final int[] savedStep = {prefs.getInt("seek_step", 10)};
        tvSeekStepValue.setText(savedStep[0] + "s");
        rlSeekStep.setOnClickListener(v -> showSettingInput(
                "快进退步长",
                "单位秒，范围 1–300",
                String.valueOf(savedStep[0]),
                android.text.InputType.TYPE_CLASS_NUMBER,
                "取消",
                true,
                value -> {
                    try {
                        int val = Integer.parseInt(value);
                        if (val < 1) val = 1;
                        if (val > 300) val = 300;
                        prefs.edit().putInt("seek_step", val).apply();
                        tvSeekStepValue.setText(val + "s");
                        savedStep[0] = val;
                    } catch (Exception ignored) {}
                },
                null));

        // 缓冲时间
        final int[] savedBuffer = {prefs.getInt("buffer_time", 30)};
        tvBufferTimeValue.setText(savedBuffer[0] + "s");
        rlBufferTime.setOnClickListener(v -> showSettingInput(
                "缓冲时间",
                "单位秒，范围 5–300",
                String.valueOf(savedBuffer[0]),
                android.text.InputType.TYPE_CLASS_NUMBER,
                "取消",
                true,
                value -> {
                    try {
                        int val = Integer.parseInt(value);
                        if (val < 5) val = 5;
                        if (val > 300) val = 300;
                        prefs.edit().putInt("buffer_time", val).apply();
                        tvBufferTimeValue.setText(val + "s");
                        savedBuffer[0] = val;
                    } catch (Exception ignored) {}
                },
                null));

        apiManager.getApi().getUserInfo().enqueue(new Callback<ApiResponse<UserInfoResponse>>() {
            @Override
            public void onResponse(Call<ApiResponse<UserInfoResponse>> call,
                                   Response<ApiResponse<UserInfoResponse>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().code == 0
                        && response.body().data != null) {
                    tvSettingUsername.setText("用户名: " + response.body().data.getDisplayName());
                }
            }
            @Override public void onFailure(Call<ApiResponse<UserInfoResponse>> call, Throwable t) {}
        });
    }


    private void showSettingInput(String title, String hint, String value, int inputType,
                                  String negativeText, boolean selectAll,
                                  final SettingInputCallback onSave, final Runnable onNegative) {
        final android.app.Dialog dialog = new android.app.Dialog(
                this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        dialog.setContentView(R.layout.dialog_setting_input);
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
            int max = dp(440);
            if (width > max) width = max;
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }

        TextView tvTitle = dialog.findViewById(R.id.tv_setting_title);
        TextView tvHint = dialog.findViewById(R.id.tv_setting_hint);
        final EditText input = dialog.findViewById(R.id.et_setting_input);
        Button negative = dialog.findViewById(R.id.btn_setting_negative);
        Button positive = dialog.findViewById(R.id.btn_setting_positive);

        tvTitle.setText(title);
        if (hint == null || hint.isEmpty()) {
            tvHint.setVisibility(View.GONE);
        } else {
            tvHint.setText(hint);
        }
        input.setInputType(inputType);
        input.setText(value == null ? "" : value);
        Button qr = dialog.findViewById(R.id.btn_setting_qr);
        if (qr != null && isTelevision()) {
            qr.setVisibility(View.VISIBLE);
            qr.setOnClickListener(v -> QrInput.show(this, input, title));
            input.setNextFocusDownId(R.id.btn_setting_qr);
            negative.setNextFocusUpId(R.id.btn_setting_qr);
            positive.setNextFocusUpId(R.id.btn_setting_qr);
        }
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                positive.performClick();
                return true;
            }
            return false;
        });
        negative.setText(negativeText);
        negative.setOnClickListener(v -> {
            dialog.dismiss();
            if (onNegative != null) onNegative.run();
        });
        positive.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            dialog.dismiss();
            if (onSave != null) onSave.onResult(text);
        });
        dialog.setOnShowListener(d -> {
            input.requestFocus();
            if (selectAll) input.selectAll();
            else input.setSelection(input.getText().length());
        });
        dialog.show();
    }


    private interface SettingInputCallback {
        void onResult(String value);
    }


    private void toggleDecoder() {
        String cur = prefs.getString(PREF_DECODER, "hardware");
        if ("hardware".equals(cur)) {
            prefs.edit().putString(PREF_DECODER, "software").apply();
            tvDecoderValue.setText("软解");
            AppToast.show(this, "解码: 软解 (CPU)");
        } else {
            prefs.edit().putString(PREF_DECODER, "hardware").apply();
            tvDecoderValue.setText("硬解");
            AppToast.show(this, "解码: 硬解 (GPU)");
        }
    }


    // ==================== 问题反馈 ====================


    private void setupFeedback() {
        final String issuesUrl = "https://github.com/lxlry/fnos_tv_danmu/issues";
        btnFeedback.setOnClickListener(v -> {
            final android.app.Dialog dialog = new android.app.Dialog(
                    this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundResource(R.drawable.bg_card);
            root.setPadding(dp(20), dp(18), dp(20), dp(16));

            TextView title = new TextView(this);
            title.setText("问题反馈");
            title.setTextColor(color(R.color.text_primary));
            title.setTextSize(18);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            root.addView(title);

            TextView message = new TextView(this);
            message.setText("如有问题或建议，请到 GitHub 提交 Issue：\n" + issuesUrl);
            message.setTextColor(color(R.color.text_secondary));
            message.setTextSize(13);
            LinearLayout.LayoutParams messageLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            messageLp.topMargin = dp(6);
            message.setLayoutParams(messageLp);
            root.addView(message);

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            actionsLp.topMargin = dp(16);
            actions.setLayoutParams(actionsLp);

            Button close = new Button(this);
            close.setText("关闭");
            close.setAllCaps(false);
            close.setTextSize(15);
            close.setTextColor(color(R.color.text_secondary));
            close.setBackgroundResource(R.drawable.bg_chip);
            close.setFocusable(true);
            LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            closeLp.rightMargin = dp(8);
            close.setLayoutParams(closeLp);
            close.setOnClickListener(view -> dialog.dismiss());

            Button copy = new Button(this);
            copy.setText("复制链接");
            copy.setAllCaps(false);
            copy.setTextSize(15);
            copy.setTextColor(color(R.color.text_white));
            copy.setTypeface(null, android.graphics.Typeface.BOLD);
            copy.setBackgroundResource(R.drawable.bg_btn_primary);
            copy.setFocusable(true);
            LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            copyLp.leftMargin = dp(8);
            copy.setLayoutParams(copyLp);
            copy.setOnClickListener(view -> {
                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
                cm.setText(issuesUrl);
                AppToast.show(this, "链接已复制");
                dialog.dismiss();
            });

            actions.addView(close);
            actions.addView(copy);
            root.addView(actions);
            dialog.setContentView(root);

            android.view.Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
                int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
                int max = dp(440);
                if (width > max) width = max;
                window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            dialog.show();
            copy.requestFocus();
        });
    }


    // ==================== 登出 ====================


    private void refreshAccountSummary() {
        boolean fnid = "fnid".equals(prefs.getString("login_mode", ""));
        String user = fnid ? prefs.getString("fnid_user", "") : prefs.getString("user", "");
        if (user == null || user.isEmpty()) user = prefs.getString("user", "");
        tvSettingUsername.setText("用户名: " + user);
        String server = prefs.getString("host", "");
        if (fnid) {
            String fnId = prefs.getString("fnid_host", "");
            tvSettingServer.setText(fnId == null || fnId.isEmpty() ? server : "FN ID · " + fnId + "\n" + server);
        } else {
            tvSettingServer.setText(server);
        }
    }

    private void switchAccount() {
        Intent intent = new Intent(this, SwitchAccountActivity.class);
        intent.putExtra("switch_account", true);
        startActivity(intent);
    }

    private void setupLogout() {
        btnLogout.setOnClickListener(v -> logout());
    }


    private void logout() {
        clearSessionCarousel();
        apiManager.setToken(null);
        apiManager.setAccessCode("");
        prefs.edit().remove("auth_token").remove("access_code").apply();
        AppToast.show(this, "已退出");
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra("skip_auto_login", true);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }


    // ==================== 工具 ====================


    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** 列表项里会影响卡片显示的字段。顺序也算，用来判断刷新后要不要重画。 */
    private static String itemStamp(PlayListItem item) {
        if (item == null) return "";
        String resolution = "";
        if (item.mediaStream != null && item.mediaStream.resolutions != null
                && !item.mediaStream.resolutions.isEmpty() && item.mediaStream.resolutions.get(0) != null) {
            resolution = item.mediaStream.resolutions.get(0);
        }
        return nz(item.guid) + '\u0001' + nz(item.title) + '\u0001' + nz(item.poster)
                + '\u0001' + nz(item.type) + '\u0001' + item.ts + '\u0001' + item.duration
                + '\u0001' + item.watched + '\u0001' + item.episodeNumber + '\u0001' + item.seasonNumber
                + '\u0001' + nz(item.voteAverage) + '\u0001' + item.isFavorite
                + '\u0001' + item.localNumberOfSeasons + '\u0001' + item.localNumberOfEpisodes
                + '\u0001' + item.numberOfSeasons + '\u0001' + item.numberOfEpisodes
                + '\u0001' + nz(item.tvTitle) + '\u0001' + nz(item.parentGuid)
                + '\u0001' + nz(item.airDate) + '\u0001' + resolution;
    }

    private static String listStamp(List<PlayListItem> list) {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (PlayListItem item : list) sb.append(itemStamp(item)).append('\n');
        return sb.toString();
    }

    private static String libsStamp(List<MediaDbItem> libs) {
        if (libs == null || libs.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (MediaDbItem lib : libs) {
            if (lib == null) continue;
            sb.append(nz(lib.guid)).append('\u0001')
                    .append(nz(lib.title)).append('\u0001')
                    .append(nz(lib.getFirstPoster())).append('\u0001')
                    .append(nz(lib.category)).append('\n');
        }
        return sb.toString();
    }

    private static boolean hasTaggedChild(ViewGroup parent, String tag) {
        if (parent == null || tag == null) return false;
        for (int i = 0; i < parent.getChildCount(); i++) {
            if (tag.equals(parent.getChildAt(i).getTag())) return true;
        }
        return false;
    }

    private void clearContainer(LinearLayout c, TextView l, TextView e) {
        parkFocusOutside(c);
        l.setVisibility(View.GONE);
        e.setVisibility(View.GONE);
        for (int i = c.getChildCount() - 1; i >= 0; i--) {
            View v = c.getChildAt(i);
            if (v != l && v != e) c.removeView(v);
        }
    }


    private View makeSpacer(int h) {
        View v = new View(HomeActivity.this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h));
        return v;
    }


    private String formatDuration(long sec) {
        if (sec <= 0) return "";
        long s = sec % 60;
        long m = (sec / 60) % 60;
        long h = sec / 3600;
        if (h > 0) return h + "h" + m + "m" + s + "s";
        return m + "分" + s + "秒";
    }

    /** 已缓存的海报立刻贴上，没缓存的再去下载。 */
    private void loadImagesLazily(ViewGroup container, int index) {
        List<ImageView> targets = new ArrayList<>();
        collectImageViews(container, targets);
        if (targets.isEmpty() || index >= targets.size()) return;

        for (int i = index; i < targets.size(); i++) {
            ImageView iv = targets.get(i);
            Object tag = iv.getTag();
            if (!(tag instanceof String)) continue;
            String url = (String) tag;
            if (!url.startsWith("http")) continue;
            if (SimpleImageLoader.isMemoryCached(url)) {
                SimpleImageLoader.load(url, iv, apiManager.getClient());
            }
        }
        for (int i = index; i < targets.size(); i++) {
            ImageView iv = targets.get(i);
            Object tag = iv.getTag();
            if (!(tag instanceof String)) continue;
            String url = (String) tag;
            if (url.startsWith("http") && !SimpleImageLoader.isMemoryCached(url)) {
                SimpleImageLoader.load(url, iv, apiManager.getClient());
            }
        }
    }


    private void collectImageViews(ViewGroup parent, List<ImageView> out) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof ImageView) {
                out.add((ImageView) child);
            } else if (child instanceof ViewGroup) {
                collectImageViews((ViewGroup) child, out);
            }
        }
    }


    // ==================== 直播频道 ====================


    /** 加载直播频道（total>0 则显示预览区） */
    private void loadLiveChannels() {
        if (apiManager.getApi() == null || liveLoading) return;
        liveLoading = true;
        try {
            ItemListRequest liveReq = ItemListRequest.browseLiveChannels();
            Log.d("LiveChannel", "请求体: " + new com.google.gson.Gson().toJson(liveReq));
            Log.d("LiveChannel", "loadLiveChannels 开始请求...");
            apiManager.getApi().getItemList(liveReq).enqueue(new Callback<ApiResponse<ItemListResponse>>() {
                @Override
                public void onResponse(Call<ApiResponse<ItemListResponse>> call,
                                       Response<ApiResponse<ItemListResponse>> response) {
                    liveLoading = false;
                    try {
                        Log.d("LiveChannel", "响应 code=" + response.code()
                                + " isSuccessful=" + response.isSuccessful());
                        // 打印请求信息
                        okhttp3.Request req = call.request();
                        Log.d("LiveChannel", "请求URL: " + req.url());
                        Log.d("LiveChannel", "请求Method: " + req.method());
                        Log.d("LiveChannel", "请求Headers:");
                        for (int i = 0; i < req.headers().size(); i++) {
                            Log.d("LiveChannel", "  " + req.headers().name(i) + ": " + req.headers().value(i));
                        }
                        if (response.body() != null) {
                            Log.d("LiveChannel", "body code=" + response.body().code
                                    + " msg=" + response.body().msg
                                    + " data=" + new com.google.gson.Gson().toJson(response.body()));
                        } else {
                            Log.w("LiveChannel", "body=null");
                        }
                        if (!response.isSuccessful() || response.body() == null || response.body().code != 0
                                || response.body().data == null || response.body().data.list == null
                                || response.body().data.list.isEmpty()) return;
                        List<PlayListItem> items = response.body().data.list;
                        int total = response.body().data.total;
                        Log.d("LiveChannel", "直播频道: total=" + total + " items=" + items.size());
                        if (total > 0) {
                            List<PlayListItem> preview = items.size() > 20 ? items.subList(0, 20) : items;
                            cachedLivePreview = new ArrayList<>(preview);
                            cachedLiveTotal = total;
                            if (showingOverview && overviewBuilt && moviesContainer != null) {
                                fillLiveChannelPreview(cachedLivePreview, cachedLiveTotal);
                            }
                        }
                    } catch (Exception e) {
                        Log.e("LiveChannel", "onResponse 异常", e);
                    }
                }
                @Override
                public void onFailure(Call<ApiResponse<ItemListResponse>> call, Throwable t) {
                    liveLoading = false;
                    Log.e("LiveChannel", "请求失败: " + t.getMessage(), t);
                }
            });
        } catch (Exception e) {
            liveLoading = false;
            Log.e("LiveChannel", "loadLiveChannels 异常", e);
        }
    }

    /** 填充直播频道预览区。内容和上次一样就留着，避免整行闪一下。 */
    private void fillLiveChannelPreview(List<PlayListItem> items, int total) {
        String stamp = total + "|" + listStamp(items);
        if (stamp.equals(shownLivePreviewKey) && hasTaggedChild(moviesContainer, "live_channel")) return;
        shownLivePreviewKey = stamp;
        // 移除已有的直播频道区域
        for (int i = moviesContainer.getChildCount() - 1; i >= 0; i--) {
            View v = moviesContainer.getChildAt(i);
            if (v instanceof LinearLayout && "live_channel".equals(v.getTag())) {
                moviesContainer.removeView(v);
            }
        }

        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setTag("live_channel");
        section.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout headerRow = makeLibHeader(null, "直播频道", 0);
        headerRow.setOnClickListener(v -> browseLiveChannels());
        section.addView(headerRow);

        HorizontalScrollView hsv = makeHsv();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(4), 0, dp(4), dp(8));

        for (int i = 0; i < items.size(); i++) {
            View card = makeLiveChannelCard(items.get(i));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(128), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(6), 0, dp(6), 0);
            card.setLayoutParams(lp);
            row.addView(card);
        }

        hsv.addView(row);
        section.addView(hsv);
        section.addView(makeSpacer(dp(8)));

        moviesContainer.addView(section);
        if (showingOverview) wireOverviewFocus();
    }

    /** 直播频道卡片（和其他卡片样式一致，图片区域空白） */
    private View makeLiveChannelCard(PlayListItem item) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_poster_card);
        card.setPadding(dp(2), dp(2), dp(2), dp(2));
        card.setFocusable(true);

        String shortName = item.title != null && !item.title.isEmpty() ? item.title : "?";
        int[] colors = {0xFFE53935, 0xFF1E88E5, 0xFF43A047, 0xFFFB8C00,
                        0xFF8E24AA, 0xFF00ACC1, 0xFF6D4C41, 0xFF546E7A};
        int colorIdx = item.guid != null ? Math.abs(item.guid.hashCode() % colors.length) : 0;
        android.graphics.drawable.GradientDrawable badgeBg = new android.graphics.drawable.GradientDrawable();
        badgeBg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        badgeBg.setCornerRadius(dp(10));
        badgeBg.setColor(colors[colorIdx]);
        TextView channelBadge = new TextView(this);
        channelBadge.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(186)));
        channelBadge.setGravity(Gravity.CENTER);
        channelBadge.setText(shortName);
        channelBadge.setTextColor(color(R.color.text_white));
        int len = shortName.length();
        channelBadge.setTextSize(len <= 2 ? 28 : len <= 4 ? 20 : 16);
        channelBadge.setTypeface(Typeface.DEFAULT_BOLD);
        channelBadge.setBackgroundDrawable(badgeBg);
        card.addView(channelBadge);

        final TextView title = new TextView(this);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(8);
        title.setLayoutParams(titleLp);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(13);
        title.setTextColor(color(R.color.text_primary));
        title.setText(item.title != null ? item.title : "未知");
        card.addView(title);

        TextView tag = new TextView(this);
        tag.setTextSize(12);
        tag.setTextColor(color(R.color.text_hint));
        tag.setPadding(0, dp(2), 0, 0);
        tag.setText("直播");
        card.addView(tag);

        card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                title.setSelected(hasFocus);
            }
        });

        card.setTag(item);
        card.setOnClickListener(v -> {
            PlayListItem it = (PlayListItem) card.getTag();
            launchPlayer(it.guid, it.title, "", 0, null, "LiveChannel", 0, 0, it.parentGuid);
        });
        return card;
    }

    /** 直播频道查看全部 */
    private void browseLiveChannels() {
        final boolean samePage = "直播频道".equals(savedLiveChannelTitle)
                && moviesContainer != null && moviesContainer.getChildCount() > 0
                && !showingOverview && savedDetailItem == null;
        savedDetailItem = null;
        savedDetailInfo = null;
        showingEpisodes = false;
        showingOverview = false;
        applyMoviesChrome();
        syncHeroTimer();
        syncHomeSwipe();
        savedLiveChannelTitle = "直播频道";
        if (!samePage) {
            moviesContainer.removeAllViews();
            tvMoviesLoading.setVisibility(View.VISIBLE);
            tvMoviesLoading.setText("加载直播频道...");
        }

        apiManager.getApi().getItemList(ItemListRequest.browseLiveChannels()).enqueue(new Callback<ApiResponse<ItemListResponse>>() {
            @Override
            public void onResponse(Call<ApiResponse<ItemListResponse>> call,
                                   Response<ApiResponse<ItemListResponse>> response) {
                if (!"直播频道".equals(savedLiveChannelTitle) || showingOverview || savedDetailItem != null) {
                    abandonPageRefresh();
                    return;
                }
                tvMoviesLoading.setVisibility(View.GONE);
                if (!response.isSuccessful() || response.body() == null || response.body().code != 0
                        || response.body().data == null || response.body().data.list == null
                        || response.body().data.list.isEmpty()) {
                    if (!samePage) {
                        TextView e = new TextView(HomeActivity.this);
                        e.setLayoutParams(new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, 120));
                        e.setGravity(Gravity.CENTER);
                        e.setText("暂无直播频道");
                        e.setTextColor(color(R.color.text_hint));
                        e.setTextSize(14);
                        moviesContainer.addView(e);
                    }
                    noteListRefreshDone(response.isSuccessful() && response.body() != null
                            && response.body().code == 0);
                    return;
                }
                List<PlayListItem> list = response.body().data.list;
                int total = response.body().data.total;
                String stamp = total + "|" + listStamp(list);
                if (samePage && stamp.equals(shownLiveGridKey)) {
                    noteListRefreshDone(true);
                    return;
                }
                Log.d("LiveChannel", "直播频道查看全部: total=" + total + " items=" + list.size()
                        + " resp=" + new com.google.gson.Gson().toJson(response.body()));
                if (samePage) moviesContainer.removeAllViews();
                shownLiveGridKey = stamp;
                renderLiveChannelGrid(list, total);
                noteListRefreshDone(true);
            }
            @Override
            public void onFailure(Call<ApiResponse<ItemListResponse>> call, Throwable t) {
                if (!"直播频道".equals(savedLiveChannelTitle) || showingOverview || savedDetailItem != null) {
                    abandonPageRefresh();
                    return;
                }
                tvMoviesLoading.setVisibility(View.GONE);
                if (!samePage) AppToast.show(HomeActivity.this, "加载直播频道失败");
                noteListRefreshDone(false);
            }
        });
    }

    /** 渲染直播频道网格（自适应列数） */
    private void renderLiveChannelGrid(List<PlayListItem> list, int total) {
        // 标题
        TextView h = new TextView(this);
        h.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        h.setPadding(6, 8, 6, 4);
        h.setText("直播频道  (" + total + "项)");
        h.setTextColor(color(R.color.text_primary));
        h.setTextSize(14);
        moviesContainer.addView(h);

        // 自适应列数
        float density = getResources().getDisplayMetrics().density;
        int cols = Math.max(3, (int) (getResources().getDisplayMetrics().widthPixels / (130 * density)));

        for (int idx = 0; idx < list.size(); idx += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOrientation(LinearLayout.HORIZONTAL);
            int inRow = Math.min(cols, list.size() - idx);
            for (int c = 0; c < cols && idx + c < list.size(); c++) {
                PlayListItem pli = list.get(idx + c);
                View card = makeLiveChannelCard(pli);
                // 图片占位区域高度与其他卡片一致：基于列数自适应
                if (card instanceof ViewGroup) {
                    View ch = ((ViewGroup) card).getChildAt(0);
                    int posterH = Math.min(550, (getResources().getDisplayMetrics().widthPixels / cols) * 3 / 2);
                    ch.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, posterH));
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                lp.rightMargin = 6;
                lp.leftMargin = 6;
                card.setLayoutParams(lp);
                row.addView(card);
            }
            // 补齐空位
            for (int e = inRow; e < cols; e++) {
                View spacer = new View(this);
                spacer.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
                row.addView(spacer);
            }
            moviesContainer.addView(row);
            moviesContainer.addView(makeSpacer(8));
        }
        wireBrowseGrid(moviesContainer);
    }


    // ==================== 电视焦点 ====================

    private void setupTvFocus() {
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> {
            if (newF != null) TvFocus.remember(newF);
            if (newF == null || isTabBar(newF) || !newF.isShown() || holdRememberedFocus) return;
            // 内容被拆掉时焦点会掉到刷新上，不能把离开前的位置冲掉
            if (isHomeHeader(newF)) return;
            headerFocusedByUser = false;
            lastContentFocus = newF;
            rememberFocusSection(newF);
        });
        TvFocus.bindRow(Arrays.asList(tabMovies, tabLibrary, tabSettings));
        TvFocus.point(tabMovies, View.FOCUS_DOWN, tabMovies);
        TvFocus.point(tabLibrary, View.FOCUS_DOWN, tabLibrary);
        TvFocus.point(tabSettings, View.FOCUS_DOWN, tabSettings);
        wireSettingsFocus();
    }

    private boolean isTabBar(View v) {
        return v == tabMovies || v == tabLibrary || v == tabSettings;
    }

    private boolean isHomeHeader(View v) {
        if (v == null) return false;
        int id = v.getId();
        return id == R.id.btnHomeRefresh || id == R.id.btnHomeHistory || id == R.id.btnHomeSearch
                || id == R.id.btnHomeSettings || id == R.id.btnLibBack;
    }

    private List<View> homeHeaderButtons() {
        List<View> row = new ArrayList<>();
        View back = findViewById(R.id.btnLibBack);
        View refresh = findViewById(R.id.btnHomeRefresh);
        View history = findViewById(R.id.btnHomeHistory);
        View search = findViewById(R.id.btnHomeSearch);
        View settings = findViewById(R.id.btnHomeSettings);
        if (back != null && back.getVisibility() == View.VISIBLE) row.add(back);
        if (refresh != null && refresh.getVisibility() == View.VISIBLE) row.add(refresh);
        if (history != null && history.getVisibility() == View.VISIBLE) row.add(history);
        if (search != null && search.getVisibility() == View.VISIBLE) row.add(search);
        if (settings != null && settings.getVisibility() == View.VISIBLE) row.add(settings);
        return row;
    }

    private View currentTabView() {
        if (currentTab == 1) return tabLibrary;
        if (currentTab == 2) return tabSettings;
        return tabMovies;
    }

    private boolean isUsableFocus(View v) {
        return v != null && v.isShown() && v.isFocusable() && v.getVisibility() == View.VISIBLE;
    }

    private boolean isInCurrentPanel(View v) {
        View panel = currentTab == 1 ? panelLibrary : currentTab == 2 ? panelSettings : panelMovies;
        View p = v;
        while (p != null) {
            if (p == panel) return panel.getVisibility() == View.VISIBLE;
            Object parent = p.getParent();
            p = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private void bindTabBar(List<View> enterLane, List<View> exitLane) {
        List<View> tabs = Arrays.asList(tabMovies, tabLibrary, tabSettings);
        if (enterLane != null && !enterLane.isEmpty()) {
            TvFocus.bindUpToNearest(tabs, enterLane);
        }
        if (exitLane != null && !exitLane.isEmpty()) {
            TvFocus.bindDownToRow(exitLane, tabs);
        }
    }

    private boolean moveExplicitFocus(View focused, int keyCode) {
        if (focused == null) return false;
        View next = TvFocus.resolveEntry(focused, TvFocus.dirFromKey(keyCode));
        if (next == null) return false;
        if (next == focused) return true;
        if (!isUsableFocus(next)) return true;
        if (!isTabBar(next) && !isInCurrentPanel(next) && !isHomeHeader(next)) {
            return true;
        }
        headerFocusedByUser = isHomeHeader(next);
        focusOn(next);
        return true;
    }

    private void wireSettingsFocus() {
        List<View> items = new ArrayList<>();
        if (btnSwitchAccount != null) items.add(btnSwitchAccount);
        if (rlDecoderSetting != null) items.add(rlDecoderSetting);
        if (rlSeekStep != null) items.add(rlSeekStep);
        if (rlBufferTime != null) items.add(rlBufferTime);
        if (rlDanmuSetting != null) items.add(rlDanmuSetting);
        View checkUpdate = findViewById(R.id.btnCheckUpdate);
        if (checkUpdate != null) items.add(checkUpdate);
        if (btnFeedback != null) items.add(btnFeedback);
        if (btnLogout != null) items.add(btnLogout);
        TvFocus.bindChain(items);
        if (!items.isEmpty()) {
            bindTabBar(Collections.singletonList(items.get(0)),
                    Collections.singletonList(items.get(items.size() - 1)));
        }
        TvFocus.sealAll(items);
    }

    private void wireSearchScan() {
        if (etSearch == null || btnSearchQr == null || btnSearchQr.getVisibility() != View.VISIBLE) return;
        TvFocus.point(etSearch, View.FOCUS_RIGHT, btnSearchQr);
        TvFocus.point(btnSearchQr, View.FOCUS_LEFT, etSearch);
        TvFocus.point(btnSearchQr, View.FOCUS_RIGHT, btnSearchQr);
        int downId = etSearch.getNextFocusDownId();
        View down = downId != View.NO_ID && downId != etSearch.getId()
                ? etSearch.getRootView().findViewById(downId) : null;
        TvFocus.point(btnSearchQr, View.FOCUS_DOWN, down != null ? down : btnSearchQr);
        int upId = etSearch.getNextFocusUpId();
        View up = upId != View.NO_ID && upId != etSearch.getId()
                ? etSearch.getRootView().findViewById(upId) : null;
        TvFocus.point(btnSearchQr, View.FOCUS_UP, up != null ? up : btnSearchQr);
    }

    private void wireLibraryList() {
        List<View> cards = TvFocus.collectVisibleFocusables(libraryContainer);
        TvFocus.bindChain(cards);
        if (etSearch != null && etSearch.getVisibility() == View.VISIBLE) {
            TvFocus.stay(etSearch);
            if (!cards.isEmpty()) {
                TvFocus.point(etSearch, View.FOCUS_DOWN, cards.get(0));
                TvFocus.point(cards.get(0), View.FOCUS_UP, etSearch);
            } else if (!isTelevision()) {
                TvFocus.point(etSearch, View.FOCUS_DOWN, tabLibrary);
            }
        }
        List<View> enter = etSearch != null && etSearch.getVisibility() == View.VISIBLE
                ? TvFocus.listOf(etSearch)
                : (!cards.isEmpty() ? TvFocus.listOf(cards.get(0)) : null);
        List<View> exit = !cards.isEmpty()
                ? TvFocus.listOf(cards.get(cards.size() - 1)) : enter;
        bindTabBar(enter, exit);
        TvFocus.sealAll(cards);
        TvFocus.seal(etSearch);
        wireSearchScan();
    }

    private void wireBrowseGrid(LinearLayout container) {
        if (container == null) return;
        container.post(() -> {
            bindBrowseGridNow(container);
            container.post(() -> {
                bindBrowseGridNow(container);
                placeBrowseFocus(container);
            });
        });
    }

    /** 进入媒体库网格后，焦点落到第一张海报，而不是停在搜索或底栏。 */
    private void placeBrowseFocus(LinearLayout container) {
        if (container == null) return;
        if (suppressBrowseAutoFocus) return;
        if (pendingReturnFocus != null || pendingReturnGuid != null) return;
        View focused = getCurrentFocus();
        if (isDescendantOf(focused, container)) return;
        List<List<View>> rows = TvFocus.collectGridRows(container);
        View target = null;
        if (!rows.isEmpty() && !rows.get(0).isEmpty()) {
            target = rows.get(0).get(0);
        } else {
            View sortBar = container.findViewWithTag("lib_sort_bar");
            if (sortBar instanceof ViewGroup) {
                List<View> sortBtns = TvFocus.collectVisibleFocusables(sortBar);
                if (!sortBtns.isEmpty()) target = sortBtns.get(0);
            }
        }
        if (isUsableFocus(target)) focusOn(target);
    }

    /** 清掉一块内容前，先把焦点移出这块，避免焦点掉进其他栏目把页面切走。 */
    private void parkFocusOutside(View container) {
        View focused = getCurrentFocus();
        if (container == null || focused == null || !isDescendantOf(focused, container)) return;
        View park = currentTab == 1 ? tabLibrary : currentTab == 2 ? tabSettings : tabMovies;
        if (isTelevision()) {
            View settingsBtn = findViewById(R.id.btnHomeSettings);
            if (settingsBtn != null && settingsBtn.isShown()) park = settingsBtn;
            else if (park == null || !park.isShown()) return;
        }
        if (park == null) return;
        boolean locked = tabSwitching;
        tabSwitching = true;
        try {
            park.requestFocus();
        } finally {
            if (!locked) tabSwitching = false;
        }
    }

    private boolean isDescendantOf(View child, View parent) {
        View v = child;
        while (v != null) {
            if (v == parent) return true;
            ViewParent p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
        return false;
    }

    private void bindBrowseGridNow(LinearLayout container) {
        if (container == null) return;
        if (currentTab == 1 && container != libraryContainer) return;
        if (currentTab == 0 && container != moviesContainer) return;
        List<List<View>> rows = TvFocus.collectGridRows(container);
        View sortBar = container.findViewWithTag("lib_sort_bar");
        List<View> sortBtns = sortBar instanceof ViewGroup
                ? TvFocus.collectVisibleFocusables(sortBar) : Collections.emptyList();
        View upTarget = null;
        if (!sortBtns.isEmpty()) {
            TvFocus.bindRow(sortBtns);
            upTarget = sortBtns.get(0);
        } else if (container == libraryContainer && etSearch != null
                && etSearch.getVisibility() == View.VISIBLE) {
            upTarget = etSearch;
        }
        TvFocus.bindGrid(rows, upTarget, currentTabView());
        if (!sortBtns.isEmpty() && !rows.isEmpty()) {
            TvFocus.bindVertical(sortBtns, rows.get(0));
        }
        List<View> headerBtns = container == moviesContainer
                ? homeHeaderButtons() : Collections.emptyList();
        if (!headerBtns.isEmpty()) {
            TvFocus.bindRow(headerBtns);
        }
        if (!sortBtns.isEmpty()) {
            if (container == libraryContainer && etSearch != null
                    && etSearch.getVisibility() == View.VISIBLE) {
                TvFocus.stay(etSearch);
                TvFocus.bindVertical(TvFocus.listOf(etSearch), sortBtns);
            } else if (!headerBtns.isEmpty()) {
                TvFocus.bindVertical(headerBtns, sortBtns);
            } else {
                for (View v : sortBtns) TvFocus.point(v, View.FOCUS_UP, v);
            }
        } else if (!headerBtns.isEmpty() && !rows.isEmpty()) {
            TvFocus.bindVertical(headerBtns, rows.get(0));
        } else if (upTarget == etSearch && etSearch != null) {
            TvFocus.stay(etSearch);
            if (!rows.isEmpty()) {
                TvFocus.bindVertical(TvFocus.listOf(etSearch), rows.get(0));
            } else if (!isTelevision()) {
                TvFocus.point(etSearch, View.FOCUS_DOWN, tabLibrary);
            }
        }
        List<View> enter = null;
        if (container == libraryContainer && etSearch != null
                && etSearch.getVisibility() == View.VISIBLE) {
            enter = TvFocus.listOf(etSearch);
        } else if (!sortBtns.isEmpty()) {
            enter = sortBtns;
        } else if (!rows.isEmpty()) {
            enter = rows.get(0);
        }
        List<View> exit = !rows.isEmpty() ? rows.get(rows.size() - 1)
                : (!sortBtns.isEmpty() ? sortBtns : enter);
        bindTabBar(enter, exit);
        for (List<View> row : rows) TvFocus.sealAll(row);
        TvFocus.sealAll(sortBtns);
        TvFocus.sealAll(headerBtns);
        TvFocus.seal(etSearch);
        wireSearchScan();
        applyReturnFocus();
    }

    private void wireOverviewFocus() {
        if (!showingOverview || moviesContainer == null) return;
        moviesContainer.post(() -> {
            bindOverviewFocusNow();
            moviesContainer.post(this::bindOverviewFocusNow);
        });
    }

    private void bindOverviewFocusNow() {
        if (!showingOverview || moviesContainer == null || currentTab != 0) return;
        List<List<View>> lanes = new ArrayList<>();
        List<View> headerBtns = homeHeaderButtons();
        View searchBtn = headerBtns.isEmpty() ? null : headerBtns.get(0);
        if (!headerBtns.isEmpty()) {
            TvFocus.bindRow(headerBtns);
            lanes.add(headerBtns);
        }

        View pendingHeader = null;
        List<View> headerViews = new ArrayList<>();
        List<List<View>> headerCardLanes = new ArrayList<>();
        List<List<View>> headerPrevLanes = new ArrayList<>();
        for (int i = 0; i < moviesContainer.getChildCount(); i++) {
            View child = moviesContainer.getChildAt(i);
            Object tag = child.getTag();
            if ("home_hero".equals(tag) && child.isFocusable() && child.getVisibility() == View.VISIBLE) {
                lanes.add(Collections.singletonList(child));
            } else if ("lib_shortcuts".equals(tag)) {
                List<View> tiles = TvFocus.collectVisibleFocusables(child);
                if (!tiles.isEmpty()) {
                    TvFocus.bindRow(tiles);
                    lanes.add(tiles);
                }
            } else if ("continue_watching".equals(tag) && child.getVisibility() == View.VISIBLE) {
                List<View> cards = TvFocus.collectVisibleFocusables(child);
                if (!cards.isEmpty()) {
                    TvFocus.bindRow(cards);
                    lanes.add(cards);
                }
            } else if ("lib_header".equals(tag)) {
                pendingHeader = child;
            } else if (tag instanceof String && ((String) tag).startsWith("preview_")) {
                List<View> cards = TvFocus.collectVisibleFocusables(child);
                if (!cards.isEmpty()) {
                    TvFocus.bindRow(cards);
                    List<View> prev = contentLaneBefore(lanes, searchBtn);
                    if (pendingHeader != null) {
                        headerViews.add(pendingHeader);
                        headerCardLanes.add(cards);
                        headerPrevLanes.add(prev);
                    }
                    lanes.add(cards);
                }
                pendingHeader = null;
            } else if ("live_channel".equals(tag) && child instanceof ViewGroup) {
                List<View> cards = new ArrayList<>();
                collectLiveLane((ViewGroup) child, cards);
                View liveHeader = findHeaderIn((ViewGroup) child);
                if (!cards.isEmpty()) {
                    TvFocus.bindRow(cards);
                    List<View> prev = contentLaneBefore(lanes, searchBtn);
                    if (liveHeader != null) {
                        headerViews.add(liveHeader);
                        headerCardLanes.add(cards);
                        headerPrevLanes.add(prev);
                    }
                    lanes.add(cards);
                }
            }
        }

        int start = 0;
        if (!headerBtns.isEmpty() && lanes.size() > 1 && lanes.get(0) == headerBtns) {
            TvFocus.bindVertical(headerBtns, lanes.get(1));
            start = 1;
        }
        for (int i = start; i < lanes.size() - 1; i++) {
            TvFocus.bindVertical(lanes.get(i), lanes.get(i + 1));
        }
        if (!lanes.isEmpty()) {
            bindTabBar(lanes.get(0), lanes.get(lanes.size() - 1));
            for (View v : lanes.get(0)) TvFocus.point(v, View.FOCUS_UP, v);
        }
        for (int i = 0; i < headerViews.size(); i++) {
            TvFocus.bindSectionHeader(headerViews.get(i), headerCardLanes.get(i), headerPrevLanes.get(i));
        }
        for (List<View> lane : lanes) TvFocus.sealAll(lane);
        TvFocus.sealAll(TvFocus.collectAllFocusables(moviesContainer));
        TvFocus.sealAll(headerBtns);
        restoreOverviewFocus();
    }

    private List<View> contentLaneBefore(List<List<View>> lanes, View searchBtn) {
        if (lanes == null || lanes.isEmpty()) return null;
        List<View> last = lanes.get(lanes.size() - 1);
        if (searchBtn != null && !last.isEmpty() && last.get(0) == searchBtn) return null;
        return last;
    }

    private View findHeaderIn(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View c = group.getChildAt(i);
            if ("lib_header".equals(c.getTag())) return c;
        }
        return null;
    }

    private void collectLiveLane(ViewGroup group, List<View> cards) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View c = group.getChildAt(i);
            if ("lib_header".equals(c.getTag())) continue;
            if (c instanceof HorizontalScrollView || c instanceof ScrollView) {
                collectLiveLane((ViewGroup) c, cards);
            } else if (c.isFocusable() && c.getVisibility() == View.VISIBLE) {
                cards.add(c);
            } else if (c instanceof ViewGroup) {
                collectLiveLane((ViewGroup) c, cards);
            }
        }
    }

    private ScrollView moviesScroller() {
        return verticalScroller(moviesContainer);
    }

    private ScrollView verticalScroller(View container) {
        ViewParent parent = container != null ? container.getParent() : null;
        while (parent != null) {
            if (parent instanceof ScrollView) return (ScrollView) parent;
            parent = parent.getParent();
        }
        return null;
    }

    private ParkedPage detachPage(LinearLayout container, PlayListItem focusItem) {
        ParkedPage page = new ParkedPage();
        page.container = container;
        page.tab = currentTab;
        page.overview = showingOverview && container == moviesContainer;
        page.width = getResources().getDisplayMetrics().widthPixels;
        page.focusGuid = focusItem != null ? focusItem.guid : null;
        ScrollView scroller = verticalScroller(container);
        page.scrollY = scroller != null ? scroller.getScrollY() : 0;
        View focused = getCurrentFocus();
        if (focused != null && container != null && isDescendantOf(focused, container)) {
            page.focus = focused;
        }
        // 先把焦点移走再拆内容，否则系统会把焦点落到刷新按钮上
        if (container != null) parkFocusOutside(container);
        if (container == null) return page;
        while (container.getChildCount() > 0) {
            View child = container.getChildAt(0);
            container.removeViewAt(0);
            page.children.add(child);
        }
        return page;
    }

    /** 详情返回：把进详情之前的那一页放回去，并落到点开的那一项。 */
    private void popDetailToPrevious() {
        ParkedPage page = detailReturn;
        detailReturn = null;
        savedDetailItem = null;
        savedDetailInfo = null;
        showingEpisodes = false;
        showingSeasonEpisodes = false;
        showingPerson = false;
        personStack.clear();
        detailOpenedSeason = null;
        detailPlayBtn = null;
        setDetailChrome(false);
        if (page == null || page.container == null) {
            restoreHomeOverview();
            return;
        }
        int width = getResources().getDisplayMetrics().widthPixels;
        boolean widthChanged = page.width != width
                || (page.under != null && page.under.width != width);
        if (widthChanged) {
            String guid = page.focusGuid;
            int tab = page.tab;
            boolean overview = page.container == moviesContainer
                    ? page.overview
                    : (page.under != null && page.under.overview);
            if (tab == 1 && savedBrowseList != null) {
                revealTab(1);
                renderGridInContainer(savedBrowseList, savedBrowseTitle, libraryContainer);
                armReturnFocus(libraryContainer, null, guid);
            } else if (!overview && savedBrowseList != null) {
                revealTab(0);
                showingOverview = false;
                applyMoviesChrome();
                renderGridInContainer(savedBrowseList, savedBrowseTitle, moviesContainer);
                armReturnFocus(moviesContainer, null, guid);
            } else if (!overview && savedLiveChannelTitle != null) {
                revealTab(0);
                browseLiveChannels();
            } else {
                restoreHomeOverview();
                pendingReturnGuid = guid;
                pendingReturnContainer = moviesContainer;
            }
            return;
        }
        moviesContainer.removeAllViews();
        if (page.under != null) attachPage(page.under);
        attachPage(page);
        showingOverview = page.container == moviesContainer
                ? page.overview
                : (page.under != null && page.under.overview);
        if (showingOverview) headerFocusedByUser = false;
        applyMoviesChrome();
        syncHeroTimer();
        if (showingOverview && isTelevision()) restoreParkedOverviewFocus(page.focus);
        revealTab(page.tab);
        syncHomeSwipe();
        suppressBrowseAutoFocus = true;
        armReturnFocus(page.container, page.focus, page.focusGuid, page.scrollY);
        if (page.container == moviesContainer && page.overview) {
            wireOverviewFocus();
        } else if (page.container != null) {
            wireBrowseGrid(page.container);
        }
        LinearLayout host = page.container;
        if (host != null) {
            host.post(() -> host.post(() -> {
                suppressBrowseAutoFocus = false;
                restoreScroll(host, page.scrollY);
            }));
        }
    }

    /** 从媒体库返回首页：放回离开前的那一屏，并在画出之前滚回原处。 */
    private boolean reattachHomeOverview() {
        ParkedPage page = homeOverviewPark;
        if (page == null || page.container != moviesContainer || page.children.isEmpty()) return false;
        if (page.width != getResources().getDisplayMetrics().widthPixels) {
            homeOverviewPark = null;
            return false;
        }
        homeOverviewPark = null;
        savedBrowseGuid = null;
        savedBrowseList = null;
        savedBrowseTitle = null;
        savedLiveChannelTitle = null;
        showingHistory = false;
        setDetailChrome(false);
        clearLibraryBrowseHeader();
        showingOverview = true;
        overviewBuilt = true;
        headerFocusedByUser = false;
        attachPage(page);
        syncHomeSwipe();
        wireOverviewFocus();
        if (isTelevision()) restoreParkedOverviewFocus(page.focus);
        return true;
    }

    private void attachPage(ParkedPage page) {
        if (page == null || page.container == null) return;
        page.container.removeAllViews();
        for (View child : page.children) {
            if (child.getParent() instanceof ViewGroup) {
                ((ViewGroup) child.getParent()).removeView(child);
            }
            page.container.addView(child);
        }
        restoreScroll(page.container, page.scrollY);
    }

    private void restoreScroll(LinearLayout container, int scrollY) {
        if (container == null || scrollY <= 0) return;
        ScrollView scroller = verticalScroller(container);
        if (scroller == null) return;
        holdScroller(scroller, true);
        final int[] tries = {0};
        pinScroll(scroller, () -> {
            tries[0]++;
            if (scroller.getChildCount() == 0 || scroller.getHeight() == 0) return false;
            int max = maxScroll(scroller);
            if (scrollY > max && tries[0] < 3) return false;
            int dest = Math.min(scrollY, max);
            scroller.scrollTo(0, dest);
            return scroller.getScrollY() == dest;
        });
    }

    private void applyPendingHomeScroll() {
        if (pendingHomeAnchor < 0 || !showingOverview || moviesContainer == null) return;
        ScrollView scroller = moviesScroller();
        if (scroller == null) return;
        final int index = pendingHomeAnchor;
        final int offset = pendingHomeAnchorOffset;
        holdScroller(scroller, true);
        pinScroll(scroller, () -> {
            if (!showingOverview || pendingHomeAnchor != index || moviesContainer.getChildCount() == 0) {
                return true;
            }
            View anchor = moviesContainer.getChildAt(Math.min(index, moviesContainer.getChildCount() - 1));
            int dest = Math.max(0, anchor.getTop() + offset);
            int clamped = Math.min(dest, maxScroll(scroller));
            scroller.scrollTo(0, clamped);
            boolean placed = anchor.getHeight() > 0 && scroller.getScrollY() == clamped
                    && (clamped == dest || clamped == maxScroll(scroller));
            if (!placed) return false;
            initialFocusPlaced = true;
            homeEntryFocused = true;
            if (isTelevision()) {
                View restore = restoreInRememberedSection();
                if (isUsableFocus(restore) && !restore.isFocused()) restore.requestFocus();
            }
            return true;
        });
    }

    /** 在真正画出这一帧之前把滚动放好，避免先闪到顶部。 */
    private void pinScroll(ScrollView scroller, java.util.concurrent.Callable<Boolean> place) {
        android.view.ViewTreeObserver obs = scroller.getViewTreeObserver();
        if (homeScrollPin != null && obs.isAlive()) obs.removeOnPreDrawListener(homeScrollPin);
        homeScrollPin = new android.view.ViewTreeObserver.OnPreDrawListener() {
            int tries;

            @Override
            public boolean onPreDraw() {
                boolean done = false;
                try {
                    done = Boolean.TRUE.equals(place.call());
                } catch (Exception ignored) {
                    done = true;
                }
                if (!done && ++tries <= 4) return false;
                if (obs.isAlive()) obs.removeOnPreDrawListener(this);
                if (homeScrollPin == this) homeScrollPin = null;
                return true;
            }
        };
        obs.addOnPreDrawListener(homeScrollPin);
    }

    private int maxScroll(ScrollView scroller) {
        View child = scroller.getChildAt(0);
        if (child == null) return 0;
        int viewport = scroller.getHeight() - scroller.getPaddingTop() - scroller.getPaddingBottom();
        return Math.max(0, child.getHeight() - viewport);
    }

    private void holdScroller(ScrollView scroller, boolean hold) {
        if (scroller instanceof HomeScrollView) ((HomeScrollView) scroller).setHoldScroll(hold);
    }

    private void forgetSavedHomeScroll() {
        if (!showingOverview) return;
        pendingHomeAnchor = -1;
        holdRememberedFocus = false;
        ScrollView scroller = moviesScroller();
        if (scroller != null) holdScroller(scroller, false);
    }

    private void armReturnFocus(LinearLayout container, View focus, String guid) {
        armReturnFocus(container, focus, guid, -1);
    }

    private void armReturnFocus(LinearLayout container, View focus, String guid, int scrollY) {
        pendingReturnContainer = container;
        pendingReturnFocus = focus;
        pendingReturnGuid = guid;
        pendingReturnScrollY = scrollY;
        if (container != null) container.post(this::applyReturnFocus);
    }

    private boolean applyReturnFocus() {
        if (pendingReturnFocus == null && pendingReturnGuid == null) return false;
        View target = pendingReturnFocus;
        LinearLayout container = pendingReturnContainer;
        int scrollY = pendingReturnScrollY;
        if (!isUsableFocus(target) && container != null) {
            target = findCardByGuid(container, pendingReturnGuid);
        }
        if (!isUsableFocus(target)) {
            if (scrollY >= 0) restoreScroll(container, scrollY);
            return false;
        }
        pendingReturnFocus = null;
        pendingReturnGuid = null;
        pendingReturnContainer = null;
        pendingReturnScrollY = -1;
        if (isTelevision()) {
            focusOn(target);
        } else {
            // 手机不因焦点滚动，否则会在布局未完成时滚到顶端，冲掉已保存的位置
            restoreScroll(container, scrollY);
        }
        homeEntryFocused = true;
        initialFocusPlaced = true;
        holdRememberedFocus = false;
        return true;
    }

    private View findCardByGuid(ViewGroup root, String guid) {
        if (root == null || guid == null) return null;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            Object tag = child.getTag();
            if (tag instanceof PlayListItem && guid.equals(((PlayListItem) tag).guid)
                    && child.isFocusable()) {
                return child;
            }
            if (child instanceof ViewGroup) {
                View found = findCardByGuid((ViewGroup) child, guid);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** 离开首页前记下滚动落在哪个区块。人还在媒体库里滑动时不能清掉。 */
    private void captureHomeScroll() {
        if (!showingOverview || moviesContainer == null) return;
        ScrollView scroller = moviesScroller();
        if (scroller == null) return;
        int scrollY = scroller.getScrollY();
        int index = 0;
        int offset = scrollY;
        for (int i = 0; i < moviesContainer.getChildCount(); i++) {
            View child = moviesContainer.getChildAt(i);
            if (child.getTop() + child.getHeight() > scrollY) {
                index = i;
                offset = scrollY - child.getTop();
                break;
            }
        }
        pendingHomeAnchor = index;
        pendingHomeAnchorOffset = offset;
        holdRememberedFocus = false;
        View focused = getCurrentFocus();
        if (focused != null) rememberFocusSection(focused);
        holdRememberedFocus = lastFocusSectionTag != null;
    }

    private void rememberFocusSection(View v) {
        if (holdRememberedFocus) return;
        lastFocusSectionTag = null;
        lastFocusIndexInSection = 0;
        lastFocusGuid = focusIdentity(v);
        View p = v;
        while (p != null) {
            Object tag = p.getTag();
            if (tag instanceof String) {
                String s = (String) tag;
                if ("lib_shortcuts".equals(s) || "continue_watching".equals(s)
                        || "live_channel".equals(s) || s.startsWith("preview_")) {
                    lastFocusSectionTag = s;
                    List<View> items = TvFocus.collectAllFocusables(p);
                    int idx = focusIndexIn(items, v, p);
                    lastFocusIndexInSection = Math.max(0, idx);
                    return;
                }
                if ("lib_header".equals(s)) {
                    lastFocusSectionTag = headerSectionKey(p);
                    lastFocusIndexInSection = 0;
                    return;
                }
            }
            Object parent = p.getParent();
            p = parent instanceof View ? (View) parent : null;
        }
    }

    /** 焦点可能在卡片内部，沿父级找到这一行里真正可聚焦的那一张。 */
    private int focusIndexIn(List<View> items, View focused, View section) {
        View cursor = focused;
        while (cursor != null) {
            int idx = items.indexOf(cursor);
            if (idx >= 0) return idx;
            if (cursor == section) break;
            ViewParent parent = cursor.getParent();
            cursor = parent instanceof View ? (View) parent : null;
        }
        return -1;
    }

    private String headerSectionKey(View header) {
        Object parent = header.getParent();
        if (parent instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) parent;
            int i = g.indexOfChild(header);
            if (i >= 0 && i + 1 < g.getChildCount()) {
                Object nt = g.getChildAt(i + 1).getTag();
                if (nt instanceof String) return "header:" + nt;
            }
            if ("live_channel".equals(g.getTag())) return "header:live_channel";
        }
        return "lib_header";
    }

    private String focusIdentity(View v) {
        View cursor = v;
        while (cursor != null) {
            Object tag = cursor.getTag();
            if (tag instanceof PlayListItem) {
                String guid = ((PlayListItem) tag).guid;
                if (guid != null && !guid.isEmpty()) return guid;
            }
            if (tag instanceof String && ((String) tag).startsWith("lib_tile_")) return (String) tag;
            ViewParent parent = cursor.getParent();
            cursor = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    private View findFocusByIdentity(ViewGroup root, String identity) {
        if (root == null || identity == null) return null;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child.isFocusable() && child.getVisibility() == View.VISIBLE
                    && identity.equals(focusIdentity(child))) {
                return child;
            }
            if (child instanceof ViewGroup) {
                View found = findFocusByIdentity((ViewGroup) child, identity);
                if (found != null) return found;
            }
        }
        return null;
    }

    private View restoreInRememberedSection() {
        if (moviesContainer == null) return null;
        if (lastFocusGuid != null) {
            View byGuid = findFocusByIdentity(moviesContainer, lastFocusGuid);
            if (isUsableFocus(byGuid)) return byGuid;
        }
        if (lastFocusSectionTag == null) return null;
        if (lastFocusSectionTag.startsWith("header:")) {
            String rest = lastFocusSectionTag.substring("header:".length());
            if ("live_channel".equals(rest)) {
                View live = moviesContainer.findViewWithTag("live_channel");
                return live instanceof ViewGroup ? findHeaderIn((ViewGroup) live) : null;
            }
            View preview = moviesContainer.findViewWithTag(rest);
            if (preview != null && preview.getParent() instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) preview.getParent();
                int i = g.indexOfChild(preview);
                if (i > 0) {
                    View prev = g.getChildAt(i - 1);
                    if ("lib_header".equals(prev.getTag())) return prev;
                }
            }
            return null;
        }
        View section = findTaggedSection(lastFocusSectionTag);
        if (section == null) return null;
        List<View> items = TvFocus.collectAllFocusables(section);
        if (items.isEmpty()) return null;
        View pick = items.get(Math.min(lastFocusIndexInSection, items.size() - 1));
        return isUsableFocus(pick) ? pick : null;
    }

    private View findTaggedSection(String tag) {
        return moviesContainer != null ? moviesContainer.findViewWithTag(tag) : null;
    }

    /** 继续观看重画前先记下焦点。拆掉卡片后系统常把焦点丢到我的媒体，不能当成用户自己移过去的。 */
    private void armContinueFocusRestore(LinearLayout box) {
        if (!isTelevision() || !showingOverview || box == null) return;
        View focused = getCurrentFocus();
        boolean inRow = focused != null && isDescendantOf(focused, box);
        boolean remembered = "continue_watching".equals(lastFocusSectionTag)
                && (focused == null || isHomeHeader(focused) || inRow);
        if (!inRow && !remembered) return;
        pendingContinueFocusRestore = true;
        pendingContinueFocusGuid = inRow ? focusIdentity(focused) : lastFocusGuid;
        if (pendingContinueFocusGuid == null) pendingContinueFocusGuid = lastFocusGuid;
        pendingContinueFocusIndex = lastFocusIndexInSection;
        if (inRow) {
            rememberFocusSection(focused);
            List<View> items = TvFocus.collectAllFocusables(box);
            int idx = focusIndexIn(items, focused, box);
            if (idx >= 0) pendingContinueFocusIndex = idx;
            pendingContinueFocusGuid = focusIdentity(focused);
        }
        holdRememberedFocus = true;
        parkFocusOutside(box);
    }

    private void scheduleContinueFocusRestore(int tries) {
        if (!pendingContinueFocusRestore || moviesContainer == null) return;
        moviesContainer.post(() -> {
            if (!pendingContinueFocusRestore) return;
            if (restoreContinueFocusNow()) return;
            if (tries >= 6) {
                pendingContinueFocusRestore = false;
                pendingContinueFocusGuid = null;
                holdRememberedFocus = false;
                return;
            }
            scheduleContinueFocusRestore(tries + 1);
        });
    }

    /** 继续观看重画后，把焦点放回原来那一张；那一张没了就落到同一位置。 */
    private boolean restoreContinueFocusNow() {
        if (!pendingContinueFocusRestore) return false;
        LinearLayout box = findContinueWatchingBox();
        if (box == null || box.getVisibility() != View.VISIBLE) return false;
        View target = null;
        if (pendingContinueFocusGuid != null) {
            target = findFocusByIdentity(box, pendingContinueFocusGuid);
        }
        List<View> cards = TvFocus.collectVisibleFocusables(box);
        if (!isUsableFocus(target)) {
            if (cards.isEmpty()) return false;
            int idx = Math.min(Math.max(0, pendingContinueFocusIndex), cards.size() - 1);
            target = cards.get(idx);
        }
        if (!isUsableFocus(target)) return false;
        requestFocusQuiet(target);
        if (!target.isFocused()) return false;
        pendingContinueFocusRestore = false;
        pendingContinueFocusGuid = null;
        holdRememberedFocus = false;
        lastContentFocus = target;
        rememberFocusSection(target);
        homeEntryFocused = true;
        initialFocusPlaced = true;
        headerFocusedByUser = false;
        return true;
    }

    private List<View> continueCards() {
        LinearLayout box = findContinueWatchingBox();
        if (box == null || box.getVisibility() != View.VISIBLE) return Collections.emptyList();
        return TvFocus.collectVisibleFocusables(box);
    }

    private List<View> shortcutCards() {
        if (moviesContainer == null) return Collections.emptyList();
        View shortcuts = moviesContainer.findViewWithTag("lib_shortcuts");
        if (!(shortcuts instanceof ViewGroup) || shortcuts.getVisibility() != View.VISIBLE) {
            return Collections.emptyList();
        }
        return TvFocus.collectVisibleFocusables(shortcuts);
    }

    /** 焦点掉在标题栏时，回到离开页面前记住的那一项。 */
    private boolean restoreRememberedContentFocus() {
        View restore = null;
        if (isUsableFocus(lastContentFocus) && isInCurrentPanel(lastContentFocus)
                && !isHomeHeader(lastContentFocus)) {
            restore = lastContentFocus;
        }
        if (!isUsableFocus(restore)) restore = restoreInRememberedSection();
        if (!isUsableFocus(restore) || !isInCurrentPanel(restore) || isHomeHeader(restore)) return false;
        requestFocusQuiet(restore);
        homeEntryFocused = true;
        initialFocusPlaced = true;
        return true;
    }

    /** 进首页落在继续观看第一张。还没记录时再落到我的媒体、banner。 */
    private View homeEntryFocus(List<View> shortcuts, List<View> continueCards, View searchBtn) {
        if (!continueCards.isEmpty()) return continueCards.get(0);
        if (!shortcuts.isEmpty() && isUsableFocus(shortcuts.get(0))) return shortcuts.get(0);
        if (isUsableFocus(heroRoot)) return heroRoot;
        return searchBtn;
    }

    private void restoreOverviewFocus() {
        if (pendingReturnFocus != null || pendingReturnGuid != null) {
            applyReturnFocus();
            return;
        }
        if (pendingContinueFocusRestore) {
            if (!restoreContinueFocusNow()) scheduleContinueFocusRestore(0);
            return;
        }
        if (suppressBrowseAutoFocus) return;
        if (currentTab != 0 || !showingOverview) return;
        View focused = getCurrentFocus();
        boolean onRealContent = isUsableFocus(focused) && !isHomeHeader(focused) && !isTabBar(focused)
                && isInCurrentPanel(focused);
        if (isTelevision() && !onRealContent && !(isHomeHeader(focused) && headerFocusedByUser)) {
            if (restoreRememberedContentFocus()) return;
        }
        if (pendingHomeAnchor >= 0) return;
        View searchBtn = findViewById(R.id.btnHomeSearch);
        List<View> continueCards = continueCards();
        List<View> shortcuts = shortcutCards();
        if (isHomeHeader(focused) && headerFocusedByUser) return;
        if (!homeEntryFocused || focused == null || isHomeHeader(focused)) {
            View first = homeEntryFocus(shortcuts, continueCards, null);
            if (isUsableFocus(first)) {
                focusOn(first);
                if (first.isFocused()) {
                    homeEntryFocused = true;
                    boolean waitingContinue = continueCards.isEmpty()
                            && !shortcuts.isEmpty() && first == shortcuts.get(0);
                    initialFocusPlaced = !waitingContinue;
                }
                return;
            }
        }
        if (isHomeHeader(focused)) return;

        if (focused == heroRoot) {
            initialFocusPlaced = true;
            homeEntryFocused = true;
            return;
        }

        if (!initialFocusPlaced && !continueCards.isEmpty()) {
            boolean onEntryShortcut = !shortcuts.isEmpty() && focused == shortcuts.get(0);
            boolean stillAtStart = !onRealContent || onEntryShortcut || focused == heroRoot;
            if (stillAtStart) {
                focusOn(continueCards.get(0));
                initialFocusPlaced = true;
                homeEntryFocused = true;
                return;
            }
            initialFocusPlaced = true;
        }

        if (onRealContent) {
            homeEntryFocused = true;
            return;
        }
        if (isTabBar(focused) && homeEntryFocused) return;

        View restore = restoreInRememberedSection();
        if (isUsableFocus(restore) && isInCurrentPanel(restore) && restore != searchBtn) {
            focusOn(restore);
            homeEntryFocused = true;
            return;
        }
        if (isUsableFocus(lastContentFocus) && isInCurrentPanel(lastContentFocus)
                && lastContentFocus != searchBtn) {
            focusOn(lastContentFocus);
            homeEntryFocused = true;
            return;
        }
        if (homeEntryFocused) return;

        View target = homeEntryFocus(shortcuts, continueCards, searchBtn);
        if (isUsableFocus(target)) {
            focusOn(target);
            homeEntryFocused = true;
            if (!continueCards.isEmpty()) initialFocusPlaced = true;
        }
    }

    /**
     * 演职员来自 POST /v/api/v1/person/list/{guid}。
     * 文件和媒体轨来自 GET /v/api/v1/stream/list/{guid}。
     * 电影、视频两者都显示。剧集只在选集页、并且排在选集下面显示演职员。
     */
    private void attachDetailExtras(LinearLayout below, String personGuid, String fileGuid,
                                    PlayInfoResponse info) {
        if (below == null || apiManager.getApi() == null) return;
        final int token = ++detailExtrasToken;
        detailCastRow = null;
        detailMediaBtn = null;
        final LinearLayout host = new LinearLayout(this);
        host.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        host.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout castSlot = new LinearLayout(this);
        castSlot.setOrientation(LinearLayout.VERTICAL);
        castSlot.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final LinearLayout fileSlot = new LinearLayout(this);
        fileSlot.setOrientation(LinearLayout.VERTICAL);
        fileSlot.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        host.addView(castSlot);
        host.addView(fileSlot);
        below.addView(host);
        detailFileSlot = fileSlot;

        if (personGuid != null && !personGuid.isEmpty()) {
            apiManager.getApi().getPersonList(personGuid, new HashMap<String, String>())
                    .enqueue(new Callback<ApiResponse<PersonListData>>() {
                        @Override
                        public void onResponse(Call<ApiResponse<PersonListData>> call,
                                               Response<ApiResponse<PersonListData>> response) {
                            if (!detailExtrasCurrent(token, host)) return;
                            if (!response.isSuccessful() || response.body() == null
                                    || response.body().code != 0 || response.body().data == null) {
                                return;
                            }
                            renderCastRow(castSlot, response.body().data.list);
                        }
                        @Override
                        public void onFailure(Call<ApiResponse<PersonListData>> call, Throwable t) {}
                    });
        }
        if (fileGuid != null && !fileGuid.isEmpty()) {
            requestDetailFile(fileGuid, info);
        }
    }

    /** 按当前详情页的令牌拉取某一集或电影的文件和媒体轨。 */
    private void requestDetailFile(String fileGuid, PlayInfoResponse info) {
        if (fileGuid == null || fileGuid.isEmpty() || detailFileSlot == null
                || apiManager.getApi() == null) return;
        final int token = detailExtrasToken;
        final LinearLayout slot = detailFileSlot;
        final View host = (View) slot.getParent();
        apiManager.getApi().getStreamList(fileGuid)
                .enqueue(new Callback<ApiResponse<MediaStreamList>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<MediaStreamList>> call,
                                           Response<ApiResponse<MediaStreamList>> response) {
                        if (!response.isSuccessful() || response.body() == null
                                || response.body().code != 0) {
                            return;
                        }
                        final MediaStreamList streams = response.body().data;
                        whenDetailMetaReady(() -> {
                            if (!detailExtrasCurrent(token, host)) return;
                            renderFileInfo(slot, streams, info);
                        });
                    }
                    @Override
                    public void onFailure(Call<ApiResponse<MediaStreamList>> call, Throwable t) {}
                });
    }

    private boolean detailExtrasCurrent(int token, View host) {
        return host != null && token == detailExtrasToken && host.getParent() != null && !isFinishing();
    }

    private void whenDetailMetaReady(Runnable next) {
        if (detailMetaReady) {
            next.run();
            return;
        }
        detailMetaWaiters.add(next);
        if (detailMetaLoading || apiManager.getApi() == null) {
            if (apiManager.getApi() == null) finishDetailMeta();
            return;
        }
        detailMetaLoading = true;
        final int[] left = {3};
        Runnable step = () -> {
            if (--left[0] > 0) return;
            finishDetailMeta();
        };
        apiManager.getApi().getTag("iso6391", "zh-CN").enqueue(new Callback<ApiResponse<List<TagEntry>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<TagEntry>>> call,
                                   Response<ApiResponse<List<TagEntry>>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().code == 0) {
                    readTagMap(response.body().data, iso6391);
                }
                step.run();
            }
            @Override public void onFailure(Call<ApiResponse<List<TagEntry>>> call, Throwable t) { step.run(); }
        });
        apiManager.getApi().getTag("iso6392", "zh-CN").enqueue(new Callback<ApiResponse<List<TagEntry>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<TagEntry>>> call,
                                   Response<ApiResponse<List<TagEntry>>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().code == 0) {
                    readTagMap(response.body().data, iso6392);
                }
                step.run();
            }
            @Override public void onFailure(Call<ApiResponse<List<TagEntry>>> call, Throwable t) { step.run(); }
        });
        apiManager.getApi().getAuthorizedDirs().enqueue(new Callback<ApiResponse<AuthDirList>>() {
            @Override
            public void onResponse(Call<ApiResponse<AuthDirList>> call,
                                   Response<ApiResponse<AuthDirList>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().code == 0
                        && response.body().data != null && response.body().data.authDirList != null) {
                    authDirs.clear();
                    authDirs.addAll(response.body().data.authDirList);
                }
                step.run();
            }
            @Override public void onFailure(Call<ApiResponse<AuthDirList>> call, Throwable t) { step.run(); }
        });
    }

    private void finishDetailMeta() {
        detailMetaReady = true;
        detailMetaLoading = false;
        List<Runnable> pending = new ArrayList<>(detailMetaWaiters);
        detailMetaWaiters.clear();
        for (Runnable job : pending) job.run();
    }

    private void readTagMap(List<TagEntry> entries, Map<String, String> into) {
        if (entries == null) return;
        for (TagEntry entry : entries) {
            if (entry != null && entry.key != null && entry.value != null && !entry.value.isEmpty()) {
                into.put(entry.key, entry.value);
            }
        }
    }

    private void renderCastRow(LinearLayout slot, List<PersonCredit> people) {
        slot.removeAllViews();
        detailCastRow = null;
        if (people == null || people.isEmpty()) {
            wireDetailNav();
            return;
        }
        slot.addView(makePlainLabel("演职人员"));
        HorizontalScrollView hsv = makeHsv();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, dp(8), dp(8));
        for (PersonCredit person : people) {
            if (person == null) continue;
            if (person.displayName().isEmpty() && person.roleLabel().isEmpty()) continue;
            row.addView(makeCastCard(person));
        }
        if (row.getChildCount() == 0) {
            slot.removeAllViews();
            wireDetailNav();
            return;
        }
        hsv.addView(row);
        slot.addView(hsv);
        detailCastRow = row;
        wireDetailNav();
    }

    private View makeCastCard(PersonCredit person) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setBackgroundResource(R.drawable.bg_poster_card);
        if (person.personGuid != null && !person.personGuid.isEmpty()) {
            card.setOnClickListener(v -> openPerson(person));
        }
        card.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        card.setLayoutParams(lp);

        FrameLayout avatar = new FrameLayout(this);
        avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(64), dp(64)));
        String initial = person.displayName().isEmpty() ? "" : person.displayName().substring(0, 1);
        TextView letter = new TextView(this);
        letter.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        letter.setGravity(Gravity.CENTER);
        letter.setText(initial);
        letter.setTextColor(color(R.color.text_secondary));
        letter.setTextSize(18);
        letter.setBackground(circleDrawable(0xFF202021));
        avatar.addView(letter);

        String imageUrl = makeImageUrl(person.profilePath, 200);
        if (imageUrl != null) {
            RoundedImageView photo = new RoundedImageView(this);
            photo.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setCornerRadius(32);
            photo.setTag(imageUrl);
            avatar.addView(photo);
            SimpleImageLoader.load(imageUrl, photo, apiManager.getClient());
        }
        card.addView(avatar);

        if (!person.displayName().isEmpty()) {
            TextView name = new TextView(this);
            name.setPadding(0, dp(6), 0, 0);
            name.setText(person.displayName());
            name.setTextColor(color(R.color.text_primary));
            name.setTextSize(12);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(name);
            card.setOnFocusChangeListener((v, hasFocus) ->
                    name.setTextColor(hasFocus ? color(R.color.colorPrimaryLight) : color(R.color.text_primary)));
        }
        String role = person.roleLabel();
        if (!role.isEmpty()) {
            TextView roleTv = new TextView(this);
            roleTv.setPadding(0, dp(2), 0, 0);
            roleTv.setText(role);
            roleTv.setTextColor(color(R.color.text_hint));
            roleTv.setTextSize(11);
            roleTv.setGravity(Gravity.CENTER);
            roleTv.setMaxLines(1);
            roleTv.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(roleTv);
        }
        return card;
    }

    /** 从详情页点进人物时，记住当时的影视页，返回还能回去。 */
    private static class PersonFrame {
        String guid;
        PersonCredit fallback;
        PlayListItem detailItem;
        PlayInfoResponse detailInfo;
        boolean seasonEpisodes;
        PlayListItem openedSeason;
        List<PlayListItem> seasons;
        PersonProfile profile;
        List<PlayListItem> actors = new ArrayList<>();
        List<PlayListItem> directors = new ArrayList<>();
        List<PlayListItem> writers = new ArrayList<>();
        boolean loaded;
        boolean loading;
    }

    /** 记住点开详情之前的那一页，返回时放回去。 */
    private void parkDetailOrigin(PlayListItem focus) {
        if (detailReturn != null) return;
        LinearLayout from = currentTab == 1 && libraryContainer != null
                ? libraryContainer : moviesContainer;
        detailReturn = detachPage(from, focus);
        if (from != moviesContainer) detailReturn.under = detachPage(moviesContainer, null);
    }

    /** 搜索结果里的演员。没有播放详情，直接进人物页。 */
    private void openSearchedPerson(PlayListItem item) {
        if (item == null || item.guid == null || item.guid.isEmpty()) return;
        parkDetailOrigin(item);
        if (isSearching) {
            savedDetailItem = null;
            savedDetailInfo = null;
        }
        PersonCredit credit = new PersonCredit();
        credit.personGuid = item.guid;
        String shown = item.cardTitle();
        credit.name = "未知".equals(shown) ? item.title : shown;
        if (item.originalName != null && !item.originalName.isEmpty()) {
            credit.originalName = item.originalName;
        } else {
            credit.originalName = item.originalTitle;
        }
        credit.profilePath = item.profilePath != null && !item.profilePath.isEmpty()
                ? item.profilePath : item.coverPath();
        openPerson(credit);
    }

    /** 播放详情失败时，用同一 guid 试一次人物档案。不是人物再提示失败。 */
    private void probePerson(PlayListItem item) {
        if (item == null || item.guid == null || item.guid.isEmpty() || apiManager.getApi() == null) {
            AppToast.show(this, "获取详情失败");
            return;
        }
        apiManager.getApi().getPerson(item.guid).enqueue(new Callback<ApiResponse<PersonProfile>>() {
            @Override
            public void onResponse(Call<ApiResponse<PersonProfile>> call,
                                   Response<ApiResponse<PersonProfile>> response) {
                PersonProfile profile = response.body() != null ? response.body().data : null;
                boolean person = response.isSuccessful() && response.body() != null
                        && response.body().code == 0 && profile != null
                        && ((profile.name != null && !profile.name.isEmpty())
                        || (profile.guid != null && !profile.guid.isEmpty()));
                if (!person) {
                    AppToast.show(HomeActivity.this, "获取详情失败");
                    return;
                }
                if (item.title == null || item.title.isEmpty()) item.title = profile.name;
                if (item.name == null || item.name.isEmpty()) item.name = profile.name;
                openSearchedPerson(item);
            }

            @Override
            public void onFailure(Call<ApiResponse<PersonProfile>> call, Throwable t) {
                AppToast.show(HomeActivity.this, "获取详情失败");
            }
        });
    }

    private void openPerson(PersonCredit person) {
        if (person == null || person.personGuid == null || person.personGuid.isEmpty()) return;
        PersonFrame frame = new PersonFrame();
        frame.guid = person.personGuid;
        frame.fallback = person;
        frame.detailItem = savedDetailItem;
        frame.detailInfo = savedDetailInfo;
        frame.seasonEpisodes = showingSeasonEpisodes;
        frame.openedSeason = detailOpenedSeason;
        frame.seasons = detailSeasons;
        personStack.add(frame);
        showingPerson = true;
        showingSeasonEpisodes = false;
        renderPerson(frame);
    }

    private void closePersonPage() {
        showingPerson = false;
        if (personStack.isEmpty()) {
            popDetailToPrevious();
            return;
        }
        restorePersonOrigin(personStack.remove(personStack.size() - 1));
    }

    private void restorePersonOrigin(PersonFrame frame) {
        if (frame == null || frame.detailItem == null || frame.detailInfo == null) {
            popDetailToPrevious();
            return;
        }
        savedDetailItem = frame.detailItem;
        savedDetailInfo = frame.detailInfo;
        detailOpenedSeason = frame.openedSeason;
        detailSeasons = frame.seasons;
        if (frame.seasonEpisodes && frame.openedSeason != null) {
            showSeasonEpisodePage(frame.openedSeason, frame.seasons);
        } else {
            showingSeasonEpisodes = false;
            buildDetailPage(frame.detailItem, frame.detailInfo);
        }
    }

    private void renderPerson(PersonFrame frame) {
        if (frame == null) return;
        showingPerson = true;
        showingOverview = false;
        showingEpisodes = false;
        showingSeasonEpisodes = false;
        revealTab(0);
        setDetailChrome(true);
        detailPlayBtn = null;
        detailOverview = null;
        detailCastRow = null;
        detailMediaBtn = null;
        detailSeasonRow = null;
        detailChipRow = null;
        detailRangeRow = null;
        detailEpisodeBox = null;
        moviesContainer.removeAllViews();
        ScrollView scroller = moviesScroller();
        if (scroller != null) scroller.scrollTo(0, 0);
        if (!frame.loaded) {
            if (!frame.loading) {
                frame.loading = true;
                loadPerson(frame);
            }
            TextView loading = new TextView(this);
            loading.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(140)));
            loading.setGravity(Gravity.CENTER);
            loading.setText("加载中...");
            loading.setTextColor(color(R.color.text_hint));
            loading.setTextSize(14);
            moviesContainer.addView(loading);
            return;
        }
        drawPerson(frame);
    }

    private void loadPerson(final PersonFrame frame) {
        if (apiManager.getApi() == null) return;
        final int[] left = {4};
        Runnable step = () -> {
            if (personStack.isEmpty() || personStack.get(personStack.size() - 1) != frame) return;
            if (--left[0] > 0) return;
            frame.loading = false;
            frame.loaded = true;
            if (showingPerson) drawPerson(frame);
        };
        apiManager.getApi().getPerson(frame.guid).enqueue(new Callback<ApiResponse<PersonProfile>>() {
            @Override
            public void onResponse(Call<ApiResponse<PersonProfile>> call,
                                   Response<ApiResponse<PersonProfile>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().code == 0) {
                    frame.profile = response.body().data;
                }
                step.run();
            }
            @Override public void onFailure(Call<ApiResponse<PersonProfile>> call, Throwable t) { step.run(); }
        });
        loadPersonWorks(frame, "Actor", frame.actors, step);
        loadPersonWorks(frame, "Director", frame.directors, step);
        loadPersonWorks(frame, "Screenplay", frame.writers, step);
    }

    private void loadPersonWorks(PersonFrame frame, String job, List<PlayListItem> into, Runnable done) {
        Map<String, Object> body = new HashMap<>();
        body.put("person_guid", frame.guid);
        body.put("page", 1);
        body.put("page_size", 100);
        body.put("job", job);
        body.put("sort_column", "update_time");
        body.put("sort_type", "desc");
        apiManager.getApi().getPersonWorks(body).enqueue(new Callback<ApiResponse<PersonWorksData>>() {
            @Override
            public void onResponse(Call<ApiResponse<PersonWorksData>> call,
                                   Response<ApiResponse<PersonWorksData>> response) {
                into.clear();
                if (response.isSuccessful() && response.body() != null && response.body().code == 0
                        && response.body().data != null && response.body().data.list != null) {
                    into.addAll(response.body().data.list);
                }
                done.run();
            }
            @Override public void onFailure(Call<ApiResponse<PersonWorksData>> call, Throwable t) { done.run(); }
        });
    }

    private void drawPerson(PersonFrame frame) {
        moviesContainer.removeAllViews();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(20), dp(16), dp(28));
        page.setBackgroundColor(color(R.color.bg_dark));
        page.addView(makePersonHeader(frame));

        boolean any = addPersonWorks(page, "演员", frame.actors)
                | addPersonWorks(page, "导演", frame.directors)
                | addPersonWorks(page, "编剧", frame.writers);
        if (!any) {
            TextView empty = new TextView(this);
            empty.setPadding(0, dp(20), 0, 0);
            empty.setText("暂无相关影视");
            empty.setTextColor(color(R.color.text_hint));
            empty.setTextSize(14);
            page.addView(empty);
        }
        moviesContainer.addView(page);
        new Handler(Looper.getMainLooper()).post(() -> loadImagesLazily(page, 0));
        wirePersonNav(page);
    }

    private View makePersonHeader(PersonFrame frame) {
        String name = frame.profile != null && frame.profile.name != null && !frame.profile.name.trim().isEmpty()
                ? frame.profile.name.trim()
                : (frame.fallback != null ? frame.fallback.displayName() : "");
        String original = frame.profile != null ? frame.profile.originalName : null;
        if ((original == null || original.trim().isEmpty()) && frame.fallback != null) {
            original = frame.fallback.originalName;
        }
        String photo = frame.profile != null ? frame.profile.photoPath() : null;
        if ((photo == null || photo.isEmpty()) && frame.fallback != null) photo = frame.fallback.profilePath;
        String bio = frame.profile != null ? frame.profile.biography : null;

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, dp(8));

        FrameLayout avatar = new FrameLayout(this);
        avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(96), dp(144)));
        RoundedImageView photoView = new RoundedImageView(this);
        photoView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        photoView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photoView.setBackgroundColor(color(R.color.bg_poster));
        photoView.setCornerRadius(8);
        String imageUrl = makeImageUrl(photo, 400);
        if (imageUrl != null) {
            photoView.setTag(imageUrl);
            SimpleImageLoader.load(imageUrl, photoView, apiManager.getClient());
        }
        avatar.addView(photoView);
        row.addView(avatar);

        LinearLayout text = new LinearLayout(this);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        textLp.leftMargin = dp(16);
        text.setLayoutParams(textLp);
        text.setOrientation(LinearLayout.VERTICAL);

        TextView nameTv = new TextView(this);
        nameTv.setText(name.isEmpty() ? "未知人物" : name);
        nameTv.setTextColor(color(R.color.text_white));
        nameTv.setTextSize(22);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        nameTv.setMaxLines(2);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(nameTv);
        if (original != null && !original.trim().isEmpty() && !original.trim().equals(name)) {
            TextView orig = new TextView(this);
            orig.setPadding(0, dp(4), 0, 0);
            orig.setText(original.trim());
            orig.setTextColor(color(R.color.text_hint));
            orig.setTextSize(13);
            orig.setSingleLine(true);
            orig.setEllipsize(TextUtils.TruncateAt.END);
            text.addView(orig);
        }
        if (bio != null && !bio.trim().isEmpty()) {
            TextView bioTv = new TextView(this);
            bioTv.setPadding(0, dp(10), 0, 0);
            bioTv.setText(bio.trim());
            bioTv.setTextColor(color(R.color.text_secondary));
            bioTv.setTextSize(14);
            bioTv.setLineSpacing(4, 1);
            bioTv.setMaxLines(4);
            bioTv.setEllipsize(TextUtils.TruncateAt.END);
            bioTv.setFocusable(true);
            bioTv.setOnClickListener(v -> {
                boolean collapsed = bioTv.getMaxLines() == 4;
                bioTv.setMaxLines(collapsed ? Integer.MAX_VALUE : 4);
                bioTv.setEllipsize(collapsed ? null : TextUtils.TruncateAt.END);
            });
            bioTv.setTag("person_bio");
            text.addView(bioTv);
        }
        row.addView(text);
        return row;
    }

    private boolean addPersonWorks(LinearLayout page, String title, List<PlayListItem> works) {
        if (works == null || works.isEmpty()) return false;
        page.addView(makePlainLabel(title));
        HorizontalScrollView hsv = makeHsv();
        hsv.setPadding(0, 0, 0, dp(8));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setTag("person_row");
        for (PlayListItem item : works) {
            if (item == null || item.guid == null || item.guid.isEmpty()) continue;
            View card = makeItemCard(item);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(124), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(12);
            card.setLayoutParams(lp);
            row.addView(card);
        }
        if (row.getChildCount() == 0) return false;
        hsv.addView(row);
        page.addView(hsv);
        return true;
    }

    private void wirePersonNav(LinearLayout page) {
        page.post(() -> {
            List<View> bio = new ArrayList<>();
            View bioView = page.findViewWithTag("person_bio");
            if (bioView != null && bioView.isFocusable()) bio.add(bioView);
            List<List<View>> rows = new ArrayList<>();
            if (!bio.isEmpty()) rows.add(bio);
            collectPersonRows(page, rows);
            for (List<View> row : rows) {
                TvFocus.bindRow(row);
                TvFocus.sealAll(row);
            }
            for (int i = 0; i < rows.size() - 1; i++) {
                TvFocus.bindVertical(rows.get(i), rows.get(i + 1));
            }
            if (!rows.isEmpty()) {
                for (View v : rows.get(0)) TvFocus.point(v, View.FOCUS_UP, v);
                bindTabBar(rows.get(0), rows.get(rows.size() - 1));
                int focusRow = !bio.isEmpty() && rows.size() > 1 ? 1 : 0;
                View first = rows.get(focusRow).get(0);
                if (isUsableFocus(first)) first.requestFocus();
            }
        });
    }

    private void collectPersonRows(ViewGroup group, List<List<View>> rows) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if ("person_row".equals(child.getTag()) && child instanceof ViewGroup) {
                List<View> cards = TvFocus.collectVisibleFocusables(child);
                if (!cards.isEmpty()) rows.add(cards);
            } else if (child instanceof ViewGroup) {
                collectPersonRows((ViewGroup) child, rows);
            }
        }
    }

    private android.graphics.drawable.GradientDrawable circleDrawable(int fill) {
        android.graphics.drawable.GradientDrawable drawable = new android.graphics.drawable.GradientDrawable();
        drawable.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        drawable.setColor(fill);
        return drawable;
    }

    private void renderFileInfo(LinearLayout slot, MediaStreamList streams, PlayInfoResponse info) {
        slot.removeAllViews();
        detailMediaBtn = null;
        DetailMediaText.Picked picked = DetailMediaText.pick(streams, info, authDirs, iso6391, iso6392);
        if (picked == null) {
            wireDetailNav();
            return;
        }
        boolean anyFact = !picked.location.isEmpty() || !picked.size.isEmpty()
                || !picked.created.isEmpty() || !picked.added.isEmpty();
        boolean anyStream = !picked.hideStreams && (!picked.videoLine.isEmpty()
                || !picked.audioLine.isEmpty() || !picked.subtitleLine.isEmpty());
        if (!anyFact && !anyStream) {
            wireDetailNav();
            return;
        }
        slot.addView(makePlainLabel("文件信息"));
        addDetailFact(slot, "位置", picked.location);
        addDetailFact(slot, "大小", picked.size);
        addDetailFact(slot, "创建时间", picked.created);
        addDetailFact(slot, "添加时间", picked.added);
        if (!picked.hideStreams) {
            addDetailFact(slot, "视频", picked.videoLine);
            addDetailFact(slot, "音频", picked.audioLine);
            addDetailFact(slot, "字幕", picked.subtitleLine);
        }
        final String report = DetailMediaText.fullReport(streams, iso6391, iso6392);
        if (!report.isEmpty()) {
            Button more = new Button(this);
            more.setId(View.generateViewId());
            LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            moreLp.topMargin = dp(8);
            moreLp.bottomMargin = dp(8);
            more.setLayoutParams(moreLp);
            more.setMinWidth(dp(120));
            more.setPadding(dp(16), 0, dp(16), 0);
            more.setBackgroundResource(R.drawable.bg_text_action);
            more.setText("查看全部");
            more.setAllCaps(false);
            more.setTextColor(color(R.color.text_primary));
            more.setTextSize(14);
            more.setFocusable(true);
            more.setOnClickListener(v -> showMediaInfoDialog(report));
            slot.addView(more);
            detailMediaBtn = more;
        }
        wireDetailNav();
    }

    private void addDetailFact(LinearLayout parent, String label, String value) {
        if (value == null || value.trim().isEmpty()) return;
        LinearLayout row = new LinearLayout(this);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(3), 0, dp(3));
        TextView labelTv = new TextView(this);
        labelTv.setLayoutParams(new LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT));
        labelTv.setText(label);
        labelTv.setTextColor(color(R.color.text_hint));
        labelTv.setTextSize(13);
        row.addView(labelTv);
        TextView valueTv = new TextView(this);
        valueTv.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        valueTv.setText(value);
        valueTv.setTextColor(color(R.color.text_secondary));
        valueTv.setTextSize(13);
        row.addView(valueTv);
        parent.addView(row);
    }

    private void showMediaInfoDialog(String report) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFocusable(true);
        scroll.setFocusableInTouchMode(true);
        TextView body = new TextView(this);
        body.setText(report);
        body.setTextColor(color(R.color.text_secondary));
        body.setTextSize(14);
        body.setLineSpacing(dp(2), 1);
        body.setPadding(dp(20), dp(8), dp(20), dp(12));
        scroll.addView(body);
        int scrollH = (int) (getResources().getDisplayMetrics().heightPixels * 0.58f);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, scrollH));

        Button close = new Button(this);
        close.setText("关闭");
        close.setAllCaps(false);
        close.setTextColor(color(R.color.text_white));
        close.setBackgroundResource(R.drawable.bg_btn_primary);
        close.setFocusable(true);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        closeLp.gravity = Gravity.END;
        closeLp.rightMargin = dp(16);
        closeLp.bottomMargin = dp(12);
        close.setLayoutParams(closeLp);

        TextView title = new TextView(this);
        title.setText("媒体信息");
        title.setTextColor(color(R.color.text_white));
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(20), dp(16), dp(20), dp(8));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(color(R.color.bg_card));
        root.addView(title);
        root.addView(scroll);
        root.addView(close);

        android.app.Dialog dialog = new android.app.Dialog(this, R.style.DarkDialog);
        dialog.setContentView(root);
        dialog.setCancelable(true);
        close.setOnClickListener(v -> dialog.dismiss());
        dialog.setOnShowListener(d -> {
            if (dialog.getWindow() != null) {
                int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
                int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.78f);
                dialog.getWindow().setLayout(width, height);
            }
            scroll.requestFocus();
        });
        dialog.show();
    }

    private void wireDetailNav() {
        if (moviesContainer == null) return;
        moviesContainer.post(() -> {
            bindDetailNavNow();
            moviesContainer.post(this::bindDetailNavNow);
        });
    }

    private void bindDetailNavNow() {
        if (showingOverview || showingEpisodes || currentTab != 0) return;
        List<View> play = detailPlayBtn != null ? TvFocus.listOf(detailPlayBtn) : Collections.emptyList();
        List<View> ov = detailOverview != null ? TvFocus.listOf(detailOverview) : Collections.emptyList();
        List<View> cast = detailCastRow != null
                ? TvFocus.collectVisibleFocusables(detailCastRow) : Collections.emptyList();
        List<View> media = detailMediaBtn != null ? TvFocus.listOf(detailMediaBtn) : Collections.emptyList();
        List<View> seasons = detailSeasonRow != null
                ? TvFocus.collectVisibleFocusables(detailSeasonRow) : Collections.emptyList();
        List<View> chips = detailChipRow != null
                ? TvFocus.collectVisibleFocusables(detailChipRow) : Collections.emptyList();
        List<View> ranges = detailRangeRow != null
                ? TvFocus.collectVisibleFocusables(detailRangeRow) : Collections.emptyList();
        List<View> eps = detailEpisodeBox != null
                ? TvFocus.collectVisibleFocusables(detailEpisodeBox) : Collections.emptyList();

        List<List<View>> rows = new ArrayList<>();
        if (!play.isEmpty()) rows.add(play);
        if (!ov.isEmpty()) rows.add(ov);
        if (!seasons.isEmpty()) rows.add(seasons);
        if (!chips.isEmpty()) rows.add(chips);
        if (!ranges.isEmpty()) rows.add(ranges);
        if (!eps.isEmpty()) rows.add(eps);
        if (!cast.isEmpty()) rows.add(cast);
        if (!media.isEmpty()) rows.add(media);

        for (List<View> row : rows) TvFocus.bindRow(row);
        for (View chip : chips) {
            if (chip.isSelected()) {
                TvFocus.remember(chip);
                revealSeasonTab(chip);
                break;
            }
        }
        for (int i = 0; i < rows.size() - 1; i++) {
            TvFocus.bindVertical(rows.get(i), rows.get(i + 1));
        }
        if (!rows.isEmpty()) {
            for (View v : rows.get(0)) TvFocus.point(v, View.FOCUS_UP, v);
            bindTabBar(rows.get(0), rows.get(rows.size() - 1));
        }
        for (List<View> row : rows) TvFocus.sealAll(row);
    }

    /** 季名行可能在屏幕右侧，把已高亮的那一季滚到中间。 */
    private void revealSeasonTab(View tab) {
        tab.post(() -> {
            if (!tab.isLaidOut()) {
                tab.post(() -> revealSeasonTab(tab));
                return;
            }
            ViewParent parent = tab.getParent();
            while (parent != null && !(parent instanceof HorizontalScrollView)) {
                parent = parent.getParent();
            }
            if (!(parent instanceof HorizontalScrollView)) return;
            HorizontalScrollView hsv = (HorizontalScrollView) parent;
            int x = tab.getLeft() - Math.max(0, (hsv.getWidth() - tab.getWidth()) / 2);
            hsv.scrollTo(Math.max(0, x), 0);
        });
    }

    // ==================== 按键 ====================

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (ev.getAction() == android.view.MotionEvent.ACTION_DOWN
                && etSearch != null && etSearch.isShown() && etSearch.isFocused()
                && !touchInside(etSearch, ev)
                && (btnSearchQr == null || !touchInside(btnSearchQr, ev))) {
            hideKeyboard();
            etSearch.clearFocus();
        }
        if (pendingHomeAnchor >= 0 && ev.getAction() == android.view.MotionEvent.ACTION_MOVE) {
            forgetSavedHomeScroll();
        }
        return super.dispatchTouchEvent(ev);
    }

    private boolean touchInside(View view, android.view.MotionEvent ev) {
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        float x = ev.getRawX();
        float y = ev.getRawY();
        return x >= loc[0] && x < loc[0] + view.getWidth()
                && y >= loc[1] && y < loc[1] + view.getHeight();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            forgetSavedHomeScroll();
        }
        boolean dpad = keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (dpad && event.getAction() == KeyEvent.ACTION_DOWN && handleDpad(keyCode)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** 在滚动容器吃掉方向键之前移动焦点，底部 Tab 才能被按到。 */
    private boolean handleDpad(int keyCode) {
        View focused = getCurrentFocus();
        if (isTabBar(focused)) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                View back = isUsableFocus(lastContentFocus) && isInCurrentPanel(lastContentFocus)
                        ? lastContentFocus : null;
                if (back == null) {
                    View next = TvFocus.resolveEntry(focused, View.FOCUS_UP);
                    if (isUsableFocus(next) && next != focused) back = next;
                }
                if (back != null) {
                    focusOn(back);
                    return true;
                }
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
        }
        if (focused instanceof EditText
                && (keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            return false;
        }
        if (onHeroEdgeKey(focused, keyCode)) return true;
        return moveExplicitFocus(focused, keyCode);
    }

    /** 回到首页后多试几次，直到焦点落到离开前的那一项，而不是刷新按钮。 */
    private void restoreParkedOverviewFocus(View parked) {
        if (moviesContainer == null) return;
        android.view.ViewTreeObserver obs = moviesContainer.getViewTreeObserver();
        obs.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            int tries;

            @Override
            public boolean onPreDraw() {
                tries++;
                View target = isUsableFocus(parked) && !isHomeHeader(parked)
                        ? parked : restoreInRememberedSection();
                boolean placed = false;
                if (isUsableFocus(target) && !isHomeHeader(target)) {
                    requestFocusQuiet(target);
                    placed = getCurrentFocus() == target;
                    if (placed) {
                        homeEntryFocused = true;
                        initialFocusPlaced = true;
                        headerFocusedByUser = false;
                    }
                }
                if ((placed || tries > 4) && obs.isAlive()) obs.removeOnPreDrawListener(this);
                return placed || tries > 4;
            }
        });
    }

    /** 画出这一帧之前执行，避免先画到刷新按钮再跳走。 */
    private void runBeforeDraw(View anchor, Runnable action) {
        if (anchor == null || action == null) return;
        android.view.ViewTreeObserver obs = anchor.getViewTreeObserver();
        obs.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (obs.isAlive()) obs.removeOnPreDrawListener(this);
                action.run();
                return true;
            }
        });
    }

    /** 只移焦点，不让滚动容器把列表拽到卡片位置。 */
    private void requestFocusQuiet(View target) {
        if (!isUsableFocus(target) || getCurrentFocus() == target) return;
        ScrollView scroller = findVerticalScroller(target);
        if (scroller != null) holdScroller(scroller, true);
        if (target.isFocused()) target.clearFocus();
        target.requestFocus();
        if (scroller != null && pendingHomeAnchor < 0) {
            scroller.post(() -> holdScroller(scroller, false));
        }
    }

    private void focusOn(View target) {
        if (target == null) return;
        target.requestFocus();
        if (!isTelevision()) return;
        revealAroundFocus(target);
        target.post(() -> revealAroundFocus(target));
    }

    /** 把刚获得焦点的那一项拉进真正看得见的区域，含顶栏下方和横向海报行。 */
    private void revealAroundFocus(View target) {
        if (target == null) return;
        revealInHorizontalScroll(target);
        revealInVerticalScroll(target);
    }

    /** 滚回上方时把整行拉进可视区域，避免焦点落在屏幕外看起来像这一栏消失了。 */
    private void revealInVerticalScroll(View target) {
        ScrollView scroller = findVerticalScroller(target);
        if (scroller == null || scroller.getChildCount() == 0) return;
        if (!target.isLaidOut() || target.getHeight() <= 0 || scroller.getHeight() <= 0) {
            target.post(() -> {
                if (target.isLaidOut() && target.getHeight() > 0) revealInVerticalScroll(target);
            });
            return;
        }
        View hero = ancestorTagged(target, "home_hero");
        if (hero != null && useImmersiveHero()) {
            int viewport = scroller.getHeight();
            int heroTop = topWithinContent(hero, scroller);
            int focusBottom = topWithinContent(target, scroller) + Math.max(target.getHeight(), 1);
            if (hero.getHeight() > 0 && viewport > 0 && focusBottom <= heroTop + viewport) {
                int dest = Math.max(0, heroTop);
                if (scroller.getScrollY() != dest) scroller.scrollTo(0, dest);
                return;
            }
        }
        int[] scrollLoc = new int[2];
        int[] targetLoc = new int[2];
        scroller.getLocationOnScreen(scrollLoc);
        target.getLocationOnScreen(targetLoc);
        int margin = dp(12);
        int visibleTop = scrollLoc[1] + coveredTop(scroller) + margin;
        int visibleBottom = scrollLoc[1] + scroller.getHeight() - coveredBottom(scroller) - margin;
        if (visibleBottom - visibleTop < dp(48)) {
            visibleTop = scrollLoc[1] + coveredTop(scroller);
            visibleBottom = scrollLoc[1] + scroller.getHeight() - coveredBottom(scroller);
        }
        if (visibleBottom <= visibleTop) return;
        int viewTop = targetLoc[1];
        int viewBottom = targetLoc[1] + target.getHeight();
        View lead = leadInView(target, scroller);
        if (lead != null && lead != target && lead.getHeight() > 0) {
            int[] leadLoc = new int[2];
            lead.getLocationOnScreen(leadLoc);
            if (leadLoc[1] < viewTop && viewBottom - leadLoc[1] <= visibleBottom - visibleTop) {
                viewTop = leadLoc[1];
            }
        }
        int delta = 0;
        if (viewTop < visibleTop) {
            delta = viewTop - visibleTop;
        } else if (viewBottom > visibleBottom) {
            delta = viewBottom - visibleBottom;
            if (viewTop - delta < visibleTop) delta = viewTop - visibleTop;
        }
        if (delta == 0) return;
        int dest = Math.max(0, Math.min(maxScroll(scroller), scroller.getScrollY() + delta));
        if (scroller.getScrollY() != dest) scroller.scrollTo(0, dest);
    }

    /** 顶栏浮在首页内容上时，滚动视口最上沿其实被挡住了。 */
    private int coveredTop(ScrollView scroller) {
        View header = findViewById(R.id.moviesHeader);
        if (header == null || !header.isShown() || verticalScroller(moviesContainer) != scroller) return 0;
        int[] headerLoc = new int[2];
        int[] scrollLoc = new int[2];
        header.getLocationOnScreen(headerLoc);
        scroller.getLocationOnScreen(scrollLoc);
        return Math.max(0, headerLoc[1] + header.getHeight() - scrollLoc[1]);
    }

    /** 底部胶囊浮在内容上时，最下沿同样不能算进可视区域。 */
    private int coveredBottom(ScrollView scroller) {
        View tabBar = findViewById(R.id.tabBar);
        if (tabBar == null || !tabBar.isShown()) return 0;
        int[] tabLoc = new int[2];
        int[] scrollLoc = new int[2];
        tabBar.getLocationOnScreen(tabLoc);
        scroller.getLocationOnScreen(scrollLoc);
        return Math.max(0, scrollLoc[1] + scroller.getHeight() - tabLoc[1]);
    }

    /** 往上翻时尽量把这一栏的标题一起带出来，但不要把焦点本身挤出屏幕。 */
    private View leadInView(View target, ScrollView scroller) {
        View block = ancestorTagged(target, "continue_watching");
        if (block != null) return block;
        View content = scroller.getChildAt(0);
        View child = target;
        ViewParent parent = child.getParent();
        while (parent instanceof View && parent != content && parent != scroller) {
            child = (View) parent;
            parent = child.getParent();
        }
        if (!(parent instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) parent;
        int index = group.indexOfChild(child);
        if (index <= 0) return null;
        View prev = group.getChildAt(index - 1);
        if (prev != null && prev.getVisibility() == View.VISIBLE && "lib_header".equals(prev.getTag())) {
            return prev;
        }
        return null;
    }

    /** 横向海报行记住的那一张可能在屏幕左右之外，焦点过去时要跟着滚出来。 */
    private void revealInHorizontalScroll(View target) {
        if (target == null || !target.isLaidOut() || target.getWidth() <= 0) return;
        ViewParent parent = target.getParent();
        while (parent instanceof View) {
            if (parent instanceof android.widget.HorizontalScrollView) {
                android.widget.HorizontalScrollView hsv = (android.widget.HorizontalScrollView) parent;
                if (hsv.getWidth() <= 0) return;
                int[] host = new int[2];
                int[] item = new int[2];
                hsv.getLocationOnScreen(host);
                target.getLocationOnScreen(item);
                int margin = dp(12);
                int visibleLeft = host[0] + margin;
                int visibleRight = host[0] + hsv.getWidth() - margin;
                int left = item[0];
                int right = item[0] + target.getWidth();
                int delta = 0;
                if (left < visibleLeft) delta = left - visibleLeft;
                else if (right > visibleRight) delta = right - visibleRight;
                if (delta == 0) return;
                int max = Math.max(0, hsv.getChildCount() == 0 ? 0
                        : hsv.getChildAt(0).getWidth() - hsv.getWidth());
                int dest = Math.max(0, Math.min(max, hsv.getScrollX() + delta));
                if (hsv.getScrollX() != dest) hsv.scrollTo(dest, 0);
                return;
            }
            parent = parent.getParent();
        }
    }

    private ScrollView findVerticalScroller(View target) {
        ViewParent parent = target.getParent();
        while (parent instanceof View) {
            if (parent instanceof ScrollView && !(parent instanceof HorizontalScrollView)) {
                return (ScrollView) parent;
            }
            parent = parent.getParent();
        }
        return null;
    }

    private View ancestorTagged(View target, String tag) {
        View v = target;
        while (v != null) {
            if (tag.equals(v.getTag())) return v;
            ViewParent parent = v.getParent();
            if (!(parent instanceof View)) return null;
            v = (View) parent;
        }
        return null;
    }

    private int topWithinContent(View target, ScrollView scroller) {
        int y = 0;
        View v = target;
        View content = scroller.getChildAt(0);
        while (v != null && v != content && v != scroller) {
            y += v.getTop();
            ViewParent parent = v.getParent();
            if (!(parent instanceof View)) break;
            v = (View) parent;
        }
        return y;
    }

    @Override
    public void onBackPressed() {
        if (handleBack()) return;
        super.onBackPressed();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.getRepeatCount() == 0) handleBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    /** 首页根层级再按一次退出应用，回到进入前的界面；登录态仍保留在本地。 */
    private boolean handleBack() {
        if (showingPerson) {
            closePersonPage();
            return true;
        }
        if (showingSeasonEpisodes && savedDetailItem != null && savedDetailInfo != null) {
            showingSeasonEpisodes = false;
            detailOpenedSeason = null;
            buildDetailPage(savedDetailItem, savedDetailInfo);
            return true;
        }
        if (showingEpisodes && savedDetailItem != null && savedDetailInfo != null) {
            showingEpisodes = false;
            buildDetailPage(savedDetailItem, savedDetailInfo);
            return true;
        }
        if (!personStack.isEmpty() && savedDetailItem != null) {
            showingPerson = true;
            renderPerson(personStack.get(personStack.size() - 1));
            return true;
        }
        if (savedDetailItem != null || detailReturn != null) {
            popDetailToPrevious();
            return true;
        }
        if (btnSearchQr != null && btnSearchQr.isFocused()) {
            if (etSearch != null) etSearch.requestFocus();
            return true;
        }
        if ((etSearch != null && etSearch.isFocused()) || isSearching) {
            leaveSearch();
            return true;
        }
        if (savedBrowseGuid != null && savedBrowseGuid.startsWith("fnmedia-line-folder:")) {
            String parent = onlineLineParentGuid;
            String parentTitle = onlineLineParentTitle;
            onlineLineParentGuid = null;
            onlineLineParentTitle = null;
            if (parent != null && !parent.isEmpty()) {
                LinearLayout container = browseFromLibrary && libraryContainer != null
                        ? libraryContainer : moviesContainer;
                TextView loading = container == libraryContainer ? tvLibraryLoading : tvMoviesLoading;
                browseItemsInContainer(parent, parentTitle != null ? parentTitle : "",
                        container, loading);
                return true;
            }
        }
        if (currentTab == 1 && savedBrowseGuid != null) {
            savedBrowseGuid = null; savedBrowseList = null;
            loadMediaLibraries();
            return true;
        }
        if (!showingOverview) {
            restoreHomeOverview();
            return true;
        }
        if (isTelevision() && currentTab != 0) {
            openTab(0, true);
            return true;
        }
        if (backPressedTime + 2000 > System.currentTimeMillis()) {
            backPressedTime = 0;
            finishAffinity();
        } else {
            backPressedTime = System.currentTimeMillis();
            AppToast.show(this, "再按一次退出应用");
        }
        return true;
    }
}

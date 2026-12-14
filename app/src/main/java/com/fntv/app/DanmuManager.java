package com.fntv.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.BaseAdapter;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import com.google.android.exoplayer2.Player;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 弹幕管理器 — 处理弹幕加载、匹配、搜索、设置等全部弹幕相关逻辑。
 */
public class DanmuManager {

    public interface DataProvider {
        Player getPlayer();
        long getItemDuration();
        String getItemTV();
        String getItemTitle();
        String getItemGuid();
        String getParentGuid();
    }

    private final Activity activity;
    private final DataProvider data;
    private final DanmuView danmuView;
    private final TextView tvDanmuStatus;
    private final TextView tvDanmuMatch;
    private final Button btnDanmu;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // 弹幕状态
    private boolean danmuOn = false;
    private List<DanmuView.DanmuComment> danmuItems;
    private List<DanmuView.DanmuComment> danmuItemsOriginal;
    private String pendingDanmuTitle;
    private String pendingDanmuGuid;
    private String danmuMatchedName = "";
    private String danmuUrl = "";

    private static final String TAG = "Player";

    private Runnable hideDanmuStatus;

    public DanmuManager(Activity activity, DataProvider data, DanmuView danmuView,
                        TextView tvDanmuStatus, TextView tvDanmuMatch, Button btnDanmu,
                        SharedPreferences prefs) {
        this.activity = activity;
        this.data = data;
        this.danmuView = danmuView;
        this.tvDanmuStatus = tvDanmuStatus;
        this.tvDanmuMatch = tvDanmuMatch;
        this.btnDanmu = btnDanmu;
        this.prefs = prefs;

        // 初始化弹幕服务器 URL
        String savedUrl = prefs.getString("danmu_url", "");
        if (savedUrl.isEmpty()) {
            String host = prefs.getString("host", "");
            host = host.replaceAll("^https?://", "").replaceAll("/.*$", "").replaceAll(":\\d+$", "");
            savedUrl = "http://" + host + ":9321";
        }
        this.danmuUrl = savedUrl;

        // 弹幕匹配名跑马灯速度 hack
        if (tvDanmuMatch != null) {
            try {
                java.lang.reflect.Field f = TextView.class.getDeclaredField("mMarqueeSpeed");
                f.setAccessible(true);
                f.set(tvDanmuMatch, 2.0f);
            } catch (Exception ignored) {
            }
        }

        // hideDanmuStatus 必须在 tvDanmuStatus 赋值之后创建
        this.hideDanmuStatus = () -> {
            if (tvDanmuStatus != null) tvDanmuStatus.setVisibility(View.GONE);
        };
    }

    /** 从 SharedPreferences 恢复弹幕初始状态（onCreate 时调用） */
    public void initFromPrefs() {
        boolean savedDanmuOn = prefs.getBoolean("danmu_on", true);
        danmuView.setShowScroll(prefs.getBoolean("danmu_scroll", true));
        danmuView.setShowTop(prefs.getBoolean("danmu_top", true));
        danmuView.setShowBottom(prefs.getBoolean("danmu_bottom", true));
        if (savedDanmuOn) {
            danmuOn = true;
            danmuView.setVisibility(View.VISIBLE);
            btnDanmu.setText("弹幕");
            danmuView.setAreaPct(prefs.getInt("danmu_area", 35));
            danmuView.setSpeedMul(prefs.getFloat("danmu_speed", 1.0f));
            danmuView.setOpacity(prefs.getFloat("danmu_opacity", 0.85f));
            danmuView.setFontSize(prefs.getFloat("danmu_fontsize", 22f));
            danmuView.setShowOutline(prefs.getBoolean("danmu_outline", true));
            danmuView.setMaxActive(prefs.getInt("danmu_maxactive", 40));
            danmuView.setDensityPct(prefs.getInt("danmu_density", 100));
            danmuView.setRowSpacing(prefs.getFloat("danmu_rowspacing", 1.8f));
            danmuView.setTargetFps(prefs.getInt("danmu_fps", 60));
            danmuView.setCustomFps(prefs.getBoolean("danmu_custom_fps", false));
            danmuView.setDanmuOffset(prefs.getInt("danmu_offset", 0));
        } else {
            danmuView.setVisibility(View.GONE);
            btnDanmu.setText("弹幕关");
        }
    }

    /** 弹幕是否开启 */
    public boolean isEnabled() {
        return danmuOn;
    }

    /** 切集期间先攒着，等下一集真正开播再显示最后一条。 */
    private boolean holdStatus;
    private String pendingStatus;

    /** 显示弹幕状态提示（可被外部调用，如 HDR/片头跳过提示） */
    public void showDanmuStatus(String msg) {
        activity.runOnUiThread(() -> {
            Log.d(TAG, "[弹幕] " + msg);
            if (holdStatus) {
                pendingStatus = msg;
                return;
            }
            revealDanmuStatus(msg);
        });
    }

    /** 切到下一集时压住弹幕提示。开播后放出最后一条。 */
    public void setHoldStatus(boolean hold) {
        activity.runOnUiThread(() -> {
            holdStatus = hold;
            if (hold) {
                pendingStatus = null;
                if (tvDanmuStatus != null) tvDanmuStatus.setVisibility(View.GONE);
                handler.removeCallbacks(hideDanmuStatus);
                return;
            }
            if (pendingStatus == null) return;
            String msg = pendingStatus;
            pendingStatus = null;
            revealDanmuStatus(msg);
        });
    }

    private void revealDanmuStatus(String msg) {
        if (tvDanmuStatus == null) return;
        tvDanmuStatus.setText(msg);
        tvDanmuStatus.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideDanmuStatus);
        handler.postDelayed(hideDanmuStatus, 6000);
    }

    /** 更新弹幕匹配名显示 */
    private void updateDanmuMatchDisplay(String name) {
        danmuMatchedName = name != null ? name : "";
        activity.runOnUiThread(() -> {
            if (tvDanmuMatch != null) {
                if (!danmuMatchedName.isEmpty()) {
                    tvDanmuMatch.setText(danmuMatchedName);
                    tvDanmuMatch.setVisibility(View.VISIBLE);
                    tvDanmuMatch.setSelected(true);
                } else {
                    tvDanmuMatch.setVisibility(View.GONE);
                }
            }
        });
    }

    // ========== 弹幕主入口 ==========

    /** 加载弹幕（由 PlayerActivity 的 loadPlayInfo 回调中调用） */
    public void loadDanmu(String title, String guid) {
        pendingDanmuTitle = title;
        pendingDanmuGuid = guid;
        if (!danmuOn) {
            showDanmuStatus("弹幕: 已关闭，" + title + " 待匹配");
            return;
        }
        if (danmuUrl.isEmpty() || title == null) {
            showDanmuStatus("弹幕: 未配置服务器");
            return;
        }
        // 先提取目标集数
        int cacheTargetEp = 0;
        java.util.regex.Matcher cacheEpM = Pattern.compile("[Ee](\\d+)").matcher(title);
        if (cacheEpM.find()) cacheTargetEp = Integer.parseInt(cacheEpM.group(1));

        // 检查缓存（异步，避免主线程网络请求）
        if (data.getItemTV() != null && !data.getItemTV().isEmpty() && cacheTargetEp > 0) {
            final int fTargetEp = cacheTargetEp;
            try {
                String cacheJson = prefs.getString("danmu_match_cache", "{}");
                JSONObject cache = new JSONObject(cacheJson);
                if (cache.has(data.getItemTV())) {
                    String val = cache.getString(data.getItemTV());
                    String[] parts = val.split("\\|", 2);
                    if (parts.length == 2) {
                        final int cachedAid = Integer.parseInt(parts[0]);
                        final String cachedName = parts[1];
                        showDanmuStatus("弹幕: 缓存命中 " + cachedName + "，匹配第" + fTargetEp + "集...");
                        Log.d(TAG, "缓存命中: " + data.getItemTV() + " -> " + cachedName + " (aid=" + cachedAid + ")");
                        new Thread(() -> {
                            try {
                                URL bu = new URL(danmuUrl + "/api/v2/bangumi/" + cachedAid);
                                HttpURLConnection bc = (HttpURLConnection) bu.openConnection();
                                bc.connect();
                                java.io.BufferedReader br2 = new java.io.BufferedReader(
                                        new java.io.InputStreamReader(bc.getInputStream(), "UTF-8"));
                                StringBuilder bp2 = new StringBuilder();
                                String l3;
                                while ((l3 = br2.readLine()) != null) bp2.append(l3);
                                br2.close();
                                JSONObject bj2 = new JSONObject(bp2.toString());
                                JSONArray eps2 = null;
                                if (bj2.has("bangumi") && bj2.getJSONObject("bangumi").has("episodes"))
                                    eps2 = bj2.getJSONObject("bangumi").getJSONArray("episodes");
                                else if (bj2.has("episodes")) eps2 = bj2.getJSONArray("episodes");
                                else if (bj2.has("data") && bj2.getJSONObject("data").has("episodes"))
                                    eps2 = bj2.getJSONObject("data").getJSONArray("episodes");
                                if (eps2 != null) {
                                    for (int ei = 0; ei < eps2.length(); ei++) {
                                        JSONObject epo = eps2.getJSONObject(ei);
                                        if (epo.optInt("episodeNumber", 0) == fTargetEp) {
                                            int epId = epo.optInt("episodeId", 0);
                                            if (epId > 0) {
                                                final int fEpId = epId;
                                                String epLabel = cachedName + " 第" + fTargetEp + "集";
                                                updateDanmuMatchDisplay(epLabel);
                                                loadDanmuByEp(fEpId, epLabel);
                                                return;
                                            }
                                        }
                                    }
                                }
                                // 缓存没找到对应集 → 走自动匹配
                                Log.d(TAG, "缓存未找到第" + fTargetEp + "集，走自动匹配");
                                startAutoMatch(title, fTargetEp);
                            } catch (Exception e) {
                                Log.w(TAG, "缓存请求失败: " + e.getMessage());
                                startAutoMatch(title, fTargetEp);
                            }
                        }).start();
                        return; // 缓存命中，异步处理
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // 缓存未命中或无缓存 → 直接自动匹配
        startAutoMatch(title, cacheTargetEp);
    }

    /** 播放器就绪时调用（恢复弹幕） */
    public void onPlayerReady() {
        if (danmuOn && danmuView != null) danmuView.resume();
    }

    /** 播放器暂停/缓冲时调用 */
    public void onPlayerPause() {
        if (danmuOn && danmuView != null) danmuView.pause();
    }

    /** 切集时清掉画面上还在飘的弹幕。下一集的数据回来后再装。 */
    public void clearForSwitch() {
        if (danmuView == null) return;
        danmuView.pause();
        danmuView.clear();
    }

    /** 用户播放/暂停切换时调用 */
    public void onTogglePlay(boolean isPlaying) {
        if (isPlaying) {
            if (danmuOn && danmuView != null) danmuView.resume();
        } else {
            if (danmuOn && danmuView != null) danmuView.pause();
        }
    }

    /** seek 同步弹幕时间 */
    public void onSeekTo(long positionMs) {
        if (danmuView != null) danmuView.seekToTime(positionMs);
    }

    /** 更新时间同步弹幕进度（由 updateTime 定时调用） */
    public void setPlayTime(long positionMs) {
        if (danmuView != null) danmuView.setPlayTime(positionMs);
    }

    /** 释放资源 */
    public void destroy() {
        if (danmuView != null) {
            danmuView.stop();
            danmuView.clear();
        }
        handler.removeCallbacksAndMessages(null);
    }

    // ========== 弹幕设置对话框 ==========

    /** 显示弹幕设置弹窗 */
    public void showSettings() {
        SharedPreferences p = prefs;
        final boolean[] isOn = {p.getBoolean("danmu_on", true)};
        final int[] area = {p.getInt("danmu_area", 35)};
        final float[] speed = {p.getFloat("danmu_speed", 1.0f)};
        final float[] opacity = {p.getFloat("danmu_opacity", 0.85f)};
        final float[] fontSize = {p.getFloat("danmu_fontsize", 22f)};
        final boolean[] outline = {p.getBoolean("danmu_outline", true)};
        final int[] density = {p.getInt("danmu_density", 100)};
        final int[] maxActive = {p.getInt("danmu_maxactive", 40)};
        final int[] offset = {p.getInt("danmu_offset", 0)};
        final int[] maxComments = {p.getInt("danmu_maxcomments", 50000)};
        final float[] rowSpacing = {p.getFloat("danmu_rowspacing", 1.8f)};
        final int[] fps = {p.getInt("danmu_fps", 60)};

        final android.app.Dialog dialog = new android.app.Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        dialog.setContentView(R.layout.dialog_danmu_settings);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xDD1A1A1A));
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (int) (screenH * 0.9f));

        final Switch sw = dialog.findViewById(R.id.dm_sw);
        sw.setChecked(isOn[0]);

        final Switch swScroll = dialog.findViewById(R.id.dm_show_scroll);
        final Switch swTop = dialog.findViewById(R.id.dm_show_top);
        final Switch swBottom = dialog.findViewById(R.id.dm_show_bottom);
        swScroll.setChecked(p.getBoolean("danmu_scroll", true));
        swTop.setChecked(p.getBoolean("danmu_top", true));
        swBottom.setChecked(p.getBoolean("danmu_bottom", true));

        final Switch swCustomFps = dialog.findViewById(R.id.dm_custom_fps);
        swCustomFps.setChecked(p.getBoolean("danmu_custom_fps", false));

        final Switch swTimeScale = dialog.findViewById(R.id.dm_time_scale);
        swTimeScale.setChecked(p.getBoolean("danmu_time_scale", false));

        final Button matchBtn = dialog.findViewById(R.id.dm_matchBtn);
        matchBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showDanmuSearch();
        });

        final Button listBtn = dialog.findViewById(R.id.dm_listBtn);
        listBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showDanmuList();
        });

        refreshBlockCount(dialog);
        View blockRow = dialog.findViewById(R.id.dm_block_row);
        if (blockRow != null) {
            blockRow.setOnClickListener(v -> showBlockWords(dialog));
        }

        final boolean[] suppressLive = {false};
        Runnable applyLive = () -> {
            if (!suppressLive[0]) applyDanmuSettings(dialog);
        };
        int opVal = Math.min(100, Math.max(0, (int) (opacity[0] * 100)));
        setupSlider(dialog, R.id.dm_opacity, "不透明度", opVal, 0, 100, "%", applyLive);
        setupSlider(dialog, R.id.dm_area, "显示区域", area[0], 10, 80, "%", applyLive);
        setupSlider(dialog, R.id.dm_fontsize, "字号", (int) fontSize[0], 12, 40, "", applyLive);
        setupSlider(dialog, R.id.dm_rowspacing, "行间距", (int) (rowSpacing[0] * 100), 120, 300, "x", applyLive);
        setupSlider(dialog, R.id.dm_speed, "速度", (int) (speed[0] * 100), 30, 300, "x", applyLive);
        setupSlider(dialog, R.id.dm_density, "密度", density[0], 50, 100, "%", applyLive);
        setupSlider(dialog, R.id.dm_maxactive, "同屏最大", maxActive[0], 10, 80, "", applyLive);
        setupSlider(dialog, R.id.dm_offset, "时间偏移", offset[0] + 120, 0, 240, "s", applyLive);
        setupSlider(dialog, R.id.dm_maxcomments, "加载上限", maxComments[0], 100, 50000, "", applyLive);
        setupSlider(dialog, R.id.dm_fps, "刷新率", fps[0], 30, 144, "fps", applyLive);

        final Switch olSw = dialog.findViewById(R.id.dm_outline);
        olSw.setChecked(outline[0]);
        android.widget.CompoundButton.OnCheckedChangeListener liveCheck = (button, checked) -> applyLive.run();
        sw.setOnCheckedChangeListener(liveCheck);
        swScroll.setOnCheckedChangeListener(liveCheck);
        swTop.setOnCheckedChangeListener(liveCheck);
        swBottom.setOnCheckedChangeListener(liveCheck);
        olSw.setOnCheckedChangeListener(liveCheck);
        swCustomFps.setOnCheckedChangeListener(liveCheck);
        swTimeScale.setOnCheckedChangeListener(liveCheck);

        dialog.findViewById(R.id.dm_settings_reset).setOnClickListener(v -> {
            suppressLive[0] = true;
            sw.setChecked(true);
            swScroll.setChecked(true);
            swTop.setChecked(true);
            swBottom.setChecked(true);
            olSw.setChecked(true);
            swCustomFps.setChecked(false);
            swTimeScale.setChecked(false);
            setSliderValue(dialog, R.id.dm_opacity, 85, 0);
            setSliderValue(dialog, R.id.dm_area, 35, 10);
            setSliderValue(dialog, R.id.dm_fontsize, 22, 12);
            setSliderValue(dialog, R.id.dm_rowspacing, 180, 120);
            setSliderValue(dialog, R.id.dm_speed, 100, 30);
            setSliderValue(dialog, R.id.dm_density, 100, 50);
            setSliderValue(dialog, R.id.dm_maxactive, 40, 10);
            setSliderValue(dialog, R.id.dm_offset, 120, 0);
            setSliderValue(dialog, R.id.dm_maxcomments, 50000, 100);
            setSliderValue(dialog, R.id.dm_fps, 60, 30);
            suppressLive[0] = false;
            applyDanmuSettings(dialog);
        });
        wireDanmuSettingsFocus(dialog);
        SideSheet.place(dialog);
        dialog.show();
    }

    /** 设置项按界面顺序上下走。滑条左右仍调数值。 */
    private void wireDanmuSettingsFocus(android.app.Dialog dialog) {
        java.util.ArrayList<View> items = new java.util.ArrayList<>();
        addDanmuFocus(items, dialog.findViewById(R.id.dm_settings_reset));
        addDanmuFocus(items, dialog.findViewById(R.id.dm_sw));
        addDanmuSlider(items, dialog, R.id.dm_area);
        addDanmuSlider(items, dialog, R.id.dm_speed);
        addDanmuSlider(items, dialog, R.id.dm_opacity);
        addDanmuSlider(items, dialog, R.id.dm_fontsize);
        addDanmuFocus(items, dialog.findViewById(R.id.dm_matchBtn));
        addDanmuFocus(items, dialog.findViewById(R.id.dm_listBtn));
        addDanmuFocus(items, dialog.findViewById(R.id.dm_block_row));
        addDanmuFocus(items, dialog.findViewById(R.id.dm_show_scroll));
        addDanmuFocus(items, dialog.findViewById(R.id.dm_show_top));
        addDanmuFocus(items, dialog.findViewById(R.id.dm_show_bottom));
        addDanmuFocus(items, dialog.findViewById(R.id.dm_time_scale));
        addDanmuFocus(items, dialog.findViewById(R.id.dm_outline));
        addDanmuSlider(items, dialog, R.id.dm_density);
        addDanmuSlider(items, dialog, R.id.dm_maxactive);
        addDanmuSlider(items, dialog, R.id.dm_rowspacing);
        addDanmuSlider(items, dialog, R.id.dm_offset);
        addDanmuSlider(items, dialog, R.id.dm_maxcomments);
        addDanmuFocus(items, dialog.findViewById(R.id.dm_custom_fps));
        addDanmuSlider(items, dialog, R.id.dm_fps);
        TvFocus.bindChain(items);
        View content = dialog.findViewById(android.R.id.content);
        if (content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0) {
            View sheet = ((ViewGroup) content).getChildAt(0);
            if (sheet instanceof android.widget.ScrollView) {
                sheet.setFocusable(false);
                sheet.setFocusableInTouchMode(false);
            }
        }
    }

    private void addDanmuFocus(java.util.List<View> items, View view) {
        if (view != null) items.add(view);
    }

    private void addDanmuSlider(java.util.List<View> items, android.app.Dialog dialog, int id) {
        View root = dialog.findViewById(id);
        if (root == null) return;
        View bar = sliderBar(root);
        if (bar != null) {
            // 布局里每条滑条都是 dm_seekbar。焦点按 id 查找，重复 id 会全部指到第一条，上下就不动了。
            bar.setId(View.generateViewId());
            items.add(bar);
        }
    }

    private SeekBar sliderBar(View root) {
        if (!(root instanceof ViewGroup)) return null;
        View byId = root.findViewById(R.id.dm_seekbar);
        if (byId instanceof SeekBar) return (SeekBar) byId;
        return findSeekBar((ViewGroup) root);
    }

    private SeekBar findSeekBar(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof SeekBar) return (SeekBar) child;
            if (child instanceof ViewGroup) {
                SeekBar nested = findSeekBar((ViewGroup) child);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    /** 按当前控件立刻保存并作用到画面，不用再点确定。 */
    private void applyDanmuSettings(android.app.Dialog dialog) {
        SharedPreferences p = prefs;
        Switch sw = dialog.findViewById(R.id.dm_sw);
        Switch swScroll = dialog.findViewById(R.id.dm_show_scroll);
        Switch swTop = dialog.findViewById(R.id.dm_show_top);
        Switch swBottom = dialog.findViewById(R.id.dm_show_bottom);
        Switch olSw = dialog.findViewById(R.id.dm_outline);
        Switch swCustomFps = dialog.findViewById(R.id.dm_custom_fps);
        Switch swTimeScale = dialog.findViewById(R.id.dm_time_scale);
        if (sw == null || olSw == null) return;
        boolean isOn = sw.isChecked();
        boolean outlineOn = olSw.isChecked();
        int a = readSlider(dialog, R.id.dm_area, 10);
        float sp = readSlider(dialog, R.id.dm_speed, 30) / 100f;
        float op = readSlider(dialog, R.id.dm_opacity, 0) / 100f;
        float fs = readSlider(dialog, R.id.dm_fontsize, 12);
        float rs = readSlider(dialog, R.id.dm_rowspacing, 120) / 100f;
        int dn = readSlider(dialog, R.id.dm_density, 50);
        int mx = readSlider(dialog, R.id.dm_maxactive, 10);
        int of = readSlider(dialog, R.id.dm_offset, 0) - 120;
        int mc = readSlider(dialog, R.id.dm_maxcomments, 100);
        int ft = readSlider(dialog, R.id.dm_fps, 30);

        boolean scroll = swScroll != null && swScroll.isChecked();
        boolean top = swTop != null && swTop.isChecked();
        boolean bottom = swBottom != null && swBottom.isChecked();
        boolean customFps = swCustomFps != null && swCustomFps.isChecked();
        boolean timeScaleOn = swTimeScale != null && swTimeScale.isChecked();
        p.edit().putBoolean("danmu_on", isOn).putInt("danmu_area", a)
                .putFloat("danmu_speed", sp).putFloat("danmu_opacity", op)
                .putFloat("danmu_fontsize", fs).putBoolean("danmu_outline", outlineOn)
                .putInt("danmu_density", dn).putInt("danmu_maxactive", mx)
                .putInt("danmu_offset", of).putInt("danmu_maxcomments", mc)
                .putFloat("danmu_rowspacing", rs).putInt("danmu_fps", ft)
                .putBoolean("danmu_scroll", scroll)
                .putBoolean("danmu_top", top)
                .putBoolean("danmu_bottom", bottom)
                .putBoolean("danmu_custom_fps", customFps)
                .putBoolean("danmu_time_scale", timeScaleOn).apply();
        danmuView.setShowScroll(scroll);
        danmuView.setShowTop(top);
        danmuView.setShowBottom(bottom);
        if (isOn) {
                boolean wasOff = !danmuOn;
                danmuOn = true;
                danmuView.setVisibility(View.VISIBLE);
                btnDanmu.setText("弹幕");
                danmuView.setAreaPct(a);
                danmuView.setSpeedMul(sp);
                danmuView.setOpacity(op);
                danmuView.setFontSize(fs);
                danmuView.setShowOutline(outlineOn);
                danmuView.setMaxActive(mx);
                danmuView.setDensityPct(dn);
                danmuView.setRowSpacing(rs);
                danmuView.setCustomFps(customFps);
                danmuView.setTargetFps(ft);
                danmuView.setDanmuOffset(of);
                if (danmuItemsOriginal != null) publishDanmu(false);
                else {
                    danmuView.stop();
                    danmuView.start();
                }
                // 从关闭→打开时，触发一次匹配
                if (wasOff && pendingDanmuTitle != null) loadDanmu(pendingDanmuTitle, pendingDanmuGuid);
            } else {
                danmuOn = false;
                danmuView.setVisibility(View.GONE);
                btnDanmu.setText("弹幕关");
                danmuView.stop();
                danmuView.clear();
            }
    }

    private void setSliderValue(android.app.Dialog d, int id, int val, int min) {
        ViewGroup v = d.findViewById(id);
        if (v == null) return;
        SeekBar sb = sliderBar(v);
        if (sb != null) sb.setProgress(val - min);
    }

    private void setupSlider(android.app.Dialog d, int id, String label, int val, int min, int max, String unit, Runnable onChanged) {
        ViewGroup v = d.findViewById(id);
        if (v == null) return;
        TextView tv = v.findViewById(R.id.dm_label);
        SeekBar sb = sliderBar(v);
        if (tv != null) {
            String display = String.valueOf(val);
            if (unit.equals("x")) display = String.format("%.1f", val / 100f);
            else if (unit.equals("%")) display = val + "%";
            else if (unit.equals("s")) display = (val - 120) + "s";
            else if (unit.equals("fps")) display = val + "fps";
            tv.setText(label + "  " + display);
        }
        View ticks = v.findViewById(R.id.dm_ticks);
        if (ticks != null) ticks.setVisibility(View.VISIBLE);
        if (sb != null) {
            final int range = max - min;
            final int[] stops = sliderStops(min, max, unit);
            sb.setMax(range);
            sb.setProgress(val - min);
            if (ticks instanceof SeekQuarterMarks && range > 0) {
                float[] fractions = new float[stops.length];
                for (int i = 0; i < stops.length; i++) fractions[i] = stops[i] / (float) range;
                ((SeekQuarterMarks) ticks).setFractions(fractions);
            }
            if (ticks != null) sb.post(ticks::invalidate);
            final boolean[] applyingSnap = {false};
            final boolean[] tracking = {false};
            final int[] lastTick = {-1};
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    if (!applyingSnap[0] && fromUser && tracking[0]) {
                        int snapped = snapToStop(p, range, stops);
                        if (snapped != p) {
                            applyingSnap[0] = true;
                            s.setProgress(snapped);
                            applyingSnap[0] = false;
                            p = snapped;
                        }
                    }
                    int real = p + min;
                    String suffix;
                    if (unit.equals("x")) suffix = String.format("%.1f", real / 100f);
                    else if (unit.equals("%")) suffix = real + "%";
                    else if (unit.equals("s")) suffix = (real - 120) + "s";
                    else if (unit.equals("fps")) suffix = real + "fps";
                    else suffix = String.valueOf(real);
                    if (tv != null) tv.setText(label + "  " + suffix);
                    if (fromUser && isStop(p, stops)) {
                        if (lastTick[0] != p) {
                            lastTick[0] = p;
                            tickFeedback(s);
                        }
                    } else if (fromUser) {
                        lastTick[0] = -1;
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar s) {
                    tracking[0] = true;
                }

                @Override
                public void onStopTrackingTouch(SeekBar s) {
                    tracking[0] = false;
                    if (onChanged != null) onChanged.run();
                }
            });
            // 遥控器左右键步进1；靠近节点时吸上去，已在节点上再按一下则跳出吸附范围
            sb.setOnKeyListener((v2, keyCode, event) -> {
                if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                    int cur = sb.getProgress();
                    if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT || keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                        int step = (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) ? -1 : 1;
                        int next = cur + step;
                        if (isStop(cur, stops)) {
                            next = cur + step * (quarterSnapDistance(range) + 1);
                        } else {
                            int toward = snapToStop(next, range, stops);
                            if (toward != next) next = toward;
                        }
                        next = Math.max(0, Math.min(range, next));
                        if (next != cur) {
                            sb.setProgress(next);
                            if (isStop(next, stops)) {
                                lastTick[0] = next;
                                tickFeedback(sb);
                            } else {
                                lastTick[0] = -1;
                            }
                        }
                        return true;
                    }
                } else if (event.getAction() == android.view.KeyEvent.ACTION_UP
                        && (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                        || keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT)) {
                    if (onChanged != null) onChanged.run();
                    return true;
                }
                return false;
            });
        }
    }

    /** 百分比滑条按 25、50、75 这些实际数值放节点，其它滑条仍按轨道四等分。 */
    private int[] sliderStops(int min, int max, String unit) {
        int range = max - min;
        if (range <= 0) return new int[]{0};
        if ("%".equals(unit)) {
            java.util.ArrayList<Integer> list = new java.util.ArrayList<>();
            list.add(0);
            int first = ((min / 25) + 1) * 25;
            for (int value = first; value < max; value += 25) {
                if (value > min) list.add(value - min);
            }
            if (list.get(list.size() - 1) != range) list.add(range);
            int[] stops = new int[list.size()];
            for (int i = 0; i < list.size(); i++) stops[i] = list.get(i);
            return stops;
        }
        int[] stops = new int[5];
        for (int i = 0; i <= 4; i++) stops[i] = (int) Math.round(range * (i / 4.0));
        return stops;
    }

    /** 离节点很近时吸上去，否则保持原进度。 */
    private int snapToStop(int progress, int range, int[] stops) {
        if (range <= 0 || stops == null || stops.length == 0) return progress;
        int nearest = progress;
        int best = Integer.MAX_VALUE;
        for (int point : stops) {
            int dist = Math.abs(progress - point);
            if (dist < best) {
                best = dist;
                nearest = point;
            }
        }
        return best <= quarterSnapDistance(range) ? nearest : progress;
    }

    private boolean isStop(int progress, int[] stops) {
        if (stops == null) return false;
        for (int point : stops) {
            if (progress == point) return true;
        }
        return false;
    }

    private int quarterSnapDistance(int range) {
        return Math.max(1, range / 50);
    }

    private void tickFeedback(View v) {
        int effect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
                ? HapticFeedbackConstants.CLOCK_TICK
                : HapticFeedbackConstants.VIRTUAL_KEY;
        v.performHapticFeedback(effect);
    }

    private int readSlider(android.app.Dialog d, int id, int min) {
        View root = d.findViewById(id);
        SeekBar sb = sliderBar(root);
        return sb != null ? sb.getProgress() + min : min;
    }

    // ========== 弹幕搜索 ==========

    private void showDanmuSearch() {
        final android.app.Dialog dialog = new android.app.Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        dialog.setContentView(R.layout.dialog_danmu_search);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xDD1A1A1A));
        dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        // 标题上加当前剧集信息
        TextView titleView = dialog.findViewById(R.id.dm_search_title);
        if (titleView != null) {
            String epInfo = "";
            if (pendingDanmuTitle != null) {
                java.util.regex.Matcher epM = java.util.regex.Pattern.compile("[Ee](\\d+)").matcher(pendingDanmuTitle);
                if (epM.find()) epInfo = " - 第" + epM.group(1) + "集";
            }
            if (data.getItemTV() != null && !data.getItemTV().isEmpty()) {
                titleView.setText("搜索弹幕 " + data.getItemTV() + epInfo);
            } else if (data.getItemTitle() != null) {
                titleView.setText("搜索弹幕 " + data.getItemTitle() + epInfo);
            }
        }

        final EditText input = dialog.findViewById(R.id.dm_search_input);
        final Button sBtn = dialog.findViewById(R.id.dm_search_btn);
        Button qrBtn = dialog.findViewById(R.id.dm_search_qr);
        if (qrBtn != null && QrInput.isTelevision(activity)) {
            qrBtn.setVisibility(View.VISIBLE);
            qrBtn.setOnClickListener(v -> QrInput.show(activity, input, "搜索弹幕"));
        }
        final LinearLayout results = dialog.findViewById(R.id.dm_search_results);
        final Button cancelBtn = dialog.findViewById(R.id.dm_search_cancel);
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        String autoFill = data.getItemTV() != null && !data.getItemTV().isEmpty() ? data.getItemTV() : (data.getItemTitle() != null ? data.getItemTitle() : "");
        input.setText(autoFill);
        if (!autoFill.isEmpty()) input.setSelection(autoFill.length());

        SideSheet.place(dialog);
        dialog.show();

        sBtn.setOnClickListener(v -> {
            final String kw = input.getText().toString().trim();
            if (kw.isEmpty()) {
                AppToast.show(activity, "请输入番剧名");
                return;
            }
            results.removeAllViews();
            sBtn.setEnabled(false);
            sBtn.setText("搜索中...");
            sBtn.setTextColor(0xFF808080);
            Log.d(TAG, "搜索: " + kw);
            TextView ld = new TextView(activity);
            ld.setText("正在搜索  " + kw + "...");
            ld.setTextColor(0xFF808080);
            ld.setPadding(0, 12, 0, 10);
            ld.setTextSize(14);
            results.addView(ld);
            new Thread(() -> {
                try {
                    String enc = URLEncoder.encode(kw, "UTF-8");
                    URL u = new URL(danmuUrl + "/api/v2/search/anime?keyword=" + enc);
                    HttpURLConnection c = (HttpURLConnection) u.openConnection();
                    c.connect();
                    java.io.BufferedReader r = new java.io.BufferedReader(
                            new java.io.InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String l;
                    while ((l = r.readLine()) != null) sb.append(l);
                    r.close();
                    String raw = sb.toString();
                    JSONArray arr = null;
                    if (raw.startsWith("{")) {
                        JSONObject obj = new JSONObject(raw);
                        if (obj.has("data")) arr = obj.getJSONArray("data");
                        else if (obj.has("animes")) arr = obj.getJSONArray("animes");
                    }
                    if (arr == null) arr = new JSONArray(raw.trim());
                    final JSONArray finalArr = arr;
                    activity.runOnUiThread(() -> {
                        results.removeAllViews();
                        sBtn.setEnabled(true);
                        sBtn.setText("搜索");
                        if (finalArr.length() == 0) {
                            sBtn.setEnabled(true);
                            sBtn.setText("搜索");
                            sBtn.setTextColor(0xFFFFFFFF);
                            TextView e = new TextView(activity);
                            e.setText("未找到匹配结果");
                            e.setTextColor(0xFF808080);
                            e.setPadding(0, 20, 0, 10);
                            results.addView(e);
                            return;
                        }
                        // 当前剧集信息，拼接到搜索结果后面
                        for (int i = 0; i < Math.min(finalArr.length(), 20); i++) {
                            JSONObject o = finalArr.optJSONObject(i);
                            if (o == null) continue;
                            int aid = o.optInt("animeId", o.optInt("id", 0));
                            String t = o.optString("animeTitle", "");
                            if (t.isEmpty()) t = o.optString("title", "");
                            if (t.isEmpty()) t = o.optString("name", "?");
                            int epCount = o.optInt("episodeCount", 0);
                            String labelStr = epCount > 0 ? t + "  (" + epCount + "集)" : t;
                            Button b = new Button(activity);
                            b.setBackgroundResource(R.drawable.bg_search_item);
                            b.setText(labelStr);
                            b.setTextColor(0xFFEEEEEE);
                            b.setPadding(16, 14, 16, 14);
                            b.setAllCaps(false);
                            b.setTextSize(14);
                            b.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
                            b.setLayoutParams(new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                            ((LinearLayout.LayoutParams) b.getLayoutParams()).setMargins(0, 0, 0, 6);
                            final String animeName = t;
                            b.setOnClickListener(btn -> {
                                dialog.dismiss();
                                loadDanmuById(aid, animeName);
                            });
                            results.addView(b);
                        }
                    });
                } catch (Exception e) {
                    activity.runOnUiThread(() -> {
                        results.removeAllViews();
                        sBtn.setEnabled(true);
                        sBtn.setText("搜索");
                        TextView er = new TextView(activity);
                        er.setText("搜索失败: " + e.getMessage());
                        er.setTextColor(0xFFFF6B6B);
                        er.setPadding(0, 20, 0, 10);
                        results.addView(er);
                    });
                }
            }).start();
        });
    }

    /** 电影按这一部记，剧集整部共用，和倍速记忆用同一套键。 */
    private String blockScopeKey() {
        String tv = data.getItemTV();
        String parent = data.getParentGuid();
        String guid = data.getItemGuid();
        if (tv != null && !tv.isEmpty() && parent != null && !parent.isEmpty()) return "tv:" + tv;
        if (parent != null && !parent.isEmpty()) return "p:" + parent;
        if (guid != null && !guid.isEmpty()) return "i:" + guid;
        return "unknown";
    }

    private String blockPrefKey() {
        return "danmu_block_words:" + blockScopeKey();
    }

    private String blockScopeName() {
        String tv = data.getItemTV();
        if (tv != null && !tv.isEmpty()) return tv;
        String title = data.getItemTitle();
        if (title != null && !title.isEmpty()) return title;
        return "当前影片";
    }

    private boolean blockScopeIsSeries() {
        String parent = data.getParentGuid();
        return parent != null && !parent.isEmpty();
    }

    private java.util.List<String> readBlockWords() {
        String raw = prefs.getString(blockPrefKey(), "");
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split("[,\\n，]")) {
            String word = part.trim();
            if (word.isEmpty() || hasBlockWord(out, word)) continue;
            out.add(word);
        }
        return out;
    }

    private boolean hasBlockWord(java.util.List<String> words, String word) {
        for (String existing : words) {
            if (existing.equalsIgnoreCase(word)) return true;
        }
        return false;
    }

    private void writeBlockWords(java.util.List<String> words) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < words.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(words.get(i));
        }
        prefs.edit().putString(blockPrefKey(), sb.toString()).apply();
    }

    private boolean textBlocked(String text, java.util.List<String> words) {
        if (text == null || text.isEmpty() || words.isEmpty()) return false;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        for (String word : words) {
            if (word.isEmpty()) continue;
            if (lower.contains(word.toLowerCase(java.util.Locale.ROOT))) return true;
        }
        return false;
    }

    private DanmuView.DanmuComment copyComment(DanmuView.DanmuComment src) {
        DanmuView.DanmuComment copy = new DanmuView.DanmuComment();
        copy.text = src.text;
        copy.time = src.time;
        copy.color = src.color;
        copy.type = src.type;
        copy.fontSize = src.fontSize;
        return copy;
    }

    /** 用原始弹幕套上屏蔽词、时间缩放和偏移，再按当前进度重画。返回被屏蔽的条数。 */
    private int publishDanmu(boolean announceScale) {
        if (danmuView == null || danmuItemsOriginal == null) return 0;
        java.util.List<String> words = readBlockWords();
        java.util.ArrayList<DanmuView.DanmuComment> next = new java.util.ArrayList<>();
        int blocked = 0;
        for (DanmuView.DanmuComment src : danmuItemsOriginal) {
            if (textBlocked(src.text, words)) {
                blocked++;
                continue;
            }
            next.add(copyComment(src));
        }
        if (prefs.getBoolean("danmu_time_scale", false) && !next.isEmpty()) {
            long videoDur = 0;
            Player player = data.getPlayer();
            if (player != null && player.getDuration() > 0) videoDur = player.getDuration() / 1000;
            else if (data.getItemDuration() > 0) videoDur = data.getItemDuration();
            float maxDanmuTime = 0;
            for (DanmuView.DanmuComment src : danmuItemsOriginal) {
                if (src.time > maxDanmuTime) maxDanmuTime = src.time;
            }
            if (videoDur > 0 && maxDanmuTime > 0) {
                float ratio = (float) videoDur / maxDanmuTime;
                for (DanmuView.DanmuComment dc : next) dc.time *= ratio;
                Log.d(TAG, "[弹幕] 时间匹配 " + maxDanmuTime + "s → " + videoDur + "s ratio=" + String.format("%.3f", ratio));
                if (announceScale && (ratio < 0.95f || ratio > 1.05f)) {
                    float diffPct = Math.abs((1f - ratio) * 100f);
                    String direction = ratio < 1f ? "弹幕偏长" : "弹幕偏短";
                    showDanmuStatus(direction
                            + " 弹幕=" + (int) maxDanmuTime + "s"
                            + " 视频=" + (int) videoDur + "s"
                            + " 差距=" + String.format("%.1f", diffPct) + "%");
                }
            }
        }
        int offsetSec = prefs.getInt("danmu_offset", 0);
        if (offsetSec != 0) {
            for (DanmuView.DanmuComment dc : next) dc.time += offsetSec;
        }
        java.util.Collections.sort(next, (a, b) -> Float.compare(a.time, b.time));
        danmuItems = next;
        long position = 0;
        Player player = data.getPlayer();
        if (player != null) position = player.getCurrentPosition();
        danmuView.stop();
        danmuView.loadDanmu(next);
        danmuView.seekToTime(position);
        if (danmuOn) danmuView.start();
        return blocked;
    }

    private void refreshBlockCount(android.app.Dialog settings) {
        if (settings == null) return;
        TextView count = settings.findViewById(R.id.dm_block_count);
        if (count != null) count.setText(readBlockWords().size() + "个");
    }

    private void showBlockWords(android.app.Dialog settings) {
        final android.app.Dialog dialog = new android.app.Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        dialog.setContentView(R.layout.dialog_danmu_block);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xDD1A1A1A));
            int screenH = activity.getResources().getDisplayMetrics().heightPixels;
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (int) (screenH * 0.9f));
        }
        TextView title = dialog.findViewById(R.id.dm_block_title);
        TextView scope = dialog.findViewById(R.id.dm_block_scope);
        final EditText input = dialog.findViewById(R.id.dm_block_input);
        Button add = dialog.findViewById(R.id.dm_block_add);
        Button clear = dialog.findViewById(R.id.dm_block_clear);
        final LinearLayout list = dialog.findViewById(R.id.dm_block_list);
        if (list != null && list.getParent() instanceof View) {
            View scroller = (View) list.getParent();
            scroller.setFocusable(false);
            scroller.setFocusableInTouchMode(false);
        }
        if (title != null) title.setText("屏蔽词 · " + blockScopeName());
        if (scope != null) {
            scope.setText(blockScopeIsSeries() ? "整部剧共用，换集仍然有效" : "只对这一部影片生效");
        }
        final java.util.List<String> words = new java.util.ArrayList<>(readBlockWords());
        final Runnable render = new Runnable() {
            @Override
            public void run() {
                if (list == null) return;
                list.removeAllViews();
                java.util.ArrayList<View> focusables = new java.util.ArrayList<>();
                if (input != null) focusables.add(input);
                if (add != null) focusables.add(add);
                if (clear != null) focusables.add(clear);
                if (words.isEmpty()) {
                    TextView empty = new TextView(activity);
                    empty.setText("还没有屏蔽词");
                    empty.setTextColor(0xFF888888);
                    empty.setTextSize(13);
                    empty.setGravity(android.view.Gravity.CENTER);
                    empty.setPadding(0, dpBlock(8), 0, 0);
                    empty.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    list.addView(empty);
                }
                for (int i = 0; i < words.size(); i++) {
                    final String word = words.get(i);
                    android.widget.FrameLayout row = new android.widget.FrameLayout(activity);
                    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rowLp.topMargin = dpBlock(6);
                    row.setLayoutParams(rowLp);

                    TextView label = new TextView(activity);
                    android.widget.FrameLayout.LayoutParams labelLp = new android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    labelLp.gravity = android.view.Gravity.CENTER;
                    label.setLayoutParams(labelLp);
                    label.setText(word);
                    label.setTextColor(0xFFEEEEEE);
                    label.setTextSize(13);
                    label.setGravity(android.view.Gravity.CENTER);
                    label.setSingleLine(true);
                    label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    label.setPadding(dpBlock(72), dpBlock(8), dpBlock(72), dpBlock(8));
                    row.addView(label);

                    TextView remove = new TextView(activity);
                    android.widget.FrameLayout.LayoutParams removeLp = new android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    removeLp.gravity = android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL;
                    remove.setLayoutParams(removeLp);
                    remove.setText("删除");
                    remove.setTextColor(0xFFFFFFFF);
                    remove.setTextSize(13);
                    remove.setGravity(android.view.Gravity.CENTER);
                    remove.setBackgroundResource(R.drawable.bg_chip);
                    remove.setFocusable(true);
                    remove.setClickable(true);
                    remove.setPadding(dpBlock(14), dpBlock(8), dpBlock(14), dpBlock(8));
                    remove.setOnClickListener(v -> {
                        words.remove(word);
                        writeBlockWords(words);
                        int blocked = danmuOn ? publishDanmu(false) : 0;
                        refreshBlockCount(settings);
                        if (danmuOn && danmuItemsOriginal != null) {
                            showDanmuStatus("屏蔽词已更新，屏蔽" + blocked + "条");
                        }
                        run();
                        if (add != null) add.requestFocus();
                    });
                    row.addView(remove);
                    list.addView(row);
                    focusables.add(remove);
                }
                TvFocus.bindChain(focusables);
            }
        };
        if (add != null) {
            add.setOnClickListener(v -> {
                String raw = input == null ? "" : input.getText().toString();
                int before = words.size();
                for (String part : raw.split("[,\\n，]")) {
                    String word = part.trim();
                    if (word.isEmpty() || hasBlockWord(words, word)) continue;
                    words.add(word);
                }
                if (words.size() == before) return;
                if (input != null) input.setText("");
                writeBlockWords(words);
                int blocked = danmuOn ? publishDanmu(false) : 0;
                refreshBlockCount(settings);
                if (danmuOn && danmuItemsOriginal != null) {
                    showDanmuStatus("屏蔽词已更新，屏蔽" + blocked + "条");
                }
                render.run();
                add.requestFocus();
            });
        }
        if (clear != null) {
            clear.setOnClickListener(v -> {
                if (words.isEmpty()) return;
                words.clear();
                writeBlockWords(words);
                if (danmuOn) publishDanmu(false);
                refreshBlockCount(settings);
                if (danmuOn && danmuItemsOriginal != null) showDanmuStatus("已清空这部片子的屏蔽词");
                render.run();
                clear.requestFocus();
            });
        }
        render.run();
        SideSheet.place(dialog);
        dialog.show();
        if (input != null) input.requestFocus();
    }

    private int dpBlock(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }

    private void showDanmuList() {
        final android.app.Dialog dialog = new android.app.Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        dialog.setContentView(R.layout.dialog_danmu_list);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xDD1A1A1A));
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        int dialogH = (int) (screenH * 0.9f);
        dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, dialogH);

        TextView titleView = dialog.findViewById(R.id.dm_list_title);
        ListView listView = dialog.findViewById(R.id.dm_list_view);
        Button closeBtn = dialog.findViewById(R.id.dm_list_close);
        View scrollbarBg = dialog.findViewById(R.id.dm_scrollbar_bg);
        View scrollbarThumb = dialog.findViewById(R.id.dm_scrollbar_thumb);

        if (danmuItems == null || danmuItems.isEmpty()) {
            titleView.setText("弹幕列表 (0条)");
            listView.setAdapter(null);
            if (scrollbarBg != null) scrollbarBg.setVisibility(View.GONE);
            if (scrollbarThumb != null) scrollbarThumb.setVisibility(View.GONE);
        } else {
            titleView.setText("弹幕列表 (" + danmuItems.size() + "条)");
            final int count = danmuItems.size();
            final String[] times = new String[count];
            final String[] types = new String[count];
            final String[] texts = new String[count];
            for (int i = 0; i < count; i++) {
                DanmuView.DanmuComment c = danmuItems.get(i);
                int sec = (int) c.time;
                int min = sec / 60;
                sec = sec % 60;
                times[i] = String.format("%d:%02d", min, sec);
                if (c.type == 5) types[i] = "顶部";
                else if (c.type == 4) types[i] = "底部";
                else types[i] = "滚动";
                texts[i] = c.text;
            }
            BaseAdapter adapter = new BaseAdapter() {
                @Override public int getCount() { return count; }
                @Override public Object getItem(int pos) { return texts[pos]; }
                @Override public long getItemId(int pos) { return pos; }
                @Override
                public View getView(int pos, View cv, ViewGroup parent) {
                    if (cv == null) cv = android.view.LayoutInflater.from(activity).inflate(R.layout.item_danmu_list, parent, false);
                    ((TextView) cv.findViewById(R.id.dm_time)).setText(times[pos]);
                    ((TextView) cv.findViewById(R.id.dm_type)).setText(types[pos]);
                    ((TextView) cv.findViewById(R.id.dm_text)).setText(texts[pos]);
                    return cv;
                }
            };
            listView.setAdapter(adapter);

            // ── 可拖拽滚动条 ──
            if (scrollbarThumb != null && scrollbarBg != null) {
                final boolean[] dragging = {false};
                final float[] dragStartY = {0};
                final int[] scrollStartPos = {0};

                Runnable updateThumb = () -> {
                    int listH = listView.getHeight();
                    int totalH = listView.getCount() * (listView.getChildCount() > 0 ? listView.getChildAt(0).getHeight() : 60);
                    if (totalH <= listH) {
                        scrollbarThumb.setVisibility(View.GONE);
                        return;
                    }
                    scrollbarThumb.setVisibility(View.VISIBLE);
                    int thumbH = scrollbarThumb.getHeight();
                    int bgH = scrollbarBg.getHeight();
                    int firstPos = listView.getFirstVisiblePosition();
                    int lastPos = listView.getLastVisiblePosition();
                    int visibleCount = lastPos - firstPos + 1;
                    float ratio = (float) firstPos / Math.max(1, count - visibleCount);
                    int thumbTop = (int) (ratio * (bgH - thumbH));
                    android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) scrollbarThumb.getLayoutParams();
                    lp.topMargin = thumbTop;
                    scrollbarThumb.setLayoutParams(lp);
                };

                listView.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
                    @Override public void onScrollStateChanged(android.widget.AbsListView v, int scrollState) {}
                    @Override public void onScroll(android.widget.AbsListView v, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                        updateThumb.run();
                    }
                });
                listView.post(updateThumb);

                scrollbarThumb.setOnTouchListener((v, event) -> {
                    int bgH = scrollbarBg.getHeight();
                    int thumbH = scrollbarThumb.getHeight();
                    switch (event.getAction()) {
                        case android.view.MotionEvent.ACTION_DOWN:
                            dragging[0] = true;
                            dragStartY[0] = event.getRawY();
                            scrollStartPos[0] = listView.getFirstVisiblePosition();
                            return true;
                        case android.view.MotionEvent.ACTION_MOVE:
                            if (dragging[0]) {
                                float dy = event.getRawY() - dragStartY[0];
                                int maxScroll = count - Math.max(1, listView.getHeight() / (listView.getChildCount() > 0 ? listView.getChildAt(0).getHeight() : 60));
                                float ratio = dy / Math.max(1, bgH - thumbH);
                                int newPos = scrollStartPos[0] + (int) (ratio * maxScroll);
                                newPos = Math.max(0, Math.min(count - 1, newPos));
                                listView.setSelection(newPos);
                                return true;
                            }
                            break;
                        case android.view.MotionEvent.ACTION_UP:
                        case android.view.MotionEvent.ACTION_CANCEL:
                            dragging[0] = false;
                            return true;
                    }
                    return false;
                });
            }

            // ── 遥控器按键滚动 ──
            listView.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                    int itemH = listView.getChildAt(0) != null ? listView.getChildAt(0).getHeight() : 60;
                    int pageItems = Math.max(1, listView.getHeight() / itemH);
                    switch (keyCode) {
                        case android.view.KeyEvent.KEYCODE_DPAD_UP:
                            listView.smoothScrollBy(-itemH * 2, 150);
                            return true;
                        case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                            listView.smoothScrollBy(itemH * 2, 150);
                            return true;
                        case android.view.KeyEvent.KEYCODE_PAGE_UP:
                        case android.view.KeyEvent.KEYCODE_MEDIA_REWIND:
                            listView.smoothScrollBy(-itemH * pageItems, 200);
                            return true;
                        case android.view.KeyEvent.KEYCODE_PAGE_DOWN:
                        case android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                            listView.smoothScrollBy(itemH * pageItems, 200);
                            return true;
                        case android.view.KeyEvent.KEYCODE_MENU:
                        case android.view.KeyEvent.KEYCODE_BUTTON_SELECT:
                            listView.smoothScrollToPosition(0);
                            return true;
                    }
                }
                return false;
            });
        }

        closeBtn.setOnClickListener(v -> dialog.dismiss());
        SideSheet.place(dialog);
        dialog.show();
    }

    // ========== 弹幕加载 ==========

    private void loadDanmuById(int animeId) {
        loadDanmuById(animeId, null);
    }

    private void loadDanmuById(int animeId, String animeName) {
        showDanmuStatus("弹幕: 正在加载...");
        new Thread(() -> {
            try {
                URL u = new URL(danmuUrl + "/api/v2/bangumi/" + animeId);
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.connect();
                java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(c.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String l;
                while ((l = r.readLine()) != null) sb.append(l);
                r.close();
                JSONObject j = new JSONObject(sb.toString());
                JSONArray eps = null;
                if (j.has("bangumi") && j.getJSONObject("bangumi").has("episodes"))
                    eps = j.getJSONObject("bangumi").getJSONArray("episodes");
                else if (j.has("episodes")) eps = j.getJSONArray("episodes");
                else if (j.has("data") && j.getJSONObject("data").has("episodes"))
                    eps = j.getJSONObject("data").getJSONArray("episodes");
                if (eps == null || eps.length() == 0) {
                    showDanmuStatus("弹幕: 无剧集");
                    return;
                }

                final int epCount = eps.length();
                final String[] epLabels = new String[epCount];
                final int[] epIds = new int[epCount];
                for (int i = 0; i < epCount; i++) {
                    JSONObject epo = eps.getJSONObject(i);
                    int epNum = epo.optInt("episodeNumber", epo.optInt("ep", i + 1));
                    epIds[i] = epo.optInt("episodeId", epo.optInt("id", 0));
                    String epTitle = epo.optString("episodeTitle", "");
                    epLabels[i] = !epTitle.isEmpty() ? epTitle : "第" + epNum + "集";
                }

                activity.runOnUiThread(() -> {
                    final android.app.Dialog dialog = new android.app.Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
                    dialog.setContentView(R.layout.dialog_danmu_search);
                    dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xDD1A1A1A));

                    // 改标题（加上剧集信息）
                    TextView titleView2 = dialog.findViewById(R.id.dm_search_title);
                    if (titleView2 != null) {
                        String epInfo2 = "";
                        if (pendingDanmuTitle != null) {
                            java.util.regex.Matcher epM2 = java.util.regex.Pattern.compile("[Ee](\\d+)").matcher(pendingDanmuTitle);
                            if (epM2.find()) epInfo2 = " - 第" + epM2.group(1) + "集";
                        }
                        String name2 = data.getItemTV() != null ? data.getItemTV() : data.getItemTitle();
                        titleView2.setText("选择剧集 - " + (name2 != null ? name2 : "") + epInfo2);
                    }

                    // 隐藏搜索栏
                    ((View) dialog.findViewById(R.id.dm_search_input).getParent()).setVisibility(View.GONE);

                    // 限制弹窗高度，避免底部按钮被裁切
                    dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                            (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.9f));

                    // 填充剧集列表
                    LinearLayout results2 = dialog.findViewById(R.id.dm_search_results);
                    results2.removeAllViews();

                    for (int ei = 0; ei < epCount; ei++) {
                        int epIndex = ei;
                        Button b = new Button(activity);
                        b.setBackgroundResource(R.drawable.bg_search_item);
                        b.setText(epLabels[ei]);
                        b.setTextColor(0xFFEEEEEE);
                        b.setPadding(16, 14, 16, 14);
                        b.setAllCaps(false);
                        b.setTextSize(14);
                        b.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
                        b.setSingleLine(true);
                        b.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
                        b.setMarqueeRepeatLimit(-1);
                        b.setFocusable(true);
                        b.setSelected(true);
                        b.setLayoutParams(new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        ((LinearLayout.LayoutParams) b.getLayoutParams()).setMargins(0, 0, 0, 6);
                        b.setOnClickListener(v -> {
                            if (epIndex < epCount && epIds[epIndex] > 0) {
                                if (animeId > 0 && animeName != null && data.getItemTV() != null && !data.getItemTV().isEmpty()) {
                                    try {
                                        String cacheJson = prefs.getString("danmu_match_cache", "{}");
                                        JSONObject cache = new JSONObject(cacheJson);
                                        cache.put(data.getItemTV(), animeId + "|" + animeName);
                                        prefs.edit().putString("danmu_match_cache", cache.toString()).apply();
                                    } catch (Exception ignored) {}
                                }
                                dialog.dismiss();
                                loadDanmuByEp(epIds[epIndex], animeName != null ? animeName + " " + epLabels[epIndex] : null);
                            } else {
                                showDanmuStatus("弹幕: 无效剧集ID");
                            }
                        });
                        results2.addView(b);
                    }

                    // 取消 → 返回搜索界面
                    Button cancelBtn2 = dialog.findViewById(R.id.dm_search_cancel);
                    cancelBtn2.setText("返回搜索");
                    cancelBtn2.setOnClickListener(v -> {
                        dialog.dismiss();
                        showDanmuSearch();
                    });

                    SideSheet.place(dialog);
        dialog.show();
                });
            } catch (Exception e) {
                showDanmuStatus("弹幕失败: " + e.getMessage());
            }
        }).start();
    }

    private void loadDanmuByEp(int epId) {
        loadDanmuByEp(epId, null);
    }

    private void loadDanmuByEp(int epId, String epName) {
        updateDanmuMatchDisplay(epName);
        showDanmuStatus(epName != null ? "弹幕: " + epName + " 获取数据..." : "弹幕: 获取数据...");
        new Thread(() -> {
            try {
                URL u = new URL(danmuUrl + "/api/v2/comment/" + epId + "?format=json");
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.connect();
                java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(c.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String l;
                while ((l = r.readLine()) != null) sb.append(l);
                r.close();
                String raw = sb.toString();
                JSONArray arr;
                if (raw.trim().startsWith("{")) {
                    JSONObject jo = new JSONObject(raw);
                    if (jo.has("comments")) arr = jo.getJSONArray("comments");
                    else if (jo.has("data")) arr = jo.getJSONArray("data");
                    else arr = new JSONArray();
                } else {
                    arr = new JSONArray(raw);
                }
                int maxCom = prefs.getInt("danmu_maxcomments", 50000);
                int total = arr.length();
                float keepRate = total > maxCom ? (float) maxCom / total : 1f;
                final List<DanmuView.DanmuComment> list = new java.util.ArrayList<>(Math.min(total, maxCom));
                for (int i = 0; i < total; i++) {
                    // 超过上限时按比例稀疏，保留均匀分布
                    if (keepRate < 1f && Math.random() >= keepRate) continue;

                    JSONObject o = arr.getJSONObject(i);
                    DanmuView.DanmuComment dc = new DanmuView.DanmuComment();
                    dc.text = o.optString("m", "");

                    String pVal = o.optString("p", "0");
                    if (pVal.contains(",")) {
                        String[] parts = pVal.split(",");
                        try {
                            dc.time = Float.parseFloat(parts[0].trim());
                        } catch (Exception e2) {
                            dc.time = 0;
                        }
                        // 解析弹幕模式：1=滚动 4=底部 5=顶部
                        if (parts.length >= 2) {
                            try {
                                dc.type = Integer.parseInt(parts[1].trim());
                            } catch (Exception e2) {
                                dc.type = 1;
                            }
                        }
                        if (parts.length >= 4) {
                            try {
                                dc.color = 0xFF000000 | (int) Long.parseLong(parts[2].trim());
                            } catch (Exception e2) {
                                dc.color = 0xFFFFFFFF;
                            }
                        } else {
                            dc.color = 0xFFFFFFFF;
                        }
                    } else {
                        try {
                            dc.time = Float.parseFloat(pVal);
                        } catch (Exception e2) {
                            dc.time = 0;
                        }
                        dc.type = 1;
                        dc.color = 0xFF000000 | o.optInt("c", 0xFFFFFF);
                    }

                    // 打印前 10 条弹幕的颜色和模式，方便调试
                    if (i < 10) Log.d(TAG, "[弹幕#" + i + "] \"" + dc.text
                            + "\" color=0x" + String.format("%08X", dc.color)
                            + " mode=" + dc.type + " raw=" + pVal);

                    list.add(dc);
                }

                java.util.Collections.sort(list, (a, b) -> Float.compare(a.time, b.time));

                final int loaded = list.size();
                activity.runOnUiThread(() -> {
                    java.util.ArrayList<DanmuView.DanmuComment> original = new java.util.ArrayList<>(list.size());
                    for (DanmuView.DanmuComment src : list) original.add(copyComment(src));
                    danmuItemsOriginal = original;
                    int blocked = publishDanmu(true);
                    String msg = (epName != null ? epName + " " : "") + "弹幕加载完成·共" + total + "条";
                    if (loaded < total) msg += "（显示前" + loaded + "条）";
                    if (blocked > 0) msg += "，屏蔽" + blocked + "条";
                    showDanmuStatus(msg);
                });
            } catch (Exception e) {
                showDanmuStatus("弹幕失败: " + e.getMessage());
            }
        }).start();
    }

    // ========== 自动匹配 ==========

    /** 片名里的引号不能把 match 请求弄断。普通片名转义后和原文一致。 */
    private static String jsonEscape(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '"') out.append('\\').append(c);
            else if (c == '\n') out.append("\\n");
            else if (c == '\r') out.append("\\r");
            else if (c == '\t') out.append("\\t");
            else out.append(c);
        }
        return out.toString();
    }

    private void startAutoMatch(String title, int targetEp) {
        showDanmuStatus("弹幕: 正在匹配 \"" + title + "\"...");
        new Thread(() -> {
            try {
                int episodeId = 0;
                String matchedName = title;
                Log.d(TAG, "目标集数: " + targetEp + " 来自: " + title);

                // match 返回的番剧信息
                int matchAnimeId = 0;
                String matchAnimeTitle = "";
                try {
                    URL url = new URL(danmuUrl + "/api/v2/match");
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setRequestProperty("Content-Type", "application/json");
                    conn.setDoOutput(true);
                    String body = "{\"fileName\":\"" + jsonEscape(title) + "\"}";
                    conn.getOutputStream().write(body.getBytes("UTF-8"));
                    conn.connect();
                    if (conn.getResponseCode() == 200) {
                        java.io.BufferedReader br = new java.io.BufferedReader(
                                new java.io.InputStreamReader(conn.getInputStream(), "UTF-8"));
                        StringBuilder resp = new StringBuilder();
                        String l;
                        while ((l = br.readLine()) != null) resp.append(l);
                        br.close();
                        JSONObject j = new JSONObject(resp.toString());
                        Log.d(TAG, "match resp: " + resp.toString().substring(0, Math.min(200, resp.length())));
                        JSONArray matches = j.optJSONArray("matches");
                        if (matches != null && matches.length() > 0) {
                            JSONObject firstMatch = matches.getJSONObject(0);
                            episodeId = firstMatch.optInt("episodeId", 0);
                            matchAnimeId = firstMatch.optInt("animeId", 0);
                            matchAnimeTitle = firstMatch.optString("animeTitle", "");
                            String matchEp = firstMatch.optString("episodeTitle", "");
                            if (!matchAnimeTitle.isEmpty())
                                matchedName = matchAnimeTitle + (matchEp.isEmpty() ? "" : " " + matchEp);
                            updateDanmuMatchDisplay(matchedName);
                            // 验证集数是否匹配
                            int matchedEpNum = 0;
                            java.util.regex.Matcher mEp = Pattern.compile("[第](\\d+)[集]").matcher(matchEp);
                            if (mEp.find()) matchedEpNum = Integer.parseInt(mEp.group(1));
                            Log.d(TAG, "match ok: epId=" + episodeId + " matchedEp=" + matchedEpNum
                                    + " targetEp=" + targetEp + " name=" + matchedName);
                            if (targetEp > 0 && matchedEpNum > 0 && matchedEpNum != targetEp) {
                                showDanmuStatus("弹幕: match 匹配到第" + matchedEpNum + "集，需要第" + targetEp + "集，丢弃");
                                episodeId = -1;
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
                // match 失败时重试一次
                if (episodeId <= 0 && matchAnimeId == 0) {
                    Log.d(TAG, "match retry...");
                    try {
                        URL url = new URL(danmuUrl + "/api/v2/match");
                        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                        conn.setRequestMethod("POST");
                        conn.setRequestProperty("Content-Type", "application/json");
                        conn.setDoOutput(true);
                        String body = "{\"fileName\":\"" + jsonEscape(title) + "\"}";
                        conn.getOutputStream().write(body.getBytes("UTF-8"));
                        conn.connect();
                        if (conn.getResponseCode() == 200) {
                            java.io.BufferedReader br = new java.io.BufferedReader(
                                    new java.io.InputStreamReader(conn.getInputStream(), "UTF-8"));
                            StringBuilder resp = new StringBuilder();
                            String l;
                            while ((l = br.readLine()) != null) resp.append(l);
                            br.close();
                            JSONObject j = new JSONObject(resp.toString());
                            JSONArray matches = j.optJSONArray("matches");
                            if (matches != null && matches.length() > 0) {
                                JSONObject firstMatch = matches.getJSONObject(0);
                                episodeId = firstMatch.optInt("episodeId", 0);
                                matchAnimeId = firstMatch.optInt("animeId", 0);
                                matchAnimeTitle = firstMatch.optString("animeTitle", "");
                                if (episodeId > 0) {
                                    String matchEp = firstMatch.optString("episodeTitle", "");
                                    int matchedEpNum = 0;
                                    java.util.regex.Matcher mEp = Pattern.compile("[第](\\d+)[集]").matcher(matchEp);
                                    if (mEp.find()) matchedEpNum = Integer.parseInt(mEp.group(1));
                                    if (targetEp > 0 && matchedEpNum > 0 && matchedEpNum != targetEp) {
                                        showDanmuStatus("弹幕: 重试 match 匹配到第" + matchedEpNum + "集，需要第" + targetEp + "集，丢弃");
                                        episodeId = -1;
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
                if (episodeId <= 0) {
                    // 优先用 match 返回的番剧名/ID 搜索
                    String searchKw = matchAnimeTitle.isEmpty() ? title : matchAnimeTitle;
                    Log.d(TAG, "match failed, searching: " + searchKw + " (animeId=" + matchAnimeId + ")");
                    showDanmuStatus("弹幕: 搜索 \"" + searchKw + "\"...");
                    try {
                        // 如果有 animeId 直接取剧集列表
                        if (matchAnimeId > 0) {
                            URL bu = new URL(danmuUrl + "/api/v2/bangumi/" + matchAnimeId);
                            HttpURLConnection bc = (HttpURLConnection) bu.openConnection();
                            bc.connect();
                            java.io.BufferedReader br2 = new java.io.BufferedReader(
                                    new java.io.InputStreamReader(bc.getInputStream(), "UTF-8"));
                            StringBuilder bp = new StringBuilder();
                            String l3;
                            while ((l3 = br2.readLine()) != null) bp.append(l3);
                            br2.close();
                            JSONObject bj = new JSONObject(bp.toString());
                            JSONArray eps = null;
                            if (bj.has("bangumi") && bj.getJSONObject("bangumi").has("episodes"))
                                eps = bj.getJSONObject("bangumi").getJSONArray("episodes");
                            else if (bj.has("episodes")) eps = bj.getJSONArray("episodes");
                            else if (bj.has("data") && bj.getJSONObject("data").has("episodes"))
                                eps = bj.getJSONObject("data").getJSONArray("episodes");
                            if (eps != null && eps.length() > 0) {
                                if (targetEp > 0) {
                                    showDanmuStatus("弹幕: 从剧集列表中找第" + targetEp + "集...");
                                    for (int ei = 0; ei < eps.length(); ei++) {
                                        JSONObject epo = eps.getJSONObject(ei);
                                        if (epo.optInt("episodeNumber", 0) == targetEp) {
                                            episodeId = epo.optInt("episodeId", 0);
                                            matchedName = matchAnimeTitle + " 第" + targetEp + "集";
                                            updateDanmuMatchDisplay(matchedName);
                                            Log.d(TAG, "direct bangumi match: targetEp=" + targetEp + " episodeId=" + episodeId);
                                            break;
                                        }
                                    }
                                }
                                if (episodeId <= 0)
                                    episodeId = eps.getJSONObject(0).optInt("episodeId", 0);
                            }
                        }
                        if (episodeId <= 0) {
                            String enc = URLEncoder.encode(searchKw, "UTF-8");
                            URL su = new URL(danmuUrl + "/api/v2/search/anime?keyword=" + enc);
                            HttpURLConnection sc = (HttpURLConnection) su.openConnection();
                            sc.connect();
                            java.io.BufferedReader sr = new java.io.BufferedReader(
                                    new java.io.InputStreamReader(sc.getInputStream(), "UTF-8"));
                            StringBuilder srp = new StringBuilder();
                            String l2;
                            while ((l2 = sr.readLine()) != null) srp.append(l2);
                            sr.close();
                            String raw = srp.toString().trim();
                            Log.d(TAG, "search resp: " + raw.substring(0, Math.min(200, raw.length())));
                            JSONArray animes;
                            if (raw.startsWith("[")) animes = new JSONArray(raw);
                            else {
                                JSONObject jo = new JSONObject(raw);
                                animes = jo.has("animes") ? jo.getJSONArray("animes")
                                        : jo.has("data") ? jo.getJSONArray("data")
                                        : new JSONArray();
                            }
                            if (animes.length() > 0) {
                                // 找 episodeCount >= targetEp 的番剧
                                int aid = 0;
                                for (int ai = 0; ai < animes.length(); ai++) {
                                    JSONObject aobj = animes.getJSONObject(ai);
                                    int ac = aobj.optInt("episodeCount", 0);
                                    if (targetEp <= 0 || ac >= targetEp) {
                                        aid = aobj.optInt("animeId", aobj.optInt("id", 0));
                                        Log.d(TAG, "found anime: " + aobj.optString("animeTitle", "") + " epCount=" + ac);
                                        break;
                                    }
                                }
                                Log.d(TAG, "search result: selected animeId=" + aid + " (targetEp=" + targetEp + ")");
                                if (aid > 0) {
                                    URL bu = new URL(danmuUrl + "/api/v2/bangumi/" + aid);
                                    HttpURLConnection bc = (HttpURLConnection) bu.openConnection();
                                    bc.connect();
                                    java.io.BufferedReader br2 = new java.io.BufferedReader(
                                            new java.io.InputStreamReader(bc.getInputStream(), "UTF-8"));
                                    StringBuilder bp = new StringBuilder();
                                    String l3;
                                    while ((l3 = br2.readLine()) != null) bp.append(l3);
                                    br2.close();
                                    JSONObject bj = new JSONObject(bp.toString());
                                    JSONArray eps = null;
                                    if (bj.has("bangumi") && bj.getJSONObject("bangumi").has("episodes"))
                                        eps = bj.getJSONObject("bangumi").getJSONArray("episodes");
                                    else if (bj.has("episodes")) eps = bj.getJSONArray("episodes");
                                    else if (bj.has("data") && bj.getJSONObject("data").has("episodes"))
                                        eps = bj.getJSONObject("data").getJSONArray("episodes");
                                    if (eps != null && eps.length() > 0) {
                                        if (targetEp > 0) {
                                            showDanmuStatus("弹幕: 从剧集列表中找第" + targetEp + "集...");
                                            for (int ei = 0; ei < eps.length(); ei++) {
                                                JSONObject epo = eps.getJSONObject(ei);
                                                if (epo.optInt("episodeNumber", 0) == targetEp) {
                                                    episodeId = epo.optInt("episodeId", 0);
                                                    Log.d(TAG, "search matched ep by number: targetEp=" + targetEp + " episodeId=" + episodeId);
                                                    break;
                                                }
                                            }
                                        }
                                        if (episodeId <= 0)
                                            episodeId = eps.getJSONObject(0).optInt("episodeId", 0);
                                    }
                                }
                            }
                        }
                    } catch (Exception e2) {
                        Log.d(TAG, "search fallback failed: " + e2.getMessage());
                    }
                }
                // 从手动匹配缓存中查找
                if (episodeId <= 0 && data.getItemTV() != null && !data.getItemTV().isEmpty()) {
                    try {
                        String cacheJson = prefs.getString("danmu_match_cache", "{}");
                        JSONObject cache = new JSONObject(cacheJson);
                        if (cache.has(data.getItemTV())) {
                            String val = cache.getString(data.getItemTV());
                            String[] parts = val.split("\\|", 2);
                            if (parts.length == 2) {
                                final int cachedAid = Integer.parseInt(parts[0]);
                                final String cachedName = parts[1];
                                showDanmuStatus("弹幕: 使用缓存 \"" + cachedName + "\" 匹配第" + targetEp + "集...");
                                Log.d(TAG, "缓存命中: " + data.getItemTV() + " -> " + cachedName + " (aid=" + cachedAid + ")");
                                URL bu = new URL(danmuUrl + "/api/v2/bangumi/" + cachedAid);
                                HttpURLConnection bc = (HttpURLConnection) bu.openConnection();
                                bc.connect();
                                java.io.BufferedReader br2 = new java.io.BufferedReader(
                                        new java.io.InputStreamReader(bc.getInputStream(), "UTF-8"));
                                StringBuilder bp2 = new StringBuilder();
                                String l3;
                                while ((l3 = br2.readLine()) != null) bp2.append(l3);
                                br2.close();
                                JSONObject bj2 = new JSONObject(bp2.toString());
                                JSONArray eps2 = null;
                                if (bj2.has("bangumi") && bj2.getJSONObject("bangumi").has("episodes"))
                                    eps2 = bj2.getJSONObject("bangumi").getJSONArray("episodes");
                                else if (bj2.has("episodes")) eps2 = bj2.getJSONArray("episodes");
                                else if (bj2.has("data") && bj2.getJSONObject("data").has("episodes"))
                                    eps2 = bj2.getJSONObject("data").getJSONArray("episodes");
                                if (eps2 != null) {
                                    for (int ei = 0; ei < eps2.length(); ei++) {
                                        JSONObject epo = eps2.getJSONObject(ei);
                                        if (epo.optInt("episodeNumber", 0) == targetEp) {
                                            episodeId = epo.optInt("episodeId", 0);
                                            matchedName = cachedName + " 第" + targetEp + "集";
                                            Log.d(TAG, "缓存匹配成功: epId=" + episodeId);
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "缓存读取失败: " + e.getMessage());
                    }
                }
                if (episodeId <= 0) {
                    showDanmuStatus("弹幕: 匹配失败，请手动匹配");
                    return;
                }
                updateDanmuMatchDisplay(matchedName);
                loadDanmuByEp(episodeId, matchedName);
            } catch (Exception e) {
                showDanmuStatus("弹幕加载失败: " + e.getMessage());
                Log.e(TAG, "loadDanmu error", e);
            }
        }).start();
    }

}

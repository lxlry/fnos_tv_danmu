package com.fntv.app;

import android.os.Handler;
import android.os.Looper;

import com.fntv.app.api.FnApiManager;
import com.fntv.app.api.model.ApiResponse;
import com.fntv.app.api.model.PlayListItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class SearchHelper {

    public interface SearchCallback {
        void onResults(List<PlayListItem> results);
        void onEmpty();
        void onError(String msg);
    }

    public static void search(FnApiManager apiManager, String query, SearchCallback callback) {
        boolean initials = PinyinInitials.isInitialQuery(query);
        Merge merge = new Merge(apiManager, callback, initials);
        requestServer(apiManager, query, merge);
        if (!initials) return;
        new Thread(() -> {
            PinyinCatalog.Hits hits = new PinyinCatalog.Hits();
            try {
                hits = PinyinCatalog.match(apiManager, query);
            } catch (Exception ignored) {
            }
            merge.local(hits);
        }, "pinyin-search").start();
    }

    private static void requestServer(FnApiManager apiManager, String query, Merge merge) {
        final int[] retryCount = {1};
        apiManager.getApi().search(query).enqueue(new Callback<ApiResponse<List<PlayListItem>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<PlayListItem>>> call,
                                   Response<ApiResponse<List<PlayListItem>>> response) {
                Integer apiCode = response.body() != null ? response.body().code : null;
                if (SessionGuard.isAuthFailure(response.code(), apiCode) && retryCount[0] > 0) {
                    retryCount[0]--;
                    call.clone().enqueue(this);
                    return;
                }
                if (SessionGuard.isAuthFailure(response.code(), apiCode)) {
                    merge.serverError(true);
                    return;
                }

                if (response.isSuccessful() && response.body() != null && response.body().code == 0) {
                    if (response.body().data != null && !response.body().data.isEmpty()) {
                        merge.serverResults(response.body().data);
                    } else {
                        merge.serverEmpty();
                    }
                } else {
                    merge.serverError(false);
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<List<PlayListItem>>> call, Throwable t) {
                merge.serverFailure(t);
            }
        });
    }

    /**
     * 服务器结果和本地首字母结果到齐后回调。
     * 索引还没缓存、但服务器已经有结果时，先把服务器结果交出去。
     * 前缀命中排在最前，然后是服务器原来的结果，最后是首字母出现在片名中间的命中。
     */
    private static final class Merge {
        private final FnApiManager apiManager;
        private final SearchCallback callback;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final boolean waitLocal;
        private boolean serverReady;
        private boolean localReady;
        private boolean fired;
        private boolean authExpired;
        private String error;
        private List<PlayListItem> server;
        private List<PlayListItem> prefix;
        private List<PlayListItem> contains;

        Merge(FnApiManager apiManager, SearchCallback callback, boolean waitLocal) {
            this.apiManager = apiManager;
            this.callback = callback;
            this.waitLocal = waitLocal;
            this.localReady = !waitLocal;
        }

        synchronized void serverResults(List<PlayListItem> results) {
            this.server = results;
            this.serverReady = true;
            // 索引还没建好时，服务器已经有结果就先显示，避免英文搜索被整库拉取拖住。
            // 服务器没有结果时仍等待本地首字母匹配。
            if (waitLocal && !localReady && !PinyinCatalog.isReady(apiManager)) {
                localReady = true;
            }
            publish();
        }

        synchronized void serverEmpty() {
            this.serverReady = true;
            publish();
        }

        synchronized void serverError(boolean auth) {
            this.authExpired = auth;
            this.error = auth ? "登录已失效" : "搜索失败";
            this.serverReady = true;
            publish();
        }

        synchronized void serverFailure(Throwable t) {
            String detail = t == null ? "" : t.getMessage();
            this.error = "网络错误: " + (detail == null ? "" : detail);
            this.serverReady = true;
            publish();
        }

        synchronized void local(PinyinCatalog.Hits hits) {
            if (fired) return;
            this.prefix = hits == null ? null : hits.prefix;
            this.contains = hits == null ? null : hits.contains;
            this.localReady = true;
            publish();
        }

        private void publish() {
            if (fired || !serverReady || !localReady) return;
            fired = true;
            final boolean auth = authExpired;
            final String err = error;
            final List<PlayListItem> merged = combine(prefix, server, contains);
            main.post(() -> {
                if (auth) {
                    callback.onError("登录已失效");
                    SessionGuard.expire();
                    return;
                }
                if (!merged.isEmpty()) callback.onResults(merged);
                else if (err != null) callback.onError(err);
                else callback.onEmpty();
            });
        }

        private static List<PlayListItem> combine(List<PlayListItem> prefix,
                                                   List<PlayListItem> server,
                                                   List<PlayListItem> contains) {
            Map<String, PlayListItem> ordered = new LinkedHashMap<>();
            addAll(ordered, prefix);
            addAll(ordered, server);
            addAll(ordered, contains);
            return new ArrayList<>(ordered.values());
        }

        private static void addAll(Map<String, PlayListItem> ordered, List<PlayListItem> items) {
            if (items == null) return;
            for (PlayListItem item : items) {
                if (item == null) continue;
                String key = item.guid != null && !item.guid.isEmpty()
                        ? item.guid
                        : "title:" + (item.title == null ? "" : item.title);
                if (!ordered.containsKey(key)) ordered.put(key, item);
            }
        }
    }
}

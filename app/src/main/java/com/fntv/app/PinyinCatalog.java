package com.fntv.app;

import com.fntv.app.api.FnApiManager;
import com.fntv.app.api.model.ApiResponse;
import com.fntv.app.api.model.ItemListRequest;
import com.fntv.app.api.model.ItemListResponse;
import com.fntv.app.api.model.PlayListItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import retrofit2.Response;

/** 拉一份全库片名，按拼音首字母过滤。结果按登录态缓存一小段时间。 */
final class PinyinCatalog {

    private static final int PAGE_SIZE = 500;
    private static final int MAX_PAGES = 40;
    private static final int MAX_HITS = 200;
    private static final long TTL_MS = 10 * 60 * 1000L;

    private static final Object LOCK = new Object();
    private static String cacheKey;
    private static long cacheAt;
    private static List<PlayListItem> cache;

    private PinyinCatalog() {}

    static final class Hits {
        final List<PlayListItem> prefix = new ArrayList<>();
        final List<PlayListItem> contains = new ArrayList<>();
    }

    static boolean isReady(FnApiManager api) {
        if (api == null) return false;
        String key = api.getToken() == null ? "" : api.getToken();
        synchronized (LOCK) {
            return fresh(key);
        }
    }

    static Hits match(FnApiManager api, String query) {
        Hits hits = new Hits();
        if (api == null || query == null) return hits;
        List<PlayListItem> items = load(api);
        String q = query.trim().toLowerCase(Locale.US);
        for (PlayListItem item : items) {
            int rank = PinyinInitials.rank(item, q);
            if (rank == 2) {
                if (hits.prefix.size() < MAX_HITS) hits.prefix.add(item);
            } else if (rank == 1 && hits.contains.size() < MAX_HITS) {
                hits.contains.add(item);
            }
        }
        return hits;
    }

    private static List<PlayListItem> load(FnApiManager api) {
        String key = api.getToken() == null ? "" : api.getToken();
        synchronized (LOCK) {
            if (fresh(key)) return cache;
        }
        List<PlayListItem> loaded = fetch(api);
        if (loaded == null) return Collections.emptyList();
        synchronized (LOCK) {
            cacheKey = key;
            cacheAt = System.currentTimeMillis();
            cache = loaded;
        }
        return loaded;
    }

    private static boolean fresh(String key) {
        return cache != null && key.equals(cacheKey) && System.currentTimeMillis() - cacheAt < TTL_MS;
    }

    /** 失败返回 null，调用方不缓存，下次搜索再拉。某一页失败时退回已经拿到的部分。 */
    private static List<PlayListItem> fetch(FnApiManager api) {
        if (api.getApi() == null) return null;
        List<PlayListItem> all = new ArrayList<>();
        String seenFirst = null;
        try {
            for (int page = 1; page <= MAX_PAGES; page++) {
                Response<ApiResponse<ItemListResponse>> resp = api.getApi()
                        .getItemList(ItemListRequest.searchIndex(page, PAGE_SIZE))
                        .execute();
                if (resp == null || !resp.isSuccessful() || resp.body() == null
                        || resp.body().code != 0 || resp.body().data == null) {
                    return page == 1 ? null : all;
                }
                List<PlayListItem> list = resp.body().data.list;
                if (list == null || list.isEmpty()) break;
                String head = list.get(0) == null ? null : list.get(0).guid;
                if (page > 1 && head != null && head.equals(seenFirst)) break;
                if (page == 1) seenFirst = head;
                all.addAll(list);
                int total = resp.body().data.total;
                if (total > 0 && all.size() >= total) break;
                // 服务端把 page_size 截断时，这一页会比请求的短，但 total 还没拿完，要继续翻页。
                if (list.size() < PAGE_SIZE && total <= 0) break;
            }
            return all;
        } catch (Exception ignored) {
            return all.isEmpty() ? null : all;
        }
    }
}

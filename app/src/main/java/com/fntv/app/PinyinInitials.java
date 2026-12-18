package com.fntv.app;

import com.fntv.app.api.model.PlayListItem;
import com.github.promeg.pinyinhelper.Pinyin;

import java.util.HashMap;
import java.util.Map;

/**
 * 把片名收成拼音首字母。汉字取拼音首字母，英文和数字原样保留，标点空格丢掉。
 * 「流浪地球」是 lldq。长、重、行这类常见多音字会同时认两个首字母，
 * 「长津湖」用 cjh 或 zjh 都能对上。
 */
final class PinyinInitials {

    private static final int MAX_VARIANTS = 8;

    /** 首字母会变的常见多音字。每个字列出可以接受的首字母。 */
    private static final Map<Character, char[]> EXTRA = new HashMap<>();

    static {
        extra('长', 'c', 'z');
        extra('行', 'h', 'x');
        extra('重', 'c', 'z');
        extra('乐', 'l', 'y');
        extra('藏', 'c', 'z');
        extra('传', 'c', 'z');
        extra('降', 'j', 'x');
        extra('弹', 'd', 't');
        extra('率', 'l', 's');
        extra('曾', 'c', 'z');
        extra('朝', 'c', 'z');
        extra('盛', 's', 'c');
        extra('单', 'd', 's');
        extra('解', 'j', 'x');
        extra('参', 'c', 's');
        extra('仇', 'c', 'q');
        extra('奇', 'q', 'j');
        extra('系', 'x', 'j');
        extra('查', 'c', 'z');
        extra('种', 'z', 'c');
        extra('召', 'z', 's');
        extra('便', 'b', 'p');
        extra('秘', 'm', 'b');
        extra('壳', 'k', 'q');
        extra('给', 'g', 'j');
        extra('曝', 'b', 'p');
        extra('卡', 'k', 'q');
        extra('会', 'h', 'k');
        extra('区', 'q', 'o');
    }

    private PinyinInitials() {}

    private static void extra(char c, char... letters) {
        EXTRA.put(c, letters);
    }

    /** 纯字母数字、至少有一个字母、长度 2 到 32。这种词才做首字母匹配。 */
    static boolean isInitialQuery(String query) {
        if (query == null) return false;
        String q = query.trim();
        if (q.length() < 2 || q.length() > 32) return false;
        boolean letter = false;
        for (int i = 0; i < q.length(); i++) {
            char c = q.charAt(i);
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z') letter = true;
            else if (c < '0' || c > '9') return false;
        }
        return letter;
    }

    /** 2 表示首字母以前缀命中，1 表示中间包含，0 表示不中。 */
    static int rank(PlayListItem item, String queryLower) {
        if (item == null || queryLower == null || queryLower.isEmpty()) return 0;
        int best = rankText(item.title, queryLower);
        if (best < 2) best = Math.max(best, rankText(item.tvTitle, queryLower));
        return best;
    }

    private static int rankText(String text, String queryLower) {
        if (text == null || text.isEmpty()) return 0;
        StringBuilder primary = new StringBuilder(text.length());
        boolean multi = false;
        for (int i = 0; i < text.length(); i++) {
            char slot = slot(text.charAt(i));
            if (slot == 0) continue;
            primary.append(slot);
            if (EXTRA.containsKey(text.charAt(i))) multi = true;
        }
        if (primary.length() == 0) return 0;
        int best = score(primary, queryLower);
        if (best == 2 || !multi) return best;
        int[] seen = new int[1];
        return walk(text, 0, new StringBuilder(primary.length()), queryLower, seen);
    }

    /** 字典里的常用读音。多音字再在 {@link #walk} 里补其他首字母。 */
    private static char slot(char c) {
        if (Pinyin.isChinese(c)) {
            String py = Pinyin.toPinyin(c);
            if (py == null || py.isEmpty()) return 0;
            char first = py.charAt(0);
            if (first >= 'A' && first <= 'Z') return (char) (first + 32);
            if (first >= 'a' && first <= 'z') return first;
            return 0;
        }
        if (c >= 'A' && c <= 'Z') return (char) (c + 32);
        if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) return c;
        return 0;
    }

    private static int score(CharSequence ini, String query) {
        if (startsWith(ini, query)) return 2;
        if (indexOf(ini, query) >= 0) return 1;
        return 0;
    }

    private static int walk(String text, int index, StringBuilder acc, String query, int[] seen) {
        while (index < text.length() && slot(text.charAt(index)) == 0) index++;
        if (index >= text.length()) {
            seen[0]++;
            return score(acc, query);
        }
        char c = text.charAt(index);
        char primary = slot(c);
        char[] extra = EXTRA.get(c);
        int best = 0;
        best = Math.max(best, step(text, index, acc, query, seen, primary));
        if (best == 2 || extra == null) return best;
        for (char alt : extra) {
            if (alt == primary || seen[0] >= MAX_VARIANTS) continue;
            int rank = step(text, index, acc, query, seen, alt);
            if (rank > best) best = rank;
            if (best == 2) return 2;
        }
        return best;
    }

    private static int step(String text, int index, StringBuilder acc, String query,
                             int[] seen, char letter) {
        acc.append(letter);
        int rank = walk(text, index + 1, acc, query, seen);
        acc.setLength(acc.length() - 1);
        return rank;
    }

    private static boolean startsWith(CharSequence text, String prefix) {
        if (prefix.length() > text.length()) return false;
        for (int i = 0; i < prefix.length(); i++) {
            if (text.charAt(i) != prefix.charAt(i)) return false;
        }
        return true;
    }

    private static int indexOf(CharSequence text, String needle) {
        int limit = text.length() - needle.length();
        for (int i = 0; i <= limit; i++) {
            int j = 0;
            while (j < needle.length() && text.charAt(i + j) == needle.charAt(j)) j++;
            if (j == needle.length()) return i;
        }
        return -1;
    }
}

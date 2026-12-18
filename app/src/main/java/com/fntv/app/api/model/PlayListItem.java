package com.fntv.app.api.model;

import com.google.gson.annotations.SerializedName;
import java.util.List;

/**
 * 媒体列表项
 * 对应 Electron types.ts 中的 PlayListItem
 */
public class PlayListItem {

    public String guid;
    public String title;
    public String type;           // "Episode", "Video", "Folder" 等

    public String poster;
    /** 搜索结果里的人物用 name，不一定有 title。 */
    public String name;
    @SerializedName("original_name")
    public String originalName;
    @SerializedName("original_title")
    public String originalTitle;
    /** 人物头像。搜索结果可能不带 poster。 */
    @SerializedName("profile_path")
    public String profilePath;
    public String profile;
    /** 在线线路卡把封面放在 posters / backdrops，不一定有 poster。可能是字符串或数组。 */
    public Object posters;
    public Object backdrops;

    @SerializedName("tv_title")
    public String tvTitle;

    @SerializedName("parent_title")
    public String parentTitle;

    @SerializedName("parent_guid")
    public String parentGuid;

    @SerializedName("ancestor_name")
    public String ancestorName;   // 如 "日漫"

    @SerializedName("ancestor_category")
    public String ancestorCategory;

    public int watched;           // 1=已看, 0=未看
    public long ts;               // 播放进度(秒)

    public long duration;         // 视频时长(秒)

    @SerializedName("episode_number")
    public int episodeNumber;

    @SerializedName("season_number")
    public int seasonNumber;

    @SerializedName("vote_average")
    public String voteAverage;

    public String overview;       // 简介
    /** 飞牛透明标题图。可能是字符串或数组。 */
    public Object logos;

    @SerializedName("runtime")
    public int runtime;           // 运行时长(分钟)

    @SerializedName("is_favorite")
    public int isFavorite;

    @SerializedName("watermark_percent")
    public double watermarkPercent;

    @SerializedName("video_guid")
    public String videoGuid;

    @SerializedName("audio_guid")
    public String audioGuid;

    @SerializedName("subtitle_guid")
    public String subtitleGuid;

    @SerializedName("media_guid")
    public String mediaGuid;

    @SerializedName("single_child_guid")
    public String singleChildGuid;

    @SerializedName("media_stream")
    public MediaStreamInfo mediaStream;

    @SerializedName("douban_id")
    public long doubanId;

    @SerializedName("imdb_id")
    public String imdbId;

    @SerializedName("trim_id")
    public String trimId;

    @SerializedName("air_date")
    public String airDate;

    @SerializedName("release_date")
    public String releaseDate;

    /** 详情接口返回的类型编号。只在客户端使用，列表反序列化不读这个字段。 */
    public transient java.util.List<Integer> genreIds;

    @SerializedName("number_of_seasons")
    public int numberOfSeasons;

    @SerializedName("number_of_episodes")
    public int numberOfEpisodes;

    @SerializedName("local_number_of_seasons")
    public int localNumberOfSeasons;

    @SerializedName("local_number_of_episodes")
    public int localNumberOfEpisodes;

    public static class MediaStreamInfo {
        public List<String> resolutions;
        @SerializedName("audio_type")
        public Object audioType;
        @SerializedName("color_range_type")
        public Object colorRangeType;
    }

    /** 搜索接口会把人物和影片混在同一个列表里。人物没有播放详情。 */
    public boolean isPerson() {
        if (type == null) return false;
        String kind = type.trim();
        return "Person".equalsIgnoreCase(kind) || "People".equalsIgnoreCase(kind)
                || "Actor".equalsIgnoreCase(kind) || "人物".equals(kind) || "演员".equals(kind);
    }

    /** 卡片上显示的名字。人物优先用 name。 */
    public String cardTitle() {
        if (isPerson()) {
            if (name != null && !name.trim().isEmpty()) return name.trim();
            if (title != null && !title.trim().isEmpty()) return title.trim();
            return "未知";
        }
        return title != null && !title.isEmpty() ? title : "未知";
    }

    /** 判断是否为文件夹/分类（可浏览进入） */
    public boolean isFolder() {
        return "Directory".equals(type) || "TV".equals(type)
                || "Folder".equals(type) || "folder".equals(type);
    }

    /** 判断是否为可播放的媒体（Movie: 电影, Video: 视频, Episode: 剧集） */
    public boolean isPlayable() {
        return "Movie".equals(type) || "Video".equals(type) || "Episode".equals(type);
    }

    /** 横图。没有背景图时退回封面。 */
    public String backdropPath() {
        String backdrop = firstImagePath(backdrops);
        if (backdrop != null) return backdrop;
        return coverPath();
    }

    /** 透明标题图路径。 */
    public String logoPath() {
        return firstImagePath(logos);
    }

    /** 封面路径。本地片用 poster；在线线路卡只有 posters。 */
    public String coverPath() {
        if (poster != null && !poster.isEmpty()) return poster;
        if (profilePath != null && !profilePath.isEmpty()) return profilePath;
        if (profile != null && !profile.isEmpty()) return profile;
        String fromPosters = firstImagePath(posters);
        if (fromPosters != null) return fromPosters;
        return firstImagePath(backdrops);
    }

    private static String firstImagePath(Object value) {
        if (value instanceof String) {
            String path = (String) value;
            return path.isEmpty() ? null : path;
        }
        if (value instanceof List) {
            for (Object one : (List<?>) value) {
                if (one == null) continue;
                String path = String.valueOf(one);
                if (!path.isEmpty()) return path;
            }
        }
        return null;
    }

    /** 获取完整海报URL */
    public String getPosterUrl(String baseUrl) {
        String path = coverPath();
        if (path != null && !path.isEmpty()) {
            if (path.startsWith("http://") || path.startsWith("https://")) {
                return path;
            }
            if (path.startsWith("/v/")) {
                return baseUrl + path + (path.contains("?") ? "&" : "?") + "w=400";
            }
            return baseUrl + "/v/api/v1/sys/img" + path + "?w=400";
        }
        return null;
    }

    /** 获取显示标题 */
    public String getDisplayTitle() {
        if (tvTitle != null && !tvTitle.isEmpty()) {
            if (episodeNumber > 0) {
                return tvTitle + " 第" + episodeNumber + "集";
            }
            return tvTitle;
        }
        return title != null ? title : "";
    }

    /** 获取分类简要名称 */
    public String getCategoryLabel() {
        if (ancestorName != null && !ancestorName.isEmpty()) {
            return ancestorName;
        }
        if (ancestorCategory != null && !ancestorCategory.isEmpty()) {
            return ancestorCategory;
        }
        return parentTitle != null ? parentTitle : "未分类";
    }
}

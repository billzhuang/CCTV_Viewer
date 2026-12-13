package com.billzhuang.telly;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Single source of truth for all 44 TV channels (20 CCTV + 21 Local Satellite + 3 UHD 4K/8K),
 * source priority (Yangshipin 1080p first; CCTV-3/6/8 default to free CCTV.com),
 * and EPG channel codes.
 */
public final class ChannelCatalog {

    public enum Category {
        CCTV("央视频道"),
        LOCAL("地方频道"),
        UHD("4K频道");

        public final String title;

        Category(String title) {
            this.title = title;
        }
    }

    public static final int CCTV_COUNT;
    public static final int LOCAL_COUNT;
    public static final int UHD_COUNT;
    public static final String SOURCE_YSP = "ysp";
    public static final String SOURCE_CCTV = "cctv";

    private static final int[] CATEGORY_OFFSETS = new int[Category.values().length];
    private static final int[] CATEGORY_COUNTS = new int[Category.values().length];

    public static final class Channel {
        public final int index;
        public final String numberedName;
        public final String displayName;
        public final String cctvUrl;
        public final String yspPid;
        public final String epgCode;
        public final Category category;
        public final boolean local;
        public final boolean yspVipOnly;

        Channel(int index, String numberedName, String cctvUrl, String yspPid,
                String epgCode, Category category, boolean yspVipOnly) {
            this.index = index;
            this.numberedName = numberedName;
            this.displayName = numberedName.replaceFirst("^\\d+\\s*", "");
            this.cctvUrl = cctvUrl;
            this.yspPid = yspPid;
            this.epgCode = epgCode;
            this.category = category;
            this.local = category == Category.LOCAL;
            this.yspVipOnly = yspVipOnly;
        }
    }

    private static final List<Channel> CHANNELS;

    static {
        List<Channel> list = new ArrayList<>();
        // CCTV channels (3/6/8 are VIP on Yangshipin -> default to free CCTV.com)
        addCctv(list, "CCTV-1 综合", "https://tv.cctv.com/live/cctv1/", "600001859", "cctv1", false);
        addCctv(list, "CCTV-2 财经", "https://tv.cctv.com/live/cctv2/", "600001800", "cctv2", false);
        addCctv(list, "CCTV-3 综艺", "https://tv.cctv.com/live/cctv3/", "600001801", "cctv3", true);
        addCctv(list, "CCTV-4 中文国际（亚）", "https://tv.cctv.com/live/cctv4/", "600001814", "cctv4", false);
        addCctv(list, "CCTV-5 体育", "https://tv.cctv.com/live/cctv5/", "600001818", "cctv5", false);
        addCctv(list, "CCTV-6 电影", "https://tv.cctv.com/live/cctv6/", "600108442", "cctv6", true);
        addCctv(list, "CCTV-7 国防军事", "https://tv.cctv.com/live/cctv7/", "600004092", "cctv7", false);
        addCctv(list, "CCTV-8 电视剧", "https://tv.cctv.com/live/cctv8/", "600001803", "cctv8", true);
        addCctv(list, "CCTV-9 纪录", "https://tv.cctv.com/live/cctvjilu", "600004078", "cctvjilu", false);
        addCctv(list, "CCTV-10 科教", "https://tv.cctv.com/live/cctv10/", "600001805", "cctv10", false);
        addCctv(list, "CCTV-11 戏曲", "https://tv.cctv.com/live/cctv11/", "600001806", "cctv11", false);
        addCctv(list, "CCTV-12 社会与法", "https://tv.cctv.com/live/cctv12/", "600001807", "cctv12", false);
        addCctv(list, "CCTV-13 新闻", "https://tv.cctv.com/live/cctv13/", "600001811", "cctv13", false);
        addCctv(list, "CCTV-14 少儿", "https://tv.cctv.com/live/cctvchild", "600001809", "cctvchild", false);
        addCctv(list, "CCTV-15 音乐", "https://tv.cctv.com/live/cctv15/", "600001815", "cctv15", false);
        addCctv(list, "CCTV-16 奥林匹克", "https://tv.cctv.com/live/cctv16/", "600098637", "cctv16", false);
        addCctv(list, "CCTV-17 农业农村", "https://tv.cctv.com/live/cctv17/", "600001810", "cctv17", false);
        addCctv(list, "CCTV-5+ 体育赛事", "https://tv.cctv.com/live/cctv5plus/", "600001817", "cctv5plus", false);
        addCctv(list, "CCTV-4 中文国际（欧）", "https://tv.cctv.com/live/cctveurope", null, "cctveurope", false);
        addCctv(list, "CCTV-4 中文国际（美）", "https://tv.cctv.com/live/cctvamerica/", null, "cctvamerica", false);

        // Local satellite channels (Yangshipin only)
        addLocal(list, "北京卫视", "600002309", "btv1");
        addLocal(list, "江苏卫视", "600002521", "jiangsu");
        addLocal(list, "东方卫视", "600002483", "dongfang");
        addLocal(list, "浙江卫视", "600002520", "zhejiang");
        addLocal(list, "湖南卫视", "600002475", "hunan");
        addLocal(list, "湖北卫视", "600002508", "hubei");
        addLocal(list, "广东卫视", "600002485", "guangdong");
        addLocal(list, "广西卫视", "600002509", "guangxi");
        addLocal(list, "黑龙江卫视", "600002498", "heilongjiang");
        addLocal(list, "海南卫视", "600002506", "travel");
        addLocal(list, "重庆卫视", "600002531", "chongqing");
        addLocal(list, "深圳卫视", "600002481", "shenzhen");
        addLocal(list, "四川卫视", "600002516", "sichuan");
        addLocal(list, "河南卫视", "600002525", "henan");
        addLocal(list, "福建东南卫视", "600002484", "dongnan");
        addLocal(list, "贵州卫视", "600002490", "guizhou");
        addLocal(list, "江西卫视", "600002503", "jiangxi");
        addLocal(list, "辽宁卫视", "600002505", "liaoning");
        addLocal(list, "安徽卫视", "600002532", "anhui");
        addLocal(list, "河北卫视", "600002493", "hebei");
        addLocal(list, "山东卫视", "600002513", "shandong");

        // UHD 4K/8K channels (Yangshipin-only free streams in 1080p web tier)
        addUhd(list, "CCTV-4K 超高清", "600002264", "cctv4k");
        addUhd(list, "CCTV-16(4K) 奥林匹克", "600099502", "cctv16");
        addUhd(list, "CCTV-8K 超高清", "600156816", "cctv8k");

        CHANNELS = Collections.unmodifiableList(list);
        for (Channel ch : CHANNELS) {
            int ord = ch.category.ordinal();
            if (CATEGORY_COUNTS[ord] == 0) {
                CATEGORY_OFFSETS[ord] = ch.index;
            }
            CATEGORY_COUNTS[ord]++;
        }
        CCTV_COUNT = CATEGORY_COUNTS[Category.CCTV.ordinal()];
        LOCAL_COUNT = CATEGORY_COUNTS[Category.LOCAL.ordinal()];
        UHD_COUNT = CATEGORY_COUNTS[Category.UHD.ordinal()];
    }

    private ChannelCatalog() {
    }

    private static void addCctv(List<Channel> list, String displayName, String url, String pid,
                                String epgCode, boolean vipOnly) {
        int idx = list.size();
        list.add(new Channel(idx, (idx + 1) + " " + displayName, url, pid, epgCode, Category.CCTV, vipOnly));
    }

    private static void addLocal(List<Channel> list, String displayName, String pid, String epgCode) {
        int idx = list.size();
        list.add(new Channel(idx, (idx + 1) + " " + displayName,
                "https://www.yangshipin.cn/tv/home?pid=" + pid, pid, epgCode, Category.LOCAL, false));
    }

    private static void addUhd(List<Channel> list, String displayName, String pid, String epgCode) {
        int idx = list.size();
        list.add(new Channel(idx, (idx + 1) + " " + displayName, null, pid, epgCode, Category.UHD, false));
    }

    public static int count() {
        return CHANNELS.size();
    }

    public static int localCount() {
        return LOCAL_COUNT;
    }

    public static int uhdCount() {
        return UHD_COUNT;
    }

    public static int categoryOffset(Category category) {
        return CATEGORY_OFFSETS[(category != null ? category : Category.CCTV).ordinal()];
    }

    public static int categoryCount(Category category) {
        return CATEGORY_COUNTS[(category != null ? category : Category.CCTV).ordinal()];
    }

    public static Category categoryOf(int index) {
        Channel c = get(index);
        return c == null ? Category.CCTV : c.category;
    }

    public static int indexInCategory(int globalIndex) {
        Category cat = categoryOf(globalIndex);
        return Math.max(0, globalIndex - categoryOffset(cat));
    }

    public static int globalIndex(Category category, int posInCategory) {
        return categoryOffset(category) + posInCategory;
    }

    public static Channel get(int index) {
        if (index < 0 || index >= CHANNELS.size()) {
            return null;
        }
        return CHANNELS.get(index);
    }

    public static List<Channel> all() {
        return CHANNELS;
    }

    public static String epgCodeFor(int index) {
        Channel c = get(index);
        return c == null ? null : c.epgCode;
    }

    public static boolean yspAvailable(int index) {
        Channel c = get(index);
        return c != null && c.yspPid != null;
    }

    public static boolean hasBothSources(int index) {
        Channel c = get(index);
        return c != null && !c.local && c.yspPid != null && c.cctvUrl != null && !c.cctvUrl.isEmpty();
    }

    public static String defaultSource(int index) {
        Channel c = get(index);
        if (c == null || c.yspPid == null) {
            return SOURCE_CCTV;
        }
        if (c.local || c.cctvUrl == null || c.cctvUrl.isEmpty()) {
            return SOURCE_YSP;
        }
        return c.yspVipOnly ? SOURCE_CCTV : SOURCE_YSP;
    }

    public static boolean usesYsp(int index, String savedPref) {
        Channel c = get(index);
        if (c == null || c.yspPid == null) {
            return false;
        }
        if (c.local || c.cctvUrl == null || c.cctvUrl.isEmpty()) {
            return true;
        }
        String effective = (savedPref == null || savedPref.isEmpty()) ? defaultSource(index) : savedPref;
        return SOURCE_YSP.equals(effective);
    }

    public static String resolveUrl(int index, String savedPref) {
        Channel c = get(index);
        if (c == null) {
            return "";
        }
        if (usesYsp(index, savedPref)) {
            return "https://www.yangshipin.cn/tv/home?pid=" + c.yspPid;
        }
        return c.cctvUrl;
    }

    public static String sourceLabel(int index, String savedPref) {
        return usesYsp(index, savedPref) ? "央视频" : "央视网";
    }

    public static int wrapIndex(int current, int delta) {
        int n = CHANNELS.size();
        return ((current + delta) % n + n) % n;
    }
}

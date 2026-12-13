package com.eanyatonic.cctvViewer;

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

    public static final int CCTV_COUNT = 20;
    public static final int LOCAL_COUNT = 21;
    public static final int UHD_COUNT = 3;
    public static final String SOURCE_YSP = "ysp";
    public static final String SOURCE_CCTV = "cctv";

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
        List<Channel> list = new ArrayList<>(CCTV_COUNT + LOCAL_COUNT + UHD_COUNT);
        // 0-19: CCTV channels (3/6/8 are VIP on Yangshipin -> default to free CCTV.com)
        list.add(cctv(0, "1 CCTV-1 综合", "https://tv.cctv.com/live/cctv1/", "600001859", "cctv1", false));
        list.add(cctv(1, "2 CCTV-2 财经", "https://tv.cctv.com/live/cctv2/", "600001800", "cctv2", false));
        list.add(cctv(2, "3 CCTV-3 综艺", "https://tv.cctv.com/live/cctv3/", "600001801", "cctv3", true));
        list.add(cctv(3, "4 CCTV-4 中文国际（亚）", "https://tv.cctv.com/live/cctv4/", "600001814", "cctv4", false));
        list.add(cctv(4, "5 CCTV-5 体育", "https://tv.cctv.com/live/cctv5/", "600001818", "cctv5", false));
        list.add(cctv(5, "6 CCTV-6 电影", "https://tv.cctv.com/live/cctv6/", "600108442", "cctv6", true));
        list.add(cctv(6, "7 CCTV-7 国防军事", "https://tv.cctv.com/live/cctv7/", "600004092", "cctv7", false));
        list.add(cctv(7, "8 CCTV-8 电视剧", "https://tv.cctv.com/live/cctv8/", "600001803", "cctv8", true));
        list.add(cctv(8, "9 CCTV-9 纪录", "https://tv.cctv.com/live/cctvjilu", "600004078", "cctvjilu", false));
        list.add(cctv(9, "10 CCTV-10 科教", "https://tv.cctv.com/live/cctv10/", "600001805", "cctv10", false));
        list.add(cctv(10, "11 CCTV-11 戏曲", "https://tv.cctv.com/live/cctv11/", "600001806", "cctv11", false));
        list.add(cctv(11, "12 CCTV-12 社会与法", "https://tv.cctv.com/live/cctv12/", "600001807", "cctv12", false));
        list.add(cctv(12, "13 CCTV-13 新闻", "https://tv.cctv.com/live/cctv13/", "600001811", "cctv13", false));
        list.add(cctv(13, "14 CCTV-14 少儿", "https://tv.cctv.com/live/cctvchild", "600001809", "cctvchild", false));
        list.add(cctv(14, "15 CCTV-15 音乐", "https://tv.cctv.com/live/cctv15/", "600001815", "cctv15", false));
        list.add(cctv(15, "16 CCTV-16 奥林匹克", "https://tv.cctv.com/live/cctv16/", "600098637", "cctv16", false));
        list.add(cctv(16, "17 CCTV-17 农业农村", "https://tv.cctv.com/live/cctv17/", "600001810", "cctv17", false));
        list.add(cctv(17, "18 CCTV-5+ 体育赛事", "https://tv.cctv.com/live/cctv5plus/", "600001817", "cctv5plus", false));
        list.add(cctv(18, "19 CCTV-4 中文国际（欧）", "https://tv.cctv.com/live/cctveurope", null, "cctveurope", false));
        list.add(cctv(19, "20 CCTV-4 中文国际（美）", "https://tv.cctv.com/live/cctvamerica/", null, "cctvamerica", false));

        // 20-40: Local satellite channels (Yangshipin only)
        list.add(local(20, "21 北京卫视", "600002309", "btv1"));
        list.add(local(21, "22 江苏卫视", "600002521", "jiangsu"));
        list.add(local(22, "23 东方卫视", "600002483", "dongfang"));
        list.add(local(23, "24 浙江卫视", "600002520", "zhejiang"));
        list.add(local(24, "25 湖南卫视", "600002475", "hunan"));
        list.add(local(25, "26 湖北卫视", "600002508", "hubei"));
        list.add(local(26, "27 广东卫视", "600002485", "guangdong"));
        list.add(local(27, "28 广西卫视", "600002509", "guangxi"));
        list.add(local(28, "29 黑龙江卫视", "600002498", "heilongjiang"));
        list.add(local(29, "30 海南卫视", "600002506", "travel"));
        list.add(local(30, "31 重庆卫视", "600002531", "chongqing"));
        list.add(local(31, "32 深圳卫视", "600002481", "shenzhen"));
        list.add(local(32, "33 四川卫视", "600002516", "sichuan"));
        list.add(local(33, "34 河南卫视", "600002525", "henan"));
        list.add(local(34, "35 福建东南卫视", "600002484", "dongnan"));
        list.add(local(35, "36 贵州卫视", "600002490", "guizhou"));
        list.add(local(36, "37 江西卫视", "600002503", "jiangxi"));
        list.add(local(37, "38 辽宁卫视", "600002505", "liaoning"));
        list.add(local(38, "39 安徽卫视", "600002532", "anhui"));
        list.add(local(39, "40 河北卫视", "600002493", "hebei"));
        list.add(local(40, "41 山东卫视", "600002513", "shandong"));

        // 41-43: UHD 4K/8K channels (Yangshipin-only free streams in 1080p web tier)
        list.add(uhd(41, "42 CCTV-4K 超高清", "600002264", "cctv4k"));
        list.add(uhd(42, "43 CCTV-16(4K) 奥林匹克", "600099502", "cctv16"));
        list.add(uhd(43, "44 CCTV-8K 超高清", "600156816", "cctv8k"));

        CHANNELS = Collections.unmodifiableList(list);
    }

    private ChannelCatalog() {
    }

    private static Channel cctv(int index, String name, String url, String pid,
                                String epgCode, boolean vipOnly) {
        return new Channel(index, name, url, pid, epgCode, Category.CCTV, vipOnly);
    }

    private static Channel local(int index, String name, String pid, String epgCode) {
        return new Channel(index, name, "https://www.yangshipin.cn/tv/home?pid=" + pid,
                pid, epgCode, Category.LOCAL, false);
    }

    private static Channel uhd(int index, String name, String pid, String epgCode) {
        return new Channel(index, name, null, pid, epgCode, Category.UHD, false);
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
        if (category == Category.LOCAL) {
            return CCTV_COUNT;
        }
        if (category == Category.UHD) {
            return CCTV_COUNT + LOCAL_COUNT;
        }
        return 0;
    }

    public static int categoryCount(Category category) {
        if (category == Category.LOCAL) {
            return LOCAL_COUNT;
        }
        if (category == Category.UHD) {
            return UHD_COUNT;
        }
        return CCTV_COUNT;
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

package com.eanyatonic.cctvViewer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Pure EPG JSON parser, time/date formatter (+0800 broadcast day), and progress calculator.
 */
public final class EpgParser {

    static final TimeZone CN_TZ = TimeZone.getTimeZone("GMT+8");
    private static final String[] WEEK_LABELS = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};

    private EpgParser() {
    }

    public static String cleanJsonString(JSONObject obj, String key) {
        if (obj == null || key == null) {
            return "";
        }
        String v = obj.optString(key, "");
        return "null".equals(v) ? "" : v;
    }

    public static EpgRepository.ChannelEpg parse(String code, String date, String body) throws Exception {
        if (code == null || body == null || body.isEmpty()) {
            return null;
        }
        JSONObject root = new JSONObject(body);
        JSONObject data = root.optJSONObject("data");
        JSONObject ch = data == null ? null : data.optJSONObject(code);
        if (ch == null) {
            return null;
        }
        EpgRepository.ChannelEpg epg = new EpgRepository.ChannelEpg();
        epg.isLive = cleanJsonString(ch, "isLive");
        epg.date = date;
        JSONArray list = ch.optJSONArray("list");
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                EpgRepository.Program p = new EpgRepository.Program();
                p.title = cleanJsonString(o, "title");
                p.start = o.optLong("startTime");
                p.end = o.optLong("endTime");
                p.showTime = cleanJsonString(o, "showTime");
                epg.programs.add(p);
            }
        }
        return epg;
    }

    public static String dateKeyAt(long nowMs, int offsetDays) {
        Calendar cal = Calendar.getInstance(CN_TZ);
        cal.setTimeInMillis(nowMs);
        cal.add(Calendar.DAY_OF_MONTH, offsetDays);
        SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMdd", Locale.US);
        fmt.setTimeZone(CN_TZ);
        return fmt.format(cal.getTime());
    }

    public static String dateWeekLabelAt(long nowMs, int offsetDays) {
        if (offsetDays == 0) {
            return "今天";
        }
        if (offsetDays == 1) {
            return "明天";
        }
        Calendar cal = Calendar.getInstance(CN_TZ);
        cal.setTimeInMillis(nowMs);
        cal.add(Calendar.DAY_OF_MONTH, offsetDays);
        return WEEK_LABELS[cal.get(Calendar.DAY_OF_WEEK) - 1];
    }

    public static String dateMdLabelAt(long nowMs, int offsetDays) {
        Calendar cal = Calendar.getInstance(CN_TZ);
        cal.setTimeInMillis(nowMs);
        cal.add(Calendar.DAY_OF_MONTH, offsetDays);
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd", Locale.US);
        fmt.setTimeZone(CN_TZ);
        return fmt.format(cal.getTime());
    }

    public static String hhmm(long epochSec) {
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.US);
        fmt.setTimeZone(CN_TZ);
        return fmt.format(new Date(epochSec * 1000L));
    }

    public static int progressPercent(long startSec, long endSec, long nowSec) {
        long total = endSec - startSec;
        if (total <= 0) {
            return 0;
        }
        long pct = (nowSec - startSec) * 100L / total;
        return (int) Math.max(0L, Math.min(100L, pct));
    }

    public static long remainingMinutes(long endSec, long nowSec) {
        return Math.max(0L, (endSec - nowSec) / 60L);
    }
}

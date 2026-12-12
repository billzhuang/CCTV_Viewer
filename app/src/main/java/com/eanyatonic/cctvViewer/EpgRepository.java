package com.eanyatonic.cctvViewer;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * EPG 节目单数据层：内存缓存 + 并发去重 + 零点跨天兜底。
 */
public class EpgRepository {

    private static final String TAG = "EpgRepository";
    static final int MAX_CACHE_ENTRIES = 160;

    public interface Callback {
        void onResult(ChannelEpg epg);
    }

    interface Fetcher {
        String fetch(String code, String date) throws Exception;
    }

    interface Dispatcher {
        void post(Runnable r);
        void clear();
    }

    interface Clock {
        long nowMillis();
    }

    public static class Program {
        public String title;
        public long start;      // 开始时间，epoch 秒
        public long end;        // 结束时间，epoch 秒
        public String showTime; // HH:mm (+0800)
    }

    public static class ChannelEpg {
        public String isLive;
        public String date;
        public final List<Program> programs = new ArrayList<>();
        public Program fallbackCurrent;

        public int currentIndex() {
            return currentIndexAt(System.currentTimeMillis() / 1000L);
        }

        public int currentIndexAt(long nowSec) {
            for (int i = 0; i < programs.size(); i++) {
                Program p = programs.get(i);
                if (p.start <= nowSec && nowSec < p.end) {
                    return i;
                }
            }
            return -1;
        }

        public Program current() {
            return currentAt(System.currentTimeMillis() / 1000L);
        }

        public Program currentAt(long nowSec) {
            int i = currentIndexAt(nowSec);
            return i >= 0 ? programs.get(i) : null;
        }

        public int upcomingIndex() {
            return upcomingIndexAt(System.currentTimeMillis() / 1000L);
        }

        public int upcomingIndexAt(long nowSec) {
            for (int i = 0; i < programs.size(); i++) {
                if (programs.get(i).start > nowSec) {
                    return i;
                }
            }
            return -1;
        }

        public Program upcoming() {
            return upcomingAt(System.currentTimeMillis() / 1000L);
        }

        public Program upcomingAt(long nowSec) {
            int i = upcomingIndexAt(nowSec);
            return i >= 0 ? programs.get(i) : null;
        }
    }

    private final Executor ioExecutor;
    private final ExecutorService ownedPool;
    private final Dispatcher dispatcher;
    private final Fetcher fetcher;
    private final Clock clock;
    private final Map<String, ChannelEpg> cache = new LinkedHashMap<String, ChannelEpg>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ChannelEpg> eldest) {
            return size() > MAX_CACHE_ENTRIES;
        }
    };
    private final Map<String, List<Callback>> pending = new HashMap<>();

    public EpgRepository() {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        Handler mainHandler = new Handler(Looper.getMainLooper());
        this.ownedPool = pool;
        this.ioExecutor = pool;
        this.dispatcher = new Dispatcher() {
            @Override
            public void post(Runnable r) {
                mainHandler.post(r);
            }

            @Override
            public void clear() {
                mainHandler.removeCallbacksAndMessages(null);
            }
        };
        this.fetcher = EpgRepository::httpRequest;
        this.clock = System::currentTimeMillis;
    }

    EpgRepository(Fetcher fetcher, Executor ioExecutor, Dispatcher dispatcher, Clock clock) {
        this.ownedPool = null;
        this.fetcher = fetcher;
        this.ioExecutor = ioExecutor;
        this.dispatcher = dispatcher;
        this.clock = clock;
    }

    public void shutdown() {
        if (ownedPool != null) {
            ownedPool.shutdownNow();
        }
        synchronized (pending) {
            pending.clear();
        }
        dispatcher.clear();
    }

    public static String codeFor(int index) {
        return ChannelCatalog.epgCodeFor(index);
    }

    public static String dateKey(int offsetDays) {
        return EpgParser.dateKeyAt(System.currentTimeMillis(), offsetDays);
    }

    public static String dateWeekLabel(int offsetDays) {
        return EpgParser.dateWeekLabelAt(System.currentTimeMillis(), offsetDays);
    }

    public static String dateMdLabel(int offsetDays) {
        return EpgParser.dateMdLabelAt(System.currentTimeMillis(), offsetDays);
    }

    public static String hhmm(long epochSec) {
        return EpgParser.hhmm(epochSec);
    }

    public ChannelEpg cached(int index, String date) {
        synchronized (cache) {
            return cache.get(index + "|" + date);
        }
    }

    public void fetch(final int index, final String date, Callback cb) {
        final String code = codeFor(index);
        if (code == null) {
            dispatcher.post(() -> cb.onResult(null));
            return;
        }
        final String key = index + "|" + date;
        ChannelEpg hit = cached(index, date);
        if (hit != null) {
            dispatcher.post(() -> cb.onResult(hit));
            return;
        }
        boolean launch;
        synchronized (pending) {
            List<Callback> waiters = pending.get(key);
            launch = waiters == null;
            if (launch) {
                waiters = new ArrayList<>();
                pending.put(key, waiters);
            }
            waiters.add(cb);
        }
        if (launch) {
            try {
                ioExecutor.execute(() -> {
                    ChannelEpg result = null;
                    try {
                        result = EpgParser.parse(code, date, fetcher.fetch(code, date));
                        if (result != null && !result.programs.isEmpty()) {
                            synchronized (cache) {
                                cache.put(key, result);
                            }
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "拉取节目单失败 " + code + " " + date, e);
                    }
                    List<Callback> waiters;
                    synchronized (pending) {
                        waiters = pending.remove(key);
                    }
                    final ChannelEpg delivered = result;
                    if (waiters != null) {
                        for (Callback c : waiters) {
                            dispatcher.post(() -> c.onResult(delivered));
                        }
                    }
                });
            } catch (RejectedExecutionException ignored) {
                synchronized (pending) {
                    pending.remove(key);
                }
            }
        }
    }

    public void fetchForOverlay(final int index, final Callback cb) {
        long nowMs = clock.nowMillis();
        long nowSec = nowMs / 1000L;
        String today = EpgParser.dateKeyAt(nowMs, 0);
        String yesterday = EpgParser.dateKeyAt(nowMs, -1);
        fetch(index, today, epgToday -> {
            if (epgToday != null && epgToday.currentAt(nowSec) != null) {
                cb.onResult(epgToday);
                return;
            }
            fetch(index, yesterday, epgPrev -> {
                if (epgToday != null) {
                    if (epgPrev != null && !epgPrev.programs.isEmpty()) {
                        epgToday.fallbackCurrent = epgPrev.programs.get(epgPrev.programs.size() - 1);
                    }
                    cb.onResult(epgToday);
                } else {
                    cb.onResult(epgPrev);
                }
            });
        });
    }

    static String buildEpgUrl(String code, String date) {
        return "https://api.cntv.cn/epg/getEpgInfoByChannelNew?c=" + code
                + "&serviceId=tvcctv&d=" + date;
    }

    private static String httpRequest(String code, String date) throws Exception {
        return httpRequestUrl(buildEpgUrl(code, date));
    }

    static String httpRequestUrl(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
        try {
            InputStream is = conn.getInputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }
}

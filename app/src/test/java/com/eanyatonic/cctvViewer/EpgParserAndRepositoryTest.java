package com.eanyatonic.cctvViewer;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EpgParserAndRepositoryTest {

    private static final String SAMPLE_JSON =
            "{\"data\":{\"cctv1\":{\"isLive\":\"新闻联播\",\"list\":["
                    + "{\"title\":\"早间新闻\",\"startTime\":1700000000,\"endTime\":1700003600,\"showTime\":\"06:13\"},"
                    + "{\"title\":\"新闻联播\",\"startTime\":1700003600,\"endTime\":1700007200,\"showTime\":\"07:13\"},"
                    + "{\"title\":null,\"startTime\":1700007200,\"endTime\":1700010800,\"showTime\":\"08:13\"}"
                    + "]}}}";

    private static final EpgRepository.Dispatcher SYNC_DISPATCHER = new EpgRepository.Dispatcher() {
        @Override
        public void post(Runnable r) {
            r.run();
        }

        @Override
        public void clear() {
        }
    };

    @Test
    public void parsesValidAndEdgeCaseJson() throws Exception {
        EpgRepository.ChannelEpg epg = EpgParser.parse("cctv1", "20261212", SAMPLE_JSON);
        assertNotNull(epg);
        assertEquals("新闻联播", epg.isLive);
        assertEquals("20261212", epg.date);
        assertEquals(3, epg.programs.size());
        assertEquals("早间新闻", epg.programs.get(0).title);
        assertEquals("", epg.programs.get(2).title); // JSON null cleaned to ""

        // Time lookups
        assertEquals(0, epg.currentIndexAt(1700000500L));
        assertEquals("早间新闻", epg.currentAt(1700000500L).title);
        assertEquals(1, epg.upcomingIndexAt(1700000500L));
        assertEquals("新闻联播", epg.upcomingAt(1700000500L).title);
        assertEquals(-1, epg.currentIndexAt(1699999999L));
        assertNull(epg.currentAt(1699999999L));
        assertEquals(0, epg.upcomingIndexAt(1699999999L));
        assertEquals(-1, epg.upcomingIndexAt(1700020000L));
        assertNull(epg.upcomingAt(1700020000L));

        // Null / missing cases
        assertNull(EpgParser.parse(null, "20261212", SAMPLE_JSON));
        assertNull(EpgParser.parse("cctv1", "20261212", ""));
        assertNull(EpgParser.parse("cctv99", "20261212", SAMPLE_JSON));
        assertNull(EpgParser.parse("cctv1", "20261212", "{}"));
        assertEquals("", EpgParser.cleanJsonString(null, "k"));
        assertEquals("", EpgParser.cleanJsonString(new JSONObject(), null));
    }

    @Test
    public void formatsDatesTimesAndProgress() {
        // 2026-12-12 09:30:00 +0800 -> Saturday (周六)
        long fixedMs = 1797039000000L;
        assertEquals("20261212", EpgParser.dateKeyAt(fixedMs, 0));
        assertEquals("20261211", EpgParser.dateKeyAt(fixedMs, -1));
        assertEquals("20261213", EpgParser.dateKeyAt(fixedMs, 1));
        assertEquals("今天", EpgParser.dateWeekLabelAt(fixedMs, 0));
        assertEquals("明天", EpgParser.dateWeekLabelAt(fixedMs, 1));
        assertEquals("周五", EpgParser.dateWeekLabelAt(fixedMs, -1));
        assertEquals("12-12", EpgParser.dateMdLabelAt(fixedMs, 0));
        assertEquals("09:30", EpgParser.hhmm(fixedMs / 1000L));

        assertEquals(50, EpgParser.progressPercent(100, 200, 150));
        assertEquals(0, EpgParser.progressPercent(100, 200, 50));
        assertEquals(100, EpgParser.progressPercent(100, 200, 300));
        assertEquals(0, EpgParser.progressPercent(200, 200, 200));
        assertEquals(10, EpgParser.remainingMinutes(1600, 1000));
        assertEquals(0, EpgParser.remainingMinutes(900, 1000));

        assertEquals("cctv1", EpgRepository.codeFor(0));
        assertNotNull(EpgRepository.dateKey(0));
        assertEquals("今天", EpgRepository.dateWeekLabel(0));
        assertNotNull(EpgRepository.dateMdLabel(0));
        assertEquals("09:30", EpgRepository.hhmm(fixedMs / 1000L));
        assertTrue(EpgRepository.buildEpgUrl("cctv1", "20261212").contains("c=cctv1&serviceId=tvcctv&d=20261212"));
    }

    @Test
    public void repositoryCachesAndDeduplicatesConcurrentFetches() {
        AtomicInteger calls = new AtomicInteger(0);
        List<Runnable> queued = new ArrayList<>();
        EpgRepository repo = new EpgRepository(
                (code, date) -> {
                    calls.incrementAndGet();
                    return SAMPLE_JSON;
                },
                queued::add,
                SYNC_DISPATCHER,
                () -> 1700001000_000L);

        List<EpgRepository.ChannelEpg> results = new ArrayList<>();
        // Two concurrent requests for the same channel/date -> only 1 backend fetch
        repo.fetch(0, "20261212", results::add);
        repo.fetch(0, "20261212", results::add);
        assertEquals(1, queued.size());
        queued.remove(0).run();

        assertEquals(1, calls.get());
        assertEquals(2, results.size());
        assertNotNull(repo.cached(0, "20261212"));

        // Third request hits memory cache directly (0 extra backend fetches)
        repo.fetch(0, "20261212", results::add);
        assertEquals(1, calls.get());
        assertEquals(3, results.size());

        // Invalid index returns null cleanly
        AtomicReference<EpgRepository.ChannelEpg> invalid = new AtomicReference<>(new EpgRepository.ChannelEpg());
        repo.fetch(-1, "20261212", invalid::set);
        assertNull(invalid.get());

        repo.shutdown();
    }

    @Test
    public void repositoryHandlesOverlayFallbackAndErrors() {
        String todayEmptyNow = "{\"data\":{\"cctv1\":{\"isLive\":\"\",\"list\":["
                + "{\"title\":\"早间\",\"startTime\":1700020000,\"endTime\":1700023600,\"showTime\":\"11:46\"}"
                + "]}}}";
        String yesterdayJson = "{\"data\":{\"cctv1\":{\"isLive\":\"\",\"list\":["
                + "{\"title\":\"昨夜跨年\",\"startTime\":1699990000,\"endTime\":1699999000,\"showTime\":\"23:30\"}"
                + "]}}}";

        EpgRepository repo = new EpgRepository(
                (code, date) -> date.endsWith("14") ? yesterdayJson : todayEmptyNow,
                Runnable::run,
                SYNC_DISPATCHER,
                () -> 1700001000_000L); // 2023-11-15 +0800 -> today has no current program -> fallback to yesterday

        AtomicReference<EpgRepository.ChannelEpg> out = new AtomicReference<>();
        repo.fetchForOverlay(0, out::set);
        assertNotNull(out.get());
        assertNotNull(out.get().fallbackCurrent);
        assertEquals("昨夜跨年", out.get().fallbackCurrent.title);

        // Fetcher error returns null gracefully without caching
        EpgRepository failing = new EpgRepository(
                (code, date) -> {
                    throw new RuntimeException("network down");
                },
                Runnable::run,
                SYNC_DISPATCHER,
                () -> 1700001000_000L);
        AtomicReference<EpgRepository.ChannelEpg> errOut = new AtomicReference<>(new EpgRepository.ChannelEpg());
        failing.fetchForOverlay(0, errOut::set);
        assertNull(errOut.get());
        assertNull(failing.cached(0, EpgParser.dateKeyAt(1700001000_000L, 0)));

        // When today already has a current program, overlay returns immediately without yesterday fetch
        AtomicInteger todayOnlyCalls = new AtomicInteger(0);
        EpgRepository directRepo = new EpgRepository(
                (code, date) -> {
                    todayOnlyCalls.incrementAndGet();
                    return SAMPLE_JSON;
                },
                Runnable::run,
                SYNC_DISPATCHER,
                () -> 1700001000_000L);
        AtomicReference<EpgRepository.ChannelEpg> directOut = new AtomicReference<>();
        directRepo.fetchForOverlay(0, directOut::set);
        assertNotNull(directOut.get());
        assertEquals(1, todayOnlyCalls.get());
        assertNull(directOut.get().fallbackCurrent);
    }

    @Test
    public void testsWallClockHelpersAndHttpRequestLoopback() throws Exception {
        long now = System.currentTimeMillis() / 1000L;
        EpgRepository.ChannelEpg epg = new EpgRepository.ChannelEpg();
        EpgRepository.Program cur = new EpgRepository.Program();
        cur.title = "Now";
        cur.start = now - 600;
        cur.end = now + 600;
        cur.showTime = "10:00";
        EpgRepository.Program nxt = new EpgRepository.Program();
        nxt.title = "Next";
        nxt.start = now + 600;
        nxt.end = now + 1200;
        nxt.showTime = "10:20";
        epg.programs.add(cur);
        epg.programs.add(nxt);

        assertEquals(0, epg.currentIndex());
        assertEquals("Now", epg.current().title);
        assertEquals(1, epg.upcomingIndex());
        assertEquals("Next", epg.upcoming().title);

        // Local TCP HTTP loopback server to test real httpRequestUrl reader without external internet
        try (java.net.ServerSocket server = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            int port = server.getLocalPort();
            Thread t = new Thread(() -> {
                try (java.net.Socket s = server.accept()) {
                    byte[] body = SAMPLE_JSON.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    String header = "HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
                    s.getOutputStream().write(header.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    s.getOutputStream().write(body);
                    s.getOutputStream().flush();
                } catch (Exception ignored) {
                }
            });
            t.start();
            String resp = EpgRepository.httpRequestUrl("http://127.0.0.1:" + port + "/epg");
            t.join(2000);
            assertEquals(SAMPLE_JSON, resp);
        }
    }
}

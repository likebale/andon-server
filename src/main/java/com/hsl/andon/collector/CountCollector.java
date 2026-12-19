package com.hsl.andon.collector;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsl.andon.config.AndonProperties;
import com.hsl.andon.grid.SnapshotBuilder;
import com.hsl.andon.shift.Shift;
import com.hsl.andon.shift.Shifts;
import com.hsl.andon.sse.SseHub;
import com.hsl.andon.sse.TvClient;
import com.hsl.andon.target.TargetService;
import com.hsl.andon.util.Times;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 수집 루프 (서버 한 대가 두 공장 라인 전부 담당).
 *
 * <ul>
 *   <li>15초 칸이 끝날 때마다(+poll_delay_sec) 모든 라인의 카운트를 그 공장 InfluxDB 에서 읽는다.
 *       라인별 조회는 동시에, 각각 시간 제한(timeout_sec)을 두고 하므로
 *       한 공장 회선이 끊겨도 다른 공장 라인은 늦어지지 않는다.</li>
 *   <li>라인별로 최근 약 24시간치 15초 칸 값을 메모리에 들고 있다 (교대 카드 3개용).
 *       처음에는 24시간치를 한 번에 읽고, 그 뒤로는 마지막으로 성공한 칸부터 다시 읽는다.
 *       그래서 회선이 끊겼다 돌아오면 끊긴 동안의 칸이 자동으로 채워진다.</li>
 *   <li>라인별 스냅샷을 만들어 그 라인을 보고 있는 TV(SSE 연결)에 보낸다.</li>
 *   <li>Target(라인별 고정값)은 교대가 바뀔 때와 sync_interval_sec 마다 RDB -> H2 캐시로 옮긴다.</li>
 * </ul>
 */
public class CountCollector implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(CountCollector.class);

    public static final class SiteRuntime {
        final AndonProperties.Site cfg;
        volatile CountSource source;
        volatile ZonedDateTime lastOk;
        volatile String lastError;

        SiteRuntime(AndonProperties.Site cfg, CountSource source) {
            this.cfg = cfg;
            this.source = source;
        }
    }

    public static final class LineRuntime {
        final AndonProperties.Line cfg;
        final SiteRuntime site;
        final Map<Long, Integer> counts = new HashMap<>(); // 전역 칸 번호 -> 수량 (수집 스레드만 씀)
        Long goodUntil; // 이 칸까지는 한 번 이상 읽었음
        volatile ZonedDateTime lastOk;
        volatile String lastError;
        volatile Map<String, Object> snapshot;

        LineRuntime(AndonProperties.Line cfg, SiteRuntime site) {
            this.cfg = cfg;
            this.site = site;
        }

        public Map<String, Object> snapshot() {
            return snapshot;
        }
    }

    private final AndonProperties s;
    private final ZoneId zone;
    private final Clock clock;
    private final TargetService targets;
    private final SseHub hub;
    private final ObjectMapper json;
    final Map<String, SiteRuntime> sites = new LinkedHashMap<>();
    final Map<String, LineRuntime> lines = new LinkedHashMap<>();
    private final ExecutorService fetchPool;
    private ScheduledExecutorService scheduler;
    volatile ZonedDateTime startedAt;
    private volatile ZonedDateTime lastTick;
    private ZonedDateTime shiftStart;

    public CountCollector(AndonProperties s, TargetService targets, SseHub hub, ObjectMapper json, Clock clock) {
        this.s = s;
        this.zone = s.zone();
        this.clock = clock;
        this.targets = targets;
        this.hub = hub;
        this.json = json;
        for (AndonProperties.Site site : s.getSites())
            sites.put(site.getId(), new SiteRuntime(site, CountSource.create(s, site)));
        for (AndonProperties.Line l : s.allLines())
            lines.put(l.getId(), new LineRuntime(l, sites.get(l.getSiteId())));
        AtomicInteger n = new AtomicInteger();
        this.fetchPool = Executors.newFixedThreadPool(Math.max(1, s.getFetchThreads()), r -> {
            Thread t = new Thread(r, "andon-fetch-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        this.startedAt = now();
    }

    public ZonedDateTime now() {
        return ZonedDateTime.now(clock).withZoneSameInstant(zone);
    }

    public LineRuntime line(String id) {
        return lines.get(id);
    }

    public ZonedDateTime lastTick() {
        return lastTick;
    }

    /** 시험용: 공장 소스 바꾸기 (회선 복구 흉내). */
    void replaceSource(String siteId, CountSource src) {
        SiteRuntime rt = sites.get(siteId);
        rt.source.close();
        rt.source = src;
    }

    /** 메모리에 들고 있어야 하는 가장 오래된 칸 (교대 카드 3개 = 최근 3교대). */
    long keepFrom(ZonedDateTime now) {
        ZonedDateTime oldest = null;
        for (Shift sh : Shifts.recent(s, now)) if (oldest == null || sh.start().isBefore(oldest)) oldest = sh.start();
        return Times.slotOf(oldest, s.getSlotSeconds());
    }

    // ---------- 수집 ----------
    private void fetchAll(ZonedDateTime now, long keep) {
        int slot = s.getSlotSeconds();
        long kNow = Times.slotOf(now, slot);
        record Job(LineRuntime rt, long k0, Future<int[]> f) {
        }
        List<Job> jobs = new ArrayList<>();
        for (LineRuntime rt : lines.values()) {
            long k0 = rt.goodUntil == null ? keep : Math.max(keep, rt.goodUntil - s.getLateDataSlots());
            long start = k0 * slot, stop = (kNow + 1) * slot;
            CountSource src = rt.site.source;
            jobs.add(new Job(rt, k0, fetchPool.submit(() -> src.fetch(rt.cfg, start, stop))));
        }
        for (Job j : jobs) {
            LineRuntime rt = j.rt;
            long waitMs = (long) ((rt.site.cfg.getInflux().getTimeoutSec() + 2) * 1000);
            try {
                int[] vals = j.f.get(waitMs, TimeUnit.MILLISECONDS);
                for (int i = 0; i < vals.length; i++) rt.counts.put(j.k0 + i, vals[i]);
                rt.goodUntil = kNow; // 지금 칸은 아직 진행 중이라 다음에도 다시 읽힘
                if (rt.lastError != null) log.info("[{} {}] 카운트 조회 복구", rt.site.cfg.getId(), rt.cfg.getId());
                rt.lastOk = now;
                rt.lastError = null;
            } catch (Exception e) {
                j.f.cancel(true);
                Throwable c = e instanceof java.util.concurrent.ExecutionException && e.getCause() != null ? e.getCause() : e;
                String err = c instanceof TimeoutException || c instanceof java.net.http.HttpTimeoutException
                        ? "시간 초과" : c.getClass().getSimpleName() + (c.getMessage() == null ? " (접속 실패)" : ": " + c.getMessage());
                if (err.length() > 300) err = err.substring(0, 300);
                if (rt.lastError == null) // 처음 실패할 때만 기록 (회선이 끊기면 15초마다 쌓이지 않게)
                    log.warn("[{} {}] 카운트 조회 실패: {}", rt.site.cfg.getId(), rt.cfg.getId(), err);
                rt.lastError = err;
            }
            rt.counts.keySet().removeIf(k -> k < keep); // 오래된 칸 정리
        }
    }

    Map<String, Object> sourceMeta(LineRuntime rt, ZonedDateTime now) {
        ZonedDateTime ref = rt.lastOk != null ? rt.lastOk : startedAt;
        boolean offline = Duration.between(ref, now).toMillis() > s.getOfflineAfterSec() * 1000L;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", rt.lastError == null && rt.lastOk != null);
        m.put("offline", offline);
        m.put("last_ok", Times.iso(rt.lastOk));
        m.put("error", rt.lastError);
        m.put("mode", rt.site.cfg.getInflux().getMode());
        return m;
    }

    private void build(LineRuntime rt, ZonedDateTime now) {
        Map<String, Object> snap = SnapshotBuilder.build(s, rt.site.cfg, rt.cfg, now, rt.counts,
                sh -> targets.get(rt.cfg.getId()), sourceMeta(rt, now));
        rt.snapshot = snap;
        if (hub != null) {
            try {
                hub.publish(rt.cfg.getId(), json.writeValueAsString(snap));
            } catch (Exception e) {
                log.warn("스냅샷 직렬화 실패 {}: {}", rt.cfg.getId(), e.toString());
            }
        }
    }

    public synchronized void tick() {
        ZonedDateTime now = now();
        Shift shift = Shifts.current(s, now);
        if (!shift.start().equals(shiftStart)) { // 교대가 바뀌면 바로 Target 다시 읽기
            shiftStart = shift.start();
            targets.sync();
        }
        long keep = keepFrom(now);
        fetchAll(now, keep);
        // 공장 상태 = 그 공장 라인 중 하나라도 성공했으면 회선 살아 있음
        for (SiteRuntime site : sites.values()) {
            ZonedDateTime best = null;
            int errs = 0, total = 0;
            String firstErr = null;
            for (LineRuntime rt : lines.values()) {
                if (rt.site != site) continue;
                total++;
                if (rt.lastOk != null && (best == null || rt.lastOk.isAfter(best))) best = rt.lastOk;
                if (rt.lastError != null) {
                    errs++;
                    if (firstErr == null) firstErr = rt.lastError;
                }
            }
            site.lastOk = best;
            site.lastError = errs > 0 && errs == total ? firstErr : null;
        }
        for (LineRuntime rt : lines.values()) build(rt, now);
        lastTick = now;
    }

    // ---------- 스케줄 ----------
    public synchronized void start() {
        if (scheduler != null) return;
        scheduler = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "andon-tick");
            t.setDaemon(true);
            return t;
        });
        scheduler.schedule(this::loop, 0, TimeUnit.MILLISECONDS);
        long iv = Math.max(10, s.getTarget().getSyncIntervalSec());
        scheduler.scheduleWithFixedDelay(() -> {
            try {
                targets.sync();
            } catch (Exception e) {
                log.warn("target 동기화 오류", e);
            }
        }, iv, iv, TimeUnit.SECONDS);
        log.info("안돈 수집 시작: 공장 {}곳, 라인 {}개", sites.size(), lines.size());
    }

    private void loop() {
        try {
            tick();
        } catch (Exception e) {
            log.error("tick 실패", e);
        }
        // 다음 칸 경계 + poll_delay_sec 에 맞춰 잠
        long slotMs = s.getSlotSeconds() * 1000L;
        long nowMs = clock.millis();
        long wait = slotMs - (nowMs % slotMs) + (long) (s.getPollDelaySec() * 1000);
        if (wait > slotMs) wait -= slotMs;
        ScheduledExecutorService sch = scheduler;
        if (sch != null && !sch.isShutdown())
            sch.schedule(this::loop, Math.max(500, wait), TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        ScheduledExecutorService sch;
        synchronized (this) {
            sch = scheduler;
            scheduler = null;
        }
        if (sch != null) sch.shutdownNow();
        fetchPool.shutdownNow();
        for (SiteRuntime site : sites.values()) site.source.close();
    }

    // ---------- 상태 ----------
    public Map<String, Object> status() {
        ZonedDateTime now = now();
        List<Map<String, Object>> siteRows = new ArrayList<>();
        for (SiteRuntime site : sites.values()) {
            List<Map<String, Object>> lineRows = new ArrayList<>();
            for (LineRuntime rt : lines.values()) {
                if (rt.site != site) continue;
                Map<String, Object> snap = rt.snapshot;
                Map<String, Object> live = null;
                if (snap != null) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> cards = (List<Map<String, Object>>) snap.get("shifts");
                    for (Map<String, Object> c : cards) if (Boolean.TRUE.equals(c.get("live"))) live = c;
                }
                Map<String, Object> meta = sourceMeta(rt, now);
                List<Map<String, Object>> tvs = new ArrayList<>();
                if (hub != null)
                    for (TvClient c : hub.clients(rt.cfg.getId()))
                        tvs.add(SnapshotBuilder.ordered("ip", c.ip(), "term", c.term(), "since", c.since()));
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rt.cfg.getId());
                row.put("name", rt.cfg.getName());
                row.put("source_ok", meta.get("ok"));
                row.put("offline", meta.get("offline"));
                row.put("last_ok", Times.iso(rt.lastOk));
                row.put("error", rt.lastError);
                row.put("actual", live == null ? null : live.get("actual"));
                row.put("target", live == null ? null : live.get("target"));
                row.put("plan", snap == null ? null : snap.get("target"));
                @SuppressWarnings("unchecked")
                Object stopped = snap == null ? null : ((Map<String, Object>) snap.get("state")).get("stopped");
                row.put("stopped", stopped);
                row.put("tvs", tvs);
                lineRows.add(row);
            }
            boolean offline = siteOffline(site, now);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", site.cfg.getId());
            row.put("name", site.cfg.getName());
            row.put("influx_mode", site.cfg.getInflux().getMode());
            row.put("influx_url", "mock".equals(site.cfg.getInflux().getMode()) ? null : site.cfg.getInflux().getUrl());
            row.put("last_ok", Times.iso(site.lastOk));
            row.put("error", site.lastError);
            row.put("offline", offline);
            row.put("lines", lineRows);
            siteRows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("server", SnapshotBuilder.ordered("name", s.getServer().getName(), "timezone", s.getServer().getTimezone()));
        out.put("started_at", Times.iso(startedAt));
        out.put("last_tick", Times.iso(lastTick));
        out.put("target", SnapshotBuilder.ordered("mode", s.getTarget().getMode(),
                "last_ok", targets.lastOk(), "error", targets.lastError()));
        out.put("sites", siteRows);
        return out;
    }

    public boolean siteOffline(SiteRuntime site, ZonedDateTime now) {
        ZonedDateTime ref = site.lastOk != null ? site.lastOk : startedAt;
        return Duration.between(ref, now).toMillis() > s.getOfflineAfterSec() * 1000L;
    }

    /** 헬스체크용: 공장별 회선 상태. */
    public Map<String, Boolean> sitesOnline() {
        ZonedDateTime now = now();
        Map<String, Boolean> m = new LinkedHashMap<>();
        for (SiteRuntime site : sites.values())
            m.put(site.cfg.getId(), site.lastOk != null
                    && Duration.between(site.lastOk, now).toMillis() <= s.getOfflineAfterSec() * 1000L);
        return m;
    }
}

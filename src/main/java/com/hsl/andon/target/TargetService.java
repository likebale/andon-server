package com.hsl.andon.target;

import com.hsl.andon.config.AndonProperties;
import com.hsl.andon.grid.TargetValue;
import com.hsl.andon.shift.Shift;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Target(목표) 소스와 로컬 캐시.
 *
 * <p>Target 은 라인마다 고정값이다 (시간당, 교대, OCT, OEE). 날짜, 교대가 바뀌어도 같고, 값이 바뀌면 DB 에서 UPDATE 한다.
 * 몇 분마다 RDB 의 andon_line_target 을 한 번 읽어 H2 캐시에 저장하고, 화면 계산은 항상 캐시를 본다.
 * RDB 가 끊겨도 마지막 값으로 동작한다. 동기화 결과에 없는 라인은 캐시에서 지워 andon.yml 의 기본값을 쓴다.
 * 단 쿼리가 0건이면 사고로 보고 캐시를 건드리지 않는다 (lastError 에 남김).
 *
 * <p>쿼리 결과 컬럼: line_id, hourly_target (필수), shift_target, oct_sec, oee_pct (있으면 사용).
 */
public class TargetService implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(TargetService.class);
    private static final DateTimeFormatter UTC_ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX").withZone(ZoneOffset.UTC);

    private final AndonProperties s;
    private final TargetCache cache;
    private final Map<String, TargetValue> memo = new ConcurrentHashMap<>();
    private final ExecutorService rdbPool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "andon-rdb");
        t.setDaemon(true);
        return t;
    });
    private volatile HikariDataSource rdb;
    private volatile String lastOk;
    private volatile String lastError;

    public TargetService(AndonProperties s) {
        this.s = s;
        this.cache = new TargetCache(s.getCachePath());
    }

    public String lastOk() {
        return lastOk;
    }

    public String lastError() {
        return lastError;
    }

    private synchronized HikariDataSource rdb() {
        if (rdb == null) {
            AndonProperties.Target t = s.getTarget();
            HikariConfig c = new HikariConfig();
            c.setPoolName("andon-rdb");
            c.setJdbcUrl(t.getUrl());
            if (!t.getUsername().isEmpty()) c.setUsername(t.getUsername());
            if (!t.getPassword().isEmpty()) c.setPassword(t.getPassword());
            if (!t.getDriverClassName().isEmpty()) c.setDriverClassName(t.getDriverClassName());
            c.setReadOnly(true); // 읽기 전용 계정 사용 권장
            c.setMaximumPoolSize(2);
            c.setMinimumIdle(0);
            c.setConnectionTimeout(Math.max(250, (long) (t.getTimeoutSec() * 1000)));
            c.setInitializationFailTimeout(-1); // 기동 때 RDB 가 없어도 서버는 뜨게
            rdb = new HikariDataSource(c);
        }
        return rdb;
    }

    private static Double dbl(ResultSet rs, Set<String> cols, String name) throws SQLException {
        if (!cols.contains(name)) return null;
        Object v = rs.getObject(name);
        if (v == null) return null;
        if (v instanceof BigDecimal b) return b.doubleValue();
        if (v instanceof Number n) return n.doubleValue();
        return Double.valueOf(v.toString().trim());
    }

    private List<TargetCache.Row> querySql(String now) {
        AndonProperties.Target t = s.getTarget();
        JdbcTemplate jt = new JdbcTemplate(rdb());
        jt.setQueryTimeout((int) Math.ceil(t.getTimeoutSec()));
        return jt.query(t.getQuery(), rs -> {
            ResultSetMetaData md = rs.getMetaData();
            Set<String> cols = new HashSet<>();
            for (int i = 1; i <= md.getColumnCount(); i++) cols.add(md.getColumnLabel(i).toLowerCase());
            if (!cols.contains("line_id") || !cols.contains("hourly_target"))
                throw new SQLException("쿼리 결과에 line_id, hourly_target 컬럼이 있어야 합니다. 받은 컬럼: " + cols);
            List<TargetCache.Row> out = new ArrayList<>();
            while (rs.next()) {
                String id = rs.getString("line_id");
                if (id == null) continue;
                int hourly = rs.getInt("hourly_target");
                Double shift = dbl(rs, cols, "shift_target");
                out.add(new TargetCache.Row(id.trim(), hourly,
                        shift == null ? hourly * s.getShiftHours() : (int) Math.round(shift),
                        dbl(rs, cols, "oct_sec"), dbl(rs, cols, "oee_pct"), now));
            }
            return out;
        });
    }

    /** 교대 인자는 예전 호출과의 호환용이며 쓰지 않는다 (Target 은 교대와 상관없는 고정값). */
    public void sync(List<Shift> ignored) {
        sync();
    }

    /** RDB 에서 모든 라인 Target 을 읽어 캐시에 넣는다. 실패해도 캐시로 계속 동작. */
    public void sync() {
        String now = UTC_ISO.format(Instant.now().truncatedTo(ChronoUnit.SECONDS));
        try {
            List<TargetCache.Row> rows;
            if ("sql".equals(s.getTarget().getMode())) {
                if (s.getTarget().getUrl() == null || s.getTarget().getUrl().isBlank())
                    throw new IllegalStateException("andon.target.url 이 비어 있음 (ANDON_RDB_URL 또는 andon.yml 에 설정, RDB 없이 쓰려면 andon.target.mode: mock) - 캐시/기본값 사용");
                Future<List<TargetCache.Row>> f = rdbPool.submit(() -> querySql(now));
                try {
                    rows = f.get((long) (s.getTarget().getTimeoutSec() * 1000), TimeUnit.MILLISECONDS);
                } catch (TimeoutException e) {
                    f.cancel(true);
                    throw new IllegalStateException("시간 초과");
                }
            } else {
                rows = new ArrayList<>();
                for (AndonProperties.Line l : s.allLines()) {
                    TargetValue d = defaults(l);
                    rows.add(new TargetCache.Row(l.getId(), d.hourly(), d.shift(), d.octSec(), d.oeePct(), now));
                }
            }
            Set<String> known = new HashSet<>(); // 설정에 없는 라인 값은 무시
            for (AndonProperties.Line l : s.allLines()) known.add(l.getId());
            List<TargetCache.Row> mine = rows.stream().filter(r -> known.contains(r.lineId())).toList();
            if (mine.isEmpty()) {
                // 쿼리는 성공했지만 쓸 행이 0건: 실수(use_yn 일괄 변경, 권한, 쿼리 수정 등)일 가능성이 높으므로
                // 전 라인을 기본값으로 떨어뜨리지 않고 캐시(마지막 정상값)를 그대로 쓴다.
                lastError = rows.isEmpty() ? "결과 0건 - 캐시 유지"
                        : "설정 라인과 맞는 line_id 0건 (받은 " + rows.size() + "건) - 캐시 유지";
                log.warn("target 동기화 보류: {}", lastError);
                return;
            }
            List<String> removed = cache.replaceAll(mine);
            lastOk = now;
            lastError = null;
            if (!removed.isEmpty()) log.warn("target 캐시에서 삭제 (DB 결과에 없음): {}", removed);
            Set<String> got = new HashSet<>();
            for (TargetCache.Row r : mine) got.add(r.lineId());
            List<String> fallback = s.allLines().stream().map(AndonProperties.Line::getId).filter(id -> !got.contains(id)).toList();
            if (fallback.isEmpty()) log.info("target 동기화 {}건 (설정 라인 {}개)", mine.size(), known.size());
            else log.info("target 동기화 {}건 (설정 라인 {}개), DB 에 없어 기본값 사용: {}", mine.size(), known.size(), fallback);
        } catch (Exception e) {
            Throwable c = e instanceof java.util.concurrent.ExecutionException && e.getCause() != null ? e.getCause() : e;
            String msg = c.getClass().getSimpleName() + ": " + c.getMessage();
            lastError = msg.length() > 300 ? msg.substring(0, 300) : msg;
            log.warn("target 동기화 실패: {}", lastError);
        } finally {
            memo.clear();
        }
    }

    /** andon.yml 의 라인 기본값. */
    TargetValue defaults(AndonProperties.Line l) {
        int hourly = l.getHourlyTargetDefault();
        int shift = l.getShiftTargetDefault() != null ? l.getShiftTargetDefault() : hourly * s.getShiftHours();
        return new TargetValue(hourly, shift, l.getOctSec(), l.getOeePct(), "default", null, null);
    }

    public TargetValue get(String lineId) {
        TargetValue v = memo.computeIfAbsent(lineId, k -> {
            TargetCache.Row row = cache.get(lineId);
            if (row != null)
                return new TargetValue(row.hourlyTarget(), row.shiftTarget(), row.octSec(), row.oeePct(), "db", row.syncedAt(), null);
            AndonProperties.Line line = s.line(lineId);
            return line == null ? new TargetValue(0, 0, null, null, "default", null, null) : defaults(line);
        });
        return v.withError(lastError);
    }

    /** 화면 계산용 (교대와 상관없이 같은 값). */
    public TargetValue get(String lineId, Shift ignored) {
        return get(lineId);
    }

    @Override
    public void close() {
        rdbPool.shutdownNow();
        if (rdb != null) rdb.close();
        cache.close();
    }
}

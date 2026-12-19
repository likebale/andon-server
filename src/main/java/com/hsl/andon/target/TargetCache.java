package com.hsl.andon.target;

import org.h2.jdbcx.JdbcDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Target 로컬 캐시 (H2 파일 DB). RDB 나 회선이 끊겨도 마지막 값으로 계속 동작하게 한다.
 * 파일: {cachePath}.mv.db. 라인마다 한 행 (날짜, 교대와 상관없는 고정값).
 */
public class TargetCache implements AutoCloseable {

    public record Row(String lineId, int hourlyTarget, int shiftTarget, Double octSec, Double oeePct, String syncedAt) {
    }

    private final JdbcTemplate jdbc;

    public TargetCache(String path) {
        JdbcDataSource ds = new JdbcDataSource();
        if (path == null || path.isBlank() || ":memory:".equals(path)) {
            ds.setURL("jdbc:h2:mem:andon-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        } else {
            Path p = Path.of(path).toAbsolutePath();
            try {
                Files.createDirectories(p.getParent());
            } catch (Exception e) {
                throw new IllegalStateException("캐시 폴더를 만들 수 없습니다: " + p.getParent(), e);
            }
            ds.setURL("jdbc:h2:file:" + p + ";DB_CLOSE_ON_EXIT=FALSE");
        }
        ds.setUser("sa");
        this.jdbc = new JdbcTemplate(ds);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS line_targets(
                  line_id VARCHAR(40) PRIMARY KEY, hourly_target INT, shift_target INT,
                  oct_sec DOUBLE, oee_pct DOUBLE, synced_at VARCHAR(30))""");
    }

    public synchronized void put(List<Row> rows) {
        for (Row r : rows) {
            jdbc.update("MERGE INTO line_targets KEY(line_id) VALUES(?,?,?,?,?,?)",
                    r.lineId(), r.hourlyTarget(), r.shiftTarget(), r.octSec(), r.oeePct(), r.syncedAt());
        }
    }

    /**
     * 캐시를 rows 와 같게 맞춘다: rows 는 MERGE, rows 에 없는 라인은 삭제.
     * 삭제된 라인은 다음 get 부터 andon.yml 기본값으로 돌아간다.
     *
     * @return 삭제된 line_id 목록
     */
    public synchronized List<String> replaceAll(List<Row> rows) {
        put(rows);
        Set<String> keep = new HashSet<>();
        for (Row r : rows) keep.add(r.lineId());
        List<String> removed = new ArrayList<>();
        for (String id : jdbc.queryForList("SELECT line_id FROM line_targets", String.class)) {
            if (!keep.contains(id)) {
                jdbc.update("DELETE FROM line_targets WHERE line_id=?", id);
                removed.add(id);
            }
        }
        return removed;
    }

    /** 마지막으로 받은 값. 한 번도 못 받았으면 null. */
    public synchronized Row get(String lineId) {
        List<Row> rows = jdbc.query(
                "SELECT line_id, hourly_target, shift_target, oct_sec, oee_pct, synced_at FROM line_targets WHERE line_id=?",
                (rs, i) -> new Row(rs.getString(1), rs.getInt(2), rs.getInt(3),
                        (Double) rs.getObject(4), (Double) rs.getObject(5), rs.getString(6)), lineId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    public synchronized void close() {
        try {
            jdbc.execute("SHUTDOWN");
        } catch (Exception ignored) {
            // 이미 닫힘
        }
    }
}

package com.hsl.andon.target;

import com.hsl.andon.TestProps;
import com.hsl.andon.config.AndonProperties;
import com.hsl.andon.grid.TargetValue;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

/** andon_line_target (db/ddl 의 테이블 정의) 을 sql 모드로 읽는다. RDB 대신 H2 사용. */
class TargetServiceTest {

    private static String rdb() throws Exception {
        String url = "jdbc:h2:mem:rdb-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1";
        try (Connection c = DriverManager.getConnection(url, "sa", ""); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE andon_line_target (line_code VARCHAR(20) PRIMARY KEY, hourly_target INT NOT NULL, "
                    + "shift_target INT NOT NULL, oct_sec DECIMAL(6,1), oee_pct DECIMAL(5,1), use_yn CHAR(1) DEFAULT 'Y' NOT NULL)");
            st.execute("INSERT INTO andon_line_target VALUES ('GS-01',370,2970,6.8,70.1,'Y'), ('IS-01',185,1510,20.3,106.4,'N'), "
                    + "('XX-99',1,1,1,1,'Y')"); // 설정에 없는 라인은 무시
        }
        return url;
    }

    private static AndonProperties props(String url, String query) {
        AndonProperties p = TestProps.of(null, null);
        p.getTarget().setMode("sql");
        p.getTarget().setUrl(url);
        p.getTarget().setUsername("sa");
        p.getTarget().setQuery(query);
        return p;
    }

    @Test
    void lineTargetFromDbElseDefault() throws Exception {
        AndonProperties p = props(rdb(), "SELECT line_code AS line_id, hourly_target, shift_target, oct_sec, oee_pct "
                + "FROM andon_line_target WHERE use_yn = 'Y'");
        try (TargetService ts = new TargetService(p)) {
            ts.sync();
            assertNull(ts.lastError());
            TargetValue gs = ts.get("GS-01");
            assertEquals(370, gs.hourly());
            assertEquals(2970, gs.shift());
            assertEquals(6.8, gs.octSec());
            assertEquals(70.1, gs.oeePct());
            assertEquals("db", gs.source());
            TargetValue is = ts.get("IS-01"); // 사용 안 함(N) → andon.yml 기본값
            assertEquals("default", is.source());
            assertEquals(240, is.hourly());
            assertEquals(240 * 8, is.shift());
        }
    }

    @Test
    void optionalColumnsAndCacheWhenRdbDown() throws Exception {
        String url = rdb();
        AndonProperties p = props(url, "SELECT line_code AS line_id, hourly_target FROM andon_line_target");
        p.getTarget().setTimeoutSec(2);
        try (TargetService ts = new TargetService(p)) {
            ts.sync();
            TargetValue gs = ts.get("GS-01");
            assertEquals(370 * 8, gs.shift()); // shift_target 컬럼이 없으면 시간당 x 8
            assertNull(gs.octSec());
            // RDB 가 사라져도 캐시 값 유지
            try (Connection c = DriverManager.getConnection(url, "sa", ""); Statement st = c.createStatement()) {
                st.execute("DROP TABLE andon_line_target");
            }
            ts.sync();
            assertNotNull(ts.lastError());
            assertEquals(370, ts.get("GS-01").hourly());
            assertEquals("db", ts.get("GS-01").source());
        }
    }

    @Test
    void lineRemovedFromDbFallsBackToDefault() throws Exception {
        String url = rdb();
        AndonProperties p = props(url, "SELECT line_code AS line_id, hourly_target, shift_target "
                + "FROM andon_line_target WHERE use_yn = 'Y'");
        try (TargetService ts = new TargetService(p)) {
            exec(url, "UPDATE andon_line_target SET use_yn='Y' WHERE line_code='IS-01'");
            ts.sync();
            assertEquals("db", ts.get("IS-01").source());
            assertEquals(185, ts.get("IS-01").hourly());
            // IS-01 을 DB 에서 빼면 캐시에서도 지워져 andon.yml 기본값으로 돌아간다
            exec(url, "UPDATE andon_line_target SET use_yn='N' WHERE line_code='IS-01'");
            ts.sync();
            assertNull(ts.lastError());
            assertEquals("default", ts.get("IS-01").source());
            assertEquals(240, ts.get("IS-01").hourly());
            assertEquals("db", ts.get("GS-01").source());
        }
    }

    @Test
    void zeroRowsKeepsCache() throws Exception {
        String url = rdb();
        AndonProperties p = props(url, "SELECT line_code AS line_id, hourly_target, shift_target "
                + "FROM andon_line_target WHERE use_yn = 'Y'");
        try (TargetService ts = new TargetService(p)) {
            ts.sync();
            String ok = ts.lastOk();
            assertEquals(370, ts.get("GS-01").hourly());
            // 실수로 전부 N: 0건이면 캐시를 지우지 않고 오류만 남긴다
            exec(url, "UPDATE andon_line_target SET use_yn='N'");
            ts.sync();
            assertNotNull(ts.lastError());
            assertTrue(ts.lastError().contains("0건"));
            assertEquals(ok, ts.lastOk());
            assertEquals("db", ts.get("GS-01").source());
            assertEquals(370, ts.get("GS-01").hourly());
            // 설정 라인과 맞는 행이 없어도(XX-99 만) 같은 처리
            exec(url, "UPDATE andon_line_target SET use_yn='Y' WHERE line_code='XX-99'");
            ts.sync();
            assertTrue(ts.lastError().contains("0건"));
            assertEquals(370, ts.get("GS-01").hourly());
            // DB 가 돌아오면 다음 동기화에서 풀린다
            exec(url, "UPDATE andon_line_target SET use_yn='Y' WHERE line_code='GS-01'");
            ts.sync();
            assertNull(ts.lastError());
        }
    }

    private static void exec(String url, String sql) throws Exception {
        try (Connection c = DriverManager.getConnection(url, "sa", ""); Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }
}

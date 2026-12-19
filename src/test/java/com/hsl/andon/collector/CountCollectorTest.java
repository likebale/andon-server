package com.hsl.andon.collector;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsl.andon.TestProps;
import com.hsl.andon.config.AndonProperties;
import com.hsl.andon.target.TargetService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CountCollectorTest {

    /** 익산 InfluxDB 가 안 되면 익산 라인만 통신 끊김, 군산 라인은 정상. 복구되면 끊긴 구간을 채운다. */
    @Test
    @SuppressWarnings("unchecked")
    void oneSiteDownOnlyItsLinesOffline() {
        AndonProperties s = TestProps.of(null, TestProps.influx("v1", "http://127.0.0.1:9", 1));
        s.setOfflineAfterSec(5);
        try (TargetService ts = new TargetService(s);
             CountCollector e = new CountCollector(s, ts, null, new ObjectMapper(), Clock.systemUTC())) {
            e.startedAt = e.startedAt.minusSeconds(10); // 서버가 10초 전에 시작했다고 침
            e.tick();
            e.tick();
            Map<String, Object> gs = (Map<String, Object>) e.line("GS-01").snapshot().get("source");
            Map<String, Object> is = (Map<String, Object>) e.line("IS-01").snapshot().get("source");
            assertEquals(true, gs.get("ok"));
            assertEquals(false, gs.get("offline"));
            assertEquals(false, is.get("ok"));
            assertEquals(true, is.get("offline"));

            Map<String, Object> st = e.status();
            List<Map<String, Object>> sites = (List<Map<String, Object>>) st.get("sites");
            assertEquals(false, sites.get(0).get("offline"));
            assertEquals(true, sites.get(1).get("offline"));
            assertEquals(Map.of("GS", true, "IS", false), e.sitesOnline());

            // 회선 복구: 익산 소스를 정상 소스로 바꾸면 끊긴 구간(최근 약 24시간)을 채운다
            e.replaceSource("IS", new MockCountSource(15));
            e.tick();
            Map<String, Object> is2 = (Map<String, Object>) e.line("IS-01").snapshot().get("source");
            assertEquals(true, is2.get("ok"));
            assertEquals(false, is2.get("offline"));
            String slots = (String) e.line("IS-01").snapshot().get("slots");
            assertFalse(slots.contains("u"), "복구 후 데이터 없음 칸이 남으면 안 됨");
            assertTrue(e.line("IS-01").counts.size() > 4 * 240);
        }
    }
}

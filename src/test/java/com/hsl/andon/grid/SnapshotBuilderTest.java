package com.hsl.andon.grid;

import com.hsl.andon.TestProps;
import com.hsl.andon.config.AndonProperties;
import com.hsl.andon.shift.Shift;
import com.hsl.andon.shift.Shifts;
import com.hsl.andon.util.Times;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SnapshotBuilderTest {
    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @Test
    void settingsTwoSites() {
        AndonProperties s = TestProps.of(null, null);
        assertEquals(List.of("GS-01", "IS-01"), s.allLines().stream().map(AndonProperties.Line::getId).toList());
        assertEquals("IS", s.line("IS-01").getSiteId());
        assertEquals("군산공장", s.site("GS").getName());
    }

    @Test
    void shiftsNightAndRecent() {
        AndonProperties s = TestProps.of(null, null);
        ZonedDateTime now = ZonedDateTime.of(2026, 12, 15, 2, 30, 0, 0, KST);
        Shift sh = Shifts.current(s, now);
        assertEquals("3교대", sh.name());
        assertEquals(ZonedDateTime.of(2026, 12, 14, 23, 0, 0, 0, KST), sh.start());
        assertEquals("2026-12-14", sh.workDate().toString());
        List<Shift> rec = Shifts.recent(s, now);
        assertEquals(List.of("1교대", "2교대", "3교대"), rec.stream().map(Shift::name).toList());
        assertEquals(ZonedDateTime.of(2026, 12, 14, 7, 0, 0, 0, KST), rec.get(0).start());
        assertEquals("1교대", Shifts.current(s, ZonedDateTime.of(2026, 12, 15, 14, 59, 59, 0, KST)).name());
    }

    @Test
    void classifyRedThreshold() {
        Integer[] counts = {1, 0, 1, 0, 0, 0, 1, 0};
        assertEquals("grgrrrgc", SnapshotBuilder.classify(counts, 7, 1));
        assertEquals("gwgrrrgc", SnapshotBuilder.classify(counts, 7, 3)); // 느린 라인
        assertEquals("ugr", SnapshotBuilder.classify(new Integer[]{null, 1, 0}, 3, 1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotGridCards() {
        AndonProperties s = TestProps.of(null, null);
        AndonProperties.Line line = s.allLines().get(0);
        ZonedDateTime now = ZonedDateTime.of(2026, 12, 15, 7, 5, 5, 0, KST); // 1교대 시작 5분 5초 후 (칸 20)
        long k0 = Times.slotOf(ZonedDateTime.of(2026, 12, 15, 7, 0, 0, 0, KST), 15);
        Map<Long, Integer> counts = new HashMap<>();
        for (long k = k0 - 8 * 240; k < k0; k++) counts.put(k, 1); // 직전 3교대: 시간당 240 = 목표
        for (int i = 0; i < 21; i++) counts.put(k0 + i, i < 10 ? 2 : 0); // 10칸 생산, 10칸 정지, 지금 칸 0
        TargetValue t240 = new TargetValue(240, 1920, null, null, "db", null, null);
        Map<String, Object> snap = SnapshotBuilder.build(s, s.getSites().get(0), line, now, counts, sh -> t240,
                Map.of("ok", true));

        assertEquals(20, snap.get("cur"));
        assertEquals("g".repeat(10) + "r".repeat(10) + "c", ((String) snap.get("slots")).substring(0, 21));
        Map<String, Object> state = (Map<String, Object>) snap.get("state");
        assertEquals(true, state.get("stopped"));
        assertEquals(155, state.get("stopped_sec"));
        List<Map<String, Object>> hours = (List<Map<String, Object>>) snap.get("hours");
        assertEquals(20L, hours.get(0).get("count"));
        assertEquals(150, hours.get(0).get("down_sec"));
        assertEquals(true, hours.get(1).get("future"));

        Map<String, Map<String, Object>> cards = new HashMap<>();
        for (Map<String, Object> c : (List<Map<String, Object>>) snap.get("shifts")) cards.put((String) c.get("name"), c);
        Map<String, Object> live = cards.get("1교대");
        assertEquals(true, live.get("live"));
        assertEquals(20L, live.get("actual"));
        assertEquals(Math.round(240 * 305 / 3600.0), live.get("target"));
        Map<String, Object> night = cards.get("3교대");
        assertEquals(false, night.get("live"));
        assertEquals(1920L, night.get("actual"));
        assertEquals(1920L, night.get("target"));
        assertEquals(true, night.get("ok"));
        assertEquals(8L * 240, cards.get("2교대").get("missing_slots"));

        assertEquals("군산공장", ((Map<String, Object>) snap.get("site")).get("name"));
        assertFalse(snap.containsKey("bars"), "시안 D: 시간대별 막대 데이터 없음");
        assertEquals("2026-12-15T07:05:05+09:00", snap.get("server_time"));
    }

    /** 교대 카드는 교대 목표(Qty per Shift)를 쓰고, 격자의 시간별 행은 시간당 목표를 쓴다. OCT 로 빨강 기준이 정해진다. */
    @Test
    @SuppressWarnings("unchecked")
    void shiftTargetAndOct() {
        AndonProperties s = TestProps.of(null, null);
        AndonProperties.Line line = s.allLines().get(0);
        TargetValue final1 = new TargetValue(185, 1510, 20.3, 106.4, "db", null, null);
        assertEquals(2, SnapshotBuilder.redAfter(line, final1, 15));
        assertEquals(1, SnapshotBuilder.redAfter(line, new TargetValue(165, 1360, 15.0, 70.8, "db", null, null), 15));
        assertEquals(2, SnapshotBuilder.redAfter(line, new TargetValue(165, 1350, 15.2, 71.3, "db", null, null), 15));

        ZonedDateTime now = ZonedDateTime.of(2026, 12, 17, 11, 0, 0, 0, KST); // 1교대 절반(4시간) 지남
        long k0 = Times.slotOf(ZonedDateTime.of(2026, 12, 17, 7, 0, 0, 0, KST), 15);
        Map<Long, Integer> counts = new HashMap<>();
        for (int i = 0; i < 960; i++) counts.put(k0 + i, i % 2 == 0 ? 1 : 0); // 한 칸 걸러 1개: OCT 20초 라인의 정상 리듬
        Map<String, Object> snap = SnapshotBuilder.build(s, s.getSites().get(0), line, now, counts, sh -> final1, Map.of("ok", true));
        Map<String, Object> live = ((List<Map<String, Object>>) snap.get("shifts")).get(0);
        assertEquals(755L, live.get("target")); // 1510 x 4/8
        assertEquals(1510, live.get("target_full")); // 교대 전체 목표는 그대로
        assertEquals(480L, live.get("actual"));
        assertFalse(((String) snap.get("slots")).substring(0, 960).contains("r"), "빈 칸 1개는 빨강이 아님 (OCT 20.3초 → 2칸부터)");
        assertEquals(185L, ((List<Map<String, Object>>) snap.get("hours")).get(0).get("target")); // 시간별 행 목표 = 시간당 목표
        Map<String, Object> tgt = (Map<String, Object>) snap.get("target");
        assertEquals(1510, tgt.get("shift_target"));
        assertEquals(106.4, tgt.get("oee_pct"));
    }
}

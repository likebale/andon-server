package com.hsl.andon.grid;

import com.hsl.andon.config.AndonProperties;
import com.hsl.andon.shift.Shift;
import com.hsl.andon.shift.Shifts;
import com.hsl.andon.util.Times;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 화면(시안 C) 스냅샷 계산. 순수 함수이며 DB 를 모른다.
 *
 * <p>입력 counts 는 {전역 칸 번호: 수량} 이다. 전역 칸 번호 = 에포크초 / slot_seconds.
 * 키가 없으면 "데이터 없음"(조회 실패나 아직 못 읽음)이고, 0 이면 "카운트 없음"이다.
 *
 * <p>화면 두 부분(시안 D)이 모두 같은 counts 에서 계산되므로 숫자가 서로 맞는다.
 * <ol>
 *   <li>교대 카드 3개 : 교대별 실적, 교대 목표(진행 중이면 경과 시간 비례), 달성률</li>
 *   <li>15초 격자    : 현재 교대 8시간 x 240칸, 시간별 행의 목표는 시간당 목표</li>
 * </ol>
 *
 * <p>격자 칸 코드 (slots 문자열의 한 글자):
 * g 카운트 있음 / r 카운트 없음(정지) / w 빈 칸이지만 red_after_empty_slots 미만으로 짧음 /
 * u 데이터 없음(조회 실패 등) / c 지금 진행 중인 칸 / . 아직 오지 않은 칸
 */
public final class SnapshotBuilder {
    private SnapshotBuilder() {
    }

    public static String classify(Integer[] counts, int cur, int redAfter) {
        int n = counts.length;
        char[] codes = new char[n];
        java.util.Arrays.fill(codes, '.');
        int lim = Math.min(cur, n);
        for (int i = 0; i < lim; i++) {
            if (counts[i] == null) codes[i] = 'u';
            else if (counts[i] > 0) codes[i] = 'g';
            else codes[i] = 'e'; // 임시: 빈 칸
        }
        // 빈 칸 묶음 길이로 r / w 결정 (지금 칸은 아직 끝나지 않았으니 묶음에 넣지 않음)
        int i = 0;
        while (i < lim) {
            if (codes[i] != 'e') {
                i++;
                continue;
            }
            int j = i;
            while (j < lim && codes[j] == 'e') j++;
            char mark = (j - i) >= redAfter ? 'r' : 'w';
            for (int k = i; k < j; k++) codes[k] = mark;
            i = j;
        }
        if (cur >= 0 && cur < n) codes[cur] = 'c';
        return new String(codes);
    }

    /** [k0, k1) 칸 합계와 데이터 없는 칸 수. */
    static long[] sumRange(Map<Long, Integer> counts, long k0, long k1) {
        long total = 0, missing = 0;
        for (long k = k0; k < k1; k++) {
            Integer v = counts.get(k);
            if (v == null) missing++;
            else total += v;
        }
        return new long[]{total, missing};
    }

    private static long pyRound(double v) {
        return Math.round(v);
    }

    static List<Map<String, Object>> shiftCards(AndonProperties s, ZonedDateTime now, Map<Long, Integer> counts,
                                                Function<Shift, TargetValue> targets) {
        int slot = s.getSlotSeconds();
        long kNow = Times.slotOf(now, slot);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Shift sh : Shifts.recent(s, now)) {
            boolean live = sh.contains(now);
            long k0 = Times.slotOf(sh.start(), slot);
            long k1 = Math.min(Times.slotOf(sh.end(), slot), kNow + 1);
            long[] r = sumRange(counts, k0, k1);
            TargetValue tv = targets.apply(sh);
            // 교대 목표(Qty per Shift). 진행 중인 교대는 경과 시간 비율만큼
            double ratio = live ? Duration.between(sh.start(), now).toMillis() / (s.getShiftHours() * 3_600_000.0) : 1.0;
            long target = pyRound(tv.shift() * ratio);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("no", sh.no());
            m.put("name", sh.name());
            m.put("start", Times.iso(sh.start()));
            m.put("end", Times.iso(sh.end()));
            m.put("live", live);
            m.put("actual", r[0]);
            m.put("target", target);              // 현재까지 목표 (진행 중이면 경과 비례, 끝난 교대는 전체)
            m.put("target_full", tv.shift());     // 교대 전체 목표 (Qty per Shift)
            m.put("pct", target != 0 ? pyRound(r[0] * 100.0 / target) : 0);
            m.put("ok", r[0] >= target);
            m.put("missing_slots", r[1]);
            m.put("target_source", tv.source());
            out.add(m);
        }
        return out;
    }

    public static Map<String, Object> build(AndonProperties s, AndonProperties.Site site, AndonProperties.Line line,
                                            ZonedDateTime now, Map<Long, Integer> counts,
                                            Function<Shift, TargetValue> targets, Map<String, Object> sourceMeta) {
        int slot = s.getSlotSeconds(), perH = s.slotsPerHour(), n = s.slotsPerShift();
        Shift shift = Shifts.current(s, now);
        TargetValue tv = targets.apply(shift);
        int hourlyTarget = tv.hourly();
        long k0 = Times.slotOf(shift.start(), slot);
        Integer[] grid = new Integer[n];
        for (int i = 0; i < n; i++) grid[i] = counts.get(k0 + i);

        double elapsed = Math.max(0.0, Duration.between(shift.start(), now).toNanos() / 1e9);
        int cur = (int) Math.min(n - 1, Math.floor(elapsed / slot));
        double frac = (elapsed % slot) / slot;
        String codes = classify(grid, cur, redAfter(line, tv, slot));

        // 지금 정지 중인가: 지금 칸 직전까지 빨강이 stop_alert_slots 이상 이어지고 지금 칸도 아직 0
        int trail = 0;
        for (int i = cur - 1; i >= 0 && codes.charAt(i) == 'r'; i--) trail++;
        boolean stopped = trail >= s.getStopAlertSlots() && c(grid, cur) == 0;

        int curH = cur / perH;
        List<Map<String, Object>> hours = new ArrayList<>();
        for (int h = 0; h < s.getShiftHours(); h++) {
            int a = h * perH, b = (h + 1) * perH;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", shift.start().plusHours(h).getHour());
            if (h > curH) {
                m.put("future", true);
                hours.add(m);
                continue;
            }
            long cnt = 0;
            for (int i = a; i < Math.min(b, cur + 1); i++) cnt += c(grid, i);
            long tgt = h < curH ? hourlyTarget : pyRound(hourlyTarget * ((cur - a) + frac) / perH);
            String part = codes.substring(a, b);
            m.put("count", cnt);
            m.put("target", tgt);
            m.put("down_sec", count(part, 'r') * slot);
            m.put("missing_slots", count(part, 'u'));
            m.put("ok", cnt >= tgt);
            hours.add(m);
        }

        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("type", "snapshot");
        snap.put("server_time", Times.iso(now));
        snap.put("timezone", s.getServer().getTimezone());
        snap.put("site", ordered("id", site.getId(), "name", site.getName()));
        snap.put("line", ordered("id", line.getId(), "name", line.getName(), "equipment", line.getEquipment()));
        snap.put("shift", ordered("no", shift.no(), "name", shift.name(),
                "start", Times.iso(shift.start()), "end", Times.iso(shift.end())));
        snap.put("slot_seconds", slot);
        snap.put("slots_per_hour", perH);
        snap.put("cur", cur);
        snap.put("slots", codes);
        snap.put("hours", hours);
        snap.put("shifts", shiftCards(s, now, counts, targets));
        snap.put("state", ordered("stopped", stopped,
                "stopped_sec", stopped ? (int) ((trail + frac) * slot) : 0));
        snap.put("target", tv.meta());
        snap.put("source", sourceMeta);
        return snap;
    }

    /** 빨강 기준 빈 칸 수 = max(설정값, 올림(OCT / 칸 길이)). 예: OCT 20.3초 → 2칸(30초) 비어야 빨강. */
    static int redAfter(AndonProperties.Line line, TargetValue tv, int slot) {
        int n = Math.max(1, line.getRedAfterEmptySlots());
        Double oct = tv.octSec() != null ? tv.octSec() : line.getOctSec();
        if (oct != null && oct > 0) n = Math.max(n, (int) Math.ceil(oct / slot - 1e-9));
        return n;
    }

    private static int c(Integer[] grid, int i) {
        return grid[i] == null ? 0 : grid[i];
    }

    private static int count(String s, char ch) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == ch) n++;
        return n;
    }

    public static Map<String, Object> ordered(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}

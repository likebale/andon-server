package com.hsl.andon.collector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** (창 시작 시각, 값) 목록을 칸 배열로 바꾼다. */
public final class CountMath {
    private CountMath() {
    }

    /** epochSec: 창 시작 시각(초), value: null 가능. */
    public record Point(long epochSec, Double value) {
    }

    /** counter 모드는 앞 칸 하나(index -1)를 더 받아 차분한다. */
    public static int[] toSlots(List<Point> points, long startSec, int n, int slot, boolean counter) {
        Map<Long, Double> vals = new HashMap<>();
        for (Point p : points) vals.put(Math.floorDiv(p.epochSec() - startSec, slot), p.value());
        int[] out = new int[n];
        if (!counter) {
            for (int i = 0; i < n; i++) {
                Double v = vals.get((long) i);
                out[i] = v == null ? 0 : (int) Math.round(v);
            }
            return out;
        }
        Double prev = vals.get(-1L); // 직전 칸의 마지막 누적값
        for (int i = 0; i < n; i++) {
            Double v = vals.get((long) i);
            if (v == null) { // 이 칸에 포인트 없음 = 생산 없음
                out[i] = 0;
                continue;
            }
            if (prev == null) out[i] = 0;
            else if (v >= prev) out[i] = (int) Math.round(v - prev);
            else out[i] = (int) Math.round(v); // 카운터 리셋
            prev = v;
        }
        return out;
    }

    /** InfluxQL / Flux 문자열 이스케이프. */
    public static String esc(String v) {
        return v.replace("\\", "\\\\").replace("'", "\\'").replace("\"", "\\\"");
    }
}

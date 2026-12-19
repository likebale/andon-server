package com.hsl.andon.collector;

import com.hsl.andon.config.AndonProperties;

import java.nio.charset.StandardCharsets;

/**
 * DB 없이 화면을 돌려 보기 위한 결정적 가짜 데이터. 같은 칸은 항상 같은 값.
 * 칸당 0~3개(평균 약 1.5개), 가끔 1~20분 정지.
 */
public class MockCountSource implements CountSource {
    static final int LOOKBACK = 90; // 정지 최대 길이보다 길게
    private final int slot;

    public MockCountSource(int slot) {
        this.slot = slot;
    }

    private static long mix(long z) { // splitmix64
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static long seed(String s) {
        long h = 1125899906842597L;
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) h = 31 * h + b;
        return h;
    }

    static double h(String line, String tag, long j) {
        long x = mix(mix(seed(line) ^ seed(tag) * 0x9E3779B97F4A7C15L) ^ j);
        return (x >>> 11) * 0x1.0p-53;
    }

    public int[] values(String lineId, long k0, long k1) {
        int[] out = new int[(int) (k1 - k0)];
        int rem = 0;
        for (long j = k0 - LOOKBACK; j < k1; j++) {
            if (h(lineId, "stop", j) < 0.006) { // j 칸에서 정지 시작
                boolean big = h(lineId, "big", j) < .25;
                rem = Math.max(rem, 3 + (int) (h(lineId, "len", j) * (big ? 80 : 20)));
            }
            int v;
            if (rem > 0) {
                rem--;
                v = 0;
            } else if (j >= k0) {
                double y = h(lineId, "v", j);
                v = y < .04 ? 0 : y < .58 ? 1 : y < .9 ? 2 : 3;
            } else {
                v = 0;
            }
            if (j >= k0) out[(int) (j - k0)] = v;
        }
        return out;
    }

    @Override
    public int[] fetch(AndonProperties.Line line, long startSec, long stopSec) {
        return values(line.getId(), Math.floorDiv(startSec, slot), Math.floorDiv(stopSec, slot));
    }
}

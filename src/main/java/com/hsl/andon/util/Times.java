package com.hsl.andon.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** 시각 문자열. 화면과 API 는 "2026-12-15T07:00:00+09:00" 형식(초 단위, 공장 시간대)을 쓴다. */
public final class Times {
    public static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private Times() {
    }

    public static String iso(ZonedDateTime t) {
        return t == null ? null : ISO.format(t);
    }

    public static String iso(Instant t, ZoneId zone) {
        return t == null ? null : ISO.format(t.atZone(zone));
    }

    /** 전역 칸 번호 = 에포크초 / slot. */
    public static long slotOf(ZonedDateTime t, int slot) {
        return Math.floorDiv(t.toEpochSecond(), slot);
    }

    public static ZonedDateTime ofSlot(long k, int slot, ZoneId zone) {
        return Instant.ofEpochSecond(k * slot).atZone(zone);
    }
}

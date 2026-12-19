package com.hsl.andon.shift;

import java.time.LocalDate;
import java.time.ZonedDateTime;

/**
 * 교대 한 회차. no 는 1부터.
 * 가정: 작업일자 = 교대 시작 날짜 (3교대 23시 시작이면 그날).
 */
public record Shift(int no, String name, ZonedDateTime start, ZonedDateTime end) {
    public LocalDate workDate() {
        return start.toLocalDate();
    }

    public boolean contains(ZonedDateTime t) {
        return !t.isBefore(start) && t.isBefore(end);
    }
}

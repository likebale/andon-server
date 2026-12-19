package com.hsl.andon.shift;

import com.hsl.andon.config.AndonProperties;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/** 교대 계산. t 는 공장 시간대(ZonedDateTime)여야 한다. */
public final class Shifts {
    private Shifts() {
    }

    /** i 번째 교대가 t 이전(포함)에 가장 최근 시작한 회차. */
    static Shift latestStart(AndonProperties s, int i, ZonedDateTime t) {
        AndonProperties.ShiftDef def = s.getShifts().get(i);
        ZonedDateTime st = t.withHour(def.getStart().getHour()).withMinute(def.getStart().getMinute())
                .withSecond(0).withNano(0);
        if (st.isAfter(t)) st = st.minusDays(1);
        return new Shift(i + 1, def.getName(), st, st.plusHours(s.getShiftHours()));
    }

    /** t 를 포함하는 교대 (가장 늦게 시작한 회차). */
    public static Shift current(AndonProperties s, ZonedDateTime t) {
        Shift best = null;
        for (int i = 0; i < s.getShifts().size(); i++) {
            Shift x = latestStart(s, i, t);
            if (best == null || x.start().isAfter(best.start())) best = x;
        }
        return best;
    }

    /** 화면의 교대 카드용: 교대마다 가장 최근 회차 (설정 순서 = 1, 2, 3교대). */
    public static List<Shift> recent(AndonProperties s, ZonedDateTime now) {
        List<Shift> out = new ArrayList<>();
        for (int i = 0; i < s.getShifts().size(); i++) out.add(latestStart(s, i, now));
        return out;
    }
}

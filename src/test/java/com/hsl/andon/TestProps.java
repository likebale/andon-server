package com.hsl.andon;

import com.hsl.andon.config.AndonProperties;

import java.time.LocalTime;
import java.util.List;

/** 시험용 설정: 군산 1라인, 익산 1라인. */
public final class TestProps {
    private TestProps() {
    }

    public static AndonProperties of(AndonProperties.Influx gs, AndonProperties.Influx is) {
        AndonProperties p = new AndonProperties();
        p.setShifts(List.of(new AndonProperties.ShiftDef("1교대", LocalTime.of(7, 0)),
                new AndonProperties.ShiftDef("2교대", LocalTime.of(15, 0)),
                new AndonProperties.ShiftDef("3교대", LocalTime.of(23, 0))));
        p.setCachePath(":memory:");
        p.setSites(List.of(
                new AndonProperties.Site("GS", "군산공장", gs == null ? new AndonProperties.Influx() : gs,
                        List.of(new AndonProperties.Line("GS-01", "군산 1라인", 240))),
                new AndonProperties.Site("IS", "익산공장", is == null ? new AndonProperties.Influx() : is,
                        List.of(new AndonProperties.Line("IS-01", "익산 1라인", 240)))));
        return p.validate();
    }

    public static AndonProperties.Influx influx(String mode, String url, double timeout) {
        AndonProperties.Influx i = new AndonProperties.Influx();
        i.setMode(mode);
        i.setUrl(url);
        i.setTimeoutSec(timeout);
        return i;
    }
}

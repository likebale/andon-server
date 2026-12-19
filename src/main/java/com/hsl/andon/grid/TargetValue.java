package com.hsl.andon.grid;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 라인 Target. 날짜, 교대와 상관없이 라인마다 고정값 (바뀌면 DB 에서 UPDATE).
 * hourly = 시간당 목표(Qty per Time), shift = 교대 목표(Qty per Shift), octSec = OCT(초), oeePct = OEE(%).
 * source = db (andon_line_target) | default (andon.yml 의 기본값).
 */
public record TargetValue(int hourly, int shift, Double octSec, Double oeePct, String source, String syncedAt, String error) {
    public Map<String, Object> meta() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source", source);
        m.put("hourly_target", hourly);
        m.put("shift_target", shift);
        m.put("oct_sec", octSec);
        m.put("oee_pct", oeePct);
        m.put("synced_at", syncedAt);
        m.put("error", error);
        return m;
    }

    public TargetValue withError(String e) {
        return new TargetValue(hourly, shift, octSec, oeePct, source, syncedAt, e);
    }
}

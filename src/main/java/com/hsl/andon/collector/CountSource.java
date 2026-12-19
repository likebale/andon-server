package com.hsl.andon.collector;

import com.hsl.andon.config.AndonProperties;

/**
 * 생산 카운트 소스 (InfluxDB 1.x / 2.x / 시연용 mock). 공장마다 하나씩 만든다.
 *
 * <p>fetch(line, startSec, stopSec) 는 [start, stop) 구간을 slot_seconds 칸으로 나눠
 * 칸별 생산 수량 배열을 돌려준다. 실패하면 예외를 던진다.
 * start, stop 은 칸 경계(에포크 기준 15초 배수)에 맞춰 들어온다.
 */
public interface CountSource extends AutoCloseable {
    int[] fetch(AndonProperties.Line line, long startSec, long stopSec) throws Exception;

    @Override
    default void close() {
    }

    static CountSource create(AndonProperties s, AndonProperties.Site site) {
        return switch (site.getInflux().getMode()) {
            case "mock" -> new MockCountSource(s.getSlotSeconds());
            case "v1" -> new InfluxV1Source(s.getSlotSeconds(), site.getInflux());
            case "v2" -> new InfluxV2Source(s.getSlotSeconds(), site.getInflux());
            default -> throw new IllegalStateException(
                    "andon.sites[" + site.getId() + "].influx.mode 는 mock | v1 | v2 중 하나여야 합니다: " + site.getInflux().getMode());
        };
    }
}

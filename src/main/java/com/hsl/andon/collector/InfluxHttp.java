package com.hsl.andon.collector;

import com.hsl.andon.config.AndonProperties;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** InfluxDB HTTP 공통. JVM 프록시 설정은 쓰지 않는다 (공장 내부 주소로 바로 접속). */
abstract class InfluxHttp implements CountSource {
    static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    protected final int slot;
    protected final AndonProperties.Influx cfg;
    protected final HttpClient http;
    protected final Duration timeout;

    InfluxHttp(int slot, AndonProperties.Influx cfg) {
        this.slot = slot;
        this.cfg = cfg;
        this.timeout = Duration.ofMillis((long) (cfg.getTimeoutSec() * 1000));
        this.http = HttpClient.newBuilder()
                .proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(timeout)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    static String utc(long epochSec) {
        return UTC.format(Instant.ofEpochSecond(epochSec));
    }

    String base() {
        String u = cfg.getUrl();
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    @Override
    public void close() {
        // java.net.http.HttpClient 는 Java 21 부터 close() 가 있다. 17 에서는 GC 에 맡긴다.
    }
}

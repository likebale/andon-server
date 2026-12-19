package com.hsl.andon.collector;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsl.andon.config.AndonProperties;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** InfluxDB 2.x (Flux, HTTP POST /api/v2/query, CSV 응답). 별도 클라이언트 라이브러리 없이 HTTP 로 호출한다. */
public class InfluxV2Source extends InfluxHttp {
    private static final ObjectMapper JSON = new ObjectMapper();

    public InfluxV2Source(int slot, AndonProperties.Influx cfg) {
        super(slot, cfg);
    }

    String flux(AndonProperties.Line line, long startSec, long stopSec) {
        boolean counter = cfg.counter();
        long qStart = counter ? startSec - slot : startSec;
        String fn = counter ? "last" : "sum";
        return "from(bucket: \"" + CountMath.esc(cfg.getBucket()) + "\")\n"
                + "  |> range(start: " + utc(qStart) + ", stop: " + utc(stopSec) + ")\n"
                + "  |> filter(fn: (r) => r._measurement == \"" + CountMath.esc(cfg.getMeasurement())
                + "\" and r._field == \"" + CountMath.esc(cfg.getField()) + "\")\n"
                + "  |> filter(fn: (r) => r[\"" + CountMath.esc(cfg.getLineTag()) + "\"] == \"" + CountMath.esc(line.tag()) + "\")\n"
                + "  |> aggregateWindow(every: " + slot + "s, fn: " + fn + ", createEmpty: false, timeSrc: \"_start\")\n";
    }

    @Override
    public int[] fetch(AndonProperties.Line line, long startSec, long stopSec) throws Exception {
        String body = JSON.writeValueAsString(Map.of(
                "query", flux(line, startSec, stopSec),
                "type", "flux",
                "dialect", Map.of("header", true, "annotations", List.of(), "delimiter", ",")));
        HttpRequest req = HttpRequest.newBuilder(URI.create(
                        base() + "/api/v2/query?org=" + URLEncoder.encode(cfg.getOrg(), StandardCharsets.UTF_8)))
                .timeout(timeout)
                .header("Authorization", "Token " + cfg.getToken())
                .header("Content-Type", "application/json")
                .header("Accept", "application/csv")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() / 100 != 2)
            throw new IllegalStateException("HTTP " + r.statusCode() + ": " + InfluxV1Source.abbreviate(r.body()));
        int n = (int) ((stopSec - startSec) / slot);
        return CountMath.toSlots(parseCsv(r.body()), startSec, n, slot, cfg.counter());
    }

    /** Flux CSV 응답에서 (_time, _value) 를 뽑는다. 테이블마다 헤더가 다시 나올 수 있다. */
    static List<CountMath.Point> parseCsv(String csv) {
        List<CountMath.Point> out = new ArrayList<>();
        int iTime = -1, iValue = -1;
        for (String raw : csv.split("\r?\n")) {
            if (raw.isBlank()) {
                iTime = iValue = -1; // 다음 줄은 새 헤더
                continue;
            }
            List<String> cols = splitCsv(raw);
            if (cols.contains("_time") && cols.contains("_value")) {
                iTime = cols.indexOf("_time");
                iValue = cols.indexOf("_value");
                continue;
            }
            if (iTime < 0 || cols.size() <= Math.max(iTime, iValue)) continue;
            String t = cols.get(iTime), v = cols.get(iValue);
            if (t.isEmpty()) continue;
            out.add(new CountMath.Point(Instant.parse(t).getEpochSecond(), v.isEmpty() ? null : Double.valueOf(v)));
        }
        return out;
    }

    static List<String> splitCsv(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (q) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    sb.append('"');
                    i++;
                } else if (ch == '"') q = false;
                else sb.append(ch);
            } else if (ch == '"') q = true;
            else if (ch == ',') {
                out.add(sb.toString());
                sb.setLength(0);
            } else sb.append(ch);
        }
        out.add(sb.toString());
        return out;
    }
}

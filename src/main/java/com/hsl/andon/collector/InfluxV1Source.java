package com.hsl.andon.collector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsl.andon.config.AndonProperties;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** InfluxDB 1.x (InfluxQL, HTTP GET /query). */
public class InfluxV1Source extends InfluxHttp {
    private static final ObjectMapper JSON = new ObjectMapper();

    public InfluxV1Source(int slot, AndonProperties.Influx cfg) {
        super(slot, cfg);
    }

    String query(AndonProperties.Line line, long startSec, long stopSec) {
        boolean counter = cfg.counter();
        long qStart = counter ? startSec - slot : startSec;
        String agg = counter ? "last" : "sum";
        return "SELECT " + agg + "(\"" + CountMath.esc(cfg.getField()) + "\") FROM \"" + CountMath.esc(cfg.getMeasurement()) + "\" "
                + "WHERE \"" + CountMath.esc(cfg.getLineTag()) + "\" = '" + CountMath.esc(line.tag()) + "' "
                + "AND time >= '" + utc(qStart) + "' AND time < '" + utc(stopSec) + "' "
                + "GROUP BY time(" + slot + "s) fill(none)";
    }

    @Override
    public int[] fetch(AndonProperties.Line line, long startSec, long stopSec) throws Exception {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("db", cfg.getDatabase());
        p.put("q", query(line, startSec, stopSec));
        p.put("epoch", "s");
        if (!cfg.getUsername().isEmpty()) {
            p.put("u", cfg.getUsername());
            p.put("p", cfg.getPassword());
        }
        String qs = p.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest req = HttpRequest.newBuilder(URI.create(base() + "/query?" + qs)).timeout(timeout).GET().build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() / 100 != 2)
            throw new IllegalStateException("HTTP " + r.statusCode() + ": " + abbreviate(r.body()));
        JsonNode res = JSON.readTree(r.body()).path("results").path(0);
        if (res.has("error")) throw new IllegalStateException(res.get("error").asText());
        List<CountMath.Point> pts = new ArrayList<>();
        for (JsonNode series : res.path("series")) {
            for (JsonNode row : series.path("values")) {
                JsonNode v = row.get(1);
                pts.add(new CountMath.Point(row.get(0).asLong(), v == null || v.isNull() ? null : v.asDouble()));
            }
        }
        int n = (int) ((stopSec - startSec) / slot);
        return CountMath.toSlots(pts, startSec, n, slot, cfg.counter());
    }

    static String abbreviate(String s) {
        return s == null ? "" : s.length() > 200 ? s.substring(0, 200) : s;
    }
}

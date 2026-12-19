package com.hsl.andon.collector;

import com.hsl.andon.TestProps;
import com.hsl.andon.config.AndonProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class CountSourceTest {

    @Test
    void counterModeDiffAndReset() {
        long start = 1_765_756_800L; // 칸 경계
        List<CountMath.Point> pts = List.of(new CountMath.Point(start - 15, 100.0), new CountMath.Point(start, 103.0),
                new CountMath.Point(start + 30, 105.0), new CountMath.Point(start + 45, 2.0));
        assertArrayEquals(new int[]{3, 0, 2, 2}, CountMath.toSlots(pts, start, 4, 15, true));
        assertArrayEquals(new int[]{3, 0, 1}, CountMath.toSlots(List.of(new CountMath.Point(start, 3.0),
                new CountMath.Point(start + 30, 1.0)), start, 3, 15, false));
    }

    @Test
    void mockIsDeterministicAndWindowIndependent() {
        MockCountSource src = new MockCountSource(15);
        int[] a = src.values("GS-01", 1000, 1400);
        int[] b = src.values("GS-01", 1200, 1400);
        assertArrayEquals(Arrays.copyOfRange(a, 200, 400), b);
        assertEquals(400, a.length);
        assertTrue(Arrays.stream(a).anyMatch(v -> v == 0));
        assertTrue(Arrays.stream(a).max().getAsInt() <= 3);
        double avg = Arrays.stream(src.values("IS-03", 0, 20000)).average().orElse(0);
        assertTrue(avg > 1.0 && avg < 2.0, "평균 " + avg);
    }

    @Test
    void influxV1QueryAndParse() throws Exception {
        long start = 1_765_756_800L;
        AtomicReference<String> seenQ = new AtomicReference<>();
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/query", ex -> {
            for (String kv : ex.getRequestURI().getRawQuery().split("&"))
                if (kv.startsWith("q=")) seenQ.set(URLDecoder.decode(kv.substring(2), StandardCharsets.UTF_8));
            byte[] body = ("{\"results\":[{\"statement_id\":0,\"series\":[{\"name\":\"production\",\"columns\":[\"time\",\"sum\"],"
                    + "\"values\":[[" + start + ",2],[" + (start + 30) + ",1]]}]}]}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        srv.start();
        try {
            AndonProperties.Influx cfg = TestProps.influx("v1", "http://127.0.0.1:" + srv.getAddress().getPort(), 3);
            cfg.setDatabase("mes");
            InfluxV1Source src = new InfluxV1Source(15, cfg);
            int[] out = src.fetch(new AndonProperties.Line("GS-01", "x", 0), start, start + 60);
            assertArrayEquals(new int[]{2, 0, 1, 0}, out);
            assertTrue(seenQ.get().contains("GROUP BY time(15s)"), seenQ.get());
            assertTrue(seenQ.get().contains("\"line\" = 'GS-01'"), seenQ.get());
        } finally {
            srv.stop(0);
        }
    }

    @Test
    void influxV2CsvParse() {
        String csv = ",result,table,_start,_stop,_time,_value,_field,_measurement,line\r\n"
                + ",_result,0,2025-12-15T00:00:00Z,2025-12-15T00:01:00Z,2025-12-15T00:00:00Z,2,count,production,GS-01\r\n"
                + ",_result,0,2025-12-15T00:00:00Z,2025-12-15T00:01:00Z,2025-12-15T00:00:30Z,1,count,production,GS-01\r\n"
                + "\r\n";
        List<CountMath.Point> pts = InfluxV2Source.parseCsv(csv);
        long start = java.time.Instant.parse("2025-12-15T00:00:00Z").getEpochSecond();
        assertArrayEquals(new int[]{2, 0, 1, 0}, CountMath.toSlots(pts, start, 4, 15, false));
    }
}

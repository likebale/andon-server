package com.hsl.andon;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.web.client.TestRestTemplate;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 내장 Tomcat 으로 띄워 화면, API, SSE 가 실제로 나오는지 본다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"andon.cache-path=:memory:", "logging.file.name=target/test-andon.log"})
class AndonApplicationTest {
    @LocalServerPort
    int port;
    @Autowired
    TestRestTemplate http;

    private void waitFirstTick() throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            if (http.getForEntity("/health", Map.class).getStatusCode().value() == 200) return;
            Thread.sleep(100);
        }
        fail("첫 수집이 끝나지 않음");
    }

    @Test
    void pagesApiAndSse() throws Exception {
        waitFirstTick();
        Map<?, ?> health = http.getForObject("/health", Map.class);
        assertEquals(true, health.get("ok"));
        assertEquals(Map.of("GS", true, "IS", true), health.get("sites_online"));

        assertEquals(11, http.getForObject("/api/lines", Object[].class).length); // 군산 4 + 익산 7
        Map<?, ?> snap = http.getForObject("/api/lines/IS-07/snapshot", Map.class);
        assertEquals("Final2", ((Map<?, ?>) snap.get("line")).get("name"));
        Map<?, ?> tgt = (Map<?, ?>) snap.get("target");
        assertEquals(185, tgt.get("hourly_target"));
        assertEquals(1530, tgt.get("shift_target"));
        assertEquals(20.0, tgt.get("oct_sec"));
        assertEquals(106.3, tgt.get("oee_pct"));
        assertEquals("익산공장", ((Map<?, ?>) snap.get("site")).get("name"));
        assertEquals(1920, ((String) snap.get("slots")).length());
        assertEquals(404, http.getForEntity("/api/lines/XX-01/snapshot", String.class).getStatusCode().value());

        String page = http.getForObject("/line/GS-01", String.class);
        assertTrue(page.contains("EventSource"));
        assertEquals(404, http.getForEntity("/line/XX-01", String.class).getStatusCode().value());
        assertTrue(http.getForObject("/admin", String.class).contains("/api/status"));

        // SSE: 첫 이벤트로 최신 스냅샷이 바로 온다
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/api/lines/GS-03/stream?term=TV-GS-03")
                .openConnection(Proxy.NO_PROXY);
        c.setReadTimeout(10000);
        assertTrue(c.getContentType().startsWith("text/event-stream"), c.getContentType());
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String line, event = null, data = null;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("event:")) event = line.substring(6).trim();
                if (line.startsWith("data:")) data = line.substring(5).trim();
                if (data != null) break;
            }
            assertEquals("snapshot", event);
            assertTrue(data.contains("\"군산공장\""), "UTF-8 한글이 깨지지 않아야 함");
            // 연결된 TV 가 상태 화면에 보인다
            Map<?, ?> status = http.getForObject("/api/status", Map.class);
            assertTrue(status.toString().contains("TV-GS-03"));
        } finally {
            c.disconnect();
        }
    }
}

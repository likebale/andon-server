package com.hsl.andon.web;

import com.hsl.andon.collector.CountCollector;
import com.hsl.andon.config.AndonProperties;
import com.hsl.andon.sse.SseHub;
import com.hsl.andon.util.Times;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API.
 * <pre>
 *   /api/lines                   라인 목록 (공장별)
 *   /api/lines/{라인ID}/stream   화면용 SSE 스트림 (15초마다 스냅샷)
 *   /api/lines/{라인ID}/snapshot 현재 스냅샷 1회
 *   /api/status                  서버, 데이터 소스, TV 연결 상태
 *   /health                      헬스체크 (모니터링용)
 * </pre>
 */
@RestController
public class ApiController {
    private final AndonProperties props;
    private final CountCollector collector;
    private final SseHub hub;

    public ApiController(AndonProperties props, CountCollector collector, SseHub hub) {
        this.props = props;
        this.collector = collector;
        this.hub = hub;
    }

    private CountCollector.LineRuntime lineOr404(String id) {
        CountCollector.LineRuntime rt = collector.line(id);
        if (rt == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "알 수 없는 라인: " + id);
        return rt;
    }

    @GetMapping("/api/lines")
    public List<Map<String, Object>> lines(HttpServletRequest req) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AndonProperties.Line l : props.allLines()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("site_id", l.getSiteId());
            m.put("site", props.site(l.getSiteId()).getName());
            m.put("id", l.getId());
            m.put("name", l.getName());
            m.put("equipment", l.getEquipment());
            m.put("url", req.getContextPath() + "/line/" + l.getId());
            out.add(m);
        }
        return out;
    }

    @GetMapping("/api/lines/{lineId}/snapshot")
    public Map<String, Object> snapshot(@PathVariable String lineId) {
        Map<String, Object> snap = lineOr404(lineId).snapshot();
        if (snap == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "아직 첫 수집 전입니다");
        return snap;
    }

    /** Server-Sent Events. 브라우저 EventSource 가 끊기면 알아서 재접속한다. */
    @GetMapping(path = "/api/lines/{lineId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String lineId, @RequestParam(defaultValue = "") String term,
                             HttpServletRequest req, HttpServletResponse res) {
        lineOr404(lineId);
        res.setHeader("Cache-Control", "no-cache");
        res.setHeader("X-Accel-Buffering", "no");
        String agent = req.getHeader("User-Agent");
        return hub.subscribe(lineId, clientIp(req), agent == null ? "" : cut(agent, 120), cut(term, 60),
                Times.iso(collector.now()));
    }

    @GetMapping("/api/status")
    public Map<String, Object> status() {
        return collector.status();
    }

    /** 서버가 살아서 15초마다 돌고 있는지. 공장 InfluxDB 회선 상태는 /api/status 에서 본다. */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        ZonedDateTime last = collector.lastTick();
        Map<String, Object> m = new LinkedHashMap<>();
        if (last == null) {
            m.put("ok", false);
            m.put("reason", "첫 수집 전");
            return ResponseEntity.status(503).body(m);
        }
        long age = Duration.between(last, collector.now()).toSeconds();
        boolean ok = age < props.getSlotSeconds() * 4L;
        m.put("ok", ok);
        m.put("last_tick", Times.iso(last));
        m.put("age_sec", age);
        m.put("sites_online", collector.sitesOnline());
        return ResponseEntity.status(ok ? 200 : 503).body(m);
    }

    /** Apache 를 거치면 실제 TV 주소는 X-Forwarded-For 첫 값. */
    static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) return xff.split(",")[0].trim();
        return req.getRemoteAddr();
    }

    private static String cut(String s, int n) {
        return s.length() > n ? s.substring(0, n) : s;
    }
}

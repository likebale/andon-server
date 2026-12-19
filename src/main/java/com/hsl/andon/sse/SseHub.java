package com.hsl.andon.sse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 라인별 SSE 연결 관리. 수집 스레드가 스냅샷 JSON 을 넘기면 그 라인 TV 들에 보낸다.
 * 보내기는 별도 스레드에서 하고, 앞의 전송이 아직 안 끝난 느린 TV 는 이번 스냅샷을 건너뛴다.
 */
public class SseHub implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(SseHub.class);
    private static final MediaType TEXT_UTF8 = new MediaType("text", "plain", StandardCharsets.UTF_8);

    private final Map<String, List<TvClient>> clients = new ConcurrentHashMap<>();
    private final Map<String, String> latest = new ConcurrentHashMap<>();
    private final long timeoutMs;
    private final ExecutorService sender;

    public SseHub(long timeoutMs) {
        this.timeoutMs = timeoutMs;
        AtomicInteger n = new AtomicInteger();
        this.sender = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "andon-sse-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    public SseEmitter subscribe(String lineId, String ip, String agent, String term, String since) {
        SseEmitter em = new SseEmitter(timeoutMs);
        TvClient c = new TvClient(em, ip, agent, term, since);
        List<TvClient> list = clients.computeIfAbsent(lineId, k -> new CopyOnWriteArrayList<>());
        list.add(c);
        Runnable remove = () -> list.remove(c);
        em.onCompletion(remove);
        em.onTimeout(() -> {
            remove.run();
            em.complete();
        });
        em.onError(e -> remove.run());
        try {
            em.send(SseEmitter.event().reconnectTime(5000).comment("connected"));
            String snap = latest.get(lineId);
            if (snap != null) em.send(SseEmitter.event().name("snapshot").data(snap, TEXT_UTF8));
        } catch (Exception e) {
            remove.run();
            em.completeWithError(e);
        }
        return em;
    }

    /** 스냅샷 JSON 을 그 라인 TV 에 보낸다 (수집 스레드에서 호출). */
    public void publish(String lineId, String json) {
        latest.put(lineId, json);
        List<TvClient> list = clients.get(lineId);
        if (list == null) return;
        for (TvClient c : list) {
            if (!c.sending.compareAndSet(false, true)) continue; // 느린 TV: 이번 것은 건너뜀
            sender.execute(() -> {
                try {
                    c.emitter.send(SseEmitter.event().name("snapshot").data(json, TEXT_UTF8));
                } catch (Exception e) {
                    list.remove(c);
                    log.debug("SSE 전송 실패, 연결 제거 {} {}: {}", lineId, c.ip, e.toString());
                    try {
                        c.emitter.completeWithError(e);
                    } catch (Exception ignored) {
                        // 이미 닫힘
                    }
                } finally {
                    c.sending.set(false);
                }
            });
        }
    }

    public List<TvClient> clients(String lineId) {
        return clients.getOrDefault(lineId, List.of());
    }

    @Override
    public void close() {
        for (List<TvClient> list : clients.values())
            for (TvClient c : list) {
                try {
                    c.emitter.complete();
                } catch (Exception ignored) {
                    // 무시
                }
            }
        sender.shutdownNow();
    }
}

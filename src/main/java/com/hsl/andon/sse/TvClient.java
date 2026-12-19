package com.hsl.andon.sse;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.atomic.AtomicBoolean;

/** 라인 화면을 보고 있는 TV(브라우저) 연결 하나. */
public final class TvClient {
    final SseEmitter emitter;
    final String ip;
    final String agent;
    final String term;
    final String since;
    final AtomicBoolean sending = new AtomicBoolean();

    TvClient(SseEmitter emitter, String ip, String agent, String term, String since) {
        this.emitter = emitter;
        this.ip = ip;
        this.agent = agent;
        this.term = term;
        this.since = since;
    }

    public String ip() { return ip; }
    public String term() { return term; }
    public String since() { return since; }
}

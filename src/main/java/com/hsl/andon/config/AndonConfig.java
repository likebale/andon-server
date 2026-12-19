package com.hsl.andon.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsl.andon.AndonApplication;
import com.hsl.andon.collector.CountCollector;
import com.hsl.andon.sse.SseHub;
import com.hsl.andon.target.TargetService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

import java.time.Clock;

/** 서비스 객체 조립. 종료 시 close() 로 스레드와 DB 를 정리한다 (Tomcat 재배포 때 누수 방지). */
@Configuration(proxyBeanMethods = false)
public class AndonConfig {
    private static final Logger log = LoggerFactory.getLogger(AndonConfig.class);

    @Bean
    Clock andonClock() {
        return Clock.systemUTC();
    }

    @Bean(destroyMethod = "close")
    TargetService targetService(AndonProperties props) {
        props.validate();
        return new TargetService(props);
    }

    @Bean(destroyMethod = "close")
    SseHub sseHub(AndonProperties props) {
        return new SseHub(props.getSseTimeoutMin() * 60_000L);
    }

    @Bean(destroyMethod = "close")
    CountCollector countCollector(AndonProperties props, TargetService targets, SseHub hub, ObjectMapper json, Clock clock) {
        return new CountCollector(props.validate(), targets, hub, json, clock);
    }

    @EventListener(ApplicationReadyEvent.class)
    void startCollector(ApplicationReadyEvent ev) {
        AndonProperties p = ev.getApplicationContext().getBean(AndonProperties.class);
        java.nio.file.Path cfg = java.nio.file.Path.of(AndonApplication.usedConfigPath()).toAbsolutePath().normalize();
        if (java.nio.file.Files.isRegularFile(cfg)) log.info("설정 파일: {}", cfg);
        else log.warn("설정 파일 없음: {} - war 안의 기본값(application.yml)으로 동작. -Dandon.config=경로 또는 환경변수 ANDON_CONFIG 로 지정", cfg);
        log.info("설정: 공장 {}, 라인 {}개, Target {}, 캐시 {}", p.getSites().stream().map(x -> x.getId() + "(" + x.getInflux().getMode() + ")").toList(),
                p.allLines().size(), p.getTarget().getMode(), p.getCachePath());
        ev.getApplicationContext().getBean(CountCollector.class).start();
    }
}

package com.hsl.andon;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.web.servlet.support.SpringBootServletInitializer;

import java.nio.file.Path;
import java.util.Map;

/**
 * 안돈 서버 진입점. 외부 Tomcat 10.1 에 war 로 배포한다 (SpringBootServletInitializer).
 * 개발 PC 에서는 {@code java -jar target/andon.war} 로도 띄울 수 있다.
 *
 * <p>설정 파일(라인 목록, InfluxDB, RDB 접속 정보)은 war 밖에 둔다. 찾는 순서:
 * <ol>
 *   <li>JVM 옵션 {@code -Dandon.config=/경로/andon.yml}</li>
 *   <li>환경변수 {@code ANDON_CONFIG}</li>
 *   <li>{@code ${catalina.base}/conf/andon/andon.yml} (Tomcat 인스턴스별)</li>
 *   <li>{@code ./config/andon.yml}</li>
 * </ol>
 * 파일이 없으면 war 안의 application.yml 기본값(mock 데이터)으로 뜬다.
 * JVM 전체에 걸리는 spring.config.* 시스템 속성은 쓰지 않는다. 같은 Tomcat 에 다른 Spring 앱(B안)이 있어도 서로 섞이지 않게 하기 위함.
 */
@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class AndonApplication extends SpringBootServletInitializer {

    public static void main(String[] args) {
        configureBuilder(new SpringApplicationBuilder()).run(args);
    }

    @Override
    protected SpringApplicationBuilder configure(SpringApplicationBuilder builder) {
        return configureBuilder(builder);
    }

    /** 기동할 때 실제로 고른 설정 파일 경로. 내장 Tomcat 이 나중에 catalina.base 를 임시 폴더로 바꾸므로 다시 계산하지 않는다. */
    private static volatile String usedConfigPath;

    static SpringApplicationBuilder configureBuilder(SpringApplicationBuilder b) {
        usedConfigPath = externalConfigPath();
        return b.sources(AndonApplication.class)
                .properties(Map.of("spring.config.additional-location", "optional:file:" + usedConfigPath));
    }

    /** 기동 때 고른 설정 파일 경로 (로그 표시용). */
    public static String usedConfigPath() {
        return usedConfigPath != null ? usedConfigPath : externalConfigPath();
    }

    static String externalConfigPath() {
        String p = System.getProperty("andon.config");
        if (isBlank(p)) p = System.getenv("ANDON_CONFIG");
        if (isBlank(p)) {
            String base = System.getProperty("catalina.base");
            p = isBlank(base) ? "./config/andon.yml" : Path.of(base, "conf", "andon", "andon.yml").toString();
        }
        return p;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}

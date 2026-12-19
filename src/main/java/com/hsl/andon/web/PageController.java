package com.hsl.andon.web;

import com.hsl.andon.config.AndonProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.nio.charset.StandardCharsets;

/**
 * 화면 주소. 모든 주소는 war 의 context 기준이다.
 * A안(별도 인스턴스, ROOT 배포): https://안돈도메인/line/GS-01
 * B안(같은 Tomcat, andon.war):   https://mms-dp.../andon/line/GS-01
 */
@Controller
public class PageController {
    private static final MediaType HTML = new MediaType("text", "html", StandardCharsets.UTF_8);
    private final AndonProperties props;

    public PageController(AndonProperties props) {
        this.props = props;
    }

    /** 상대 주소로 넘긴다 (Apache https 뒤에서도 http:// 로 바뀌지 않게). */
    @GetMapping("/")
    public ResponseEntity<Void> root() {
        return ResponseEntity.status(302).header("Location", "admin").build();
    }

    /** 라인 TV 화면 (키오스크가 띄우는 주소). ?term=호스트이름 을 붙이면 상태 화면에 표시된다. */
    @GetMapping("/line/{lineId}")
    public ResponseEntity<Resource> line(@PathVariable String lineId) {
        if (props.line(lineId) == null) return ResponseEntity.notFound().build();
        return page("static/line.html");
    }

    /** 상태 화면 (어느 TV 가 붙어 있는지, 공장 회선 상태). */
    @GetMapping({"/admin", "/admin/"})
    public ResponseEntity<Resource> admin() {
        return page("static/admin.html");
    }

    private ResponseEntity<Resource> page(String path) {
        return ResponseEntity.ok().contentType(HTML).cacheControl(CacheControl.noCache())
                .body(new ClassPathResource(path));
    }
}

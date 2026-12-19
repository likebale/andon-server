package com.hsl.andon.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 안돈 설정 (application.yml 의 andon.*, 외부 andon.yml 로 덮어씀).
 * 서버 한 대가 두 공장(군산 GS, 익산 IS) 라인을 모두 맡는다.
 * <ul>
 *   <li>sites[*].influx : 공장마다 따로 있는 InfluxDB (생산 카운트)</li>
 *   <li>target          : 본사 RDB 한 곳 (Target)</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "andon")
public class AndonProperties {

    private Server server = new Server();
    private int slotSeconds = 15;
    private int shiftHours = 8;
    private List<ShiftDef> shifts = new ArrayList<>();
    /** 빨강이 이만큼 이어지면 상단 "정지" 표시. */
    private int stopAlertSlots = 4;
    /** 늦게 들어오는 데이터를 위해 다시 읽는 칸 수. */
    private int lateDataSlots = 4;
    /** 칸이 끝난 뒤 조회까지 기다리는 시간. */
    private double pollDelaySec = 2.0;
    /** 이 시간 넘게 공장 InfluxDB 조회가 실패하면 그 공장 라인에 "통신 끊김". */
    private int offlineAfterSec = 45;
    /** Target 캐시(H2 파일 DB) 경로. 확장자 없이. ":memory:" 이면 메모리(시험용). */
    private String cachePath = "./data/andon-cache";
    /** InfluxDB 동시 조회 수. */
    private int fetchThreads = 8;
    /** SSE 연결 한 번의 최대 시간(분). 지나면 끊고 브라우저가 다시 붙는다. */
    private int sseTimeoutMin = 30;
    private Target target = new Target();
    private List<Site> sites = new ArrayList<>();

    // ---------- 계산 값 ----------
    public int slotsPerHour() {
        return 3600 / slotSeconds;
    }

    public int slotsPerShift() {
        return slotsPerHour() * shiftHours;
    }

    public ZoneId zone() {
        return ZoneId.of(server.timezone);
    }

    public List<Line> allLines() {
        List<Line> out = new ArrayList<>();
        for (Site s : sites) out.addAll(s.lines);
        return out;
    }

    public Line line(String id) {
        for (Site s : sites) for (Line l : s.lines) if (l.id.equals(id)) return l;
        return null;
    }

    public Site site(String id) {
        for (Site s : sites) if (s.id.equals(id)) return s;
        return null;
    }

    /** 설정 검사. 잘못되면 기동 실패시켜 바로 알 수 있게 한다. 라인마다 siteId 를 채운다. */
    public AndonProperties validate() {
        if (slotSeconds <= 0 || 3600 % slotSeconds != 0)
            throw new IllegalStateException("andon.slot-seconds 는 3600의 약수여야 합니다");
        if (shifts.isEmpty()) throw new IllegalStateException("andon.shifts 가 비어 있습니다");
        if (sites.isEmpty()) throw new IllegalStateException("andon.sites 가 비어 있습니다");
        Map<String, Boolean> siteIds = new LinkedHashMap<>();
        Map<String, Boolean> lineIds = new LinkedHashMap<>();
        for (Site s : sites) {
            if (siteIds.put(s.id, true) != null) throw new IllegalStateException("공장(site) id 가 중복됩니다: " + s.id);
            for (Line l : s.lines) {
                l.siteId = s.id;
                if (lineIds.put(l.id, true) != null)
                    throw new IllegalStateException("라인 id 가 중복됩니다 (두 공장 전체에서 달라야 함): " + l.id);
            }
        }
        zone();
        return this;
    }

    // ---------- 하위 설정 ----------
    public static class Server {
        private String name = "안돈 서버";
        private String timezone = "Asia/Seoul";

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getTimezone() { return timezone; }
        public void setTimezone(String timezone) { this.timezone = timezone; }
    }

    public static class ShiftDef {
        private String name;
        /** "07:00" 처럼 따옴표로 감싸 적는다. */
        private LocalTime start;

        public ShiftDef() {
        }

        public ShiftDef(String name, LocalTime start) {
            this.name = name;
            this.start = start;
        }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public LocalTime getStart() { return start; }
        public void setStart(LocalTime start) { this.start = start; }
    }

    public static class Influx {
        /** mock: DB 없이 시연용 가짜 데이터 / v1: InfluxQL(1.x) / v2: Flux(2.x). */
        private String mode = "mock";
        private String url = "http://influxdb:8086";
        /** 공장 회선이 끊겼을 때 다른 공장까지 늦어지지 않도록 짧게. */
        private double timeoutSec = 8;
        private String token = "";      // v2
        private String org = "";        // v2
        private String bucket = "";     // v2
        private String database = "";   // v1
        private String username = "";   // v1
        private String password = "";   // v1
        private String measurement = "production";
        private String field = "count";
        private String lineTag = "line";
        /** increment: 포인트 값이 그 순간 생산 수량(합산) / counter: 누적 카운터(차분). */
        private String countMode = "increment";

        public boolean counter() { return "counter".equals(countMode); }

        public String getMode() { return mode; }
        public void setMode(String mode) { this.mode = mode; }
        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public double getTimeoutSec() { return timeoutSec; }
        public void setTimeoutSec(double timeoutSec) { this.timeoutSec = timeoutSec; }
        public String getToken() { return token; }
        public void setToken(String token) { this.token = token; }
        public String getOrg() { return org; }
        public void setOrg(String org) { this.org = org; }
        public String getBucket() { return bucket; }
        public void setBucket(String bucket) { this.bucket = bucket; }
        public String getDatabase() { return database; }
        public void setDatabase(String database) { this.database = database; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public String getMeasurement() { return measurement; }
        public void setMeasurement(String measurement) { this.measurement = measurement; }
        public String getField() { return field; }
        public void setField(String field) { this.field = field; }
        public String getLineTag() { return lineTag; }
        public void setLineTag(String lineTag) { this.lineTag = lineTag; }
        public String getCountMode() { return countMode; }
        public void setCountMode(String countMode) { this.countMode = countMode; }
    }

    public static class Target {
        /** mock | sql. */
        private String mode = "mock";
        /** JDBC URL. MySQL 8.x 예: jdbc:mysql://10.1.0.20:3306/andon?serverTimezone=UTC&characterEncoding=UTF-8 */
        private String url = "";
        private String username = "";
        private String password = "";
        /** 비워 두면 URL 로 드라이버를 고른다. */
        private String driverClassName = "";
        /** 결과 컬럼: line_id, hourly_target (필수), shift_target, oct_sec, oee_pct (선택). 바인드 변수 없음. */
        private String query = "";
        private int syncIntervalSec = 300;
        private double timeoutSec = 10;

        public String getMode() { return mode; }
        public void setMode(String mode) { this.mode = mode; }
        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public String getDriverClassName() { return driverClassName; }
        public void setDriverClassName(String driverClassName) { this.driverClassName = driverClassName; }
        public String getQuery() { return query; }
        public void setQuery(String query) { this.query = query; }
        public int getSyncIntervalSec() { return syncIntervalSec; }
        public void setSyncIntervalSec(int syncIntervalSec) { this.syncIntervalSec = syncIntervalSec; }
        public double getTimeoutSec() { return timeoutSec; }
        public void setTimeoutSec(double timeoutSec) { this.timeoutSec = timeoutSec; }
    }

    public static class Line {
        private String id;
        private String name;
        private String equipment = "";
        /** InfluxDB 태그 값. 없으면 id 사용. */
        private String influxTag;
        /** RDB/캐시에 값이 없을 때 쓰는 시간당 목표 (Qty per Time). */
        private int hourlyTargetDefault = 0;
        /** RDB/캐시에 값이 없을 때 쓰는 교대 목표 (Qty per Shift). 비우면 시간당 x 교대시간. */
        private Integer shiftTargetDefault;
        /** RDB 에 값이 없을 때 쓰는 OCT(초)와 OEE(%). 참고 표시용, OCT 는 빨강 기준에도 쓰임. */
        private Double octSec;
        private Double oeePct;
        /** 빈 칸이 N칸 이상 이어져야 빨강. OCT 가 있으면 올림(OCT / 15초) 과 이 값 중 큰 값을 쓴다. */
        private int redAfterEmptySlots = 1;
        private String siteId = "";

        public Line() {
        }

        public Line(String id, String name, int hourlyTargetDefault) {
            this.id = id;
            this.name = name;
            this.hourlyTargetDefault = hourlyTargetDefault;
        }

        public String tag() {
            return influxTag == null || influxTag.isBlank() ? id : influxTag;
        }

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getEquipment() { return equipment; }
        public void setEquipment(String equipment) { this.equipment = equipment; }
        public String getInfluxTag() { return influxTag; }
        public void setInfluxTag(String influxTag) { this.influxTag = influxTag; }
        public int getHourlyTargetDefault() { return hourlyTargetDefault; }
        public void setHourlyTargetDefault(int v) { this.hourlyTargetDefault = v; }
        public Integer getShiftTargetDefault() { return shiftTargetDefault; }
        public void setShiftTargetDefault(Integer v) { this.shiftTargetDefault = v; }
        public Double getOctSec() { return octSec; }
        public void setOctSec(Double v) { this.octSec = v; }
        public Double getOeePct() { return oeePct; }
        public void setOeePct(Double v) { this.oeePct = v; }
        public int getRedAfterEmptySlots() { return redAfterEmptySlots; }
        public void setRedAfterEmptySlots(int v) { this.redAfterEmptySlots = v; }
        public String getSiteId() { return siteId; }
        public void setSiteId(String siteId) { this.siteId = siteId; }
    }

    public static class Site {
        /** GS, IS. RDB 조회의 :site_id 로도 쓰임. */
        private String id;
        private String name;
        private Influx influx = new Influx();
        private List<Line> lines = new ArrayList<>();

        public Site() {
        }

        public Site(String id, String name, Influx influx, List<Line> lines) {
            this.id = id;
            this.name = name;
            this.influx = influx;
            this.lines = lines;
        }

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public Influx getInflux() { return influx; }
        public void setInflux(Influx influx) { this.influx = influx; }
        public List<Line> getLines() { return lines; }
        public void setLines(List<Line> lines) { this.lines = lines; }
    }

    // ---------- getter/setter ----------
    public Server getServer() { return server; }
    public void setServer(Server server) { this.server = server; }
    public int getSlotSeconds() { return slotSeconds; }
    public void setSlotSeconds(int slotSeconds) { this.slotSeconds = slotSeconds; }
    public int getShiftHours() { return shiftHours; }
    public void setShiftHours(int shiftHours) { this.shiftHours = shiftHours; }
    public List<ShiftDef> getShifts() { return shifts; }
    public void setShifts(List<ShiftDef> shifts) { this.shifts = shifts; }
    public int getStopAlertSlots() { return stopAlertSlots; }
    public void setStopAlertSlots(int stopAlertSlots) { this.stopAlertSlots = stopAlertSlots; }
    public int getLateDataSlots() { return lateDataSlots; }
    public void setLateDataSlots(int lateDataSlots) { this.lateDataSlots = lateDataSlots; }
    public double getPollDelaySec() { return pollDelaySec; }
    public void setPollDelaySec(double pollDelaySec) { this.pollDelaySec = pollDelaySec; }
    public int getOfflineAfterSec() { return offlineAfterSec; }
    public void setOfflineAfterSec(int offlineAfterSec) { this.offlineAfterSec = offlineAfterSec; }
    public String getCachePath() { return cachePath; }
    public void setCachePath(String cachePath) { this.cachePath = cachePath; }
    public int getFetchThreads() { return fetchThreads; }
    public void setFetchThreads(int fetchThreads) { this.fetchThreads = fetchThreads; }
    public int getSseTimeoutMin() { return sseTimeoutMin; }
    public void setSseTimeoutMin(int sseTimeoutMin) { this.sseTimeoutMin = sseTimeoutMin; }
    public Target getTarget() { return target; }
    public void setTarget(Target target) { this.target = target; }
    public List<Site> getSites() { return sites; }
    public void setSites(List<Site> sites) { this.sites = sites; }
}

package com.tchaikop.sbb.controller;

import com.tchaikop.sbb.service.TelegramNotifier;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@EnableScheduling
@SuppressWarnings({"rawtypes", "unchecked"})
public class StartupRadarController {

    private static final String API_BASE =
            "https://apis.data.go.kr/B552735/kisedKstartupService02/getAnnouncementInformation02";
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final long CACHE_MS = 60L * 60L * 1000L; // 1시간 캐시
    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter SHORT_MD = DateTimeFormatter.ofPattern("MM/dd");

    private static final String[] INCLUDE_REGIONS = {
            "전국", "서울", "경기", "수도권", "고양"
    };
    private static final String[] EXCLUDE_REGIONS = {
            "부산", "대구", "광주", "대전", "울산", "세종", "인천",
            "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주"
    };
    private static final String[] EXCLUDE_TARGETS = {
            "청년 전용", "만 39세 이하", "만39세 이하", "대학생", "청소년",
            "고등학생", "중학생", "재학생", "교원", "여성 전용", "시니어 전용",
            "주관기관", "운영기관", "민간전문운영사", "운영사 모집", "액셀러레이터 모집",
            "위탁기관", "수행기관", "전담기관", "평가위원 모집"
    };
    private static final String[] PRIORITY_KEYWORDS = {
            "예비창업", "초기창업", "모두의창업", "모두의 창업",
            "ai", "인공지능", "sw", "소프트웨어", "데이터", "it", "디지털",
            "기술", "r&d", "바이오", "헬스케어", "의료", "센서", "반도체",
            "경진대회", "공모전", "챌린지", "아이디어", "poc", "딥테크"
    };

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(6))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final TelegramNotifier telegramNotifier;

    private volatile List cachedItems = new ArrayList();
    private volatile long lastUpdatedAt = 0L;
    private volatile String lastDateLabel = "";
    private volatile boolean initialized = false;
    private final Set seenIds = new HashSet();

    public StartupRadarController(TelegramNotifier telegramNotifier) {
        this.telegramNotifier = telegramNotifier;
    }

    @GetMapping("/api/startup-radar")
    public Map getRadar() {
        long now = System.currentTimeMillis();
        if (now - lastUpdatedAt > CACHE_MS || cachedItems.isEmpty()) {
            refresh(false);
        }

        Map res = new LinkedHashMap();
        res.put("items", cachedItems);
        res.put("updatedLabel", lastDateLabel);
        res.put("total", cachedItems.size());
        return res;
    }

    // 평일 하루 2회(오전 9시 30분, 오후 5시 30분) 새 공고 확인 후 텔레그램 즉시 알림
    @Scheduled(cron = "0 30 9,17 * * MON-FRI", zone = "Asia/Seoul")
    public void scheduledWeekdayCheck() {
        refresh(true);
    }

    private synchronized void refresh(boolean notifyTelegram) {
        String rawKey = System.getenv("KSTARTUP_API_KEY");
        if (rawKey == null || rawKey.isBlank()) {
            return;
        }
        String keyParam = rawKey.trim();
        if (!keyParam.contains("%")) {
            keyParam = URLEncoder.encode(keyParam, StandardCharsets.UTF_8);
        }

        try {
            String url = API_BASE
                    + "?serviceKey=" + keyParam
                    + "&page=1&perPage=100&returnType=json";

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(12))
                    .header("Accept", "application/json")
                    .header("User-Agent", "Mozilla/5.0")
                    .GET()
                    .build();

            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                String errBody = resp.body() == null ? "" : resp.body().replaceAll("\\s+", " ");
                if (errBody.length() > 300) errBody = errBody.substring(0, 300);
                System.err.println("[StartupRadar] HTTP " + resp.statusCode() + " | body: " + errBody);
                return;
            }

            List parsed = parseAnnouncements(resp.body());
            LocalDate today = LocalDate.now(KST);

            List filtered = new ArrayList();
            for (int i = 0; i < parsed.size(); i++) {
                Map item = (Map) parsed.get(i);
                Map scored = evaluateAndFormat(item, today);
                if (scored != null) {
                    filtered.add(scored);
                }
            }

            filtered.sort(new Comparator() {
                @Override
                public int compare(Object a, Object b) {
                    Map ma = (Map) a;
                    Map mb = (Map) b;
                    int scoreDiff = Integer.compare(toInt(mb.get("score")), toInt(ma.get("score")));
                    if (scoreDiff != 0) return scoreDiff;
                    return Integer.compare(toInt(ma.get("daysLeft")), toInt(mb.get("daysLeft")));
                }
            });

            // 페이징과 알림 누락 방지를 위해 최대 30개까지 보관
            List top = new ArrayList();
            int limit = Math.min(filtered.size(), 30);
            for (int i = 0; i < limit; i++) {
                top.add(filtered.get(i));
            }

            List newlyFound = new ArrayList();
            for (int i = 0; i < top.size(); i++) {
                Map row = (Map) top.get(i);
                String id = str(row.get("id"));
                if (!id.isEmpty() && !seenIds.contains(id)) {
                    seenIds.add(id);
                    if (initialized && notifyTelegram) {
                        newlyFound.add(row);
                    }
                }
            }

            if (!top.isEmpty()) {
                cachedItems = top;
                lastDateLabel = LocalDateTime.now(KST).format(SHORT_MD);
                lastUpdatedAt = System.currentTimeMillis();
                initialized = true;
            }

            if (!newlyFound.isEmpty()) {
                StringBuilder msg = new StringBuilder();
                msg.append("[Tchaikop.AX 신규 창업·공모전]\n");
                int notifyLimit = Math.min(newlyFound.size(), 10);
                for (int i = 0; i < notifyLimit; i++) {
                    Map r = (Map) newlyFound.get(i);
                    String prefix = toInt(r.get("recommendLevel")) >= 3 ? "[강력추천] " : "";
                    msg.append("- ").append(prefix).append(str(r.get("title")))
                       .append(" (").append(str(r.get("deadlineText"))).append(")\n");
                }
                msg.append("\n확인: https://tchaikop-ax-challenge.onrender.com/roadmap");
                telegramNotifier.sendAsync(msg.toString());
            }
        } catch (Exception e) {
            System.err.println("[StartupRadar] Error: " + e.getClass().getSimpleName());
        }
    }

    private Map evaluateAndFormat(Map raw, LocalDate today) {
        String id = firstNonBlank(raw, "pbanc_sn", "pbanc_id");
        String title = firstNonBlank(raw, "biz_pbanc_nm", "pbanc_nm");
        if (title.isEmpty()) return null;

        String org = firstNonBlank(raw, "pbanc_ntrp_nm", "sprv_inst_nm", "excut_inst_nm");
        if (org.isEmpty()) org = "창업진흥원";

        String region = firstNonBlank(raw, "supt_regin");
        String target = firstNonBlank(raw, "aply_trgt", "aply_trgt_ctnt");
        String category = firstNonBlank(raw, "supt_biz_clsfc");
        String endRaw = firstNonBlank(raw, "pbanc_rcpt_end_dt", "rcpt_end_dt");
        String link = firstNonBlank(raw, "detl_pg_url", "biz_gdnc_url", "biz_aply_url");

        String combined = (title + " " + target + " " + category + " " + region).toLowerCase();

        // 제외 대상 및 주관기관·운영사 필터
        for (int i = 0; i < EXCLUDE_TARGETS.length; i++) {
            if (combined.contains(EXCLUDE_TARGETS[i].toLowerCase())) {
                return null;
            }
        }

        // 제목에 타지역명이 명시된 경우 제외 (제목에 서울/경기/수도권/고양/전국이 함께 있으면 유지)
        if (!containsAny(title, INCLUDE_REGIONS) && containsAny(title, EXCLUDE_REGIONS)) {
            return null;
        }

        // API 지역 항목 기준 타지역 전용 제외
        if (!region.isEmpty() && !containsAny(region, INCLUDE_REGIONS) && containsAny(region, EXCLUDE_REGIONS)) {
            return null;
        }

        // 마감일 계산
        int daysLeft = 999;
        String deadlineText = "상시";
        String badge = "모집중";
        String badgeType = "open";

        LocalDate endDate = parseDate(endRaw);
        if (endDate != null) {
            long diff = ChronoUnit.DAYS.between(today, endDate);
            if (diff < 0) {
                return null; // 이미 마감된 공고 제외
            }
            daysLeft = (int) diff;
            deadlineText = "~" + endDate.format(SHORT_MD);
            if (daysLeft <= 10) {
                badge = daysLeft == 0 ? "D-DAY" : "D-" + daysLeft;
                badgeType = "urgent";
            } else if (daysLeft >= 45) {
                badge = "신규";
                badgeType = "new";
            }
        }

        // 우선순위 점수 계산 (예비·초기창업·모두의창업·AI·바이오·공모전 가산점)
        int score = 0;
        for (int i = 0; i < PRIORITY_KEYWORDS.length; i++) {
            if (combined.contains(PRIORITY_KEYWORDS[i])) {
                score += 2;
            }
        }
        if (title.contains("예비창업") || title.contains("초기창업") || title.contains("모두의창업") || title.contains("모두의 창업")) {
            score += 4;
        }
        if (target.contains("예비") || target.contains("3년 이내") || target.contains("초기")) {
            score += 3;
        }

        // 추천 등급 (3: 강력추천, 2: 추천, 1: 일반) - 추후 이모지 연동용
        int recommendLevel = 1;
        if (score >= 8) {
            recommendLevel = 3;
        } else if (score >= 4) {
            recommendLevel = 2;
        }

        if (link.isEmpty() || (!link.startsWith("http://") && !link.startsWith("https://"))) {
            link = "https://www.k-startup.go.kr/";
        }

        Map out = new LinkedHashMap();
        out.put("id", id.isEmpty() ? title : id);
        out.put("title", title);
        out.put("org", org);
        out.put("deadlineText", deadlineText);
        out.put("daysLeft", daysLeft);
        out.put("badge", badge);
        out.put("badgeType", badgeType);
        out.put("url", link);
        out.put("score", score);
        out.put("recommendLevel", recommendLevel);
        return out;
    }

    private boolean containsAny(String text, String[] keywords) {
        if (text == null || text.isEmpty()) return false;
        for (int i = 0; i < keywords.length; i++) {
            if (text.contains(keywords[i])) {
                return true;
            }
        }
        return false;
    }

    private List parseAnnouncements(String json) {
        List items = new ArrayList();
        if (json == null || json.isEmpty()) return items;

        int dataIdx = json.indexOf("\"data\"");
        if (dataIdx < 0) return items;
        int arrStart = json.indexOf('[', dataIdx);
        if (arrStart < 0) return items;

        int i = arrStart + 1;
        int len = json.length();
        while (i < len) {
            while (i < len && Character.isWhitespace(json.charAt(i))) i++;
            if (i >= len || json.charAt(i) == ']') break;
            if (json.charAt(i) == '{') {
                int objEnd = findMatchingBrace(json, i);
                if (objEnd < 0) break;
                String objStr = json.substring(i, objEnd + 1);
                Map row = parseFlatObject(objStr);
                if (!row.isEmpty()) {
                    items.add(row);
                }
                i = objEnd + 1;
            } else {
                i++;
            }
        }
        return items;
    }

    private int findMatchingBrace(String s, int start) {
        int depth = 0;
        boolean inStr = false;
        boolean esc = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) {
                    esc = false;
                } else if (c == '\\') {
                    esc = true;
                } else if (c == '"') {
                    inStr = false;
                }
            } else {
                if (c == '"') inStr = true;
                else if (c == '{') depth++;
                else if (c == '}') {
                    depth--;
                    if (depth == 0) return i;
                }
            }
        }
        return -1;
    }

    private Map parseFlatObject(String obj) {
        Map map = new HashMap();
        String[] keys = {
                "pbanc_sn", "pbanc_id", "biz_pbanc_nm", "pbanc_nm",
                "pbanc_ntrp_nm", "sprv_inst_nm", "excut_inst_nm",
                "supt_regin", "aply_trgt", "aply_trgt_ctnt",
                "supt_biz_clsfc", "pbanc_rcpt_end_dt", "rcpt_end_dt",
                "detl_pg_url", "biz_gdnc_url", "biz_aply_url"
        };
        for (int i = 0; i < keys.length; i++) {
            String val = extractJsonValue(obj, keys[i]);
            if (!val.isEmpty()) {
                map.put(keys[i], val);
            }
        }
        return map;
    }

    private String extractJsonValue(String json, String key) {
        String quotedKey = "\"" + key + "\"";
        int keyIdx = json.indexOf(quotedKey);
        if (keyIdx < 0) return "";
        int colon = json.indexOf(':', keyIdx + quotedKey.length());
        if (colon < 0) return "";
        int p = colon + 1;
        while (p < json.length() && Character.isWhitespace(json.charAt(p))) p++;
        if (p >= json.length()) return "";

        char ch = json.charAt(p);
        if (ch == 'n') {
            return "";
        }
        if (ch == '"') {
            StringBuilder sb = new StringBuilder();
            boolean esc = false;
            for (int i = p + 1; i < json.length(); i++) {
                char c = json.charAt(i);
                if (esc) {
                    switch (c) {
                        case 'n' -> sb.append(' ');
                        case 'r' -> sb.append(' ');
                        case 't' -> sb.append(' ');
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case '/' -> sb.append('/');
                        case 'u' -> {
                            if (i + 4 < json.length()) {
                                try {
                                    sb.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                                    i += 4;
                                } catch (NumberFormatException ignored) {}
                            }
                        }
                        default -> sb.append(c);
                    }
                    esc = false;
                } else if (c == '\\') {
                    esc = true;
                } else if (c == '"') {
                    break;
                } else {
                    sb.append(c);
                }
            }
            return sb.toString().trim();
        }
        int end = p;
        while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '}') end++;
        return json.substring(p, end).trim();
    }

    private LocalDate parseDate(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() >= 8) {
            try {
                return LocalDate.parse(digits.substring(0, 8), YYYYMMDD);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private String firstNonBlank(Map m, String... keys) {
        for (int i = 0; i < keys.length; i++) {
            String v = str(m.get(keys[i]));
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private int toInt(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        return 0;
    }
}

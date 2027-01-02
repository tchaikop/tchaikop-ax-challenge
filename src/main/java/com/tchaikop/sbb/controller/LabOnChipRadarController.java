package com.tchaikop.sbb.controller;

import com.tchaikop.sbb.service.TelegramNotifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@SuppressWarnings({"rawtypes", "unchecked"})
public class LabOnChipRadarController {

    private static final String UNIST_NOTICE_URL =
            "https://adm-g.unist.ac.kr/admg/community/notice.do";
    private static final String LAB_JOIN_URL =
            "https://www.fruits-unist.com/join-us";

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final long CACHE_MS = 60L * 60L * 1000L; // 1시간 캐시
    private static final DateTimeFormatter SHORT_MD = DateTimeFormatter.ofPattern("MM/dd");

    private static final Pattern TR_PATTERN =
            Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern NOTICE_LINK_PATTERN =
            Pattern.compile("<a[^>]*href=[\"']([^\"']*articleNo=(\\d+)[^\"']*)[\"'][^>]*>(.*?)</a>",
                    Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE_PATTERN =
            Pattern.compile("(20\\d{2}\\.\\d{2}\\.\\d{2})");
    private static final Pattern SCRIPT_STYLE_PATTERN =
            Pattern.compile("<(script|style)[^>]*>.*?</\\1>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_PATTERN =
            Pattern.compile("<[^>]+>");

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final TelegramNotifier telegramNotifier;

    private volatile Map cachedLabItem = null;
    private volatile List cachedNotices = new ArrayList();
    private volatile long lastUpdatedAt = 0L;
    private volatile String lastDateLabel = "";
    private volatile boolean initialized = false;
    private volatile String lastLabHash = "";
    private volatile boolean labRecentlyUpdated = false;
    private final Set seenArticleNos = new HashSet();

    public LabOnChipRadarController(TelegramNotifier telegramNotifier) {
        this.telegramNotifier = telegramNotifier;
    }

    @GetMapping("/api/lab-radar")
    public Map getLabRadar(Authentication authentication) {
        long now = System.currentTimeMillis();
        if (now - lastUpdatedAt > CACHE_MS || cachedLabItem == null || cachedNotices.isEmpty()) {
            refresh(false);
        }

        boolean isAdmin = isAdminUser(authentication);

        Map labOut = null;
        if (cachedLabItem != null) {
            labOut = formatForViewer(cachedLabItem, isAdmin);
        }

        List noticesOut = new ArrayList();
        for (Object obj : cachedNotices) {
            noticesOut.add(formatForViewer((Map) obj, isAdmin));
        }

        Map res = new LinkedHashMap();
        res.put("labItem", labOut);
        res.put("notices", noticesOut);
        res.put("updatedLabel", lastDateLabel);
        res.put("totalNotices", noticesOut.size());
        res.put("isAdmin", isAdmin);
        return res;
    }

    private Map formatForViewer(Map raw, boolean isAdmin) {
        Map copy = new LinkedHashMap();
        copy.put("id", raw.get("id"));
        copy.put("sourceType", raw.get("sourceType"));
        copy.put("dateText", raw.get("dateText"));
        copy.put("badge", raw.get("badge"));
        copy.put("badgeType", raw.get("badgeType"));
        copy.put("isTop", Boolean.TRUE.equals(raw.get("isTop")));
        if (isAdmin) {
            copy.put("title", raw.get("title"));
            copy.put("org", raw.get("org"));
            copy.put("url", raw.get("url"));
        } else {
            copy.put("title", maskSensitive(str(raw.get("title"))));
            copy.put("org", maskSensitive(str(raw.get("org"))));
            copy.put("url", null);
        }
        return copy;
    }

    // 매일 오전 10시, 오후 6시(한국 시각) 확인 후 새 공지·연구실 변경 시 텔레그램 알림
    @Scheduled(cron = "0 0 10,18 * * *", zone = "Asia/Seoul")
    public void scheduledCheck() {
        refresh(true);
    }

    private synchronized void refresh(boolean notifyTelegram) {
        List notifyLines = new ArrayList();
        boolean fetchedAny = false;

        // 1. 조윤경 교수님 연구실 상시 모집 페이지 변경 감지
        try {
            String labHtml = fetchWithRetry(LAB_JOIN_URL, 3);
            if (labHtml != null && !labHtml.isBlank()) {
                String snippet = extractLabSnippet(labHtml);
                String hash = sha256(snippet);
                boolean hasGrad = snippet.contains("대학원") || snippet.toLowerCase().contains("graduate");
                boolean hasRecruit = snippet.contains("모집") || snippet.toLowerCase().contains("recruiting");

                if (!lastLabHash.isEmpty() && !lastLabHash.equals(hash) && initialized) {
                    labRecentlyUpdated = true;
                    if (notifyTelegram) {
                        notifyLines.add("- [연구실 신규 변동] 조윤경 교수님 연구실 모집 안내가 업데이트됐어요.\n  링크: " + LAB_JOIN_URL);
                    }
                }
                lastLabHash = hash;

                Map labRow = new LinkedHashMap();
                labRow.put("id", "lab-join-us");
                labRow.put("sourceType", "lab");
                labRow.put("title", labRecentlyUpdated
                        ? "조윤경 교수님 연구실 모집 안내 신규 업데이트 감지"
                        : (hasGrad
                            ? "조윤경 교수님 연구실 모집 안내 (박사후연구원 모집 · 대학원생 상시 문의)"
                            : "조윤경 교수님 연구실 모집 페이지 모니터링 중"));
                labRow.put("org", "UNIST 바이오메디컬공학과 · FRUITS Lab");
                labRow.put("dateText", labRecentlyUpdated ? "신규" : "상시");
                labRow.put("badge", labRecentlyUpdated ? "★ 신규 변동" : (hasRecruit ? "연구실 상시" : "감시중"));
                labRow.put("badgeType", labRecentlyUpdated ? "top" : "lab");
                labRow.put("isTop", labRecentlyUpdated);
                labRow.put("url", LAB_JOIN_URL);
                cachedLabItem = labRow;
                fetchedAny = true;
            }
        } catch (Exception e) {
            System.err.println("[LabOnChipRadar] Lab page error: " + e.getClass().getSimpleName() + " - " + e.getMessage());
        }

        // 일시적 통신 실패 시에도 상단 연구실 현황 박스가 사라지지 않도록 기본 상태 유지
        if (cachedLabItem == null) {
            Map fallback = new LinkedHashMap();
            fallback.put("id", "lab-join-us");
            fallback.put("sourceType", "lab");
            fallback.put("title", "조윤경 교수님 연구실 모집 페이지 모니터링 중 (다음 주기 자동 확인)");
            fallback.put("org", "UNIST 바이오메디컬공학과 · FRUITS Lab");
            fallback.put("dateText", "대기");
            fallback.put("badge", "연구실 감시");
            fallback.put("badgeType", "lab");
            fallback.put("isTop", false);
            fallback.put("url", LAB_JOIN_URL);
            cachedLabItem = fallback;
        }

        // 2. UNIST 대학원 입학 공지사항 크롤링 (최대 10개 보관 → 화면 2개씩 페이징)
        try {
            String noticeHtml = fetchWithRetry(UNIST_NOTICE_URL, 3);
            if (noticeHtml != null && !noticeHtml.isBlank()) {
                List notices = parseUnistNotices(noticeHtml);
                for (Object obj : notices) {
                    Map row = (Map) obj;
                    String articleNo = str(row.get("id"));
                    if (!articleNo.isEmpty() && !seenArticleNos.contains(articleNo)) {
                        seenArticleNos.add(articleNo);
                        if (initialized && notifyTelegram) {
                            String prefix = Boolean.TRUE.equals(row.get("isTop")) ? "[★ 중요 · 2027 모집] " : "[신규 공지] ";
                            notifyLines.add("- " + prefix + str(row.get("title"))
                                    + " (" + str(row.get("dateText")) + ")\n  링크: " + str(row.get("url")));
                        }
                    }
                }
                if (!notices.isEmpty()) {
                    cachedNotices = notices;
                    fetchedAny = true;
                }
            }
        } catch (Exception e) {
            System.err.println("[LabOnChipRadar] UNIST notice error: " + e.getClass().getSimpleName() + " - " + e.getMessage());
        }

        if (fetchedAny) {
            lastDateLabel = LocalDateTime.now(KST).format(SHORT_MD);
            lastUpdatedAt = System.currentTimeMillis();
            initialized = true;
        }

        if (!notifyLines.isEmpty()) {
            StringBuilder msg = new StringBuilder();
            msg.append("[Tchaikop.AX Lab on a chip 레이더]\n");
            for (Object line : notifyLines) {
                msg.append(str(line)).append("\n");
            }
            msg.append("\n확인: https://tchaikop-ax-challenge.onrender.com/roadmap");
            telegramNotifier.sendAsync(msg.toString());
        }
    }

    private List parseUnistNotices(String html) {
        List list = new ArrayList();
        Matcher trMatcher = TR_PATTERN.matcher(html);
        while (trMatcher.find() && list.size() < 10) {
            String rowHtml = trMatcher.group(1);
            Matcher linkMatcher = NOTICE_LINK_PATTERN.matcher(rowHtml);
            if (!linkMatcher.find()) continue;

            String href = unescapeHtml(linkMatcher.group(1)).trim();
            String articleNo = linkMatcher.group(2).trim();
            String title = cleanHtml(linkMatcher.group(3));
            if (title.isEmpty()) continue;

            String fullUrl = href.startsWith("http")
                    ? href
                    : "https://adm-g.unist.ac.kr/admg/community/notice.do" + (href.startsWith("?") ? href : "?" + href);

            String dateText = "공지";
            Matcher dm = DATE_PATTERN.matcher(rowHtml);
            if (dm.find()) {
                dateText = dm.group(1);
            }

            boolean is2027 = title.contains("2027");
            boolean isFall = title.contains("후기");
            boolean isPhdOrRecruit = title.contains("박사") || (title.contains("모집") && title.contains("신입생"));
            boolean isTop = (is2027 && isFall) || (is2027 && title.contains("박사") && title.contains("모집"));
            boolean isAdmission = title.contains("모집") || title.contains("입학") || title.contains("대학원") || isPhdOrRecruit;

            Map row = new LinkedHashMap();
            row.put("id", articleNo);
            row.put("sourceType", "admission");
            row.put("title", title);
            row.put("org", "UNIST 대학원입학팀");
            row.put("dateText", dateText);
            row.put("badge", isTop ? "★ 2027 모집" : (isAdmission ? "입학공지" : "일반공지"));
            row.put("badgeType", isTop ? "top" : "open");
            row.put("isTop", isTop);
            row.put("url", fullUrl);
            list.add(row);
        }
        return list;
    }

    private String fetchWithRetry(String url, int maxAttempts) throws Exception {
        Exception lastErr = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(12))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7")
                        .header("Accept-Encoding", "identity")
                        .GET()
                        .build();
                HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                    return resp.body();
                }
                System.err.println("[LabOnChipRadar] HTTP " + resp.statusCode() + " for " + url + " (attempt " + attempt + ")");
            } catch (Exception e) {
                lastErr = e;
                System.err.println("[LabOnChipRadar] Attempt " + attempt + " failed for " + url + ": " + e.getClass().getSimpleName());
            }
        }
        if (lastErr != null) throw lastErr;
        return "";
    }

    private String extractLabSnippet(String html) {
        String text = cleanHtml(html);
        int idx = text.indexOf("조윤경 교수 연구실");
        if (idx < 0) idx = text.toLowerCase().indexOf("postdoctoral");
        if (idx < 0) return text.length() > 500 ? text.substring(0, 500) : text;
        int start = Math.max(0, idx - 50);
        int end = Math.min(text.length(), idx + 450);
        return text.substring(start, end);
    }

    private String maskSensitive(String input) {
        if (input == null || input.isEmpty()) return "";
        String s = input;
        s = s.replaceAll("(?i)ykcho@unist\\.ac\\.kr", "***@***.***");
        s = s.replaceAll("(?i)yoon[-\\s]?kyoung\\s+cho", "*** 교수님");
        s = s.replaceAll("(?i)prof\\.?\\s*cho", "*** 교수님");
        s = s.replaceAll("조윤경\\s*교수님?", "*** 교수님");
        s = s.replaceAll("조윤경", "***");
        s = s.replaceAll("(?i)fruits\\s*lab", "*** 연구실");
        s = s.replaceAll("(?i)fruits", "***");
        s = s.replaceAll("울산과학기술원", "***과학기술원");
        s = s.replaceAll("울산과기원", "***과기원");
        s = s.replaceAll("(?i)unist", "***");
        s = s.replaceAll("(?i)[a-z0-9.-]*unist\\.ac\\.kr", "***");
        s = s.replaceAll("(?i)[a-z0-9.-]*fruits-unist\\.com", "***");
        return s;
    }

    private boolean isAdminUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    private String cleanHtml(String html) {
        if (html == null) return "";
        String s = SCRIPT_STYLE_PATTERN.matcher(html).replaceAll(" ");
        s = TAG_PATTERN.matcher(s).replaceAll(" ");
        s = unescapeHtml(s);
        return s.replaceAll("\\s+", " ").trim();
    }

    private String unescapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ");
    }

    private String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(input.hashCode());
        }
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }
}

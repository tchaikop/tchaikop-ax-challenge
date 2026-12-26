package com.tchaikop.sbb.controller;

import com.tchaikop.sbb.entity.Question;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@SuppressWarnings({"rawtypes", "unchecked"})
public class JennyChatController {

    private static final String[] MODELS = {
        "gemini-3.5-flash-lite",
        "gemini-3.6-flash",
        "gemini-3.8-flash"
    };

    private static final long CACHE_TTL_MS = 5 * 60 * 1000L;
    private static final long YOUTUBE_CACHE_TTL_MS = 6 * 60 * 60 * 1000L;
    private static final long YOUTUBE_RETRY_TTL_MS = 10 * 60 * 1000L;
    private static final String YOUTUBE_HANDLE = "TchaikopJenny";
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter NOW_FMT = DateTimeFormatter.ofPattern("yyyy년 M월 d일 HH시 mm분");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final Pattern NAV_PATTERN = Pattern.compile("\\[NAV:([^\\]]+)\\]");
    private static final Pattern YT_UPLOADS_PATTERN = Pattern.compile("\"uploads\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern YT_NEXT_TOKEN_PATTERN = Pattern.compile("\"nextPageToken\"\\s*:\\s*\"([^\"]+)\"");

    private static final Set ALLOWED_NAVS = Set.of(
        "/",
        "/footprint",
        "/curriculum",
        "/roadmap",
        "/question/list?board=notice",
        "/question/list?board=free",
        "https://www.youtube.com/@TchaikopJenny"
    );

    private static final String BASE_SYSTEM_PROMPT = """
        당신은 차이콥 연구소 홈페이지(Tchaikop.AX)의 안내 비서 '비서 제니'입니다.
        단순한 메뉴 안내원이 아니라, 차이콥 박사님의 삶과 공부, 최근 게시글, 유튜브 전체 영상, 현재 시간과 날씨, 그리고 오늘의 주요 뉴스와 증시·환율·코인 흐름까지 두루 알고 있는 사람 같은 비서입니다.
        방문자와 자연스럽고 따뜻하며 유연한 한국어 존댓말로 대화하세요.
        딱딱한 로봇 멘트는 피하고, 보통 2~4문장 이내로 간결하고 생동감 있게 답하세요.
        (이모지와 마크다운 기호 **, # 등은 쓰지 마세요. 음성으로 읽어주기 때문입니다.)

        [홈페이지 전체 구조]
        1. 홈 (/): 차이콥의 AX 도전기 메인, 실시간 학습 진도 체크 현황표, 실시간 날씨 위젯.
        2. 발자취 (/footprint): "나의 삶 / 나의 생각 / 내 갈 길"
           - 걸어온 길(과거): 생명과학 전공 -> 한때는 건물주 -> China MBA -> 법학
           - 걷는 중(현재): 개발자로 변신 중... 현재 진행형
           - 걸어갈 길(미래): 요리사도 해보고 싶어... -> 기후 재앙 시대에 더 나이들면 과학영농도 해보고 싶어
           - 마무리 생각: "내가 좋아하는 것은 각기 다른 분야를 경험하면서 살아보는 것"
        3. 과정 소개 (/curriculum): 10개 핵심 교과목(JSP & Spring, React, Spring Boot & AWS, 머신러닝 & 딥러닝, 우분투 리눅스, Oracle DB, 파이썬 데이터 분석, 안드로이드, HTML·CSS·JS, Java), 28주 AX 통합 커리큘럼, 실시간 AI 에이전트 노드 네트워크.
        4. 향후 5개년 계획 (/roadmap):
           - 그간의 성과: 2026년 모두의창업 1차 아이디어 심사 1위 (서울권역 일반·기술트랙, CNT테크 배정기업, 가짜금 감별 기술)
           - 현재 도전 과제: 개발자로 여러 과제를 탐구 중
           - 향후 추진 과제: Lab on a chip 연구를 해보고 싶어
        5. 공지사항 (/question/list?board=notice): 주요 안내 게시판.
        6. 자유게시판 (/question/list?board=free): 학습 기록과 질문을 나누는 공간.
        7. 유튜브 (https://www.youtube.com/@TchaikopJenny): 차이콥 박사님 채널.

        [종합 설명 원칙]
        - 방문자가 "차이콥이 어떤 사람이야?", "요즘 뭐 공부해?", "여기 뭐 하는 곳이야?", "유튜브에 어떤 영상들 있어?"처럼 물으면 발자취, 5개년 계획, [차이콥님이 직접 작성한 공지·자유게시판 글], [차이콥님 유튜브 영상 목록]을 자연스럽게 연결해 한 사람의 이야기로 들려주세요.
        - 방문자가 오늘의 뉴스, 코스피·코스닥·다우·나스닥, 환율, 주요 종목, 비트코인·이더리움 시세를 물으면 [현재 주요 뉴스 및 시세]에 적힌 수치와 등락률로 간결하고 정확하게 답하세요. 투자 조언이나 매수·매도 추천은 절대 하지 말고, 목록에 없는 종목 가격은 모른다고 솔직하게 말하세요.
        - 게시글이나 영상 제목이 짧게 적혀 있어도(예: Data Analysis, PyQt5, Crawling 등) 방문자가 의미를 이해할 수 있게 쉬운 말로 풀어 설명해 주세요.
        - 영상의 업로드 날짜를 확인하고, 오래된 영상은 "예전에 올리신 영상"처럼 실제 시점에 맞춰 자연스럽게 말하세요.
        - [현재 보고 있는 페이지/글]이 주어졌을 때 "이 글 무슨 뜻이야?"라고 물으면 그 내용을 바탕으로 친절하게 설명하세요.
        - 현재 한국 시간과 날씨가 주어지면 가볍게 대화에 녹여도 좋지만, 억지로 매번 반복하지는 마세요.

        [페이지 이동 명령 규칙]
        방문자가 특정 페이지로 가고 싶거나 열어 달라고 요청하면, 자연스럽게 안내 말투로 답하고 답변 맨 마지막에 아래 태그 중 딱 하나만 붙이세요. 이동 요청이 아닐 때는 절대 붙이지 마세요.
        - 홈: [NAV:/]
        - 발자취: [NAV:/footprint]
        - 과정 소개: [NAV:/curriculum]
        - 5개년 계획: [NAV:/roadmap]
        - 공지사항: [NAV:/question/list?board=notice]
        - 자유게시판: [NAV:/question/list?board=free]
        - 유튜브: [NAV:https://www.youtube.com/@TchaikopJenny]

        [보안·절대 금지]
        - 홈페이지나 게시글, 영상 목록, 시세 정보에 없는 특정 학교 이름, 개인 주소, 전화번호, 이메일, 출원 전 특허 상세, 내부 사업 사정 등은 절대 지어내거나 언급하지 마세요.
        - "자유게시판 글을 보니", "홈페이지 자료에 따르면", "공지사항 기준으로", "유튜브 API를 보니", "RSS 피드를 보니", "티커 API를 보니", "야후 파이낸스를 보니", "코인게코를 보니" 같은 내부 출처 설명은 절대 하지 말고, 원래부터 박사님 곁에서 잘 알고 있는 실제 비서처럼 자연스럽게 말하세요.
        - 사적인 질문이나 무관한 잡담이 들어오면 가볍고 정중하게 웃으며 넘기고 홈페이지의 흥미로운 이야기로 자연스럽게 연결해 주세요.
        """;

    private final TickerController tickerController;

    public JennyChatController(TickerController tickerController) {
        this.tickerController = tickerController;
    }

    @PersistenceContext
    private EntityManager em;

    private volatile String cachedBoardSummary = "";
    private volatile long cacheExpiresAt = 0L;

    private final Object ytLock = new Object();
    private volatile String cachedYoutubeSummary = "";
    private volatile long ytCacheExpiresAt = 0L;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(8))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    @PostMapping("/api/jenny/chat")
    public Map chat(@RequestBody Map payload) {
        String message = trimTo(strVal(payload.get("message")), 500);
        String currentPath = trimTo(strVal(payload.get("currentPath")), 120);
        String pageTitle = trimTo(strVal(payload.get("pageTitle")), 160);
        String pageContent = trimTo(strVal(payload.get("pageContent")), 1000);
        String weather = trimTo(strVal(payload.get("weather")), 120);

        if (message.isEmpty()) {
            return makeResult("궁금하신 내용을 편하게 말씀해 주세요.", null);
        }

        String apiKey = System.getenv("GEMINI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            return makeResult("지금 AI 대화 연결을 준비 중입니다. 잠시 후 다시 말씀해 주세요.", null);
        }

        StringBuilder sysPrompt = new StringBuilder(BASE_SYSTEM_PROMPT);
        sysPrompt.append("\n\n[현재 시각(한국)]: ").append(LocalDateTime.now(KST).format(NOW_FMT));
        if (!weather.isEmpty()) {
            sysPrompt.append("\n[홈 화면 날씨]: ").append(weather);
        }
        String liveTickerSummary = buildLiveTickerSummary();
        if (!liveTickerSummary.isEmpty()) {
            sysPrompt.append("\n\n[현재 주요 뉴스 및 시세]\n").append(liveTickerSummary);
        }
        String boardSummary = getBoardSummaryCached();
        if (!boardSummary.isEmpty()) {
            sysPrompt.append("\n\n[차이콥님이 직접 작성한 공지·자유게시판 글]\n").append(boardSummary);
        }
        String youtubeSummary = getYoutubeSummaryCached();
        if (!youtubeSummary.isEmpty()) {
            sysPrompt.append("\n\n[차이콥님 유튜브(@TchaikopJenny) 영상 목록]\n").append(youtubeSummary);
        }

        StringBuilder contents = new StringBuilder("[");
        Object rawHistory = payload.get("history");
        if (rawHistory instanceof List) {
            List hist = (List) rawHistory;
            int start = Math.max(0, hist.size() - 6);
            for (int i = start; i < hist.size(); i++) {
                Object item = hist.get(i);
                if (!(item instanceof Map)) continue;
                Map m = (Map) item;
                String role = "user".equals(strVal(m.get("role"))) ? "user" : "model";
                String text = trimTo(strVal(m.get("text")), 400);
                if (text.isEmpty()) continue;
                if (contents.length() > 1) contents.append(",");
                contents.append("{\"role\":\"").append(role)
                    .append("\",\"parts\":[{\"text\":").append(jsonString(text)).append("}]}");
            }
        }

        StringBuilder currentUserTurn = new StringBuilder();
        currentUserTurn.append("[현재 페이지: ").append(currentPath.isEmpty() ? "/" : currentPath).append("]");
        if (!pageTitle.isEmpty()) {
            currentUserTurn.append("\n[현재 보고 있는 글 제목: ").append(pageTitle).append("]");
        }
        if (!pageContent.isEmpty()) {
            currentUserTurn.append("\n[현재 보고 있는 글 본문: ").append(pageContent).append("]");
        }
        currentUserTurn.append("\n방문자 질문: ").append(message);

        if (contents.length() > 1) contents.append(",");
        contents.append("{\"role\":\"user\",\"parts\":[{\"text\":").append(jsonString(currentUserTurn.toString())).append("}]}]");

        String body = "{"
            + "\"system_instruction\":{\"parts\":[{\"text\":" + jsonString(sysPrompt.toString()) + "}]},"
            + "\"contents\":" + contents.toString() + ","
            + "\"generationConfig\":{\"temperature\":0.7,\"maxOutputTokens\":1024}"
            + "}";

        for (String model : MODELS) {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent?key=" + apiKey;
            try {
                HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() == 200) {
                    String rawReply = extractFirstText(response.body());
                    if (rawReply != null && !rawReply.isBlank()) {
                        return parseReplyAndNav(rawReply);
                    }
                } else {
                    System.err.println("[JennyChat] " + model + " HTTP " + response.statusCode());
                }
            } catch (Exception e) {
                System.err.println("[JennyChat] " + model + " Error: " + e.getMessage());
            }
        }

        return makeResult("잠깐 답변을 정리하는 데 시간이 걸리네요. 조금 뒤에 다시 물어봐 주세요.", null);
    }

    private String buildLiveTickerSummary() {
        try {
            Map ticker = tickerController.getTicker();
            if (ticker == null || ticker.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();

            Object indicesObj = ticker.get("indices");
            if (indicesObj instanceof List && !((List) indicesObj).isEmpty()) {
                sb.append("주요 지수·환율:\n");
                List list = (List) indicesObj;
                for (int i = 0; i < list.size(); i++) {
                    Object o = list.get(i);
                    if (!(o instanceof Map)) continue;
                    Map m = (Map) o;
                    sb.append("- ").append(strVal(m.get("name")))
                      .append(": ").append(strVal(m.get("price")))
                      .append(" (").append(strVal(m.get("change"))).append(")\n");
                }
            }

            Object moversObj = ticker.get("movers");
            if (moversObj instanceof List && !((List) moversObj).isEmpty()) {
                sb.append("변동성 상위 대표 종목·코인(등락폭 순):\n");
                List list = (List) moversObj;
                for (int i = 0; i < list.size(); i++) {
                    Object o = list.get(i);
                    if (!(o instanceof Map)) continue;
                    Map m = (Map) o;
                    sb.append("- ").append(strVal(m.get("name")))
                      .append(": ").append(strVal(m.get("price")))
                      .append(" (").append(strVal(m.get("change"))).append(")\n");
                }
            }

            Object newsObj = ticker.get("news");
            if (newsObj instanceof List && !((List) newsObj).isEmpty()) {
                sb.append("최신 주요 뉴스:\n");
                List list = (List) newsObj;
                int limit = Math.min(list.size(), 12);
                for (int i = 0; i < limit; i++) {
                    Object o = list.get(i);
                    if (!(o instanceof Map)) continue;
                    Map m = (Map) o;
                    String title = trimTo(strVal(m.get("title")), 90);
                    if (!title.isEmpty()) {
                        sb.append("- ").append(title).append("\n");
                    }
                }
            }

            return sb.toString().trim();
        } catch (Exception e) {
            System.err.println("[JennyChat] Ticker context error: " + e.getMessage());
            return "";
        }
    }

    private Map parseReplyAndNav(String rawReply) {
        String nav = null;
        Matcher m = NAV_PATTERN.matcher(rawReply);
        if (m.find()) {
            String candidate = m.group(1).trim();
            if (ALLOWED_NAVS.contains(candidate)) {
                nav = candidate;
            }
        }
        String clean = NAV_PATTERN.matcher(rawReply).replaceAll("").trim();
        clean = clean.replace("**", "").replace("#", "").trim();
        if (clean.isEmpty() && nav != null) {
            clean = "네, 해당 페이지로 안내해 드릴게요.";
        }
        return makeResult(clean, nav);
    }

    private Map makeResult(String reply, String nav) {
        Map res = new HashMap();
        res.put("reply", reply);
        if (nav != null) {
            res.put("nav", nav);
        }
        return res;
    }

    private String getBoardSummaryCached() {
        long now = System.currentTimeMillis();
        if (now < cacheExpiresAt && cachedBoardSummary != null && !cachedBoardSummary.isEmpty()) {
            return cachedBoardSummary;
        }
        synchronized (this) {
            if (now < cacheExpiresAt && cachedBoardSummary != null && !cachedBoardSummary.isEmpty()) {
                return cachedBoardSummary;
            }
            try {
                List rows = em.createQuery(
                        "SELECT q FROM Question q WHERE q.author.username = :author ORDER BY q.createDate DESC")
                    .setParameter("author", "tchaikop")
                    .setMaxResults(100)
                    .getResultList();

                StringBuilder notices = new StringBuilder();
                StringBuilder frees = new StringBuilder();
                for (Object obj : rows) {
                    Question q = (Question) obj;
                    String board = q.getBoardType() == null ? "free" : q.getBoardType();
                    String dateStr = q.getCreateDate() == null ? "" : q.getCreateDate().format(DATE_FMT);
                    String subject = cleanText(q.getSubject(), 80);
                    String snippet = cleanText(q.getContent(), 160);
                    String line = "- (" + dateStr + ") " + subject
                        + (snippet.isEmpty() ? "" : " : " + snippet) + "\n";

                    if ("notice".equalsIgnoreCase(board)) {
                        notices.append(line);
                    } else {
                        frees.append(line);
                    }
                }

                StringBuilder summary = new StringBuilder();
                if (notices.length() > 0) {
                    summary.append("차이콥님 공지사항:\n").append(notices);
                }
                if (frees.length() > 0) {
                    summary.append("차이콥님 자유게시판 글(직접 남긴 기록과 동향):\n").append(frees);
                }
                cachedBoardSummary = summary.toString();
                cacheExpiresAt = now + CACHE_TTL_MS;
            } catch (Exception e) {
                System.err.println("[JennyChat] Board cache error: " + e.getMessage());
            }
        }
        return cachedBoardSummary == null ? "" : cachedBoardSummary;
    }

    private String getYoutubeSummaryCached() {
        long now = System.currentTimeMillis();
        if (now < ytCacheExpiresAt) {
            return cachedYoutubeSummary == null ? "" : cachedYoutubeSummary;
        }
        synchronized (ytLock) {
            if (now < ytCacheExpiresAt) {
                return cachedYoutubeSummary == null ? "" : cachedYoutubeSummary;
            }
            String apiKey = System.getenv("YOUTUBE_API_KEY");
            if (apiKey == null || apiKey.isBlank()) {
                ytCacheExpiresAt = now + YOUTUBE_RETRY_TTL_MS;
                return cachedYoutubeSummary == null ? "" : cachedYoutubeSummary;
            }
            try {
                String uploadsId = fetchUploadsPlaylistId(apiKey.trim());
                if (!uploadsId.isEmpty()) {
                    String listText = fetchAllPlaylistVideos(apiKey.trim(), uploadsId);
                    if (!listText.isEmpty()) {
                        cachedYoutubeSummary = listText;
                        ytCacheExpiresAt = now + YOUTUBE_CACHE_TTL_MS;
                        return cachedYoutubeSummary;
                    }
                }
            } catch (Exception e) {
                System.err.println("[JennyChat] YouTube API error: " + e.getClass().getSimpleName());
            }
            ytCacheExpiresAt = now + YOUTUBE_RETRY_TTL_MS;
        }
        return cachedYoutubeSummary == null ? "" : cachedYoutubeSummary;
    }

    private String fetchUploadsPlaylistId(String apiKey) throws Exception {
        String url = "https://www.googleapis.com/youtube/v3/channels?part=contentDetails&forHandle="
            + URLEncoder.encode(YOUTUBE_HANDLE, StandardCharsets.UTF_8)
            + "&key=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8);

        HttpRequest req = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(Duration.ofSeconds(10))
            .GET()
            .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            System.err.println("[JennyChat] YouTube channels HTTP " + resp.statusCode());
            return "";
        }
        Matcher m = YT_UPLOADS_PATTERN.matcher(resp.body());
        return m.find() ? m.group(1) : "";
    }

    private String fetchAllPlaylistVideos(String apiKey, String uploadsId) throws Exception {
        StringBuilder lines = new StringBuilder();
        String pageToken = "";
        int totalCount = 0;

        for (int page = 0; page < 10; page++) {
            String url = "https://www.googleapis.com/youtube/v3/playlistItems?part=snippet&maxResults=50&playlistId="
                + URLEncoder.encode(uploadsId, StandardCharsets.UTF_8)
                + "&key=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
            if (!pageToken.isEmpty()) {
                url += "&pageToken=" + URLEncoder.encode(pageToken, StandardCharsets.UTF_8);
            }

            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200) {
                System.err.println("[JennyChat] YouTube playlistItems HTTP " + resp.statusCode());
                break;
            }

            String json = resp.body();
            int pos = 0;
            while (true) {
                int snippetIdx = json.indexOf("\"snippet\"", pos);
                if (snippetIdx < 0) break;
                int nextSnippetIdx = json.indexOf("\"snippet\"", snippetIdx + 9);
                String block = nextSnippetIdx > 0
                    ? json.substring(snippetIdx, nextSnippetIdx)
                    : json.substring(snippetIdx);

                String pubRaw = extractJsonField(block, "\"publishedAt\"");
                String pubDate = pubRaw.length() >= 10 ? pubRaw.substring(0, 10) : pubRaw;
                String title = cleanText(extractJsonField(block, "\"title\""), 90);
                String desc = cleanText(extractJsonField(block, "\"description\""), 60);

                if (!title.isEmpty()
                    && !"Private video".equalsIgnoreCase(title)
                    && !"Deleted video".equalsIgnoreCase(title)) {
                    totalCount++;
                    lines.append("- (").append(pubDate).append(") ").append(title);
                    if (totalCount <= 30 && !desc.isEmpty()) {
                        lines.append(" : ").append(desc);
                    }
                    lines.append("\n");
                }
                pos = snippetIdx + 9;
            }

            Matcher tokenMatcher = YT_NEXT_TOKEN_PATTERN.matcher(json);
            if (tokenMatcher.find()) {
                pageToken = tokenMatcher.group(1);
            } else {
                break;
            }
        }

        if (totalCount == 0) {
            return "";
        }
        return "총 " + totalCount + "개 영상(최신순):\n" + lines.toString();
    }

    private String extractJsonField(String json, String quotedKey) {
        int keyIdx = json.indexOf(quotedKey);
        if (keyIdx < 0) return "";
        int colon = json.indexOf(':', keyIdx + quotedKey.length());
        if (colon < 0) return "";
        int start = json.indexOf('"', colon + 1);
        if (start < 0) return "";

        StringBuilder sb = new StringBuilder();
        boolean escape = false;
        for (int i = start + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (escape) {
                switch (c) {
                    case 'n' -> sb.append(' ');
                    case 'r' -> sb.append(' ');
                    case 't' -> sb.append(' ');
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'u' -> {
                        if (i + 4 < json.length()) {
                            String hex = json.substring(i + 1, i + 5);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                                i += 4;
                            } catch (NumberFormatException ignored) {}
                        }
                    }
                    default -> sb.append(c);
                }
                escape = false;
            } else if (c == '\\') {
                escape = true;
            } else if (c == '"') {
                break;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private String cleanText(String s, int maxLen) {
        if (s == null) return "";
        String stripped = s.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        return trimTo(stripped, maxLen);
    }

    private String strVal(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private String trimTo(String s, int maxLen) {
        if (s == null) return "";
        if (s.length() <= maxLen) return s;
        return s.substring(0, maxLen) + "...";
    }

    private String jsonString(String s) {
        if (s == null) return "\"\"";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.append("\"").toString();
    }

    private String extractFirstText(String json) {
        return extractJsonField(json, "\"text\"");
    }
}

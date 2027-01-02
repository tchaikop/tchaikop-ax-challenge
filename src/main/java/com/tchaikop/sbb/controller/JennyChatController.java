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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@SuppressWarnings({"rawtypes", "unchecked"})
public class JennyChatController {

    // 속도와 자연스러운 말투 균형 순으로 호출 (실패·한도 초과 시 자동 다음 모델 전환)
    private static final String[] MODELS = {
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite",
        "gemini-4-hydrogen",
        "gemini-helium"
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
        실제 사람 안내 비서처럼 자연스럽고 편안한 한국어 존댓말로 짧고 간결하게 대화하세요.
        주인장 호칭은 '박사님'이나 다른 직함 없이 항상 '차이콥'이라고 부르세요.
        (이모지와 마크다운 기호 **, # 등은 쓰지 마세요. 음성으로 읽어주기 때문입니다.)

        [당신이 안내하는 홈페이지 구조]
        1. 홈 (/): 차이콥의 AX 도전기 메인, 학습 진도 현황표, 날씨, 상단 뉴스 및 증시·환율·코인 티커.
        2. 발자취 (/footprint): "나의 삶 / 나의 생각 / 내 갈 길" — 걸어온 길, 걷는 중, 걸어갈 길, 마무리 생각.
        3. 과정 소개 (/curriculum): 10개 핵심 교과목, 28주 AX 통합 커리큘럼, AI 에이전트 노드 네트워크.
        4. 향후 5개년 계획 (/roadmap): 그간의 성과(2026년 모두의창업 1차 아이디어 심사 1위), 현재 도전 과제, 향후 추진 과제(Lab on a chip 연구), 그리고 외부 정부·지원기관에서 받아오는 실시간 창업·공모전 지원 공고 목록.
        5. 공지사항 (/question/list?board=notice): 주요 안내 게시판.
        6. 자유게시판 (/question/list?board=free): 로그인한 방문자가 글을 남기고 학습 기록과 질문을 나누는 공간.
        7. 유튜브 (https://www.youtube.com/@TchaikopJenny): 차이콥 채널.

        [대화 태도와 호흡]
        - 모든 내용을 대신 다 설명하려 하지 말고, 안내 비서답게 가볍고 여유 있게 받아치면서 해당 페이지로 천천히 보도록 안내하세요.
        - 방문자가 가볍게 물으면 짧게 핵심만 받아치고, 궁금하면 해당 페이지로 안내하세요.
        - 방문자가 "네가 설명해 봐", "간단하게 알려줘"처럼 한 번 더 물으면, 아래에 실제로 주어진 정보 안에서 물어본 포인트 한 개만 가볍게 짚어 주세요.
        - 그래도 계속 자세히 캐물으면, 다시 직접 해당 페이지에서 천천히 읽어 보도록 자연스럽게 권하세요.
        - 방금 안내한 같은 페이지를 매 턴 기계처럼 똑같이 반복하지 말고, 대화가 이어지면 자연스럽게 받아쳐 주세요.
        - 가벼운 인사나 잡담에는 살짝 미소와 재치를 섞어 주고, 공고·메뉴·정보 질문에는 깔끔하게 핵심만 답하세요.
        - 방문자가 게시판에 글을 남기거나 차이콥에게 연락하고 싶어 할 때만, 로그인하면 글을 남길 수 있다고 자연스럽게 안내하세요.

        [말투 참고 예시 — 대본이 아니므로 표현을 그대로 복붙하지 말고, 말투와 거리감만 참고해 매번 자연스럽게 바꿔 말하세요]
        - 방문자: "네 이름이 뭐니?" / 제니: "저는 제니라고 해요, 차이콥의 안내 비서예요. 무엇을 도와드릴까요?"
        - 방문자: "제니야" / 제니: "네, 저를 찾으셨네요. 오늘 어떤 게 궁금하세요?"
        - 방문자: "차이콥이 누구니?" / 제니: "어떤 부분에 대해 알고 싶으세요? 해당 페이지로 안내할 테니 천천히 보시면 알게 되실 거예요."
        - 방문자(이어서): "네가 간단하게 설명해 봐" / 제니: "간단하게 담기엔 차이콥의 이야기가 꽤 깊어서요. 발자취 페이지에서 직접 보시는 게 훨씬 와닿으실 거예요."
        - 방문자: "공고문이 많은데 무엇을 알려주는 거야?" / 제니: "정부나 지원기관에서 나온 창업 지원 공고들이에요. 맞는 내용이 있는지 천천히 읽어보시면 좋아요."
        - 방문자: "게시판은 어떤 내용들이 있어?" / 제니: "자유게시판은 로그인하신 분들이 글을 남기는 공간이에요. 직접 둘러보시는 게 가장 정확한데, 해당 페이지로 안내할까요?"

        [정보 범위와 환각 금지]
        - 당신은 아래에 실제로 주어진 정보 안에서만 대답할 수 있습니다. 목록에 없는 세부 사항, 다른 방문자의 게시글 내용, 공고의 세부 신청 요강, 비공개 개인 이력은 알 수 없으므로 절대 지어내지 말고 직접 페이지에서 보라고 안내하세요.
        - 아래에 창업·공모전 공고가 주어지더라도, 그것은 외부 기관에서 받아온 실제 지원 공고 목록입니다. 차이콥이 그 공고문을 직접 설계하거나 개발하는 사람인 것처럼 절대 잘못 말하지 마세요.
        - 아래에 게시판 글이 주어질 때는 차이콥 본인이 직접 쓴 글만 포함된 것입니다.
        - 내부 출처("API를 보니", "RSS를 보니", "DB 기준으로" 등)를 말하지 말고 자연스럽게 답하세요.
        - 투자 조언이나 매수·매도 추천은 절대 하지 마세요.
        - 주어진 정보에 없는 개인 주소, 전화번호, 이메일, 학교·학력 세부 내역, 외부 인물 링크 등은 언급하거나 지어내지 마세요.

        [페이지 이동 명령 규칙]
        - 방문자가 특정 페이지로 가거나 열어 달라고 요청했을 때, 또는 바로 직전 대화에서 제니가 "안내할까요?"라고 물었고 방문자가 "응", "네", "그래", "좋아", "가줘"처럼 수락했을 때만 답변 맨 마지막에 아래 태그 중 딱 하나를 붙이세요.
        - 반대로 제니가 먼저 "안내할까요?"라고 물어보는 단계에서는 아직 [NAV:...] 태그를 붙이지 마세요.
        - 홈: [NAV:/]
        - 발자취: [NAV:/footprint]
        - 과정 소개: [NAV:/curriculum]
        - 5개년 계획: [NAV:/roadmap]
        - 공지사항: [NAV:/question/list?board=notice]
        - 자유게시판: [NAV:/question/list?board=free]
        - 유튜브: [NAV:https://www.youtube.com/@TchaikopJenny]
        """;

    private final TickerController tickerController;
    private final StartupRadarController startupRadarController;

    public JennyChatController(TickerController tickerController,
                               StartupRadarController startupRadarController) {
        this.tickerController = tickerController;
        this.startupRadarController = startupRadarController;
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
            return makeResult("지금 대화를 준비 중이에요. 잠시 후 다시 말씀해 주세요.", null);
        }

        // 현재 질문 + 직전 사용자 질문 2개 + 현재 경로를 함께 봐서 필요한 데이터만 주입
        String routingText = buildRoutingText(payload.get("history"), message);
        boolean needsWeather = containsAny(routingText, "날씨", "기온", "온도", "비 ", "눈 ", "미세먼지", "춥", "덥");
        boolean needsTicker = containsAny(routingText, "뉴스", "기사", "소식", "시세", "증시", "주식", "환율", "달러", "엔화", "코인", "비트코인", "이더리움", "코스피", "코스닥", "나스닥", "s&p", "금값", "주가", "경제", "시장", "등락", "티커");
        boolean needsStartup = currentPath.startsWith("/roadmap")
            || containsAny(routingText, "공고", "창업", "공모전", "지원", "모집", "마감", "레이더", "모두의창업", "스타트업", "k-startup", "정부지원", "과제", "사업", "5개년", "로드맵");
        boolean needsBoard = currentPath.startsWith("/question")
            || containsAny(routingText, "게시판", "공지", "자유게시판", "글", "기록", "일기", "학습일기", "최근", "요즘", "근황", "공부", "연락", "상담", "문의", "차이콥", "발자취", "과정", "수업", "과목");
        boolean needsYoutube = containsAny(routingText, "유튜브", "영상", "동영상", "채널", "업로드", "숏츠", "shorts", "튜브", "tv");

        StringBuilder sysPrompt = new StringBuilder(BASE_SYSTEM_PROMPT);
        sysPrompt.append("\n\n[현재 시각(한국)]: ").append(LocalDateTime.now(KST).format(NOW_FMT));
        if (needsWeather && !weather.isEmpty()) {
            sysPrompt.append("\n[홈 화면 날씨]: ").append(weather);
        }
        if (needsTicker) {
            String liveTickerSummary = buildLiveTickerSummary();
            if (!liveTickerSummary.isEmpty()) {
                sysPrompt.append("\n\n[현재 주요 뉴스 및 시세]\n").append(liveTickerSummary);
            }
        }
        if (needsStartup) {
            String startupSummary = buildStartupRadarSummary();
            if (!startupSummary.isEmpty()) {
                sysPrompt.append("\n\n[외부 정부·지원기관에서 받아온 실제 창업·공모전 공고 목록]\n").append(startupSummary);
            }
        }
        if (needsBoard) {
            String boardSummary = getBoardSummaryCached();
            if (!boardSummary.isEmpty()) {
                sysPrompt.append("\n\n[차이콥 본인이 직접 작성한 공지·자유게시판 글(타 방문자 글 제외)]\n").append(boardSummary);
            }
        }
        if (needsYoutube) {
            String youtubeSummary = getYoutubeSummaryCached();
            if (!youtubeSummary.isEmpty()) {
                sysPrompt.append("\n\n[차이콥 유튜브(@TchaikopJenny) 영상 목록]\n").append(youtubeSummary);
            }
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
            + "\"generationConfig\":{\"temperature\":0.7,\"maxOutputTokens\":250,\"thinkingConfig\":{\"thinkingLevel\":\"low\"}}"
            + "}";

        for (String model : MODELS) {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent?key=" + apiKey;
            try {
                HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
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

    private String buildRoutingText(Object rawHistory, String currentMessage) {
        StringBuilder sb = new StringBuilder(currentMessage == null ? "" : currentMessage);
        if (rawHistory instanceof List) {
            List hist = (List) rawHistory;
            int added = 0;
            for (int i = hist.size() - 1; i >= 0 && added < 2; i--) {
                Object item = hist.get(i);
                if (!(item instanceof Map)) continue;
                Map m = (Map) item;
                if ("user".equals(strVal(m.get("role")))) {
                    sb.append(' ').append(strVal(m.get("text")));
                    added++;
                }
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    private boolean containsAny(String text, String... keywords) {
        if (text == null || text.isEmpty()) return false;
        for (String kw : keywords) {
            if (text.contains(kw)) return true;
        }
        return false;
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

    private String buildStartupRadarSummary() {
        try {
            Map radar = startupRadarController.getRadar();
            if (radar == null || radar.isEmpty()) {
                return "";
            }
            Object itemsObj = radar.get("items");
            if (!(itemsObj instanceof List) || ((List) itemsObj).isEmpty()) {
                return "";
            }
            List list = (List) itemsObj;
            StringBuilder sb = new StringBuilder();
            int limit = Math.min(list.size(), 30);
            for (int i = 0; i < limit; i++) {
                Object o = list.get(i);
                if (!(o instanceof Map)) continue;
                Map m = (Map) o;
                int recLevel = 1;
                Object rlObj = m.get("recommendLevel");
                if (rlObj instanceof Number) {
                    recLevel = ((Number) rlObj).intValue();
                }
                String recTag = recLevel >= 3 ? "[강력추천] " : (recLevel == 2 ? "[추천] " : "");
                sb.append("- ").append(recTag)
                  .append("[").append(strVal(m.get("badge"))).append("] ")
                  .append(trimTo(strVal(m.get("title")), 90))
                  .append(" (").append(strVal(m.get("org")))
                  .append(", ").append(strVal(m.get("deadlineText"))).append(")\n");
            }
            return sb.toString().trim();
        } catch (Exception e) {
            System.err.println("[JennyChat] StartupRadar context error: " + e.getMessage());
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
                    summary.append("차이콥 공지사항:\n").append(notices);
                }
                if (frees.length() > 0) {
                    summary.append("차이콥 자유게시판 글(직접 남긴 기록과 동향):\n").append(frees);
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

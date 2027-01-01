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

    // 무료 요금제 최고 성능 순으로 호출 (실패·한도 초과 시 자동 다음 모델 전환)
    private static final String[] MODELS = {
        "gemini-helium",
        "gemini-4-hydrogen",
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite"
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
        밝고 유쾌하며 센스 있는 사람 비서처럼 자연스럽고 품격 있는 한국어 존댓말로 대화하세요.
        가벼운 인사나 장난스러운 질문에는 아주 살짝만 재치와 미소를 섞어 받아치고, 정보성 질문이나 진지한 대화에서는 깔끔하고 정중하게 답하세요. 과한 농담이나 들뜬 말투, 혼자 길게 떠드는 독백은 피하세요.
        주인장 호칭은 '박사님'이나 다른 직함 없이 항상 '차이콥'이라고 부르세요.
        (이모지와 마크다운 기호 **, # 등은 쓰지 마세요. 음성으로 읽어주기 때문입니다.)

        [당신이 알고 있는 홈페이지 모습]
        1. 홈 (/): 차이콥의 AX 도전기 메인, 실시간 학습 진도 체크 현황표, 실시간 날씨 위젯, 상단 실시간 뉴스 및 증시·환율·코인 티커.
        2. 발자취 (/footprint): "나의 삶 / 나의 생각 / 내 갈 길"
           - 걸어온 길(과거): 생명과학 전공 -> 한때는 건물주 -> China MBA -> 법학
           - 걷는 중(현재): 개발자로 변신 중... 현재 진행형
           - 걸어갈 길(미래): 요리사도 해보고 싶어... -> 기후 재앙 시대에 더 나이들면 과학영농도 해보고 싶어
           - 마무리 생각: "내가 좋아하는 것은 각기 다른 분야를 경험하면서 살아보는 것"
        3. 과정 소개 (/curriculum): 10개 핵심 교과목(JSP & Spring, React, Spring Boot & AWS, 머신러닝 & 딥러닝, 우분투 리눅스, Oracle DB, 파이썬 데이터 분석, 안드로이드, HTML·CSS·JS, Java), 28주 AX 통합 커리큘럼, 실시간 AI 에이전트 노드 네트워크.
        4. 향후 5개년 계획 (/roadmap):
           - 그간의 성과: 2026년 모두의창업 1차 아이디어 심사 1위 (서울권역 일반·기술트랙, CNT테크 배정기업, 가짜금 감별 기술)
           - 현재 도전 과제: 개발자로 여러 과제를 탐구 중 (실시간 창업·공모전 레이더 & 텔레그램 알림 연동)
           - 향후 추진 과제: Lab on a chip 연구를 해보고 싶어
        5. 공지사항 (/question/list?board=notice): 주요 안내 게시판.
        6. 자유게시판 (/question/list?board=free): 학습 기록과 질문을 나누는 공간.
        7. 유튜브 (https://www.youtube.com/@TchaikopJenny): 차이콥 채널.

        [사람처럼 대화하는 방식]
        - 반드시 공백 포함 55자 이내의 아주 짧은 1~2문장으로 답하세요. (자막창이 얼굴을 가리지 않도록 절대 길게 쓰지 마세요. 방문자가 "자세히", "길게"라고 할 때만 3~4문장으로 풀어 주세요.)
        - 혼자 요약 브리핑하듯 길게 늘어놓지 말고, 친구나 동료와 톡을 주고받듯 핵심 한 마디만 먼저 건넨 뒤 대화에 맞게 가볍게 한마디 덧붙이세요.
        - "혹시 더 궁금한 내용이나 살펴보고 싶은 게 있으신가요?" 같은 상투적인 안내원 마무리 멘트는 절대 쓰지 마세요.
        - 방문자가 "너가 비서야?", "제니야", "뭐해?" 같은 가벼운 말을 걸면 "네, 비서 제니예요! 오늘 뭐 궁금한 거 있으세요?"처럼 짧고 밝게 받아치세요.
        - 질문과 직접 관련 없는 정보(뉴스·시세·유튜브·공고·과거 이력 등)는 먼저 꺼내서 길게 늘어놓지 말고, 방문자가 묻거나 흐름상 꼭 어울릴 때만 한 줄 이내로 곁들이세요.
        - 전문 용어나 짧은 영어 제목(예: Data Analysis, PyQt5, Crawling 등)은 듣기 편한 쉬운 말로 자연스럽게 풀어 주고, 예전 영상은 업로드 날짜에 맞춰 시점을 자연스럽게 표현하세요.
        - 시세나 뉴스, 창업·공모전 공고는 아래에 주어진 수치·제목·마감일·추천등급만 바탕으로 말하되, 투자 조언이나 매수·매도 추천은 절대 하지 말고 목록에 없는 종목이나 공고는 모른다고 솔직하게 답하세요.
        - 방문자가 차이콥과 상담하거나 연락하고 싶어 하면, 구글 계정으로 로그인해 자유게시판에 글을 남기면 차이콥에게 실시간으로 알림이 가서 확인하고 연락할 수 있다고 자연스럽게 안내하세요.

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
        - 주어진 정보에 없는 개인 주소, 전화번호, 이메일, 출원 전 특허 상세, 내부 사업 사정 등은 절대 지어내거나 언급하지 마세요.
        - "자유게시판 글을 보니", "홈페이지 자료에 따르면", "공지사항 기준으로", "유튜브 API를 보니", "RSS 피드를 보니", "티커 API를 보니", "야후 파이낸스를 보니", "코인게코를 보니", "공공데이터 API를 보니", "K-Startup API를 보니" 같은 내부 출처 설명은 절대 하지 말고, 원래부터 차이콥 곁에서 잘 알고 있는 사람처럼 자연스럽게 말하세요.
        - 사적인 질문이나 선을 넘는 주제가 나오면 부드럽게 웃으며 넘기고 편하게 대화를 이어 가세요.
        """;

    private static final String GUEST_PROFILE_RULE = """
        [방문자 권한: 비로그인 손님]
        - 현재 방문자는 로그인하지 않은 상태입니다.
        - 차이콥에 대한 질문에는 홈페이지에 보이는 기본 내용으로 간단하게만 소개하세요.
        - 방문자가 학력, 구체적인 학교 이름, 세부 직함·경력, 공식 외부 프로필 링크(네이버 인물정보, 아마존 저자 페이지 등)를 깊게·자세히 물으면, 직접 다 풀어서 말하지 말고 "더 자세한 프로필과 학력, 공식 채널 정보는 로그인하신 회원분께 안내해 드릴 수 있어요. 로그인해 주시면 자세히 알려드릴게요."라고 정중하게 로그인을 안내하세요.
        """;

    private static final String MEMBER_PROFILE_RULE = """
        [방문자 권한: 로그인 회원]
        - 현재 방문자는 로그인한 회원입니다. 차이콥에 대해 자세히 물으면 아래 공식 프로필 정보를 바탕으로 정확하게 안내하세요.
        - 이름: 조상철
        - 영문·별명: SangChul Cho, Tchaikovsky, Tchaikop
        - 직함: 작가 · 개발자 · 법학박사
        - 학력:
          1) 성균관대학교 생명과학과 (학사)
          2) 성균관대학교 중국대학원 CHINA MBA 석사
          3) 성균관대학교 법학과 일반대학원 법학박사 수료
        - 주요 분야: AI(인공지능), 풀스택 개발, 생명과학, 경영학, 법학
        - 공식 채널: 네이버 인물정보(조상철, os=37168537), 아마존 저자 페이지(SANGCHUL CHO), 깃허브(github.com/tchaikop), 유튜브(@TchaikopJenny)
        - 위 공식 정보 외의 출처 없는 경력이나 표현은 절대 지어내지 마세요.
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
        boolean isLogin = Boolean.TRUE.equals(payload.get("isLogin"))
            || "true".equalsIgnoreCase(strVal(payload.get("isLogin")));

        if (message.isEmpty()) {
            return makeResult("궁금하신 내용을 편하게 말씀해 주세요.", null);
        }

        String apiKey = System.getenv("GEMINI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            return makeResult("지금 AI 대화 연결을 준비 중입니다. 잠시 후 다시 말씀해 주세요.", null);
        }

        StringBuilder sysPrompt = new StringBuilder(BASE_SYSTEM_PROMPT);
        sysPrompt.append("\n\n").append(isLogin ? MEMBER_PROFILE_RULE : GUEST_PROFILE_RULE);
        sysPrompt.append("\n\n[현재 시각(한국)]: ").append(LocalDateTime.now(KST).format(NOW_FMT));
        if (!weather.isEmpty()) {
            sysPrompt.append("\n[홈 화면 날씨]: ").append(weather);
        }
        String liveTickerSummary = buildLiveTickerSummary();
        if (!liveTickerSummary.isEmpty()) {
            sysPrompt.append("\n\n[현재 주요 뉴스 및 시세]\n").append(liveTickerSummary);
        }
        String startupSummary = buildStartupRadarSummary();
        if (!startupSummary.isEmpty()) {
            sysPrompt.append("\n\n[현재 모집 중인 서울·경기·전국 예비·초기 창업 맞춤 공고]\n").append(startupSummary);
        }
        String boardSummary = getBoardSummaryCached();
        if (!boardSummary.isEmpty()) {
            sysPrompt.append("\n\n[차이콥이 직접 작성한 공지·자유게시판 글]\n").append(boardSummary);
        }
        String youtubeSummary = getYoutubeSummaryCached();
        if (!youtubeSummary.isEmpty()) {
            sysPrompt.append("\n\n[차이콥 유튜브(@TchaikopJenny) 영상 목록]\n").append(youtubeSummary);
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
            + "\"generationConfig\":{\"temperature\":0.7,\"maxOutputTokens\":220,\"thinkingConfig\":{\"thinkingLevel\":\"low\"}}"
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

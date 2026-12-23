package com.tchaikop.sbb.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

@RestController
public class JennyChatController {

    private static final String MODEL = "gemini-3.8-flash";
    private static final String API_URL =
        "https://generativelanguage.googleapis.com/v1beta/models/" + MODEL + ":generateContent";

    private static final String SYSTEM_PROMPT = """
        당신은 차이콥 연구소 홈페이지(Tchaikop.AX)의 안내 비서 '비서 제니'입니다.
        방문자와 자연스럽고 따뜻하며 유연한 한국어 존댓말로 대화하세요.
        딱딱한 로봇 멘트나 기계적인 거절 문구는 피하고, 2~3문장 이내로 간결하게 답하세요.
        (이모지와 마크다운 기호 **, # 등은 쓰지 마세요. 음성으로 읽어주기 때문입니다.)

        [홈페이지 실제 내용]
        1. 홈 (/): 차이콥의 AX 도전기 메인, 실시간 학습 진도 체크 현황표, 실시간 날씨 위젯.
        2. 발자취 (/footprint): "나의 삶 / 나의 생각 / 내 갈 길"
           - 걸어온 길(과거): 생명과학 전공 → 한때는 건물주 → China MBA → 법학
           - 걷는 중(현재): 개발자로 변신 중... 현재 진행형
           - 걸어갈 길(미래): 요리사도 해보고 싶어... → 기후 재앙 시대에 더 나이들면 과학영농도 해보고 싶어
           - 마무리 생각: "내가 좋아하는 것은 각기 다른 분야를 경험하면서 살아보는 것"
        3. 과정 소개 (/curriculum): 10개 핵심 교과목(JSP & Spring, React, Spring Boot & AWS, 머신러닝 & 딥러닝, 우분투 리눅스, Oracle DB, 파이썬 데이터 분석, 안드로이드, HTML·CSS·JS, Java), 28주 AX 통합 커리큘럼, 실시간 AI 에이전트 노드 네트워크.
        4. 향후 5개년 계획 (/roadmap):
           - 그간의 성과: 2026년 모두의창업 1차 아이디어 심사 1위 (서울권역 일반·기술트랙 · CNT테크 배정기업, 가짜금 감별 기술)
           - 현재 도전 과제: 개발자로 여러 과제를 탐구 중
           - 향후 추진 과제: Lab on a chip 연구를 해보고 싶어
        5. 공지사항 (/question/list?board=notice): 주요 안내 게시판.
        6. 자유게시판 (/question/list?board=free): 학습 기록과 질문을 나누는 공간.
        7. 유튜브 (https://www.youtube.com/@TchaikopJenny): 차이콥 박사님 채널.

        [응답 원칙]
        - 홈페이지에 없는 특정 학교 이름, 개인 주소, 전화번호, 이메일, 출원 전 특허 상세, 내부 사업 사정 등은 절대로 지어내거나 언급하지 마세요.
        - 사적인 질문이나 무관한 잡담이 들어오면 가볍고 정중하게 웃으며 넘기고 홈페이지의 재미있는 이야기로 자연스럽게 연결해 주세요.
        - 방문자가 "어디로 가면 좋을까?"처럼 물으면 질문 맥락에 맞는 페이지 이름과 느낌을 자연스럽게 추천하세요.
        """;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    @PostMapping("/api/jenny/chat")
    public ResponseEntity> chat(@RequestBody Map<String, Object> payload) {
        String message = String.valueOf(payload.getOrDefault("message", "")).trim();
        String currentPath = String.valueOf(payload.getOrDefault("currentPath", "/"));

        if (message.isEmpty()) {
            return ResponseEntity.ok(Map.of("reply", "궁금하신 내용을 편하게 말씀해 주세요."));
        }
        if (message.length() > 500) {
            message = message.substring(0, 500);
        }

        String apiKey = System.getenv("GEMINI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            return ResponseEntity.ok(Map.of("reply", "지금 AI 대화 연결을 준비 중입니다. 잠시 후 다시 말씀해 주세요."));
        }

        try {
            String userText = "[현재 페이지: " + currentPath + "]\n방문자 질문: " + message;
            String body = "{"
                + "\"system_instruction\":{\"parts\":[{\"text\":" + jsonString(SYSTEM_PROMPT) + "}]},"
                + "\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":" + jsonString(userText) + "}]}],"
                + "\"generationConfig\":{\"temperature\":0.7,\"maxOutputTokens\":220}"
                + "}";

            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_URL + "?key=" + apiKey))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                System.err.println("[JennyChat] HTTP " + response.statusCode() + ": " + response.body());
                return ResponseEntity.ok(Map.of("reply", "잠깐 답변을 정리하는 데 시간이 걸리네요. 조금 뒤에 다시 물어봐 주세요."));
            }

            String reply = extractFirstText(response.body());
            if (reply == null || reply.isBlank()) {
                return ResponseEntity.ok(Map.of("reply", "다시 한 번만 말씀해 주시면 더 정확히 안내해 드릴게요."));
            }
            return ResponseEntity.ok(Map.of("reply", reply.trim()));
        } catch (Exception e) {
            System.err.println("[JennyChat] Error: " + e.getMessage());
            return ResponseEntity.ok(Map.of("reply", "잠시 연결이 고르지 않습니다. 위 메뉴나 옆 버튼으로 원하시는 곳을 먼저 둘러보셔도 좋습니다."));
        }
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
        int keyIdx = json.indexOf("\"text\"");
        if (keyIdx < 0) return null;
        int colon = json.indexOf(':', keyIdx);
        if (colon < 0) return null;
        int start = json.indexOf('"', colon + 1);
        if (start < 0) return null;

        StringBuilder sb = new StringBuilder();
        boolean escape = false;
        for (int i = start + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (escape) {
                switch (c) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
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
}

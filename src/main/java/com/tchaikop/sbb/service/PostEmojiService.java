package com.tchaikop.sbb.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.tchaikop.sbb.entity.Question;
import com.tchaikop.sbb.repository.QuestionRepository;

@Service
public class PostEmojiService {

    private static final String DEFAULT_EMOJI = "📝";

    private static final String[] MODELS = {
        "gemini-helium",
        "gemini-4-hydrogen",
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite"
    };

    private static final List<String> ALLOWED_EMOJIS = List.of(
        "😊", "🎉", "🔥", "👏", "✨",
        "🙏", "❤️", "💡",
        "📢", "📌", "📝", "📚",
        "❓", "🤔", "😮",
        "😢", "⚠️", "🛠️"
    );

    private static final Pattern TEXT_PATTERN = Pattern.compile("\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(6))
        .build();

    @Autowired
    private QuestionRepository questionRepository;

    public void assignEmojiAsync(Integer questionId, String subject, String content, String boardType) {
        if (questionId == null) return;

        CompletableFuture.runAsync(() -> {
            String emoji = classifyEmoji(subject, content, boardType);
            try {
                Optional<Question> op = questionRepository.findById(questionId);
                if (op.isPresent()) {
                    Question q = op.get();
                    q.setEmoji(emoji);
                    questionRepository.save(q);
                }
            } catch (Exception e) {
                System.err.println("[PostEmojiService] DB save failed: " + e.getMessage());
            }
        });
    }

    private String classifyEmoji(String subject, String content, String boardType) {
        String apiKey = System.getenv("GEMINI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            return DEFAULT_EMOJI;
        }

        String safeSubject = trimText(subject, 120);
        String safeContent = trimText(content, 800);
        String boardLabel = "notice".equalsIgnoreCase(boardType) ? "공지사항" : "자유게시판";

        String prompt =
            "당신은 게시글 감성·성격 분류기입니다.\n"
            + "아래 게시판 글의 제목과 내용을 읽고, 분위기나 목적에 가장 잘 어울리는 이모지 딱 1개만 출력하세요.\n"
            + "설명, 따옴표, 마침표, 다른 글자는 절대 출력하지 마세요.\n"
            + "반드시 다음 허용 목록 중에서만 고르세요: " + String.join(" ", ALLOWED_EMOJIS) + "\n\n"
            + "게시판: " + boardLabel + "\n"
            + "제목: " + safeSubject + "\n"
            + "내용: " + safeContent;

        String bodyJson =
            "{\"contents\":[{\"parts\":[{\"text\":\"" + escapeJson(prompt) + "\"}]}],"
            + "\"generationConfig\":{\"temperature\":0.1,\"maxOutputTokens\":16}}";

        for (String model : MODELS) {
            try {
                String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                    + model + ":generateContent?key=" + apiKey;

                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
                    .build();

                HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() >= 200 && res.statusCode() < 300) {
                    String picked = extractAllowedEmoji(res.body());
                    if (picked != null) {
                        return picked;
                    }
                } else {
                    System.err.println("[PostEmojiService] " + model + " HTTP " + res.statusCode());
                }
            } catch (Exception e) {
                System.err.println("[PostEmojiService] " + model + " error: " + e.getMessage());
            }
        }

        return DEFAULT_EMOJI;
    }

    private String extractAllowedEmoji(String responseJson) {
        if (responseJson == null || responseJson.isBlank()) return null;
        Matcher m = TEXT_PATTERN.matcher(responseJson);
        if (!m.find()) return null;
        String text = unescapeJson(m.group(1)).trim();
        for (String emoji : ALLOWED_EMOJIS) {
            if (text.contains(emoji)) {
                return emoji;
            }
        }
        return null;
    }

    private String trimText(String s, int maxLen) {
        if (s == null) return "";
        String cleaned = s.replaceAll("\\s+", " ").trim();
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen) : cleaned;
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    private String unescapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                if (next == 'u' && i + 5 < s.length()) {
                    try {
                        int code = Integer.parseInt(s.substring(i + 2, i + 6), 16);
                        sb.append((char) code);
                        i += 5;
                        continue;
                    } catch (NumberFormatException ignored) {}
                } else if (next == 'n') {
                    sb.append('\n');
                    i++;
                    continue;
                } else if (next == 'r') {
                    sb.append('\r');
                    i++;
                    continue;
                } else if (next == 't') {
                    sb.append('\t');
                    i++;
                    continue;
                } else if (next == '"' || next == '\\' || next == '/') {
                    sb.append(next);
                    i++;
                    continue;
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }
}

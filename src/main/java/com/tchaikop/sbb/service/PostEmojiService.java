package com.tchaikop.sbb.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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

    private static final String[] MODELS = {
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite",
        "gemini-4-hydrogen",
        "gemini-helium"
    };

    private static final Pattern TEXT_PATTERN = Pattern.compile("\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(6))
        .build();

    @Autowired
    private QuestionRepository questionRepository;

    public void assignEmojiAsync(Integer questionId, String subject, String content, String boardType) {
        if (questionId == null) return;

        CompletableFuture.runAsync(() -> {
            String emoji = classifyEmoji(subject, content);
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

    private String classifyEmoji(String subject, String content) {
        String apiKey = System.getenv("GEMINI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            return null;
        }

        String safeSubject = trimText(subject, 120);
        String safeContent = trimText(content, 800);

        String prompt =
            "아래 게시글의 제목과 본문 전체의 분위기·감성·주제를 읽고 판단하세요.\n"
            + "이모지 하나를 붙이는 것이 정말 자연스럽고 어울린다고 판단될 때만 가장 잘 맞는 이모지 딱 1개만 출력하세요.\n"
            + "평범하거나 중립적인 글, 단순 기록, 애매한 글이라면 억지로 붙이지 말고 반드시 NONE 이라고만 출력하세요.\n"
            + "설명, 따옴표, 마침표, 다른 글자는 절대 출력하지 마세요.\n\n"
            + "제목: " + safeSubject + "\n"
            + "본문: " + safeContent;

        String bodyJson =
            "{\"contents\":[{\"parts\":[{\"text\":\"" + escapeJson(prompt) + "\"}]}],"
            + "\"generationConfig\":{\"temperature\":0.2,\"maxOutputTokens\":24,\"thinkingConfig\":{\"thinkingLevel\":\"low\"}}}";

        for (String model : MODELS) {
            try {
                String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                    + model + ":generateContent?key=" + apiKey;

                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
                    .build();

                HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() >= 200 && res.statusCode() < 300) {
                    String rawText = extractRawText(res.body());
                    if (rawText != null) {
                        String trimmed = rawText.trim();
                        if (trimmed.isEmpty() || "NONE".equalsIgnoreCase(trimmed)) {
                            return null;
                        }
                        String emoji = extractFirstEmoji(trimmed);
                        if (emoji != null) {
                            return emoji;
                        }
                        return null;
                    }
                } else {
                    System.err.println("[PostEmojiService] " + model + " HTTP " + res.statusCode());
                }
            } catch (Exception e) {
                System.err.println("[PostEmojiService] " + model + " error: " + e.getMessage());
            }
        }

        return null;
    }

    private String extractRawText(String responseJson) {
        if (responseJson == null || responseJson.isBlank()) return null;
        Matcher m = TEXT_PATTERN.matcher(responseJson);
        if (!m.find()) return null;
        return unescapeJson(m.group(1));
    }

    private String extractFirstEmoji(String text) {
        if (text == null || text.isEmpty()) return null;
        int len = text.length();
        for (int i = 0; i < len; ) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            if (isEmojiCodePoint(cp)) {
                StringBuilder sb = new StringBuilder();
                sb.appendCodePoint(cp);
                int idx = i + charCount;
                while (idx < len) {
                    int nextCp = text.codePointAt(idx);
                    int nextCount = Character.charCount(nextCp);
                    if (nextCp == 0xFE0F || nextCp == 0x200D || (nextCp >= 0x1F3FB && nextCp <= 0x1F3FF)) {
                        if (sb.length() + nextCount > 16) break;
                        sb.appendCodePoint(nextCp);
                        idx += nextCount;
                        if (nextCp == 0x200D && idx < len) {
                            int zwjNext = text.codePointAt(idx);
                            int zwjCount = Character.charCount(zwjNext);
                            if (sb.length() + zwjCount <= 16) {
                                sb.appendCodePoint(zwjNext);
                                idx += zwjCount;
                            }
                        }
                    } else {
                        break;
                    }
                }
                return sb.length() <= 16 ? sb.toString() : null;
            }
            i += charCount;
        }
        return null;
    }

    private boolean isEmojiCodePoint(int cp) {
        return cp >= 0x1F000
            || (cp >= 0x2600 && cp <= 0x27BF)
            || cp == 0x2B50
            || cp == 0x2B55
            || cp == 0x203C
            || cp == 0x2049
            || cp == 0x231A
            || cp == 0x231B
            || cp == 0x23E9
            || cp == 0x23EA
            || cp == 0x23F0
            || cp == 0x23F3
            || cp == 0x25FD
            || cp == 0x25FE
            || cp == 0x3030
            || cp == 0x303D
            || cp == 0x3297
            || cp == 0x3299;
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

package com.tchaikop.sbb.service;

import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class TelegramNotifier {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r);
        t.setDaemon(true);
        t.setName("telegram-notify");
        return t;
    });

    public void notifyNewUser(String username, String provider) {
        String safeUser = clean(username, 60);
        String safeProvider = clean(provider, 30);
        String msg = "[Tchaikop.AX 신규 회원]\n"
                + "아이디: " + safeUser + "\n"
                + "가입 경로: " + safeProvider + "\n"
                + "시각: " + nowKst();
        sendAsync(msg);
    }

    public void notifyNewPost(String boardType, String title, String author) {
        String boardLabel = "notice".equalsIgnoreCase(boardType) ? "공지사항" : "자유게시판";
        String msg = "[Tchaikop.AX 새 게시글]\n"
                + "게시판: " + boardLabel + "\n"
                + "제목: " + clean(title, 80) + "\n"
                + "작성자: " + clean(author, 40) + "\n"
                + "시각: " + nowKst();
        sendAsync(msg);
    }

    public void notifyNewComment(String postTitle, String author, String preview) {
        String msg = "[Tchaikop.AX 새 댓글]\n"
                + "원글: " + clean(postTitle, 80) + "\n"
                + "작성자: " + clean(author, 40) + "\n"
                + "내용: " + clean(preview, 100) + "\n"
                + "시각: " + nowKst();
        sendAsync(msg);
    }

    public void sendAsync(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        POOL.submit(() -> sendNow(text));
    }

    private void sendNow(String text) {
        String token = System.getenv("TELEGRAM_BOT_TOKEN");
        String chatId = System.getenv("TELEGRAM_CHAT_ID");
        if (token == null || token.isBlank() || chatId == null || chatId.isBlank()) {
            return;
        }
        try {
            String url = "https://api.telegram.org/bot" + token.trim() + "/sendMessage";
            String body = "{"
                    + "\"chat_id\":" + jsonString(chatId.trim()) + ","
                    + "\"text\":" + jsonString(text)
                    + "}";

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                System.err.println("[TelegramNotifier] HTTP " + resp.statusCode() + " body=" + resp.body());
            } else {
                System.out.println("[TelegramNotifier] Sent OK");
            }
        } catch (Exception e) {
            System.err.println("[TelegramNotifier] Error: " + e.getClass().getSimpleName());
        }
    }

    private String nowKst() {
        return LocalDateTime.now(KST).format(FMT);
    }

    private String clean(String s, int maxLen) {
        if (s == null) return "-";
        String trimmed = s.replaceAll("\\s+", " ").trim();
        if (trimmed.isEmpty()) return "-";
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen) + "...";
    }

    private String jsonString(String s) {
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
}

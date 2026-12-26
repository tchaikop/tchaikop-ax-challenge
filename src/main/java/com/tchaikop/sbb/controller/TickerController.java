package com.tchaikop.sbb.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
public class TickerController {

    private static final long NEWS_TTL_MS = 10 * 60 * 1000L;
    private static final long MARKET_TTL_MS = 2 * 60 * 1000L;

    private static final Pattern ITEM_PATTERN = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL);
    private static final Pattern TITLE_PATTERN = Pattern.compile("<title>(.*?)</title>", Pattern.DOTALL);
    private static final Pattern LINK_PATTERN = Pattern.compile("<link>(.*?)</link>", Pattern.DOTALL);
    private static final Pattern PRICE_PATTERN = Pattern.compile("\"regularMarketPrice\"\\s*:\\s*([0-9.]+)");
    private static final Pattern PREV_PATTERN = Pattern.compile("\"chartPreviousClose\"\\s*:\\s*([0-9.]+)");

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(6))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    private final Object newsLock = new Object();
    private volatile List cachedNews = new ArrayList();
    private volatile long newsExpiresAt = 0L;

    private final Object marketLock = new Object();
    private volatile List cachedMarkets = new ArrayList();
    private volatile long marketExpiresAt = 0L;

    @GetMapping("/api/ticker")
    public Map getTicker() {
        Map res = new HashMap();
        res.put("news", getNewsCached());
        res.put("markets", getMarketsCached());
        return res;
    }

    private List getNewsCached() {
        long now = System.currentTimeMillis();
        if (now < newsExpiresAt && !cachedNews.isEmpty()) {
            return cachedNews;
        }
        synchronized (newsLock) {
            if (now < newsExpiresAt && !cachedNews.isEmpty()) {
                return cachedNews;
            }
            try {
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://news.google.com/rss?hl=ko&gl=KR&ceid=KR:ko"))
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "Mozilla/5.0")
                    .GET()
                    .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 200) {
                    List list = new ArrayList();
                    Matcher m = ITEM_PATTERN.matcher(resp.body());
                    while (m.find() && list.size() < 12) {
                        String block = m.group(1);
                        String title = cleanXml(firstGroup(TITLE_PATTERN, block));
                        String link = cleanXml(firstGroup(LINK_PATTERN, block));
                        if (!title.isEmpty()) {
                            Map item = new HashMap();
                            item.put("title", title);
                            item.put("url", link);
                            list.add(item);
                        }
                    }
                    if (!list.isEmpty()) {
                        cachedNews = list;
                    }
                }
            } catch (Exception e) {
                System.err.println("[Ticker] News error: " + e.getMessage());
            }
            newsExpiresAt = now + NEWS_TTL_MS;
        }
        return cachedNews;
    }

    private List getMarketsCached() {
        long now = System.currentTimeMillis();
        if (now < marketExpiresAt && !cachedMarkets.isEmpty()) {
            return cachedMarkets;
        }
        synchronized (marketLock) {
            if (now < marketExpiresAt && !cachedMarkets.isEmpty()) {
                return cachedMarkets;
            }
            List list = new ArrayList();

            addYahooQuote(list, "KOSPI", "%5EKS11", 2, "");
            addYahooQuote(list, "NASDAQ", "%5EIXIC", 2, "");
            addYahooQuote(list, "USD/KRW", "KRW%3DX", 1, "");
            addCoinGeckoQuotes(list);

            if (!list.isEmpty()) {
                cachedMarkets = list;
            }
            marketExpiresAt = now + MARKET_TTL_MS;
        }
        return cachedMarkets;
    }

    private void addYahooQuote(List out, String label, String encodedSymbol, int decimals, String prefix) {
        try {
            String url = "https://query1.finance.yahoo.com/v8/finance/chart/" + encodedSymbol + "?interval=1d&range=2d";
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .header("User-Agent", "Mozilla/5.0")
                .GET()
                .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200) return;

            String json = resp.body();
            String pStr = firstGroup(PRICE_PATTERN, json);
            String cStr = firstGroup(PREV_PATTERN, json);
            if (pStr.isEmpty()) return;

            double price = Double.parseDouble(pStr);
            double pct = 0.0;
            if (!cStr.isEmpty()) {
                double prev = Double.parseDouble(cStr);
                if (prev > 0) pct = ((price - prev) / prev) * 100.0;
            }

            Map q = new HashMap();
            q.put("label", label);
            q.put("price", prefix + formatNum(price, decimals));
            q.put("change", String.format("%+.2f%%", pct));
            q.put("dir", pct > 0.005 ? "up" : (pct < -0.005 ? "down" : "flat"));
            out.add(q);
        } catch (Exception e) {
            System.err.println("[Ticker] Quote error (" + label + "): " + e.getMessage());
        }
    }

    private void addCoinGeckoQuotes(List out) {
        try {
            String url = "https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=usd&include_24hr_change=true";
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .header("User-Agent", "Mozilla/5.0")
                .GET()
                .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200) return;

            String json = resp.body();
            addCoinFromJson(out, json, "bitcoin", "BTC");
            addCoinFromJson(out, json, "ethereum", "ETH");
        } catch (Exception e) {
            System.err.println("[Ticker] Crypto error: " + e.getMessage());
        }
    }

    private void addCoinFromJson(List out, String json, String id, String label) {
        Pattern p = Pattern.compile("\"" + id + "\"\\s*:\\s*\\{[^}]*\"usd\"\\s*:\\s*([0-9.]+)[^}]*\"usd_24h_change\"\\s*:\\s*(-?[0-9.]+)");
        Matcher m = p.matcher(json);
        if (!m.find()) return;

        double price = Double.parseDouble(m.group(1));
        double pct = Double.parseDouble(m.group(2));

        Map q = new HashMap();
        q.put("label", label);
        q.put("price", "$" + formatNum(price, 0));
        q.put("change", String.format("%+.2f%%", pct));
        q.put("dir", pct > 0.005 ? "up" : (pct < -0.005 ? "down" : "flat"));
        out.add(q);
    }

    private String formatNum(double value, int decimals) {
        String fmt = decimals == 0 ? "%,.0f" : ("%," + "." + decimals + "f");
        return String.format(fmt, value);
    }

    private String firstGroup(Pattern pattern, String text) {
        if (text == null) return "";
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : "";
    }

    private String cleanXml(String s) {
        if (s == null) return "";
        String v = s.replace("<![CDATA[", "").replace("]]>", "");
        v = v.replace("&amp;", "&")
             .replace("&lt;", "<")
             .replace("&gt;", ">")
             .replace("&quot;", "\"")
             .replace("&#39;", "'")
             .replace("&apos;", "'");
        return v.replaceAll("\\s+", " ").trim();
    }
}

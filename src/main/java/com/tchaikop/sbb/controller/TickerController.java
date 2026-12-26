package com.tchaikop.sbb.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@SuppressWarnings({"rawtypes", "unchecked"})
public class TickerController {

    private static final long NEWS_CACHE_MS = 10L * 60L * 1000L;
    private static final long MARKET_CACHE_MS = 2L * 60L * 1000L;

    private static final String NEWS_RSS_URL =
            "https://news.google.com/rss?hl=ko&gl=KR&ceid=KR:ko";
    private static final String COINGECKO_URL =
            "https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=usd&include_24hr_change=true";

    private static final String[][] INDEX_TARGETS = new String[][]{
            {"^KS11", "코스피", "pt"},
            {"^KQ11", "코스닥", "pt"},
            {"^DJI", "다우", "pt"},
            {"^IXIC", "나스닥", "pt"},
            {"KRW=X", "원/달러", "won"}
    };

    private static final String[][] STOCK_MOVER_TARGETS = new String[][]{
            {"005930.KS", "삼성전자", "wonInt"},
            {"000660.KS", "SK하이닉스", "wonInt"},
            {"005380.KS", "현대차", "wonInt"},
            {"035420.KS", "NAVER", "wonInt"},
            {"035720.KS", "카카오", "wonInt"},
            {"NVDA", "엔비디아", "usd"},
            {"TSLA", "테슬라", "usd"},
            {"AAPL", "애플", "usd"}
    };

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final ExecutorService POOL = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(r);
        t.setDaemon(true);
        t.setName("ticker-fetch");
        return t;
    });

    private static final Pattern REGULAR_PRICE_PATTERN =
            Pattern.compile("\"regularMarketPrice\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern CHART_PREV_CLOSE_PATTERN =
            Pattern.compile("\"chartPreviousClose\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern PREV_CLOSE_PATTERN =
            Pattern.compile("\"previousClose\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern BTC_PATTERN =
            Pattern.compile("\"bitcoin\"\\s*:\\s*\\{[^}]*\"usd\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)[^}]*\"usd_24h_change\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern ETH_PATTERN =
            Pattern.compile("\"ethereum\"\\s*:\\s*\\{[^}]*\"usd\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)[^}]*\"usd_24h_change\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");

    private volatile List cachedNews = new ArrayList();
    private volatile long newsUpdatedAt = 0L;

    private volatile List cachedIndices = new ArrayList();
    private volatile List cachedMovers = new ArrayList();
    private volatile long marketUpdatedAt = 0L;

    @GetMapping("/api/ticker")
    public Map getTicker() {
        long now = System.currentTimeMillis();

        if (now - newsUpdatedAt > NEWS_CACHE_MS || cachedNews.isEmpty()) {
            refreshNews(now);
        }
        if (now - marketUpdatedAt > MARKET_CACHE_MS || cachedIndices.isEmpty()) {
            refreshMarkets(now);
        }

        List quotes = new ArrayList();
        for (int i = 0; i < cachedIndices.size(); i++) {
            Map item = (Map) cachedIndices.get(i);
            String name = String.valueOf(item.get("name"));
            if ("코스피".equals(name) || "코스닥".equals(name) || "원/달러".equals(name)) {
                quotes.add(item);
            }
        }
        for (int i = 0; i < cachedMovers.size(); i++) {
            Map item = (Map) cachedMovers.get(i);
            String name = String.valueOf(item.get("name"));
            if ("BTC".equals(name) || "ETH".equals(name)) {
                quotes.add(item);
            }
        }

        Map result = new LinkedHashMap();
        result.put("news", cachedNews);
        result.put("indices", cachedIndices);
        result.put("movers", cachedMovers);
        result.put("quotes", quotes);
        result.put("updatedAt", marketUpdatedAt);
        return result;
    }

    private synchronized void refreshNews(long now) {
        if (now - newsUpdatedAt <= NEWS_CACHE_MS && !cachedNews.isEmpty()) {
            return;
        }
        try {
            String xml = httpGet(NEWS_RSS_URL);
            if (xml == null || xml.isEmpty()) {
                return;
            }
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setExpandEntityReferences(false);

            Document doc = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            NodeList items = doc.getElementsByTagName("item");

            List fresh = new ArrayList();
            int limit = Math.min(items.getLength(), 12);
            for (int i = 0; i < limit; i++) {
                Element el = (Element) items.item(i);
                String title = getTagText(el, "title");
                String link = getTagText(el, "link");
                if (title != null && !title.isBlank()) {
                    Map row = new LinkedHashMap();
                    row.put("title", title.trim());
                    row.put("link", link == null ? "" : link.trim());
                    fresh.add(row);
                }
            }
            if (!fresh.isEmpty()) {
                cachedNews = fresh;
                newsUpdatedAt = now;
            }
        } catch (Exception ignored) {
            // 실패 시 기존 캐시 유지
        }
    }

    private synchronized void refreshMarkets(long now) {
        if (now - marketUpdatedAt <= MARKET_CACHE_MS && !cachedIndices.isEmpty()) {
            return;
        }
        try {
            List indexFutures = new ArrayList();
            for (int i = 0; i < INDEX_TARGETS.length; i++) {
                final String[] target = INDEX_TARGETS[i];
                indexFutures.add(POOL.submit((Callable) () ->
                        fetchYahooQuote(target[0], target[1], target[2])));
            }

            List moverFutures = new ArrayList();
            for (int i = 0; i < STOCK_MOVER_TARGETS.length; i++) {
                final String[] target = STOCK_MOVER_TARGETS[i];
                moverFutures.add(POOL.submit((Callable) () ->
                        fetchYahooQuote(target[0], target[1], target[2])));
            }

            Future cryptoFuture = POOL.submit((Callable) this::fetchCryptoQuotes);

            List freshIndices = new ArrayList();
            for (int i = 0; i < indexFutures.size(); i++) {
                try {
                    Object val = ((Future) indexFutures.get(i)).get();
                    if (val instanceof Map) {
                        freshIndices.add(val);
                    }
                } catch (Exception ignored) {
                }
            }

            List freshMovers = new ArrayList();
            for (int i = 0; i < moverFutures.size(); i++) {
                try {
                    Object val = ((Future) moverFutures.get(i)).get();
                    if (val instanceof Map) {
                        freshMovers.add(val);
                    }
                } catch (Exception ignored) {
                }
            }

            try {
                Object cryptoVal = cryptoFuture.get();
                if (cryptoVal instanceof List) {
                    freshMovers.addAll((List) cryptoVal);
                }
            } catch (Exception ignored) {
            }

            freshMovers.sort(new Comparator() {
                @Override
                public int compare(Object a, Object b) {
                    double pctA = Math.abs(toDouble(((Map) a).get("changePct")));
                    double pctB = Math.abs(toDouble(((Map) b).get("changePct")));
                    return Double.compare(pctB, pctA);
                }
            });

            if (!freshIndices.isEmpty()) {
                cachedIndices = freshIndices;
            }
            if (!freshMovers.isEmpty()) {
                cachedMovers = freshMovers;
            }
            marketUpdatedAt = now;
        } catch (Exception ignored) {
            // 실패 시 기존 캐시 유지
        }
    }

    private Map fetchYahooQuote(String symbol, String name, String formatType) {
        try {
            String encoded = URLEncoder.encode(symbol, StandardCharsets.UTF_8);
            String url = "https://query1.finance.yahoo.com/v8/finance/chart/"
                    + encoded + "?interval=1d&range=2d";
            String body = httpGet(url);
            if (body == null || body.isEmpty()) {
                return null;
            }

            Double price = extractDouble(REGULAR_PRICE_PATTERN, body);
            Double prev = extractDouble(CHART_PREV_CLOSE_PATTERN, body);
            if (prev == null || prev <= 0.0) {
                prev = extractDouble(PREV_CLOSE_PATTERN, body);
            }
            if (price == null || prev == null || prev <= 0.0) {
                return null;
            }

            double changePct = ((price - prev) / prev) * 100.0;
            return buildQuoteItem(symbol, name, price, changePct, formatType);
        } catch (Exception e) {
            return null;
        }
    }

    private List fetchCryptoQuotes() {
        List list = new ArrayList();
        try {
            String body = httpGet(COINGECKO_URL);
            if (body == null || body.isEmpty()) {
                return list;
            }
            Matcher btc = BTC_PATTERN.matcher(body);
            if (btc.find()) {
                double price = Double.parseDouble(btc.group(1));
                double pct = Double.parseDouble(btc.group(2));
                list.add(buildQuoteItem("BTC", "BTC", price, pct, "usdInt"));
            }
            Matcher eth = ETH_PATTERN.matcher(body);
            if (eth.find()) {
                double price = Double.parseDouble(eth.group(1));
                double pct = Double.parseDouble(eth.group(2));
                list.add(buildQuoteItem("ETH", "ETH", price, pct, "usdInt"));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private Map buildQuoteItem(String symbol, String name, double price, double changePct, String formatType) {
        String priceText;
        if ("wonInt".equals(formatType)) {
            priceText = new DecimalFormat("#,##0").format(Math.round(price)) + "원";
        } else if ("won".equals(formatType)) {
            priceText = new DecimalFormat("#,##0.0").format(price) + "원";
        } else if ("usd".equals(formatType)) {
            priceText = "$" + new DecimalFormat("#,##0.00").format(price);
        } else if ("usdInt".equals(formatType)) {
            priceText = "$" + new DecimalFormat("#,##0").format(Math.round(price));
        } else {
            priceText = new DecimalFormat("#,##0.00").format(price);
        }

        double roundedPct = Math.round(changePct * 100.0) / 100.0;
        String sign = roundedPct > 0 ? "+" : "";
        String changeText = sign + new DecimalFormat("0.00").format(roundedPct) + "%";

        Map row = new HashMap();
        row.put("symbol", symbol);
        row.put("name", name);
        row.put("price", priceText);
        row.put("change", changeText);
        row.put("changePct", roundedPct);
        row.put("up", roundedPct >= 0.0);
        return row;
    }

    private String httpGet(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .header("User-Agent", "Mozilla/5.0 (compatible; TchaikopTicker/1.0)")
                    .header("Accept", "application/json,application/xml,text/xml,*/*")
                    .GET()
                    .build();
            HttpResponse response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return String.valueOf(response.body());
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private Double extractDouble(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private double toDouble(Object obj) {
        if (obj instanceof Number) {
            return ((Number) obj).doubleValue();
        }
        return 0.0;
    }

    private String getTagText(Element parent, String tag) {
        NodeList nodes = parent.getElementsByTagName(tag);
        if (nodes == null || nodes.getLength() == 0) {
            return null;
        }
        return nodes.item(0).getTextContent();
    }
}

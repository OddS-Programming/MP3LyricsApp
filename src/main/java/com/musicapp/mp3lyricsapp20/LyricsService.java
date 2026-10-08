package com.musicapp.mp3lyricsapp20;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.util.concurrent.TimeUnit;

/**
 * Fetches lyrics fast over plain HTTP first (about a second) and only falls back
 * to a real browser (slow) when Genius does not serve the lyrics in the HTML.
 */
public class LyricsService {

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build();
    private final GeniusLyricsFetcherSelenium browser = new GeniusLyricsFetcherSelenium(true);

    public String fetch(String songUrl) {
        String lyrics = fetchViaHttp(songUrl);
        if (lyrics != null) return lyrics;
        return browser.fetchLyrics(songUrl);
    }

    private String fetchViaHttp(String songUrl) {
        Request req = new Request.Builder()
                .url(songUrl)
                .header("User-Agent", UA)
                .header("Accept-Language", "en-US,en;q=0.9,ru;q=0.8")
                .build();

        try (Response resp = http.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return null;

            Document doc = Jsoup.parse(resp.body().string());
            Elements blocks = doc.select("div[data-lyrics-container=true]");
            if (blocks.isEmpty()) return null;

            StringBuilder sb = new StringBuilder();
            for (Element block : blocks) {
                String text = block.wholeText().trim();
                if (!text.isEmpty()) {
                    if (!sb.isEmpty()) sb.append("\n\n");
                    sb.append(text);
                }
            }

            String lyrics = GeniusLyricsFetcherSelenium.normalizeLyrics(sb.toString());
            return (lyrics == null || lyrics.isBlank()) ? null : lyrics;
        } catch (Exception e) {
            return null;
        }
    }
}

package com.gathin.tvhome;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

final class MeeruSource {
    static final String AGENT = "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 Chrome/125.0.0.0 Safari/537.36";
    private static final String BASE = "https://www.skylinewebcams.com/ru/webcam/";
    static final int CONNECT_MS = 12_000;
    static final int READ_MS = 16_000;
    private static final Pattern LIVE = Pattern.compile(
            "\\bsource\\s*:\\s*[\"']livee?\\.m3u8(\\?[^\"'\\s<>]+)[\"']", Pattern.CASE_INSENSITIVE);

    static String playlist(String html) throws IOException {
        Matcher match = LIVE.matcher(html);
        if (!match.find()) throw new IOException("Missing live playlist");
        return "https://hd-auth.skylinewebcams.com/live.m3u8" + match.group(1).replace("&amp;", "&");
    }

    static String resolve(String path) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(BASE + path).openConnection();
        connection.setConnectTimeout(CONNECT_MS);
        connection.setReadTimeout(READ_MS);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", AGENT);
        connection.setInstanceFollowRedirects(false);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Camera unavailable");
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream page = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int count; (count = in.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Camera request cancelled");
                    if (page.size() + count > 1024 * 1024) throw new IOException("Invalid camera page");
                    page.write(buffer, 0, count);
                }
                return playlist(new String(page.toByteArray(), StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }
}

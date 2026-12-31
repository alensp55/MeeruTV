package com.gathin.tvhome;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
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

    private static final Pattern CONTENT = Pattern.compile(
            "\"contentUrl\"\\s*:\\s*\"(https://[^\"\\s<>]+\\.m3u8(?:\\?[^\"\\s<>]*)?)\"");

    static String worldStream(String page) throws IOException {
        Matcher links = CONTENT.matcher(page.replace("\\/", "/"));
        while (links.find()) {
            String address = links.group(1).replace("&amp;", "&");
            URI u = Camera.https(address);
            if (u.getHost().endsWith(".timetechnology.ru") && (u.getPort() == -1 || u.getPort() == 8080)) {
                return address;
            }
        }
        throw new IOException("No compatible live camera");
    }

    static String resolve(Camera camera) throws IOException {
        switch (camera.provider) {
            case SKYLINE: return resolve(camera.path);
            case WORLDVIEW: return worldStream(download(camera.path, READ_MS));
            case HLS: return camera.path;
            default: return CameraFeeds.resolve(camera);
        }
    }

    static String resolve(String path) throws IOException {
        return playlist(download(BASE + path, READ_MS));
    }

    static boolean live(String manifest) {
        String body = manifest.trim();
        return body.startsWith("#EXTM3U") && !body.contains("#EXT-X-ENDLIST")
                && (body.contains("#EXTINF:") || body.contains("#EXT-X-STREAM-INF:"));
    }

    static String check(Camera camera) throws IOException {
        String link = resolve(camera);
        String manifest = download(link, 8000, camera);
        if (!live(manifest) && !(CameraFeeds.recorded(link) && manifest.startsWith("#EXTM3U"))) {
            throw new IOException("Stream unavailable");
        }
        return link;
    }

    private static String download(String url, int readMs) throws IOException {
        return download(url, readMs, null);
    }

    static String broadcast(String url) throws IOException {
        return download(url, READ_MS, null, "https://resort-elbrus.ru/webcams");
    }

    static String page(String url) throws IOException {
        return download(url, READ_MS);
    }

    private static String download(String url, int readMs, Camera camera) throws IOException {
        return download(url, readMs, camera, null);
    }

    private static String download(String url, int ms, Camera camera, String referer) throws IOException {
        try {
            return request(url, ms, camera, referer);
        } catch (ArrayIndexOutOfBoundsException failure) {
            // Mi TV Android 9 can throw from the system Okio buffer while serialising request headers.
            if (!isHeaderFailure(failure) || Thread.currentThread().isInterrupted()) throw failure;
            return request(url, ms, camera, referer);
        }
    }

    static boolean isHeaderFailure(ArrayIndexOutOfBoundsException error) {
        StackTraceElement[] trace = error.getStackTrace();
        return trace.length > 0 && trace[0].getClassName().equals("com.android.okhttp.okio.Buffer")
                && trace[0].getMethodName().equals("writeUtf8");
    }

    private static String request(String url, int ms, Camera camera, String referer) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection();
        if (referer != null) connection.setRequestProperty("Referer", referer);
        connection.setConnectTimeout(CONNECT_MS);
        connection.setReadTimeout(ms);
        connection.setUseCaches(false);
        CameraFeeds.headers(camera).forEach(connection::setRequestProperty);
        connection.setInstanceFollowRedirects(false);
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new IOException("HTTP " + status + " at " + connection.getURL().getHost());
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream page = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int count; (count = in.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Camera request cancelled");
                    if (page.size() + count > 1024 * 1024) throw new IOException("Invalid camera page");
                    page.write(buffer, 0, count);
                }
                return new String(page.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }
}

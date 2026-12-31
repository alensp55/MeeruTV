package com.gathin.tvhome;

import java.io.IOException;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolve fresh provider links from the selected public camera, never from a neighbouring card. */
final class CameraFeeds {
    private static final String RESORT = "https://krasnayapolyanaresort.ru/webcams";
    private static final String ARCHIVE = "https://video2archives.earthcam.com/earthcamtv-vod/";
    private static final String YOUTUBE = "https://www.youtube.com/watch?v=";

    private static final String WEST = "https://kgd.ru/traffic/camera/21-zelenogradsk-zakat";

    static void validate(Camera c, URI uri) {
        boolean valid;
        String host = uri.getHost();
        switch (c.provider) {
            case EARTHCAM:
                valid = host.equals("www.earthcam.com") && ("cam=" + c.id).equals(uri.getRawQuery());
                break;
            case SOCHI:
                valid = c.path.matches("https://sochi\\.camera/vse-kamery/cam-[0-9]+/");
                break;
            case KGD:
                valid = c.path.equals(WEST);
                break;
            case POLYANA:
                valid = c.path.matches("https://krasnayapolyanaresort\\.ru/webcams/[0-9]+-[0-9]+");
                break;
            case EDGE:
                valid = host.equals("140868.edgevideo.ru") && uri.getPath().matches("/broadcasts/[0-9_]+");
                break;
            case IPCAM:
                valid = (host.equals("ipcamlive.com") || host.equals("g3.ipcamlive.com"))
                        && uri.getPath().matches("/player/(live-cdn|player)\\.php");
                break;
            case RUTUBE:
                valid = host.equals("rutube.ru") && uri.getPath().matches("/play/embed/[0-9a-f]{32}/");
                break;
            case YOUTUBE:
                valid = c.path.startsWith(YOUTUBE) && c.path.substring(YOUTUBE.length()).matches("[\\w-]{11}");
                break;
            case EMBED:
                valid = c.path.matches("https://rtsp\\.ru/embed/[a-zA-Z0-9]+/")
                        || c.path.matches("https://vkvideo\\.ru/video_ext\\.php\\?oid=-?\\d+&id=\\d+&hd=1&autoplay=1");
                break;
            default: return;
        }
        if (!valid || uri.getPort() != -1) throw new IllegalArgumentException("Invalid provider link");
    }

    static Map<String, String> headers(Camera camera) {
        Map<String, String> result = new HashMap<>();
        result.put("User-Agent", MeeruSource.AGENT);
        if (camera != null) {
            switch (camera.provider) {
                case SOCHI: case KGD:
                case EARTHCAM: case EDGE: case IPCAM: case POLYANA: case RUTUBE:
                    result.put("Referer", camera.path);
                    result.put("Origin", "https://" + URI.create(camera.path).getHost());
                    break;
                default: break;
            }
        }
        return result;
    }

    static boolean recorded(String url) {
        return url.startsWith(ARCHIVE);
    }

    private static String extract(String text, String regex) throws IOException {
        Matcher found = Pattern.compile(regex).matcher(text);
        if (!found.find()) throw new IOException("Missing provider value");
        return found.group(1);
    }

    static String earth(String page, String id) throws IOException {
        String key = "\"" + id + "\":{";
        int start = page.indexOf(key);
        int end = page.indexOf('}', start + key.length());
        if (start < 0 || end < 0) throw new IOException("Missing EarthCam");
        String data = page.substring(start, end).replace("\\/", "/");
        String state = extract(data, "\"cam_state\":\"([01])\"");
        if ("0".equals(state)) {
            String clip = extract(data, "\"backup_clip\":\"([^\"]+)\"");
            if (recorded(clip) && Camera.https(clip).getPath().endsWith("/backup.mp4/playlist.m3u8")) return clip;
        } else {
            String address = extract(data, "\"stream\":\"([^\"]+)\"").replace("\\u0026", "&");
            URI stream = Camera.https(address);
            if (stream.getHost().matches("videos(-\\d+)?\\.earthcam\\.com") && stream.getPort() == -1
                    && stream.getPath().endsWith(".m3u8")) return address;
        }
        throw new IOException("Unavailable EarthCam");
    }

    static String polyana(String page, String slug) throws IOException {
        String key = "\"slug\":\"" + slug + "\",\"stream_url\":\"";
        String data = page.replace("\\\"", "\"").replace("\\/", "/");
        int pos = data.indexOf(key);
        int end = data.indexOf('"', pos + key.length());
        if (pos < 0 || end < 0) throw new IOException("Missing resort camera");
        String url = data.substring(pos + key.length(), end).replace("\\u0026", "&");
        if (url.matches("https://sochi\\.camera:8443/cam_\\d+/index\\.m3u8(\\?[^\\s\"]+)?")) return url;
        throw new IOException("Invalid resort camera");
    }

    static String panwa(String html) throws IOException {
        String id = extract(html, "<link rel=\"canonical\" href=\"https://www\\.youtube\\.com/watch"
                + "\\?v=([\\w-]{11})\"");
        return YOUTUBE + id;
    }

    static String sochi(String page, String path) throws IOException {
        String number = extract(path, "/cam-([0-9]+)/$");
        String url = extract(page.replace("\\/", "/"), "\"hd_url\"\\s*:\\s*\"([^\"]+)\"")
                .replace("\\u0026", "&");
        URI uri = Camera.https(url);
        if (!"sochi.camera".equals(uri.getHost()) || uri.getPort() != 8443
                || !uri.getRawPath().equals("/cam_" + number + "/index.m3u8")) {
            throw new IOException("Unexpected Sochi stream");
        }
        return url;
    }

    static String zelenogradsk(String page) throws IOException {
        return extract(page, "var\\s+url\\s*=\\s*\"(https://mmx\\.kgd\\.ru/traffic/trafcam7bagram\\.m3u8)\"");
    }

    static String resolve(Camera c) throws IOException {
        String html;
        switch (c.provider) {
            case SOCHI:
                return sochi(MeeruSource.page(c.path + "?format=json"), c.path);
            case KGD:
                return zelenogradsk(MeeruSource.page(c.path));
            case YOUTUBE:
                if (!"panwa".equals(c.id)) return c.path;
                try {
                    String channel = "https://m.youtube.com/channel/UCBN-78P4_zlfFxb71JgNc6A/live";
                    return panwa(MeeruSource.page(channel));
                } catch (IOException unavailable) {
                    return c.path;
                }
            case EARTHCAM:
                return earth(MeeruSource.page(c.path), c.id);
            case POLYANA:
                return polyana(MeeruSource.page(RESORT), c.path.substring(RESORT.length() + 1));
            case EDGE:
                html = MeeruSource.broadcast(c.path);
                return extract(html,
                        "\"source\":\"(https://140868\\.edgevideo\\.ru/streams/[0-9_]+/playlist\\.m3u8)\"");
            case IPCAM:
                html = MeeruSource.page(c.path);
                String host = extract(html, "var address = 'https?://(s[0-9]+\\.ipcamlive\\.com)/'");
                String stream = extract(html, "var streamid = '([a-z0-9]+)'");
                return "https://" + host + "/streams/" + stream + "/stream.m3u8";
            case RUTUBE:
                String api = c.path.replace("/play/embed/", "/api/play/options/") + "?format=json";
                html = MeeruSource.page(api).replace("\\/", "/").replace("\\u0026", "&");
                return extract(html, "\"url\"\\s*:\\s*\"(https://bl\\.rutube\\.ru/livestream/[a-f0-9]+/"
                        + "index\\.m3u8[^\"\\s]*)\"");
            default: throw new IOException("External player");
        }
    }
}

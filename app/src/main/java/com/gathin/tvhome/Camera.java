package com.gathin.tvhome;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class Camera {
    enum Provider { SKYLINE, WORLDVIEW, HLS, EARTHCAM, POLYANA, EDGE, IPCAM, RUTUBE, EMBED, YOUTUBE, SOCHI, KGD }
    static final String MEERU = "814";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    final String id, path, name, point, preview;
    final Provider provider;
    final ZoneId zone;

    private Camera(String[] fields) {
        id = fields[0];
        zone = ZoneId.of(fields[1]);
        path = fields[2];
        name = fields[3];
        point = fields[4];
        Conditions.endpoint(point);
        provider = Provider.valueOf(fields[5]);
        if (!id.matches("[a-zA-Z0-9_-]{1,60}") || name.isEmpty() || name.length() > 128) {
            throw new IllegalArgumentException("Invalid camera");
        }
        if (provider == Provider.SKYLINE) {
            if (!id.matches("[0-9]+") || !path.matches("[a-zA-Z0-9_/-]+\\.html")) {
                throw new IllegalArgumentException("Invalid Skyline camera");
            }
            preview = "https://cdn.skylinewebcams.com/live" + id + ".jpg";
        } else {
            URI uri = https(path);
            CameraFeeds.validate(this, uri);
            if (provider == Provider.WORLDVIEW && (!"worldviewstream.com".equals(uri.getHost())
                    || !uri.getPath().startsWith("/ru/webcams/") || uri.getPort() != -1)) {
                throw new IllegalArgumentException("Invalid Worldview page");
            }
            if (provider == Provider.HLS && !uri.getPath().endsWith(".m3u8")) {
                throw new IllegalArgumentException("HLS playlist required");
            }
            preview = fields.length == 7 ? fields[6] : "";
            if (!preview.isEmpty()) https(preview);
        }
    }

    static URI https(String address) {
        URI uri = URI.create(address);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getPort() == 0 || uri.getPort() > 65535 || uri.getFragment() != null) {
            throw new IllegalArgumentException("HTTPS URL required");
        }
        return uri;
    }

    String time() {
        return CLOCK.format(ZonedDateTime.now(zone));
    }

    static List<Camera> read(InputStream stream) throws IOException {
        List<Camera> cameras = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null && cameras.size() < 250;) {
                if (line.startsWith("\ufeff")) line = line.substring(1);
                if (line.length() > 4096 || line.trim().isEmpty() || line.trim().startsWith("#")) continue;
                String[] fields = line.split("\t", -1);
                if (fields.length < 6 || fields.length > 7) continue;
                for (int i = 0; i < fields.length; i++) fields[i] = fields[i].trim();
                try {
                    Camera camera = new Camera(fields);
                    if (ids.add(camera.id)) cameras.add(camera);
                } catch (IllegalArgumentException | DateTimeException ignored) {
                    // One malformed entry must never prevent the TV from opening Home.
                }
            }
        }
        return cameras;
    }

    static List<Camera> withExtras(List<Camera> builtIn, File dir) {
        if (dir == null) return builtIn;
        File file = new File(dir, "cameras.tsv");
        try {
            if (!file.isFile() || file.length() > 256 * 1024) return builtIn;
            List<Camera> merged = new ArrayList<>(builtIn);
            Set<String> ids = new HashSet<>(), paths = new HashSet<>();
            for (Camera camera : builtIn) {
                ids.add(camera.id);
                paths.add(camera.path);
            }
            for (Camera camera : read(new FileInputStream(file))) {
                if (ids.contains(camera.id) || paths.contains(camera.path)) continue;
                ids.add(camera.id);
                paths.add(camera.path);
                merged.add(camera);
            }
            return merged;
        } catch (IOException | SecurityException unavailable) {
            return builtIn;
        }
    }

    static Camera saved(List<Camera> cameras, String id) {
        Camera fallback = cameras.get(0);
        for (Camera camera : cameras) {
            if (camera.id.equals(id)) return camera;
            if (camera.id.equals(MEERU)) fallback = camera;
        }
        return fallback;
    }
}

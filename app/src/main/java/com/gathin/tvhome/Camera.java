package com.gathin.tvhome;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Camera {
    static final String MEERU = "814";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    final String id, path, name;
    final ZoneId zone;

    private Camera(String[] fields) {
        id = fields[0];
        zone = ZoneId.of(fields[1]);
        path = fields[2];
        name = fields[3];
    }

    String time() {
        return CLOCK.format(ZonedDateTime.now(zone));
    }

    static List<Camera> read(InputStream stream) throws IOException {
        List<Camera> cameras = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                String[] fields = line.split("\t", 4);
                cameras.add(new Camera(fields));
            }
        }
        return cameras;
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

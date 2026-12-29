package com.gathin.tvhome;

import org.junit.Test;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class CameraTest {
    private List<Camera> catalog() throws IOException {
        return Camera.read(new FileInputStream("src/main/assets/skyline.tsv"));
    }

    @Test public void entirePageHasUniqueIdsPathsAndLocalTimes() throws IOException {
        List<Camera> cameras = catalog();
        assertEquals(120, cameras.size());
        Set<String> ids = new HashSet<>(), paths = new HashSet<>();
        for (Camera camera : cameras) {
            assertTrue(ids.add(camera.id));
            assertTrue(paths.add(camera.path));
            assertTrue(camera.path.matches("[a-zA-Z0-9_/-]+\\.html"));
            assertTrue(camera.id.matches("[0-9]+"));
            assertFalse(camera.name.trim().isEmpty());
            assertTrue(camera.time().matches("[0-2][0-9]:[0-5][0-9]"));
        }
    }

    @Test public void savedCameraAndFallback() throws IOException {
        List<Camera> cameras = catalog();
        assertEquals("Мееру · Мальдивы", Camera.saved(cameras, "unknown").name);
        assertEquals("Indian/Maldives", Camera.saved(cameras, Camera.MEERU).zone.getId());
        assertSame(cameras.get(119), Camera.saved(cameras, cameras.get(119).id));
        assertEquals("Atlantic/Canary", cameras.get(0).zone.getId());
        assertEquals("America/New_York", cameras.get(3).zone.getId());
    }
}

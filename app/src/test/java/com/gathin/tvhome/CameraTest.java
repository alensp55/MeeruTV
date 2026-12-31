package com.gathin.tvhome;

import org.junit.Test;

import java.io.FileInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class CameraTest {
    private List<Camera> catalog() throws IOException {
        return Camera.read(new FileInputStream("src/main/assets/cameras.tsv"));
    }

    @Test public void selectedCamerasKeepExactOrderUniqueIdsPathsAndLocalTimes() throws IOException {
        List<Camera> cameras = catalog();
        String[] expected = ("814 708 989 868 1200 1188 1707 5370 1159 1057 992 955 5216 538 lakhta-360 "
                + "gzcchd tsnorth4k cebu_tops sedona7 mountkilimanjaro sintmaarten_belair palomino_beach_pr "
                + "amazonrainforest queenstown saipan lafortuna caymanislands_beach campkuzuma lakhta-tower "
                + "indigo polyana-2200-1 polyana-960-2 polyana-2300-1 garabashi krugozor kata karon patong "
                + "5475 28 sochi-38 sochi-475 sochi-453 sochi-238 sochi-67 "
                + "zelenogradsk 1701 617 107 474 435 431 416 "
                + "3978 5142 979 4169 6311 3910 5751 984 810 1674").split(" ");
        assertEquals(expected.length, cameras.size());
        for (int i = 0; i < expected.length; i++) assertEquals(expected[i], cameras.get(i).id);
        Set<String> ids = new HashSet<>(), paths = new HashSet<>();
        for (Camera camera : cameras) {
            assertTrue(ids.add(camera.id));
            assertTrue(paths.add(camera.path));
            if (camera.provider == Camera.Provider.SKYLINE) {
                assertTrue(camera.path.matches("[a-zA-Z0-9_/-]+\\.html"));
                assertTrue(camera.id.matches("[0-9]+"));
            }
            assertFalse(camera.name.trim().isEmpty());
            assertTrue(camera.time().matches("[0-2][0-9]:[0-5][0-9]"));
        }
    }

    @Test public void newCamerasUseLocalTimeAndExpectedPlayer() throws IOException {
        List<Camera> cameras = catalog();
        for (int i = 46; i < 53; i++) {
            Camera c = cameras.get(i);
            String zone = i == 46 ? "Indian/Mauritius" : i <= 48 ? "Europe/Oslo" : "Europe/Rome";
            assertEquals(zone, c.zone.getId());
            assertEquals(Camera.Provider.SKYLINE, c.provider);
        }
    }

    @Test public void selectedBackgroundsUseTheTimeZoneAtEachCamera() throws IOException {
        List<Camera> cameras = catalog();
        String[] zones = {"Asia/Bangkok", "Africa/Dar_es_Salaam", "Europe/Istanbul", "Indian/Maldives",
                "Indian/Mahe", "Asia/Colombo", "America/Guadeloupe", "America/Mazatlan",
                "America/Los_Angeles", "Europe/Athens"};
        for (int i = 0; i < zones.length; i++) {
            Camera camera = cameras.get(53 + i);
            assertEquals(zones[i], camera.zone.getId());
            assertEquals(Camera.Provider.SKYLINE, camera.provider);
        }
    }

    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void earthCameraSelectionAndHeaders() throws IOException {
        String url = "https://videos-3.earthcam.com/fecnetwork/42.flv/playlist.m3u8?t=a&td=b";
        String page = "{\"first\":{\"stream\":\"https://wrong.example/a\"},"
                + "\"tsnorth4k\":{\"cam_state\":\"1\",\"stream\":\""
                + url.replace("/", "\\/").replace("&", "\\u0026") + "\"}}";
        assertEquals(url, CameraFeeds.earth(page, "tsnorth4k"));
        assertFalse(CameraFeeds.recorded(url));
        int count = 0;
        for (Camera c : catalog()) {
            if (c.provider != Camera.Provider.EARTHCAM) continue;
            assertTrue(c.path.endsWith("?cam=" + c.id));
            assertEquals(c.path, CameraFeeds.headers(c).get("Referer"));
            assertEquals("https://www.earthcam.com", CameraFeeds.headers(c).get("Origin"));
            count++;
        }
        assertEquals(13, count);
    }

    @Test public void providerBackupIsAlwaysIdentifiable() throws IOException {
        String clip = "https://video2archives.earthcam.com/earthcamtv-vod/a/backup.mp4/playlist.m3u8";
        String page = "{\"a\":{\"cam_state\":\"0\",\"backup_clip\":\"" + clip + "\"}}";
        assertTrue(CameraFeeds.recorded(CameraFeeds.earth(page, "a")));
        assertThrows(IOException.class, () -> CameraFeeds.earth(page.replace(".com/", ".com.fake/"), "a"));
        assertThrows(IOException.class, () -> CameraFeeds.earth(page, "b"));
        String wrong = "{\"a\":{\"cam_state\":\"1\"},\"b\":{\"stream\":\"https://videos-3.earthcam.com/b.m3u8\"}}";
        assertThrows(IOException.class, () -> CameraFeeds.earth(wrong, "a"));
    }

    @Test public void resortSelectsRequestedElevation() throws IOException {
        String link = "https://sochi.camera:8443/cam_1/index.m3u8?token=demo";
        String input = "{\"slug\":\"960-2\",\"stream_url\":\"" + link + "\"}";
        assertEquals(link, CameraFeeds.polyana(input.replace("\"", "\\\""), "960-2"));
        assertThrows(IOException.class, () -> CameraFeeds.polyana(input, "2200-1"));
        assertThrows(IOException.class, () -> CameraFeeds.polyana(input.replace("sochi.", "other."), "960-2"));
    }

    @Test public void legacyExternalVideoEntriesAreIgnored() throws IOException {
        String row = "old\tUTC\thttps://www.youtube.com/watch?v=abcdefghij1\tOld\t1.0,1.0\tYOUTUBE\n";
        assertTrue(Camera.read(new java.io.ByteArrayInputStream(row.getBytes(StandardCharsets.UTF_8))).isEmpty());
        for (Camera c : catalog()) {
            assertFalse(c.path.contains("youtube.com"));
            assertFalse(c.preview.contains("ytimg.com"));
        }
    }

    @Test public void retriesOnlyTheObservedAndroidHeaderFailure() {
        ArrayIndexOutOfBoundsException error = new ArrayIndexOutOfBoundsException();
        assertFalse(MeeruSource.isHeaderFailure(error));
        StackTraceElement site = new StackTraceElement(
                "com.android.okhttp.okio.Buffer", "writeUtf8", "Buffer.java", 818);
        error.setStackTrace(new StackTraceElement[]{site});
        assertTrue(MeeruSource.isHeaderFailure(error));
    }

    @Test public void sochiSelectsHdForTheRequestedCameraOnly() throws IOException {
        Camera c = Camera.saved(catalog(), "sochi-67");
        String link = "https://sochi.camera:8443/cam_67/index.m3u8?token=sample";
        String input = "{\"video_url\":\"sd\",\"hd_url\":\"" + link + "\"}";
        assertEquals(link, CameraFeeds.sochi(input, c.path));
        assertEquals(link, CameraFeeds.sochi(input.replace("/", "\\/"), c.path));
        assertThrows(IOException.class, () -> CameraFeeds.sochi(input.replace("cam_67", "cam_38"), c.path));
        assertThrows(IOException.class, () -> CameraFeeds.sochi(input.replace("sochi.", "bad."), c.path));
        assertThrows(IOException.class, () -> CameraFeeds.sochi("{}", c.path));
    }

    @Test public void westBeachRequiresItsOwnPageHeadersAndLocalClock() throws IOException {
        Camera c = Camera.saved(catalog(), "zelenogradsk");
        String link = "https://mmx.kgd.ru/traffic/trafcam7bagram.m3u8";
        String script = "var url = \"" + link + "\";";
        assertEquals(link, CameraFeeds.zelenogradsk(script));
        assertThrows(IOException.class, () -> CameraFeeds.zelenogradsk(script.replace("7bagram", "6zel")));
        assertEquals("Europe/Kaliningrad", c.zone.getId());
        assertEquals(c.path, CameraFeeds.headers(c).get("Referer"));
        assertEquals("https://kgd.ru", CameraFeeds.headers(c).get("Origin"));
    }

    @Test public void phuketKeepsBeachCameras() throws IOException {
        List<Camera> all = catalog();
        assertEquals("kata", all.get(35).id);
        assertEquals("karon", all.get(36).id);
        Camera patong = all.get(37);
        assertEquals("patong", patong.id);
        assertEquals(Camera.Provider.IPCAM, patong.provider);
        assertTrue(patong.path.contains("?alias=6ae598e375a00&"));
        assertEquals("Asia/Bangkok", patong.zone.getId());
        assertEquals("5475", all.get(38).id);
    }

    @Test public void rejectUntrustedPlayerUrls() throws IOException {
        String row = "cam\tUTC\thttps://example.org/embed/1/\tTest\t1.0,1.0\t";
        String ts = row + "EMBED\n" + row + "EARTHCAM\n" + row + "YOUTUBE\n"
                + row + "SOCHI\n" + row + "KGD\n";
        assertTrue(Camera.read(new java.io.ByteArrayInputStream(ts.getBytes(StandardCharsets.UTF_8))).isEmpty());
    }

    @Test public void lakhtaHasItsOwnSourceAndLocalTime() throws IOException {
        Camera c = Camera.saved(catalog(), "lakhta-360");
        assertEquals(Camera.Provider.WORLDVIEW, c.provider);
        assertEquals("Europe/Moscow", c.zone.getId());
        assertEquals("59.987038,30.177368", c.point);
        assertTrue(c.preview.endsWith("lakhta-center-360.webp"));
        assertTrue(c.path.endsWith("/observation-deck-of-lakhta-center"));
    }

    @Test public void externalRowsAreOptionalValidatedAndReloadable() throws IOException {
        List<Camera> base = catalog();
        File dir = folder.getRoot();
        assertSame(base, Camera.withExtras(base, dir));
        File tsv = folder.newFile("cameras.tsv");
        String row = "custom\tUTC\thttps://example.org/live.m3u8\tTest\t12.1,15.2\tHLS";
        String[] rows = {"# cameras", "bad", row.replace("UTC", "Wrong/Zone"), row.replace("12.1", "99.0"),
                row.replace("custom", "814"), row.replace("https://", "file:///"), row.replace("HLS", "OTHER"),
                row.replace("https://", "https://user@"), row.replace("live.m3u8", "page.html"),
                row, row.replace("custom", "other"), row.replace("live.m3u8", "dup.m3u8")};
        Files.write(tsv.toPath(), String.join("\n", rows).getBytes(StandardCharsets.UTF_8));
        List<Camera> merged = Camera.withExtras(base, dir);
        assertEquals(base.size() + 1, merged.size());
        assertEquals(63, base.size());
        assertSame(base.get(0), Camera.saved(merged, "814"));
        assertEquals("https://example.org/live.m3u8", MeeruSource.resolve(merged.get(base.size())));
        assertEquals("", merged.get(base.size()).preview);
        Files.write(tsv.toPath(), "broken".getBytes(StandardCharsets.UTF_8));
        assertEquals(base.size(), Camera.withExtras(base, dir).size());
    }

    @Test public void savedCameraAndFallback() throws IOException {
        List<Camera> cameras = catalog();
        assertEquals("Мееру · Мальдивы", Camera.saved(cameras, "unknown").name);
        assertEquals("Indian/Maldives", Camera.saved(cameras, Camera.MEERU).zone.getId());
        assertSame(cameras.get(51), Camera.saved(cameras, "431"));
        assertSame(cameras.get(7), Camera.saved(cameras, "5370"));
        assertEquals("America/New_York", Camera.saved(cameras, "538").zone.getId());
    }
}

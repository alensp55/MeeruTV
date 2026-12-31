package com.gathin.tvhome;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

public class MeeruSourceTest {
    @Test public void worldViewSelectsProviderHlsOnly() throws IOException {
        String hls = "https://hls-test.timetechnology.ru:8080/fixture/live.m3u8";
        assertEquals(hls, MeeruSource.worldStream("{\"contentUrl\":\"" + hls + "\"}"));
        assertEquals(hls, MeeruSource.worldStream("{\"contentUrl\": \"" + hls.replace("/", "\\/") + "\"}"));
    }

    @Test(expected = IOException.class) public void rejectsUnrelatedVideoHost() throws IOException {
        MeeruSource.worldStream("{\"contentUrl\":\"https://fake.timetechnology.ru.example.org/test.m3u8\"}");
    }

    @Test public void badPlaylistCannotReplaceCurrentStream() {
        assertTrue(MeeruSource.live("#EXTM3U\n#EXTINF:6,\na.ts"));
        assertTrue(MeeruSource.live("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nb.m3u8"));
        assertFalse(MeeruSource.live("#EXTM3U\n#EXTINF:6,\na.ts\n#EXT-X-ENDLIST"));
        assertFalse(MeeruSource.live("<html>offline</html>"));
    }

    @Test public void refreshesAndDecodesLiveQuery() throws IOException {
        assertEquals("https://hd-auth.skylinewebcams.com/live.m3u8?a=1&b=2",
                MeeruSource.playlist("source: 'livee.m3u8?a=1&amp;b=2'"));
        assertEquals("https://hd-auth.skylinewebcams.com/live.m3u8?a=3",
                MeeruSource.playlist("source : \"live.m3u8?a=3\""));
    }

    @Test(expected = IOException.class) public void rejectsOtherHosts() throws IOException {
        MeeruSource.playlist("source: 'https://example.org/live.m3u8?a=1'");
    }

    @Test(expected = IOException.class) public void missingCameraFallsBack() throws IOException {
        MeeruSource.playlist("<html>Offline</html>");
    }
}

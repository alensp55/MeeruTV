package com.gathin.tvhome;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;

public class MeeruSourceTest {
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

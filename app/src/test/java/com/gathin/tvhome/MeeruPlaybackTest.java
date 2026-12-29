package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class MeeruPlaybackTest {
    @Test public void slowTlsStillLeavesTimeToStartVideo() {
        assertEquals(12000, MeeruSource.CONNECT_MS);
        assertEquals(16000, MeeruSource.READ_MS);
        FrameWatch watch = new FrameWatch();
        watch.start(0);
        assertTrue(watch.remaining(MeeruSource.CONNECT_MS + MeeruSource.READ_MS) >= 7000);
        watch.rendered(33000);
        assertEquals(15000, watch.remaining(33000));
    }

    @Test public void firstTimeoutKeepsSelectionAndSecondRestoresPrevious() {
        assertFalse(FrameWatch.shouldRestore(true, 1));
        assertTrue(FrameWatch.shouldRestore(true, 2));
        assertFalse(FrameWatch.shouldRestore(false, 2));
        assertFalse(FrameWatch.shouldRestore(false, 50));
    }

    @Test public void stallsAndRestartsWithNewTimestamps() {
        FrameWatch watch = new FrameWatch();
        watch.start(0);
        assertFalse(watch.frame(50, 100));
        assertTrue(watch.remaining(25000) > 0);
        assertEquals(0, watch.remaining(35000));
        watch.start(28000);
        watch.rendered(31000);
        assertTrue(watch.frame(60, 32000));
        assertFalse(watch.frame(60, 46000));
        assertEquals(1, watch.remaining(46999));
        assertEquals(0, watch.remaining(47000));
        watch.start(50000);
        watch.rendered(51000);
        assertTrue(watch.frame(60, 51100));
        assertEquals(15000, watch.remaining(51100));
        assertTrue(watch.frame(61, 51200));
    }

    @Test public void continuousFramesAndShortBufferingDoNotTimeout() {
        FrameWatch watch = new FrameWatch();
        watch.start(0);
        watch.rendered(4000);
        for (int i = 0; i < 18 * 3600; i++) {
            long now = 4000L + i * 1000L / 18 + (i > 900 ? 12000 : 0);
            assertTrue(watch.remaining(now) > 0);
            assertTrue(watch.frame(i * 55555556L, now));
        }
    }

    @Test public void boundedReconnectDelays() {
        assertEquals(3000, FrameWatch.retryDelay(0));
        assertEquals(6000, FrameWatch.retryDelay(1));
        assertEquals(48000, FrameWatch.retryDelay(50));
    }

    @Test public void enlargeCompactRowAndCenterOnMiTv() {
        int inner = MeeruDock.rowWidth(1656);
        int width = MeeruDock.tileWidth(inner, 838, 8, 0, false, true, 2f);
        assertEquals(83 * 1.2f, width, 0.5f);
        assertEquals((828 / 8f - 83) * 1.2f, inner / 8f - width, 0.5f);
        assertEquals(0, MeeruDock.offset(inner, 8, 8, false));
        assertEquals(62, MeeruDock.offset(inner, 8, 7, false));
        assertEquals(-62, MeeruDock.offset(inner, 8, 7, true));
        assertEquals(0, MeeruDock.offset(inner, 8, 0, false));
    }

    @Test public void leavesOneTileBelowTheRow() {
        int tileHeight = AppAdapter.tileHeightPx(100);
        assertEquals(56, tileHeight);
        int top = MeeruDock.topPadding(838, tileHeight, 2f);
        assertEquals(tileHeight, 838 - top - 12 - 16 - tileHeight);
    }
}

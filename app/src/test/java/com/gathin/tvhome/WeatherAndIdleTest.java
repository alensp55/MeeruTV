package com.gathin.tvhome;

import android.view.KeyEvent;
import java.io.FileInputStream;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class WeatherAndIdleTest {
    @Test public void everyCameraCanRequestWeather() throws Exception {
        List<Camera> cameras = Camera.read(new FileInputStream("src/main/assets/cameras.tsv"));
        for (Camera camera : cameras) {
            assertTrue(Conditions.endpoint(camera.point).contains("current=temperature_2m,weather_code,is_day"));
        }
        assertEquals("4.4536,73.7167", Camera.saved(cameras, "814").point);
        assertEquals("40.7580,-73.9855", Camera.saved(cameras, "538").point);
        assertEquals("-15.7276,29.3150", Camera.saved(cameras, "1159").point);
        assertTrue(Conditions.endpoint(Conditions.HOME).contains("latitude=59.9386&longitude=30.3141"));
    }

    @Test public void weatherFormattingAndDayNight() {
        assertEquals("−4°", new Conditions(-4.2, 71, true, 0).temperature());
        assertEquals("0°", new Conditions(-0.2, 2, false, 0).temperature());
        assertEquals("+30°", new Conditions(29.9, 1, true, 0).temperature());
        assertEquals(Conditions.Icon.SNOW, new Conditions(-4, 85, true, 0).icon());
        assertEquals(Conditions.Icon.CLOUD_MOON, new Conditions(27, 2, false, 0).icon());
        assertEquals(Conditions.Icon.SUN, new Conditions(20, 0, true, 0).icon());
        assertEquals(Conditions.Icon.RAIN, new Conditions(1, 51, false, 0).icon());
    }

    @Test public void cacheExpiresAndClockChangesCannotKeepStaleWeather() {
        Conditions stored = Conditions.decode(new Conditions(-4.2, 73, false, 1000).encode());
        assertNotNull(stored);
        assertEquals("−4°", stored.temperature());
        assertFalse(stored.day);
        assertTrue(stored.valid(900999, Conditions.REFRESH));
        assertFalse(stored.valid(901000, Conditions.REFRESH));
        assertTrue(stored.valid(901000, Conditions.EXPIRE));
        assertFalse(stored.valid(3601000, Conditions.EXPIRE));
        assertFalse(stored.valid(999, Conditions.EXPIRE));
        assertNull(Conditions.decode("bad,data,0,1000"));
    }

    @Test public void firstPressRevealsOnlyAndSecondWorks() {
        assertEquals(30000, IdleMenu.DELAY_MS);
        for (int key : new int[]{KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ENTER}) {
            IdleMenu menu = new IdleMenu();
            menu.hide();
            assertTrue(menu.hidden());
            assertTrue(menu.consume(key, KeyEvent.ACTION_DOWN, 0));
            assertFalse(menu.hidden());
            assertTrue(menu.consume(key, KeyEvent.ACTION_DOWN, 1));
            assertTrue(menu.consume(key, KeyEvent.ACTION_UP, 0));
            assertFalse(menu.consume(key, KeyEvent.ACTION_DOWN, 0));
            assertFalse(menu.consume(key, KeyEvent.ACTION_UP, 0));
        }
    }

    @Test public void volumeAndPowerPassThrough() {
        IdleMenu menu = new IdleMenu();
        for (int key : new int[]{KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_POWER}) {
            menu.hide();
            assertFalse(menu.consume(key, KeyEvent.ACTION_DOWN, 0));
            assertFalse(menu.hidden());
            assertFalse(menu.consume(key, KeyEvent.ACTION_UP, 0));
        }
    }

    @Test public void missingKeyUpDoesNotDisableNextPress() {
        IdleMenu menu = new IdleMenu();
        menu.hide();
        assertTrue(menu.consume(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 0));
        assertFalse(menu.consume(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 0));
        menu.hide();
        menu.reset();
        assertFalse(menu.hidden());
    }
}

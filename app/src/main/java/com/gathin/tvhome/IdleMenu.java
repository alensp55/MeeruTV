package com.gathin.tvhome;

import android.view.KeyEvent;

/** Keep keyboard focus on the same tile and swallow the entire wake-up gesture, including repeats. */
final class IdleMenu {
    static final int DELAY_MS = 30_000;
    private int wakeKey = KeyEvent.KEYCODE_UNKNOWN;
    private boolean hidden;

    boolean hidden() { return hidden; }

    void hide() { hidden = true; }

    void reset() {
        hidden = false;
        wakeKey = KeyEvent.KEYCODE_UNKNOWN;
    }

    boolean consume(int code, int action, int repeats) {
        if (code != KeyEvent.KEYCODE_UNKNOWN && code == wakeKey) {
            if (action == KeyEvent.ACTION_UP) {
                wakeKey = KeyEvent.KEYCODE_UNKNOWN;
                return true;
            }
            if (repeats > 0) return true;
            wakeKey = KeyEvent.KEYCODE_UNKNOWN;
        }
        if (!hidden || action != KeyEvent.ACTION_DOWN) return false;
        hidden = false;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_MENU:
                wakeKey = code;
                return true;
            default:
                return false;
        }
    }
}

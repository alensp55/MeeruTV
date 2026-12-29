package com.gathin.tvhome;

final class MeeruDock {
    private static final float SCALE = 0.6f;

    static int rowWidth(int available) {
        return Math.round(available * SCALE);
    }

    static int topPadding(int height, int tileHeight, float density) {
        // The dock adds 6dp and item_app adds another 8dp before the actual banner.
        return height - 2 * tileHeight - Math.round(14 * density);
    }

    // Calculate at the original width first, so the standard minimum doesn't enlarge compact tiles.
    static int tileWidth(int inner, int height, int columns, int rows, boolean title, boolean dock, float density) {
        int available = Math.round(inner / SCALE);
        int original = AppAdapter.tileWidthPx(available, height, columns, rows, title, dock, density);
        return Math.round(original * SCALE);
    }

    static int offset(int inner, int columns, int filled, boolean rtl) {
        if (filled <= 0 || filled >= columns) return 0;
        int shift = Math.round((columns - filled) * inner / (2f * columns));
        return rtl ? -shift : shift;
    }
}

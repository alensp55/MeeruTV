package com.gathin.tvhome;

import java.util.Locale;

final class Conditions {
    static final long REFRESH = 15 * 60_000L;
    static final long EXPIRE = 60 * 60_000L;
    static final String HOME = "59.9386,30.3141";
    enum Icon { SUN, MOON, CLOUD_SUN, CLOUD_MOON, CLOUD, FOG, RAIN, SNOW, STORM }

    final double degrees;
    final int code;
    final boolean day;
    final long fetched;

    Conditions(double degrees, int code, boolean day, long fetched) {
        if (!Double.isFinite(degrees) || degrees < -100 || degrees > 70 || code < 0 || code > 99) {
            throw new IllegalArgumentException("Invalid weather");
        }
        this.degrees = degrees;
        this.code = code;
        this.day = day;
        this.fetched = fetched;
    }

    boolean valid(long now, long maxAge) {
        return now >= fetched && now - fetched < maxAge;
    }

    String temperature() {
        long value = Math.round(degrees);
        return (value > 0 ? "+" : value < 0 ? "−" : "") + Math.abs(value) + "°";
    }

    Icon icon() {
        if (code == 0) return day ? Icon.SUN : Icon.MOON;
        if (code <= 2) return day ? Icon.CLOUD_SUN : Icon.CLOUD_MOON;
        if (code == 3) return Icon.CLOUD;
        if (code == 45 || code == 48) return Icon.FOG;
        if (code >= 95) return Icon.STORM;
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return Icon.SNOW;
        return Icon.RAIN;
    }

    static String endpoint(String point) {
        String[] parts = point.split(",", -1);
        if (parts.length != 2 || !point.matches("-?[0-9]+[.][0-9]+,-?[0-9]+[.][0-9]+")
                || Math.abs(Double.parseDouble(parts[0])) > 90 || Math.abs(Double.parseDouble(parts[1])) > 180) {
            throw new IllegalArgumentException("Invalid coordinates");
        }
        return "https://api.open-meteo.com/v1/forecast?latitude=" + parts[0] + "&longitude=" + parts[1]
                + "&current=temperature_2m,weather_code,is_day&cell_selection=nearest";
    }

    String encode() {
        return String.format(Locale.ROOT, "%s,%d,%d,%d", Double.toString(degrees), code, day ? 1 : 0, fetched);
    }

    static Conditions decode(String value) {
        if (value == null) return null;
        String[] p = value.split(",");
        if (p.length != 4) return null;
        try {
            return new Conditions(Double.parseDouble(p[0]), Integer.parseInt(p[1]), "1".equals(p[2]),
                    Long.parseLong(p[3]));
        } catch (IllegalArgumentException badCache) {
            return null;
        }
    }
}

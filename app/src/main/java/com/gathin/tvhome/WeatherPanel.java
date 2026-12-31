package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.net.ssl.HttpsURLConnection;

/** Two independent slots. Never delay the first frame or replace a new camera's forecast with a late reply. */
final class WeatherPanel {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newFixedThreadPool(2);
    private final SharedPreferences cache;
    private final Slot home, camera;

    WeatherPanel(Context context, View root) {
        cache = context.getSharedPreferences("weather_v1", Context.MODE_PRIVATE);
        home = new Slot(root.findViewById(R.id.homeWeather), 22);
        camera = new Slot(root.findViewById(R.id.cameraWeather), 16);
    }

    void show(Camera selected) {
        home.select(Conditions.HOME);
        camera.select(selected.point);
    }

    void stop() {
        home.cancel();
        camera.cancel();
    }

    void close() {
        stop();
        network.shutdownNow();
    }

    private final class Slot {
        final TextView label;
        final int size;
        final Runnable refresh = this::load;
        int generation;
        String point;
        Future<?> task;

        Slot(TextView view, int dp) {
            label = view;
            size = Math.round(dp * view.getResources().getDisplayMetrics().density);
        }

        void select(String next) {
            if (next.equals(point)) return;
            cancel();
            point = next;
            load();
        }

        void cancel() {
            generation++;
            ui.removeCallbacks(refresh);
            if (task != null) task.cancel(true);
            task = null;
            point = null;
        }

        void load() {
            String key = point;
            Conditions saved = Conditions.decode(cache.getString(key, null));
            long now = System.currentTimeMillis();
            display(saved);
            if (saved != null && saved.valid(now, Conditions.REFRESH)) {
                ui.postDelayed(refresh, Conditions.REFRESH - (now - saved.fetched));
                return;
            }
            int request = generation;
            task = network.submit(() -> {
                try {
                    Conditions fresh = fetch(key);
                    ui.post(() -> {
                        if (request != generation) return;
                        cache.edit().putString(key, fresh.encode()).apply();
                        display(fresh);
                        Log.i("MeeruWeather", (this == home ? "home " : "camera ") + fresh.temperature());
                        ui.postDelayed(refresh, Conditions.REFRESH);
                    });
                } catch (Exception e) {
                    ui.post(() -> {
                        if (request != generation) return;
                        Log.w("MeeruWeather", "Refresh failed: " + e.getClass().getSimpleName());
                        display(saved);
                        ui.postDelayed(refresh, 120_000);
                    });
                }
            });
        }

        void display(Conditions report) {
            if (report == null || !report.valid(System.currentTimeMillis(), Conditions.EXPIRE)) {
                label.setVisibility(View.INVISIBLE);
                label.setText("");
                label.setCompoundDrawables(null, null, null, null);
                return;
            }
            Drawable icon = label.getContext().getDrawable(iconFor(report.icon()));
            if (icon != null) icon.setBounds(0, 0, size, size);
            label.setCompoundDrawables(icon, null, null, null);
            label.setText(report.temperature());
            label.setVisibility(View.VISIBLE);
        }
    }

    private static int iconFor(Conditions.Icon icon) {
        switch (icon) {
            case SUN: return R.drawable.wx_sun;
            case MOON: return R.drawable.wx_moon;
            case CLOUD_SUN: return R.drawable.wx_partly_day;
            case CLOUD_MOON: return R.drawable.wx_partly_night;
            case FOG: return R.drawable.wx_fog;
            case RAIN: return R.drawable.wx_rain;
            case SNOW: return R.drawable.wx_snow;
            case STORM: return R.drawable.wx_storm;
            default: return R.drawable.wx_cloud;
        }
    }

    private static Conditions fetch(String point) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection) new URL(Conditions.endpoint(point)).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(6000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", "MeeruTV/3.4 (Android TV)");
        try {
            if (c.getResponseCode() != 200) throw new IOException("Weather unavailable");
            try (BufferedReader input = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder json = new StringBuilder();
                char[] buf = new char[1024];
                for (int n; (n = input.read(buf)) != -1;) {
                    if (Thread.currentThread().isInterrupted() || json.length() + n > 16384) {
                        throw new IOException("Weather cancelled");
                    }
                    json.append(buf, 0, n);
                }
                JSONObject now = new JSONObject(json.toString()).getJSONObject("current");
                return new Conditions(now.getDouble("temperature_2m"), now.getInt("weather_code"),
                        now.getInt("is_day") == 1, System.currentTimeMillis());
            }
        } finally {
            c.disconnect();
        }
    }
}

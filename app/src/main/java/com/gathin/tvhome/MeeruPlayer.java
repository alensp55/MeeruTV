package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class MeeruPlayer implements TextureView.SurfaceTextureListener {
    private final Handler ui = new Handler(Looper.getMainLooper());
    // A cancelled TLS handshake can occupy a worker until the socket timeout expires.
    private final ExecutorService resolver = Executors.newFixedThreadPool(2);
    private final TextureView video;
    private final TextView info;
    final List<Camera> cameras;
    private final SharedPreferences prefs;
    private Camera current, confirmed;
    private boolean muted;
    private final Runnable clock = this::updateClock;
    private final AudioManager audio;
    private final AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build();
    private final AudioFocusRequest focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes).setOnAudioFocusChangeListener(this::focusChanged, ui).build();
    private final Runnable retry = this::connect;
    private final FrameWatch watch = new FrameWatch();
    private final Runnable timeout = this::checkFrames;
    private boolean active, audible, requested;
    private int generation, failures;
    private MediaPlayer player;
    private Future<?> pending;

    MeeruPlayer(Context context, FrameLayout root) {
        audio = context.getSystemService(AudioManager.class);
        video = new TextureView(context);
        video.setOpaque(false);
        // Keep the TextureView drawable so Android creates its SurfaceTexture even before playback.
        video.setAlpha(0.001f);
        video.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        video.setSurfaceTextureListener(this);
        root.addView(video, root.indexOfChild(root.findViewById(R.id.sky)), new FrameLayout.LayoutParams(-1, -1));
        info = root.findViewById(R.id.meeruInfo);
        prefs = context.getSharedPreferences("skyline", Context.MODE_PRIVATE);
        muted = prefs.getBoolean("mute", false);
        try {
            cameras = Camera.read(context.getAssets().open("skyline.tsv"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        confirmed = current = Camera.saved(cameras, prefs.getString("camera", Camera.MEERU));
        ViewGroup buttons = root.findViewById(R.id.topButtons);
        for (int i = 0; i < buttons.getChildCount(); i++) {
            TextView button = (TextView) buttons.getChildAt(i);
            button.setBackgroundResource(R.drawable.meeru_button);
            button.setTextColor(0xffffffff);
            button.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(0xffffffff));
            button.setShadowLayer(3f, 0, 1, 0xff000000);
        }
    }

    static void dim(View group) {
        ColorMatrix matrix = new ColorMatrix();
        matrix.setScale(0.5f, 0.5f, 0.5f, 1f);
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(matrix));
        group.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
    }

    void start() {
        active = true;
        failures = 0;
        connect();
    }

    Camera current() { return current; }

    boolean muted() { return muted; }

    void toggleMute() {
        muted = !muted;
        prefs.edit().putBoolean("mute", muted).apply();
        if (player == null || !watching) return;
        if (muted) {
            sound(false);
            if (requested) audio.abandonAudioFocusRequest(focus);
            requested = false;
        } else {
            enableAudio();
        }
    }

    private boolean watching;

    private void enableAudio() {
        requested = !muted && audio != null
                && audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        sound(requested);
    }

    void select(Camera camera) {
        if (current == camera && watching) return;
        release();
        current = camera;
        failures = 0;
        connect();
    }

    private void showProgress() {
        if (failures == 0) {
            info.setText(info.getResources().getString(R.string.camera_loading, current.name));
        } else if (current != confirmed) {
            info.setText(info.getResources().getString(R.string.camera_retry,
                    failures + 1, FrameWatch.SWITCH_ATTEMPTS, current.name));
        } else {
            info.setText(info.getResources().getString(R.string.camera_reconnect, current.name));
        }
        info.setVisibility(View.VISIBLE);
    }

    private void updateClock() {
        info.setText(info.getResources().getString(R.string.meeru_place, current.name, current.time()));
        ui.postDelayed(clock, 60000 - System.currentTimeMillis() % 60000);
    }

    private void connect() {
        if (!active || !video.isAvailable() || player != null || pending != null) return;
        showProgress();
        int id = ++generation;
        String path = current.path;
        watch.start(SystemClock.uptimeMillis());
        ui.postDelayed(timeout, FrameWatch.START_MS);
        pending = resolver.submit(() -> {
            try {
                String url = MeeruSource.resolve(path);
                ui.post(() -> {
                    if (id == generation) prepare(url);
                });
            } catch (IOException | RuntimeException e) {
                ui.post(() -> {
                    if (id == generation) failed("page " + e.getClass().getSimpleName());
                });
            }
        });
    }

    private void prepare(String url) {
        pending = null;
        SurfaceTexture texture = video.getSurfaceTexture();
        if (!active || texture == null) return;
        try {
            MediaPlayer p = player = new MediaPlayer();
            p.setAudioAttributes(attributes);
            Surface surface = new Surface(texture);
            try {
                p.setSurface(surface);
            } finally {
                surface.release();
            }
            p.setOnErrorListener((mp, what, extra) -> {
                if (mp == player) failed("media " + what + "/" + extra);
                return true;
            });
            p.setOnCompletionListener(mp -> {
                if (mp == player) failed("stream ended");
            });
            p.setOnVideoSizeChangedListener((mp, w, h) -> {
                if (mp == player) crop(w, h);
            });
            p.setOnPreparedListener(mp -> {
                if (mp != player) return;
                try {
                    watching = true;
                    enableAudio();
                    mp.start();
                } catch (RuntimeException e) {
                    failed("start " + e.getClass().getSimpleName());
                }
            });
            p.setOnInfoListener((mp, what, extra) -> {
                if (mp != player) return false;
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    watch.rendered(SystemClock.uptimeMillis());
                    failures = 0;
                    android.util.Log.i("MeeruTV", "Playing camera " + current.id);
                    if (current != confirmed) {
                        confirmed = current;
                        prefs.edit().putString("camera", current.id).apply();
                    }
                    ui.removeCallbacks(clock);
                    updateClock();
                    video.setAlpha(1f);
                    info.setVisibility(View.VISIBLE);
                    ui.removeCallbacks(timeout);
                    ui.postDelayed(timeout, FrameWatch.STALL_MS);
                }
                return false;
            });
            p.setDataSource(video.getContext(), Uri.parse(url),
                    Collections.singletonMap("User-Agent", MeeruSource.AGENT));
            p.prepareAsync();
        } catch (IOException | RuntimeException e) {
            failed("prepare " + e.getClass().getSimpleName());
        }
    }

    private void sound(boolean enabled) {
        audible = enabled;
        player.setVolume(enabled ? 1f : 0f, enabled ? 1f : 0f);
    }

    private void focusChanged(int change) {
        if (player == null || !requested || muted) return;
        boolean gain = change == AudioManager.AUDIOFOCUS_GAIN;
        if (audible != gain) sound(gain);
        if (change == AudioManager.AUDIOFOCUS_LOSS) requested = false;
    }

    private void crop(int w, int h) {
        int width = video.getWidth(), height = video.getHeight();
        if (width <= 0 || height <= 0 || w <= 0 || h <= 0) return;
        float ratio = ((float) w / h) / ((float) width / height);
        Matrix transform = new Matrix();
        transform.setScale(Math.max(1f, ratio), Math.max(1f, 1f / ratio), width / 2f, height / 2f);
        video.setTransform(transform);
    }

    private void checkFrames() {
        if (!active) return;
        long remaining = watch.remaining(SystemClock.uptimeMillis());
        if (remaining > 0) ui.postDelayed(timeout, remaining);
        else failed("frame timeout");
    }

    private void failed(String reason) {
        android.util.Log.w("MeeruTV", "Camera " + current.id + ": " + reason);
        release();
        if (!active) return;
        failures++;
        if (FrameWatch.shouldRestore(current != confirmed, failures)) {
            current = confirmed;
            failures = 0;
            Toast.makeText(info.getContext(), R.string.camera_failed, Toast.LENGTH_SHORT).show();
            ui.post(retry);
            return;
        }
        showProgress();
        long delay = current == confirmed ? FrameWatch.retryDelay(failures - 1) : FrameWatch.SWITCH_DELAY_MS;
        ui.postDelayed(retry, delay);
    }

    private void release() {
        generation++;
        watching = false;
        ui.removeCallbacks(clock);
        ui.removeCallbacks(retry);
        ui.removeCallbacks(timeout);
        if (pending != null) pending.cancel(true);
        pending = null;
        video.setAlpha(0.001f);
        info.setVisibility(View.INVISIBLE);
        MediaPlayer old = player;
        player = null;
        if (old != null) old.release();
        if (requested) audio.abandonAudioFocusRequest(focus);
        requested = false;
    }

    void stop() {
        active = false;
        release();
    }

    void close() {
        stop();
        video.setSurfaceTextureListener(null);
        resolver.shutdownNow();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { connect(); }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {
        if (player != null && watch.frame(s.getTimestamp(), SystemClock.uptimeMillis())) failures = 0;
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {
        if (player != null) crop(player.getVideoWidth(), player.getVideoHeight());
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
        release();
        return true;
    }
}

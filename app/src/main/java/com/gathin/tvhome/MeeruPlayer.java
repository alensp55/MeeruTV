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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class MeeruPlayer implements TextureView.SurfaceTextureListener {
    private final Handler ui = new Handler(Looper.getMainLooper());
    // A cancelled TLS handshake can occupy a worker until the socket timeout expires.
    private final ExecutorService resolver = Executors.newFixedThreadPool(2);
    private final TextureView video;
    private final TextView info, localTime;
    private final WeatherPanel weather;
    private final List<Camera> builtIn;
    List<Camera> cameras;
    private Future<?> checking;
    private int selection;
    private final Runnable checkTimeout = this::unavailable;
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
    private CameraWindow window;
    private android.app.AlertDialog angles;
    private boolean recorded;
    private Future<?> liveCheck;
    private final Runnable checkLive = this::tryLive;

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
        localTime = root.findViewById(R.id.cameraTime);
        weather = new WeatherPanel(context, root);
        prefs = context.getSharedPreferences("skyline", Context.MODE_PRIVATE);
        muted = prefs.getBoolean("mute", false);
        try {
            builtIn = Camera.read(context.getAssets().open("cameras.tsv"));
            cameras = Camera.withExtras(builtIn, context.getExternalFilesDir(null));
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
        showLocation();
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

    private String title() {
        return recorded ? current.name + " · Запись" : current.name;
    }

    private void tryLive() {
        if (!active || !recorded || player == null) return;
        final int id = generation;
        Camera camera = current;
        liveCheck = resolver.submit(() -> {
            String next = null;
            try {
                next = MeeruSource.check(camera);
            } catch (IOException | RuntimeException ignored) {
                // Keep the working clip while the provider is unavailable.
            }
            String url = next;
            ui.post(() -> {
                if (!active || id != generation || !recorded) return;
                liveCheck = null;
                if (url == null || CameraFeeds.recorded(url) || checking != null) {
                    ui.postDelayed(checkLive, 300_000);
                    return;
                }
                release();
                showProgress();
                startDeadline();
                prepare(url);
            });
        });
    }

    void refreshCatalog() {
        cancelCheck();
        if (watching) info.setText(title());
        cameras = Camera.withExtras(builtIn, video.getContext().getExternalFilesDir(null));
    }

    private void cancelCheck() {
        selection++;
        ui.removeCallbacks(checkTimeout);
        if (checking != null) checking.cancel(true);
        checking = null;
    }

    private void unavailable() {
        cancelCheck();
        if (watching) info.setText(title());
        Toast.makeText(info.getContext(), R.string.camera_unavailable, Toast.LENGTH_SHORT).show();
    }

    private void openWindow(Camera camera) {
        try {
            window = new CameraWindow(video.getContext(), camera, muted);
            window.setOnDismissListener(dialog -> {
                if (window != dialog) return;
                window = null;
                if (active) connect();
            });
            release();
            window.show();
        } catch (RuntimeException failure) {
            CameraWindow closing = window;
            window = null;
            if (closing != null) closing.dismiss();
            unavailable();
            connect();
        }
    }

    void select(Camera camera) {
        cancelCheck();
        if (!active || !video.isAvailable()) return;
        if (camera.provider == Camera.Provider.EMBED) {
            if ("lakhta-tower".equals(camera.id)) {
                angles = new android.app.AlertDialog.Builder(video.getContext())
                        .setTitle(camera.name)
                        .setItems(new String[]{"Запись · YouTube", "Прямой эфир · VK, если доступен"},
                                (dialog, index) -> {
                                    if (index == 1) openWindow(camera);
                                    else if (!CameraWindow.youtube(video.getContext(),
                                            "https://www.youtube.com/watch?v=rwt2PeCBsxU")) unavailable();
                                }).show();
            } else {
                openWindow(camera);
            }
            return;
        }
        if (current.id.equals(camera.id) && current.path.equals(camera.path) && watching && !recorded) {
            info.setText(title());
            return;
        }
        // Keep the current decoder running while checking the next playlist, without starting a second player.
        final int request = selection;
        info.setText(info.getResources().getString(R.string.camera_loading, camera.name));
        ui.postDelayed(checkTimeout, 15_000);
        checking = resolver.submit(() -> {
            try {
                boolean external = camera.provider == Camera.Provider.YOUTUBE;
                String url = external ? MeeruSource.resolve(camera) : MeeruSource.check(camera);
                ui.post(() -> {
                    if (request != selection || !active || !video.isAvailable()) return;
                    cancelCheck();
                    if (external) {
                        if (watching) info.setText(title());
                        if (!CameraWindow.youtube(video.getContext(), url)) unavailable();
                        return;
                    }
                    release();
                    current = camera;
                    showLocation();
                    failures = 0;
                    showProgress();
                    startDeadline();
                    prepare(url);
                });
            } catch (IOException | RuntimeException e) {
                ui.post(() -> {
                    if (request != selection || !active) return;
                    boolean patong = "patong".equals(camera.id);
                    if (!patong && !"5475".equals(camera.id)) {
                        unavailable();
                        return;
                    }
                    cancelCheck();
                    if (watching) info.setText(title());
                    String url = "https://www.youtube.com/watch?v=" + (patong ? "9-90T4E2Kn0" : "DiMtFuxR5E4");
                    String title = patong ? "Патонг · Видеопрогулка по пляжу" : "Камала · Запись с камеры";
                    angles = new android.app.AlertDialog.Builder(video.getContext())
                            .setTitle("Эфир недоступен")
                            .setMessage(title)
                            .setPositiveButton("Открыть в YouTube", (dialog, index) -> {
                                if (!CameraWindow.youtube(video.getContext(), url)) unavailable();
                            })
                            .setNegativeButton("Закрыть", null).show();
                });
            }
        });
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

    private void showLocation() {
        weather.show(current);
        ui.removeCallbacks(clock);
        updateClock();
    }

    private void updateClock() {
        localTime.setText(current.time());
        ui.postDelayed(clock, 60000 - System.currentTimeMillis() % 60000);
    }

    private void connect() {
        if (!active || window != null || !video.isAvailable() || player != null || pending != null) return;
        showProgress();
        int id = ++generation;
        Camera target = current;
        startDeadline();
        pending = resolver.submit(() -> {
            try {
                String url = MeeruSource.resolve(target);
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

    private void startDeadline() {
        watch.start(SystemClock.uptimeMillis());
        ui.postDelayed(timeout, FrameWatch.START_MS);
    }

    private void prepare(String url) {
        pending = null;
        SurfaceTexture texture = video.getSurfaceTexture();
        if (!active || texture == null) return;
        try {
            recorded = CameraFeeds.recorded(url);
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
                if (mp != player) return;
                if (recorded) {
                    release();
                    connect();
                } else {
                    failed("stream ended");
                }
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
                    ui.removeCallbacks(checkLive);
                    if (recorded) ui.postDelayed(checkLive, 300_000);
                    failures = 0;
                    android.util.Log.i("MeeruTV", "Playing camera " + current.id);
                    if (current != confirmed) {
                        confirmed = current;
                        prefs.edit().putString("camera", current.id).apply();
                    }
                    info.setText(title());
                    video.setAlpha(1f);
                    info.setVisibility(View.VISIBLE);
                    ui.removeCallbacks(timeout);
                    ui.postDelayed(timeout, FrameWatch.STALL_MS);
                }
                return false;
            });
            p.setDataSource(video.getContext(), Uri.parse(url), CameraFeeds.headers(current));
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
            showLocation();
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
        recorded = false;
        ui.removeCallbacks(checkLive);
        if (liveCheck != null) liveCheck.cancel(true);
        liveCheck = null;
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
        if (angles != null) angles.dismiss();
        angles = null;
        if (window != null) window.dismiss();
        window = null;
        cancelCheck();
        ui.removeCallbacks(clock);
        weather.stop();
        release();
    }

    void close() {
        stop();
        video.setSurfaceTextureListener(null);
        resolver.shutdownNow();
        weather.close();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { connect(); }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {
        if (player != null && watch.frame(s.getTimestamp(), SystemClock.uptimeMillis())) failures = 0;
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {
        if (player != null) crop(player.getVideoWidth(), player.getVideoHeight());
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
        cancelCheck();
        release();
        return true;
    }
}

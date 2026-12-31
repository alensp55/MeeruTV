package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;

/** Four-column TV picker. Only the visible thumbnails are fetched, never a second live stream. */
final class CameraPicker extends Dialog {
    private final MeeruPlayer player;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService images = Executors.newFixedThreadPool(3);
    private final LruCache<String, Bitmap> cache = new LruCache<>(24);
    private final GridView grid;
    private final TextView position;
    private final float density;
    private final Runnable tick = this::refreshTimes;

    CameraPicker(Activity owner, MeeruPlayer player) {
        super(owner, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        this.player = player;
        density = owner.getResources().getDisplayMetrics().density;
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(0xff10151a));
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout page = new LinearLayout(owner);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(38), dp(18), dp(38), dp(14));
        LinearLayout header = new LinearLayout(owner);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(24, Color.WHITE);
        title.setText(R.string.camera_title);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        position = label(16, 0xffc0ccd3);
        header.addView(position);
        page.addView(header, -1, dp(42));
        grid = new GridView(owner);
        grid.setNumColumns(4);
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(10));
        grid.setPadding(0, dp(6), 0, dp(6));
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setVerticalScrollBarEnabled(false);
        grid.setAdapter(new Cards());
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View item, int index, long id) {
                updatePosition(index);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        grid.setOnItemClickListener((parent, item, index, id) -> {
            dismiss();
            player.select(player.cameras.get(index));
        });
        grid.setOnKeyListener((v, key, event) -> {
            if (key != KeyEvent.KEYCODE_CHANNEL_UP && key != KeyEvent.KEYCODE_CHANNEL_DOWN) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                int next = grid.getSelectedItemPosition() + (key == KeyEvent.KEYCODE_CHANNEL_DOWN ? 12 : -12);
                grid.setSelection(Math.max(0, Math.min(next, player.cameras.size() - 1)));
            }
            return true;
        });
        page.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView hint = label(12, 0xffadb9c3);
        hint.setText(R.string.camera_hint);
        page.addView(hint, -1, dp(28));
        setContentView(page);
        window.setLayout(-1, -1);
        int start = 0;
        for (int i = 0; i < player.cameras.size(); i++) {
            if (player.cameras.get(i).id.equals(player.current().id)) start = i;
        }
        grid.requestFocus();
        grid.setSelection(start);
        updatePosition(start);
    }

    private void updatePosition(int index) {
        position.setText(getContext().getString(R.string.camera_position, index + 1, player.cameras.size()));
    }

    @Override protected void onStart() {
        super.onStart();
        refreshTimes();
    }

    private void refreshTimes() {
        for (int i = 0; i < grid.getChildCount(); i++) {
            ((Card) grid.getChildAt(i)).updateTime();
        }
        ui.postDelayed(tick, 60000 - System.currentTimeMillis() % 60000);
    }

    private int dp(int value) { return Math.round(value * density); }

    private TextView label(float size, int color) {
        TextView text = new TextView(getContext());
        text.setTextSize(size);
        text.setTextColor(color);
        text.setGravity(Gravity.CENTER_VERTICAL);
        return text;
    }

    private final class Cards extends BaseAdapter {
        @Override public int getCount() { return player.cameras.size(); }
        @Override public Camera getItem(int index) { return player.cameras.get(index); }
        @Override public long getItemId(int index) { return index; }
        @Override public View getView(int index, View old, ViewGroup parent) {
            Card card = old == null ? new Card() : (Card) old;
            card.bind(getItem(index));
            return card;
        }
    }

    private final class Card extends FrameLayout {
        final ImageView preview;
        final TextView caption, time;
        final GradientDrawable border = new GradientDrawable();
        volatile Camera bound;

        Card() {
            super(CameraPicker.this.getContext());
            setLayoutParams(new GridView.LayoutParams(-1, dp(132)));
            setPadding(dp(3), dp(3), dp(3), dp(3));
            border.setCornerRadius(dp(8));
            setBackground(border);
            setClipToOutline(true);
            preview = new ImageView(getContext());
            preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
            preview.setBackgroundColor(0xff24303a);
            addView(preview, new LayoutParams(-1, dp(86), Gravity.TOP));
            time = label(11, Color.WHITE);
            time.setBackgroundColor(0x99000000);
            time.setPadding(dp(6), dp(2), dp(6), dp(2));
            addView(time, new LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
            caption = label(12, Color.WHITE);
            caption.setMaxLines(2);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setPadding(dp(7), 0, dp(7), 0);
            addView(caption, new LayoutParams(-1, dp(40), Gravity.BOTTOM));
        }

        @Override public void setSelected(boolean selected) {
            super.setSelected(selected);
            style();
        }

        void style() {
            border.setColor(isSelected() ? 0xfff1f6fa : 0xff202a33);
            caption.setTextColor(isSelected() ? 0xff10151a : Color.WHITE);
            border.setStroke(dp(2), isSelected() ? Color.WHITE : Color.TRANSPARENT);
        }

        void updateTime() {
            String local = bound.time();
            if (bound.id.equals(player.current().id)) {
                local = getContext().getString(R.string.camera_active_time, local);
            }
            time.setText(local);
        }

        void bind(Camera camera) {
            boolean same = bound == camera;
            bound = camera;
            String text = camera.name;
            if (camera.provider == Camera.Provider.YOUTUBE) text += " · YouTube";
            if (camera.provider == Camera.Provider.EMBED) text += " · Веб-плеер";
            if (camera.provider == Camera.Provider.EARTHCAM) text += " · EarthCam";
            caption.setText(text);
            updateTime();
            style();
            if (same) return;
            if (camera.preview.isEmpty()) {
                preview.setScaleType(ImageView.ScaleType.CENTER);
                preview.setImageResource(R.drawable.camera_grid);
                return;
            }
            preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap cached = cache.get(camera.id);
            preview.setImageBitmap(cached);
            if (cached == null && !images.isShutdown()) images.execute(() -> load(camera));
        }

        void load(Camera camera) {
            if (bound != camera || images.isShutdown()) return;
            try {
                URL url = new URL(camera.preview);
                HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
                c.setConnectTimeout(4000);
                c.setReadTimeout(6000);
                c.setInstanceFollowRedirects(false);
                CameraFeeds.headers(camera).forEach(c::setRequestProperty);
                try (InputStream in = c.getInputStream()) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inPreferredConfig = Bitmap.Config.RGB_565;
                    if (camera.provider == Camera.Provider.EDGE || camera.provider == Camera.Provider.EMBED) {
                        opts.inSampleSize = 4;
                    }
                    if (c.getContentLengthLong() > 2_000_000) return;
                    Bitmap bitmap = BitmapFactory.decodeStream(in, null, opts);
                    if (bitmap != null && !images.isShutdown()) {
                        cache.put(camera.id, bitmap);
                        ui.post(() -> {
                            if (bound == camera && isShowing()) preview.setImageBitmap(bitmap);
                        });
                    }
                } finally {
                    c.disconnect();
                }
            } catch (IOException | RuntimeException ignored) {
                // The text and OK action remain available even if the preview CDN is down.
            }
        }
    }

    @Override protected void onStop() {
        images.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        cache.evictAll();
        super.onStop();
    }
}

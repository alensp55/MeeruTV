package com.gathin.tvhome;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

/** Show only an approved player, without giving remote scripts access to launcher APIs. */
final class CameraWindow extends Dialog {
    private final WebView browser;
    private final FrameLayout frame;
    private boolean disposed;

    static boolean youtube(Context context, String url) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .setPackage("com.google.android.youtube.tv"));
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    CameraWindow(Context context, Camera camera, boolean muted) {
        super(context, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        frame = new FrameLayout(context);
        browser = new WebView(context);
        frame.addView(browser, -1, -1);
        setContentView(frame);
        getWindow().setLayout(-1, -1);
        WebSettings settings = browser.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        browser.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return request.isForMainFrame();
            }
            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                dismiss();
                return true;
            }
            @Override public void onPageFinished(WebView view, String address) {
                if (!disposed && camera.path.equals(address)) {
                    view.evaluateJavascript("document.querySelectorAll('video').forEach(v=>{v.muted="
                            + muted + ";v.play().catch(()=>{})})", null);
                }
            }
        });
        browser.loadUrl(camera.path);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (!disposed && event.getAction() == KeyEvent.ACTION_UP) {
                browser.evaluateJavascript("(()=>{const v=document.querySelector('video');"
                        + "const play=document.getElementById('bigPlay');"
                        + "if(play && play.offsetWidth) play.click();"
                        + "else if(v) v.paused?v.play():v.pause()})()", null);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void dismiss() {
        if (!disposed) {
            disposed = true;
            frame.removeView(browser);
            browser.destroy();
        }
        super.dismiss();
    }
}

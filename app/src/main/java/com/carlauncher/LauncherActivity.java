package com.carlauncher;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.FrameLayout;

import org.json.JSONObject;

public class LauncherActivity extends Activity {
    private WebView wv;
    /** Прозрачный слой поверх WebView — сюда встраиваются окна навигатора/радио. */
    private FrameLayout overlay;

    FrameLayout getOverlay() {
        return overlay;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Diag.installCrashHandler(getApplicationContext());
        Bridge.initBackup(this);
        wv = Bridge.attach(this, "launcher/index.html");
        FrameLayout root = new FrameLayout(this);
        root.addView(wv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        overlay = new FrameLayout(this);
        root.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        SharedPreferences p = getSharedPreferences("p", MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 23) {
            java.util.ArrayList<String> need = new java.util.ArrayList<String>();
            if (!p.getBoolean("asked", false)) {
                p.edit().putBoolean("asked", true).apply();
                if (!Loc.granted(this)) {
                    need.add(android.Manifest.permission.ACCESS_FINE_LOCATION);
                    need.add(android.Manifest.permission.ACCESS_COARSE_LOCATION);
                }
            }
            // доступ к памяти нужен только для копии настроек (чтобы они пережили переустановку)
            if (!p.getBoolean("askedStorage", false)) {
                p.edit().putBoolean("askedStorage", true).apply();
                if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    need.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
                }
            }
            if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 5);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Loc.start(this);
        applyFlags();
        wv.evaluateJavascript("window.reload&&reload()", null);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        wv.evaluateJavascript("window.goHome&&goHome()", null);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        Loc.start(this);
        AudioViz.reset();
        if (Bridge.initBackup(this)) wv.evaluateJavascript("window.reload&&reload()", null);
    }

    @Override
    public void onBackPressed() {
        wv.evaluateJavascript("window.goHome&&goHome()", null);
    }

    @Override
    public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) applyFlags();
    }

    private void applyFlags() {
        JSONObject c = Bridge.readCfg(this);
        if (c.optBoolean("keepOn", true)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        if (c.optBoolean("immersive", true)) {
            f |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        }
        getWindow().getDecorView().setSystemUiVisibility(f);
    }

    @Override
    protected void onDestroy() {
        Embed.hide(this, overlay, "nav");
        Embed.hide(this, overlay, "radio");
        AudioViz.stop();
        if (wv != null) wv.destroy();
        super.onDestroy();
    }
}

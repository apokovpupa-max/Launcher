package com.carlauncher;

import android.app.Activity;
import android.app.role.RoleManager;
import android.bluetooth.BluetoothAdapter;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Environment;
import android.os.PowerManager;
import android.app.Notification;
import android.service.notification.StatusBarNotification;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebViewClient;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;
import android.view.KeyEvent;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Объект Native для JavaScript внутри WebView. */
public class Bridge {
    private static final Map<String, String> ICONS = new ConcurrentHashMap<String, String>();
    private final Activity act;
    private final Context ctx;
    private String lastKey = "";
    private String lastArt = "";

    Bridge(Activity a) {
        act = a;
        ctx = a.getApplicationContext();
    }

    static WebView attach(final Activity a, String page) {
        WebView wv = new WebView(a);
        wv.setBackgroundColor(Color.BLACK);
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        wv.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER);
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                // процесс отрисовки убит системой: не падаем, включаем лёгкий режим и пересоздаём экран
                try {
                    JSONObject c = readCfg(a);
                    c.put("lite", true);
                    a.getSharedPreferences("p", Context.MODE_PRIVATE).edit().putString("cfg", c.toString()).apply();
                } catch (Exception e) {
                    // пусто
                }
                a.runOnUiThread(new Runnable() {
                    public void run() {
                        a.recreate();
                    }
                });
                return true;
            }
        });
        wv.addJavascriptInterface(new Bridge(a), "Native");
        wv.loadUrl("file:///android_asset/" + page);
        return wv;
    }

    static JSONObject readCfg(Context c) {
        try {
            return new JSONObject(c.getSharedPreferences("p", Context.MODE_PRIVATE).getString("cfg", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    // ---------- настройки ----------

    @JavascriptInterface
    public String getConfig() {
        return ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("cfg", "{}");
    }

    @JavascriptInterface
    public void setConfig(String json) {
        SharedPreferences sp = ctx.getSharedPreferences("p", Context.MODE_PRIVATE);
        SharedPreferences.Editor e = sp.edit();
        e.putString("cfg", json);
        e.apply();
        // копия настроек во внешней памяти: переживает удаление приложения
        if (sp.getBoolean("bk_ready", false)) writeBackup(json);
    }

    // ---------- резервная копия настроек ----------

    private static File backupFile() {
        return new File(Environment.getExternalStorageDirectory(), "CarLauncher/config.json");
    }

    static void writeBackup(String json) {
        try {
            File f = backupFile();
            File d = f.getParentFile();
            if (d != null && !d.exists()) d.mkdirs();
            FileOutputStream o = new FileOutputStream(f);
            o.write(json.getBytes("UTF-8"));
            o.close();
        } catch (Exception e) {
            // нет доступа к памяти — не страшно
        }
    }

    private static String readBackup() {
        try {
            File f = backupFile();
            if (!f.exists() || f.length() > 200000) return null;
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Вызывается при запуске. Если приложение поставлено «с нуля» (после удаления),
     * возвращает настройки из копии. При обычном обновлении ничего не трогает.
     * @return true, если настройки были восстановлены
     */
    static boolean initBackup(Activity a) {
        try {
            if (Build.VERSION.SDK_INT >= 23
                    && a.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            SharedPreferences p = a.getSharedPreferences("p", Context.MODE_PRIVATE);
            if (p.getBoolean("bk_ready", false)) return false;
            PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            boolean restored = false;
            if (pi.firstInstallTime == pi.lastUpdateTime) {
                String j = readBackup();
                if (j != null) {
                    new JSONObject(j);
                    p.edit().putString("cfg", j).apply();
                    restored = true;
                }
            }
            p.edit().putBoolean("bk_ready", true).apply();
            return restored;
        } catch (Exception e) {
            return false;
        }
    }

    @JavascriptInterface
    public String version() {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Exception e) {
            return "?";
        }
    }

    /** Открывает системные часы или календарь (если нет — настройки даты и времени). */
    @JavascriptInterface
    public boolean openSystem(String what) {
        try {
            PackageManager pm = ctx.getPackageManager();
            List<Intent> tries = new ArrayList<Intent>();
            if ("clock".equals(what)) {
                tries.add(new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS));
                for (String p : new String[]{"com.google.android.deskclock", "com.android.deskclock",
                        "com.sec.android.app.clockpackage", "com.huawei.android.deskclock"}) {
                    Intent li = pm.getLaunchIntentForPackage(p);
                    if (li != null) tries.add(li);
                }
            } else {
                tries.add(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR));
                tries.add(new Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/" + System.currentTimeMillis())));
                for (String p : new String[]{"com.google.android.calendar", "com.android.calendar",
                        "com.samsung.android.calendar", "com.huawei.calendar"}) {
                    Intent li = pm.getLaunchIntentForPackage(p);
                    if (li != null) tries.add(li);
                }
            }
            tries.add(new Intent(Settings.ACTION_DATE_SETTINGS));
            for (Intent i : tries) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    if (i.resolveActivity(pm) != null) {
                        ctx.startActivity(i);
                        return true;
                    }
                } catch (Exception e) {
                    // пробуем следующий вариант
                }
            }
        } catch (Exception e) {
            // пусто
        }
        return false;
    }

    @JavascriptInterface
    public void close() {
        act.runOnUiThread(new Runnable() {
            public void run() {
                act.finish();
            }
        });
    }

    @JavascriptInterface
    public void openSettings() {
        act.runOnUiThread(new Runnable() {
            public void run() {
                act.startActivity(new Intent(act, SettingsActivity.class));
            }
        });
    }

    // ---------- приложения ----------

    @JavascriptInterface
    public String getApps() {
        JSONArray arr = new JSONArray();
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
            Set<String> seen = new HashSet<String>();
            final List<String[]> rows = new ArrayList<String[]>();
            for (ResolveInfo ri : list) {
                String p = ri.activityInfo.packageName;
                if (!seen.add(p)) continue;
                CharSequence l = ri.loadLabel(pm);
                rows.add(new String[]{p, l == null ? p : l.toString()});
            }
            Collections.sort(rows, new Comparator<String[]>() {
                public int compare(String[] a, String[] b) {
                    return a[1].compareToIgnoreCase(b[1]);
                }
            });
            for (String[] r : rows) {
                JSONObject o = new JSONObject();
                o.put("p", r[0]);
                o.put("l", r[1]);
                arr.put(o);
            }
        } catch (Exception e) {
            // вернём то, что успели собрать
        }
        return arr.toString();
    }

    @JavascriptInterface
    public String getIcon(String pkg) {
        String c = ICONS.get(pkg);
        if (c != null) return c;
        try {
            Drawable d = ctx.getPackageManager().getApplicationIcon(pkg);
            int sz = 128;
            Bitmap b = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            d.setBounds(0, 0, sz, sz);
            d.draw(cv);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, bo);
            c = "data:image/png;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
            ICONS.put(pkg, c);
            return c;
        } catch (Exception e) {
            return "";
        }
    }

    /** Read-only отчёт для обнаружения фирменного API PIP TEYES/FYT. */
    @JavascriptInterface
    public String teyesPipDiscoveryReport() {
        return TeyesPipDiscovery.report(ctx);
    }

    /** Есть ли на прошивке оконный режим (freeform). */
    @JavascriptInterface
    public boolean freeform() {
        try {
            boolean f = ctx.getPackageManager().hasSystemFeature("android.software.freeform_window_management");
            int g = Settings.Global.getInt(ctx.getContentResolver(), "enable_freeform_support", 0);
            int r = Settings.Global.getInt(ctx.getContentResolver(), "force_resizable_activities", 0);
            return f || g == 1 || r == 1;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Пробует включить оконный режим и свободное изменение размера сама,
     * без «Параметров разработчика». Срабатывает, только если подпись
     * лаунчера совпала с платформенным ключом прошивки — тогда у него есть
     * WRITE_SECURE_SETTINGS. Если нет — тихо ничего не делает.
     */
    /**
     * Пробует включить саму «Отладку по USB» через ту же системную настройку,
     * которой включался оконный режим. Сам переключатель это может
     * поставить, но подтвердить «Разрешить отладку с этого компьютера?»
     * на экране всё равно нужно будет руками при первом подключении —
     * это намеренная защита Android, и это правильно, что её не обойти.
     */
    @JavascriptInterface
    public boolean tryEnableAdb() {
        boolean okAny = false;
        try {
            Settings.Global.putInt(ctx.getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1);
            okAny = true;
        } catch (Exception e) {
            Diag.note("tryEnableAdb(dev_settings)", e);
        }
        try {
            Settings.Global.putInt(ctx.getContentResolver(), Settings.Global.ADB_ENABLED, 1);
            okAny = true;
        } catch (Exception e) {
            Diag.note("tryEnableAdb(adb_enabled)", e);
        }
        return okAny;
    }

    @JavascriptInterface
    public boolean tryEnableFreeform() {
        boolean okAny = false;
        try {
            Settings.Global.putInt(ctx.getContentResolver(), "enable_freeform_support", 1);
            okAny = true;
        } catch (Exception e) {
            // нет прав — подпись не совпала
        }
        try {
            Settings.Global.putInt(ctx.getContentResolver(), "force_resizable_activities", 1);
            okAny = true;
        } catch (Exception e) {
            // пусто
        }
        return okAny;
    }

    /**
     * Возвращает окно лаунчера наверх поверх запущенного окном радио/навигатора.
     * Работает как обычное переключение задачи — не закрывает другое приложение,
     * просто поднимает наше окно перед ним.
     */
    @JavascriptInterface
    public void bringToFront() {
        try {
            Intent i = new Intent(ctx, LauncherActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            Diag.note("bringToFront", e);
        }
    }

    /**
     * Готовит текстовый отчёт (версия Android, реальная подпись APK, какие
     * системные права выданы по факту, последняя ошибка, системный лог) и
     * открывает системное «Поделиться», чтобы отправить его текстом —
     * в Telegram, почтой и т.д. Файлов не создаёт и ничего никуда не
     * отправляет само.
     */
    @JavascriptInterface
    public void reportIssue() {
        String txt = Diag.build(ctx);
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, txt);
            send.putExtra(Intent.EXTRA_SUBJECT, "Отчёт лаунчера");
            send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Intent chooser = Intent.createChooser(send, "Отправить отчёт");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(chooser);
        } catch (Exception e) {
            Diag.note("reportIssue", e);
        }
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("report", txt));
        } catch (Exception ignore) {
            // буфер обмена недоступен — не критично, «Поделиться» всё равно открылось
        }
    }

    /**
     * Пробует встроить окно pkg прямо в экран по координатам виджета (в CSS-пикселях,
     * умноженных на devicePixelRatio — так же, как раньше считалось для launchIn).
     * key: "nav" или "radio". Возвращает true, если попытка дошла до показа —
     * реальный результат виден уже на экране. При любой проблеме отчёт попадёт
     * в Diag, а сюда вернётся false, чтобы JS мог откатиться на launchIn()/launch().
     */
    @JavascriptInterface
    public boolean embed(String key, String pkg, int l, int t, int r, int b) {
        if (!(act instanceof LauncherActivity)) return false;
        if (pkg == null || pkg.isEmpty()) return false;
        LauncherActivity la = (LauncherActivity) act;
        if (la.getOverlay() == null) return false;
        return Embed.show(act, la.getOverlay(), key, pkg, l, t, r, b);
    }

    @JavascriptInterface
    public void unembed(String key) {
        if (!(act instanceof LauncherActivity)) return;
        LauncherActivity la = (LauncherActivity) act;
        if (la.getOverlay() == null) return;
        Embed.hide(act, la.getOverlay(), key);
    }

    @JavascriptInterface
    public boolean embedSupported() {
        return Embed.supported();
    }

    /**
     * true, если встроенное окно key реально подало признак жизни
     * (сработал onActivityViewReady), а не просто пустой чёрный прямоугольник.
     */
    @JavascriptInterface
    public boolean embedReady(String key) {
        return Embed.isReady(key);
    }

    /** true только после успешного вызова ActivityView.startActivity(). */
    @JavascriptInterface
    public boolean embedStarted(String key) {
        return Embed.isStarted(key);
    }

    /**
     * true, если прямо сейчас активны одолженные у shell права — то есть
     * команда `adb shell am instrument -w com.carlauncher.hu/.EmbedInstrument`
     * где-то выполняется. На Android 10 запустить её можно только по USB
     * с компьютера — «Отладки по Wi-Fi» на этой версии Android нет.
     */
    @JavascriptInterface
    public boolean embedShellActive() {
        return EmbedInstrument.active;
    }

    /** Открывает навигатор настоящим окном ровно в прямоугольнике виджета (freeform). */
    @JavascriptInterface
    public boolean launchIn(String pkg, int l, int t, int r, int b) {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= 24) {
                android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
                o.setLaunchBounds(new android.graphics.Rect(l, t, r, b));
                try {
                    // скрытый метод: просим именно оконный режим (5 = freeform)
                    android.app.ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class).invoke(o, 5);
                } catch (Throwable e) {
                    // не страшно: сработает обычный launch bounds
                }
                act.startActivity(i, o.toBundle());
            } else {
                act.startActivity(i);
            }
            return true;
        } catch (Exception e) {
            Diag.note("launchIn(" + pkg + ")", e);
            return false;
        }
    }

    @JavascriptInterface
    public boolean launch(String pkg) {
        return launch0(pkg);
    }

    private boolean launch0(String pkg) {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
            return true;
        } catch (Exception e) {
            Diag.note("launch(" + pkg + ")", e);
            return false;
        }
    }

    @JavascriptInterface
    public void sys(final String what) {
        act.runOnUiThread(new Runnable() {
            public void run() {
                String a = Settings.ACTION_SETTINGS;
                if ("wifi".equals(what)) a = Settings.ACTION_WIFI_SETTINGS;
                else if ("bt".equals(what)) a = Settings.ACTION_BLUETOOTH_SETTINGS;
                else if ("mob".equals(what)) a = Settings.ACTION_WIRELESS_SETTINGS;
                try {
                    act.startActivity(new Intent(a));
                } catch (Exception e) {
                    try {
                        act.startActivity(new Intent(Settings.ACTION_SETTINGS));
                    } catch (Exception e2) {
                        // нет такого экрана
                    }
                }
            }
        });
    }

    /** Прямое включение/выключение: wifi, bt, mob. Возвращает ok / pending / panel. */
    @JavascriptInterface
    public String toggle(final String what) {
        try {
            if ("wifi".equals(what)) {
                WifiManager w = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
                if (w != null && w.setWifiEnabled(!w.isWifiEnabled())) return "ok";
                sys("wifi");
                return "panel";
            }
            if ("bt".equals(what)) {
                BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
                if (a != null) {
                    boolean done = a.isEnabled() ? a.disable() : a.enable();
                    if (done) return "ok";
                    if (!a.isEnabled()) {
                        act.runOnUiThread(new Runnable() {
                            public void run() {
                                try {
                                    act.startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
                                } catch (Exception e) {
                                    // нет окна запроса
                                }
                            }
                        });
                        return "panel";
                    }
                }
                sys("bt");
                return "panel";
            }
            if ("vpn".equals(what)) {
                openWireless("vpn");
                return "panel";
            }
        } catch (Exception e) {
            sys(what);
        }
        return "panel";
    }

    @JavascriptInterface
    public void batteryOpt() {
        act.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    act.startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + ctx.getPackageName())));
                } catch (Exception e) {
                    try {
                        act.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } catch (Exception e2) {
                        // нет такого экрана
                    }
                }
            }
        });
    }

    // ---------- статус и разрешения ----------

    private boolean hasNotif() {
        String s = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(ctx.getPackageName());
    }

    private boolean isDefaultHome() {
        try {
            Intent h = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(h, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && ctx.getPackageName().equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    @JavascriptInterface
    public String status() {
        JSONObject o = new JSONObject();
        try {
            o.put("def", isDefaultHome());
            o.put("notif", hasNotif());
            o.put("loc", Loc.granted(ctx));
            boolean bat = true;
            if (Build.VERSION.SDK_INT >= 23) {
                PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
                bat = pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
            }
            o.put("bat", bat);
            o.put("sdk", Build.VERSION.SDK_INT);
        } catch (Exception e) {
            // пусто
        }
        return o.toString();
    }

    @JavascriptInterface
    public void openNotifAccess() {
        act.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    act.startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                } catch (Exception e) {
                    try {
                        act.startActivity(new Intent(Settings.ACTION_SETTINGS));
                    } catch (Exception e2) {
                        // нет такого экрана
                    }
                }
            }
        });
    }

    @JavascriptInterface
    public void requestLocation() {
        act.runOnUiThread(new Runnable() {
            public void run() {
                if (Build.VERSION.SDK_INT >= 23) {
                    act.requestPermissions(new String[]{
                            android.Manifest.permission.ACCESS_FINE_LOCATION,
                            android.Manifest.permission.ACCESS_COARSE_LOCATION}, 5);
                }
            }
        });
    }

    /** Сделать лаунчером по умолчанию. */
    @JavascriptInterface
    public void setDefault() {
        act.runOnUiThread(new Runnable() {
            public void run() {
                if (Build.VERSION.SDK_INT >= 29) {
                    try {
                        RoleManager rm = (RoleManager) act.getSystemService(Context.ROLE_SERVICE);
                        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                            act.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 77);
                            return;
                        }
                    } catch (Exception e) {
                        // пробуем старый способ
                    }
                }
                try {
                    act.startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
                    return;
                } catch (Exception e) {
                    // нет экрана выбора — вызовем системный выбор лаунчера
                }
                try {
                    act.startActivity(new Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    // ничего не поделать
                }
            }
        });
    }

    /**
     * Повторяет подтверждённую последовательность кнопки FrontApp «Починить»:
     * временно очищает persist.launcher.packagename, задаёт en-US и
     * восстанавливает прежнее значение. Никаких неизвестных PIP-команд
     * не отправляет. Результат проверяется чтением системных свойств.
     */
    @JavascriptInterface
    public String repairNavWindow() {
        JSONObject out = new JSONObject();
        String old = readSystemProperty("persist.launcher.packagename");
        if (old == null || old.trim().isEmpty()) {
            try { out.put("ok", false); out.put("message", "Системное свойство persist.launcher.packagename пустое — отменено без изменений"); }
            catch (Exception ignore) {}
            return out.toString();
        }
        int a = runSetprop("persist.launcher.packagename", "");
        int b = runSetprop("persist.sys.locale", "en-US");
        int c = runSetprop("persist.launcher.packagename", old);
        String restored = readSystemProperty("persist.launcher.packagename");
        String locale = readSystemProperty("persist.sys.locale");
        boolean ok = a == 0 && b == 0 && c == 0 && old.equals(restored) && "en-US".equalsIgnoreCase(locale);
        try {
            out.put("ok", ok);
            out.put("package", restored == null ? "" : restored);
            out.put("locale", locale == null ? "" : locale);
            out.put("message", ok ? "Системные свойства восстановлены" : "Команда setprop не прошла проверку. Проверьте подпись и системные права приложения");
            out.put("exit", new org.json.JSONArray().put(a).put(b).put(c));
        } catch (Exception ignore) {}
        return out.toString();
    }

    private String readSystemProperty(String name) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/getprop", name});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String value = r.readLine();
            int code = p.waitFor();
            r.close();
            return code == 0 ? (value == null ? "" : value.trim()) : null;
        } catch (Exception e) {
            Diag.note("getprop " + name, e);
            return null;
        }
    }

    private int runSetprop(String name, String value) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/setprop", name, value});
            return p.waitFor();
        } catch (Exception e) {
            Diag.note("setprop " + name, e);
            return -1;
        }
    }

    // ---------- состояние для главного экрана ----------

    // ---------- лайк ----------

    private static final String[] LIKE_W = {"like", "love", "heart", "favor", "fav", "thumb_up", "thumbup",
            "добав", "нрав", "избран", "лайк", "сердц"};
    private static final String[] NO_W = {"dislike", "дизлайк", "не нрав", "thumb_down", "thumbdown"};
    private static final String[] UNDO_W = {"unlike", "unfav", "remove", "delete", "undo", "убрат", "удал",
            "из избран", "liked", "в избранном"};

    private static boolean hasAny(String s, String[] w) {
        if (s == null) return false;
        s = s.toLowerCase(java.util.Locale.ROOT);
        for (String x : w) if (s.contains(x)) return true;
        return false;
    }

    private static boolean isLikeText(String s) {
        return hasAny(s, LIKE_W) && !hasAny(s, NO_W);
    }

    private static String caText(PlaybackState.CustomAction ca) {
        return ca.getAction() + " " + ca.getName();
    }

    /** Кнопка плеера (custom action): назначенная вручную («c:id») или найденная по названию. */
    private PlaybackState.CustomAction findCustom(MediaController mc, String act) {
        PlaybackState ps = mc.getPlaybackState();
        if (ps == null || ps.getCustomActions() == null) return null;
        String id = act.startsWith("c:") ? act.substring(2) : null;
        for (PlaybackState.CustomAction ca : ps.getCustomActions()) {
            if (id != null) {
                if (id.equals(ca.getAction())) return ca;
            } else if (act.isEmpty() && isLikeText(caText(ca))) {
                return ca;
            }
        }
        return null;
    }

    /** Кнопка в уведомлении плеера («n:название») или найденная по названию. */
    private Notification.Action findNotif(String pkg, String act) {
        StatusBarNotification[] all = MediaService.active();
        if (all == null || pkg == null) return null;
        String title = act.startsWith("n:") ? act.substring(2) : null;
        for (StatusBarNotification sbn : all) {
            if (!pkg.equals(sbn.getPackageName())) continue;
            Notification n = sbn.getNotification();
            if (n == null || n.actions == null) continue;
            for (Notification.Action a : n.actions) {
                String t = String.valueOf(a.title);
                if (title != null) {
                    if (title.equals(t)) return a;
                } else if (act.isEmpty() && isLikeText(t)) {
                    return a;
                }
            }
        }
        return null;
    }

    /** 1 — в избранном, 0 — нет, -1 — плеер этого не сообщает. */
    private int likeState(MediaController mc) {
        try {
            MediaMetadata md = mc.getMetadata();
            if (md != null && md.containsKey(MediaMetadata.METADATA_KEY_USER_RATING)) {
                android.media.Rating r = md.getRating(MediaMetadata.METADATA_KEY_USER_RATING);
                if (r != null && r.isRated()) {
                    if (r.getRatingStyle() == android.media.Rating.RATING_HEART) return r.hasHeart() ? 1 : 0;
                    if (r.getRatingStyle() == android.media.Rating.RATING_THUMB_UP_DOWN) return r.isThumbUp() ? 1 : 0;
                }
            }
            PlaybackState.CustomAction ca = findCustom(mc, "");
            if (ca != null && hasAny(caText(ca), UNDO_W)) return 1;
            Notification.Action na = findNotif(mc.getPackageName(), "");
            if (na != null && hasAny(String.valueOf(na.title), UNDO_W)) return 1;
        } catch (Exception e) {
            // пусто
        }
        return -1;
    }

    private static boolean isUndoLike(String s) {
        return hasAny(s, UNDO_W) && hasAny(s, LIKE_W) && !hasAny(s, new String[]{"dislike", "дизлайк"});
    }

    /** Кнопка плеера «убрать из избранного», если плеер показывает именно её. */
    private PlaybackState.CustomAction findUndoCustom(MediaController mc) {
        PlaybackState ps = mc.getPlaybackState();
        if (ps == null || ps.getCustomActions() == null) return null;
        for (PlaybackState.CustomAction ca : ps.getCustomActions()) if (isUndoLike(caText(ca))) return ca;
        return null;
    }

    private Notification.Action findUndoNotif(String pkg) {
        StatusBarNotification[] all = MediaService.active();
        if (all == null || pkg == null) return null;
        for (StatusBarNotification sbn : all) {
            if (!pkg.equals(sbn.getPackageName())) continue;
            Notification n = sbn.getNotification();
            if (n == null || n.actions == null) continue;
            for (Notification.Action a : n.actions) if (isUndoLike(String.valueOf(a.title))) return a;
        }
        return null;
    }

    /**
     * Итог нажатия. Если состояние до нажатия известно — это обратное ему.
     * Если нет, а кнопка называется одинаково в обоих состояниях — плеер её
     * просто переключает, и мы отвечаем "toggled": JS перевернёт сердечко сам.
     */
    private static String likeResult(int before, boolean textSaysUndo) {
        if (before == 1) return "unliked";
        if (before == 0) return "liked";
        return textSaysUndo ? "unliked" : "toggled";
    }

    /** Лайк текущего трека: кнопка плеера → кнопка уведомления → стандартный рейтинг. */
    @JavascriptInterface
    public String like() {
        try {
            MediaController mc = ctl();
            if (mc == null) return "nosession";
            MediaController.TransportControls tc = mc.getTransportControls();
            String act = readCfg(ctx).optString("likeAct", "");

            // что было ДО нажатия: 1 — уже в избранном, 0 — нет, -1 — плеер не сообщает
            int before = likeState(mc);

            // Трек уже лайкнут — сначала ищем кнопку «убрать лайк», потом обычную.
            PlaybackState.CustomAction ca = before == 1 ? findUndoCustom(mc) : null;
            if (ca == null) ca = findCustom(mc, act);
            if (ca == null && !act.isEmpty()) ca = findCustom(mc, "");
            if (ca != null) {
                Diag.note("like.custom", new Exception("before=" + before + " action=" + caText(ca)));
                tc.sendCustomAction(ca, ca.getExtras());
                return likeResult(before, hasAny(caText(ca), UNDO_W));
            }
            Notification.Action na = before == 1 ? findUndoNotif(mc.getPackageName()) : null;
            if (na == null) na = findNotif(mc.getPackageName(), act);
            if (na == null && !act.isEmpty()) na = findNotif(mc.getPackageName(), "");
            if (na != null && na.actionIntent != null) {
                Diag.note("like.notif", new Exception("before=" + before + " title=" + na.title));
                na.actionIntent.send();
                return likeResult(before, hasAny(String.valueOf(na.title), UNDO_W));
            }

            boolean makeLiked = true;
            try {
                if (mc.getMetadata() != null && mc.getMetadata().containsKey(MediaMetadata.METADATA_KEY_USER_RATING)) {
                    android.media.Rating r = mc.getMetadata().getRating(MediaMetadata.METADATA_KEY_USER_RATING);
                    if (r != null && r.hasHeart()) makeLiked = false;
                }
            } catch (Exception ignore) {
            }
            int rt = mc.getRatingType();
            if (rt == android.media.Rating.RATING_HEART) {
                tc.setRating(android.media.Rating.newHeartRating(makeLiked));
                return makeLiked ? "liked" : "unliked";
            }
            if (rt == android.media.Rating.RATING_THUMB_UP_DOWN) {
                tc.setRating(android.media.Rating.newThumbRating(makeLiked));
                return makeLiked ? "liked" : "unliked";
            }
            return "unsupported";
        } catch (Exception e) {
            return "err";
        }
    }

    /** Что умеет текущий плеер: кнопки и кнопки уведомления — чтобы назначить лайк вручную. */
    @JavascriptInterface
    public String likeInfo() {
        JSONObject o = new JSONObject();
        try {
            MediaController mc = ctl();
            if (mc == null) {
                o.put("session", false);
                return o.toString();
            }
            o.put("session", true);
            o.put("pkg", mc.getPackageName());
            o.put("rating", mc.getRatingType());
            JSONArray cs = new JSONArray();
            PlaybackState ps = mc.getPlaybackState();
            if (ps != null && ps.getCustomActions() != null) {
                for (PlaybackState.CustomAction ca : ps.getCustomActions()) {
                    JSONObject c = new JSONObject();
                    c.put("id", ca.getAction());
                    c.put("name", String.valueOf(ca.getName()));
                    cs.put(c);
                }
            }
            o.put("custom", cs);
            JSONArray ns = new JSONArray();
            StatusBarNotification[] all = MediaService.active();
            if (all != null) {
                for (StatusBarNotification sbn : all) {
                    if (!mc.getPackageName().equals(sbn.getPackageName())) continue;
                    Notification n = sbn.getNotification();
                    if (n == null || n.actions == null) continue;
                    for (Notification.Action a : n.actions) ns.put(String.valueOf(a.title));
                }
            }
            o.put("notif", ns);
        } catch (Exception e) {
            // отдаём что есть
        }
        return o.toString();
    }

    /** Открывает системные настройки для wifi/bt/mob по долгому тапу. */
    @JavascriptInterface
    public void openWireless(String what) {
        try {
            String a;
            if ("wifi".equals(what)) a = Settings.ACTION_WIFI_SETTINGS;
            else if ("bt".equals(what)) a = Settings.ACTION_BLUETOOTH_SETTINGS;
            else if ("vpn".equals(what)) a = Settings.ACTION_VPN_SETTINGS;
            else a = Settings.ACTION_WIRELESS_SETTINGS;
            Intent i = new Intent(a);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            // пусто
        }
    }

    private MediaController ctl() {
        try {
            MediaSessionManager m = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> l = m.getActiveSessions(new ComponentName(ctx, MediaService.class));
            if (l == null || l.isEmpty()) return null;
            for (MediaController c : l) {
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) return c;
            }
            return l.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap art(MediaMetadata md) {
        if (md == null) return null;
        Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        return b;
    }

    private static String enc(Bitmap b) {
        try {
            int w = b.getWidth(), h = b.getHeight();
            float k = 320f / Math.max(w, h);
            if (k < 1f) b = Bitmap.createScaledBitmap(b, Math.round(w * k), Math.round(h * k), true);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 85, bo);
            return "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    @JavascriptInterface
    public String getNav() {
        JSONObject o = new JSONObject();
        try {
            boolean fresh = MediaService.navAt > 0 && System.currentTimeMillis() - MediaService.navAt < 120000;
            o.put("on", fresh);
            o.put("pkg", MediaService.navPkg);
            o.put("title", MediaService.navTitle);
            o.put("text", MediaService.navText);
            o.put("sub", MediaService.navSub);
            o.put("icon", fresh ? MediaService.navIcon : "");
        } catch (Exception e) {
            // отдаём что есть
        }
        return o.toString();
    }

    @JavascriptInterface
    public String getArt() {
        return lastArt;
    }

    /** Спектр звука: 32 числа 0..100 через запятую; "" — недоступно, "noperm" — нет разрешения на запись звука. */
    @JavascriptInterface
    public String getViz() {
        if (Build.VERSION.SDK_INT >= 23
                && act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return "noperm";
        }
        return AudioViz.read();
    }

    @JavascriptInterface
    public void requestAudio() {
        act.runOnUiThread(new Runnable() {
            public void run() {
                if (Build.VERSION.SDK_INT >= 23) {
                    act.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 6);
                }
            }
        });
    }

    @JavascriptInterface
    public String getState() {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", hasNotif());
            MediaController mc = ctl();
            if (mc != null) {
                MediaMetadata md = mc.getMetadata();
                PlaybackState ps = mc.getPlaybackState();
                String title = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
                String artist = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (artist == null && md != null) artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
                boolean pl = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
                long pos = ps == null ? 0 : ps.getPosition();
                if (pl) {
                    long dt = SystemClock.elapsedRealtime() - ps.getLastPositionUpdateTime();
                    pos += (long) (dt * ps.getPlaybackSpeed());
                }
                if (pos < 0) pos = 0;
                if (dur > 0 && pos > dur) pos = dur;
                Bitmap ab = art(md);
                String key = mc.getPackageName() + "|" + title + "|" + artist + "|" + (ab != null);
                if (!key.equals(lastKey)) {
                    lastKey = key;
                    lastArt = ab == null ? "" : enc(ab);
                }
                o.put("has", true);
                o.put("pkg", mc.getPackageName());
                o.put("liked", likeState(mc));
                o.put("key", key);
                o.put("title", title == null ? "" : title);
                o.put("artist", artist == null ? "" : artist);
                o.put("playing", pl);
                o.put("pos", pos);
                o.put("dur", dur);
            } else {
                o.put("has", false);
            }
            if (!Double.isNaN(Loc.lat)) {
                o.put("lat", Loc.lat);
                o.put("lon", Loc.lon);
            }
            o.put("speed", Math.round(Loc.currentKmh()));
            o.put("bearing", Math.round(Loc.bearing));
            o.put("wifi", wifiOn());
            o.put("bt", btOn());
            o.put("vpn", vpnOn());
        } catch (Exception e) {
            // отдаём что есть
        }
        return o.toString();
    }

    private boolean wifiOn() {
        try {
            WifiManager w = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            return w != null && w.isWifiEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean btOn() {
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            return a != null && a.isEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean vpnOn() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            if (Build.VERSION.SDK_INT >= 23) {
                android.net.Network n = cm.getActiveNetwork();
                if (n == null) return false;
                android.net.NetworkCapabilities c = cm.getNetworkCapabilities(n);
                return c != null && c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN);
            }
        } catch (Exception e) {
            // пусто
        }
        return false;
    }

    // ---------- управление плеером ----------

    /** Громкость: пробуем несколько способов, возвращаем что получилось. */
    @JavascriptInterface
    public String vol(int dir) {
        JSONObject o = new JSONObject();
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            int st = AudioManager.STREAM_MUSIC;
            int max = am.getStreamMaxVolume(st);
            int b = am.getStreamVolume(st);
            int d = dir > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
            boolean edge = (dir > 0 && b >= max) || (dir < 0 && b <= 0);
            int a = b;
            if (!edge) {
                try {
                    am.adjustStreamVolume(st, d, AudioManager.FLAG_SHOW_UI);
                } catch (Exception e) {
                    o.put("e1", String.valueOf(e));
                }
                a = am.getStreamVolume(st);
                if (a == b) {
                    try {
                        am.setStreamVolume(st, Math.max(0, Math.min(max, b + (dir > 0 ? 1 : -1))), AudioManager.FLAG_SHOW_UI);
                    } catch (Exception e) {
                        o.put("e2", String.valueOf(e));
                    }
                    a = am.getStreamVolume(st);
                }
                if (a == b) {
                    try {
                        am.adjustSuggestedStreamVolume(d, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI);
                    } catch (Exception e) {
                        o.put("e3", String.valueOf(e));
                    }
                    a = am.getStreamVolume(st);
                }
            }
            o.put("cur", a);
            o.put("max", max);
            o.put("ch", a != b);
            o.put("edge", edge);
        } catch (Exception e) {
            o.remove("cur");
            try {
                o.put("err", String.valueOf(e));
            } catch (Exception x) {
                // пусто
            }
        }
        return o.toString();
    }

    @JavascriptInterface
    public void media(final String cmd) {
        act.runOnUiThread(new Runnable() {
            public void run() {
                doMedia(cmd);
            }
        });
    }

    private void key(int code) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    private void doMedia(String cmd) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if ("vol+".equals(cmd)) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                return;
            }
            if ("vol-".equals(cmd)) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                return;
            }
            MediaController mc = ctl();
            if (cmd.startsWith("seek:")) {
                if (mc != null) mc.getTransportControls().seekTo(Long.parseLong(cmd.substring(5)));
                return;
            }
            if ("toggle".equals(cmd)) {
                if (mc == null) {
                    key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                } else {
                    PlaybackState ps = mc.getPlaybackState();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) mc.getTransportControls().pause();
                    else mc.getTransportControls().play();
                }
            } else if ("next".equals(cmd)) {
                if (mc == null) key(KeyEvent.KEYCODE_MEDIA_NEXT);
                else mc.getTransportControls().skipToNext();
            } else if ("prev".equals(cmd)) {
                if (mc == null) key(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                else mc.getTransportControls().skipToPrevious();
            }
        } catch (Exception e) {
            // команда не прошла — игнорируем
        }
    }
}

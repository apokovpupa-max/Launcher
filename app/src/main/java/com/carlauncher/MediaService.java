package com.carlauncher;

import android.app.Notification;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Base64;

import java.io.ByteArrayOutputStream;

/**
 * Даёт доступ к «Сейчас играет» и читает уведомление навигатора
 * (поворот, расстояние, время в пути), чтобы показать их в виджете.
 */
public class MediaService extends NotificationListenerService {
    static volatile String navPkg = "";
    static volatile String navTitle = "", navText = "", navSub = "", navIcon = "";
    static volatile long navAt = 0;
    static volatile MediaService inst;

    /** Активные уведомления (нужны, чтобы нажать кнопку «лайк» в уведомлении плеера). */
    static StatusBarNotification[] active() {
        try {
            MediaService m = inst;
            return m == null ? null : m.getActiveNotifications();
        } catch (Exception e) {
            return null;
        }
    }

    static boolean isNav(String p) {
        if (p == null) return false;
        return p.startsWith("ru.yandex.yandexnavi") || p.startsWith("ru.yandex.yandexmaps")
                || p.startsWith("ru.yandex.mobile.navigator") || p.equals("com.google.android.apps.maps")
                || p.startsWith("ru.dublgis.dgismobile") || p.startsWith("com.sygic")
                || p.startsWith("ru.citymaps") || p.startsWith("cityguide") || p.contains("navigator")
                || p.contains("navitel") || p.contains("waze");
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        grab(sbn);
    }

    @Override
    public void onListenerDisconnected() {
        inst = null;
    }

    @Override
    public void onListenerConnected() {
        inst = this;
        try {
            StatusBarNotification[] a = getActiveNotifications();
            if (a != null) for (StatusBarNotification s : a) grab(s);
        } catch (Exception e) {
            // пусто
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null && sbn.getPackageName().equals(navPkg)) {
            navTitle = "";
            navText = "";
            navSub = "";
            navIcon = "";
            navAt = 0;
        }
    }

    private void grab(StatusBarNotification sbn) {
        try {
            if (sbn == null || !isNav(sbn.getPackageName())) return;
            Notification n = sbn.getNotification();
            if (n == null || n.extras == null) return;
            Bundle e = n.extras;
            CharSequence t = e.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence x = e.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (x == null) x = e.getCharSequence(Notification.EXTRA_TEXT);
            CharSequence s = e.getCharSequence(Notification.EXTRA_SUB_TEXT);
            if (s == null) s = e.getCharSequence(Notification.EXTRA_INFO_TEXT);
            if (t == null && x == null) return;
            navPkg = sbn.getPackageName();
            navTitle = t == null ? "" : t.toString();
            navText = x == null ? "" : x.toString();
            navSub = s == null ? "" : s.toString();
            navAt = System.currentTimeMillis();
            Bitmap b = null;
            Object lg = e.get(Notification.EXTRA_LARGE_ICON);
            if (lg instanceof Bitmap) b = (Bitmap) lg;
            if (b == null && Build.VERSION.SDK_INT >= 23 && n.getLargeIcon() != null) {
                Drawable d = n.getLargeIcon().loadDrawable((Context) this);
                if (d != null) {
                    int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
                    b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(b);
                    d.setBounds(0, 0, w, h);
                    d.draw(c);
                }
            }
            if (b != null) {
                if (b.getWidth() > 160) b = Bitmap.createScaledBitmap(b, 160, Math.max(1, 160 * b.getHeight() / b.getWidth()), true);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.PNG, 100, bo);
                navIcon = "data:image/png;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
            } else navIcon = "";
        } catch (Exception ex) {
            // уведомление нестандартное — пропускаем
        }
    }
}

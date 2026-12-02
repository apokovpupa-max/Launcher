package com.carlauncher;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Собирает отчёт о работе лаунчера для отправки разработчику:
 * версия Android, реальная подпись установленного APK, какие системные
 * права выданы по факту, последняя ошибка и системный лог именно нашего
 * приложения. Ничего не отправляет само — только готовит текстовый файл,
 * который человек сам пересылает (в Telegram, почтой и т.д.).
 */
public class Diag {
    private static volatile String lastError = "";

    /** Вызывать из любого catch(Exception e), чтобы ошибка попала в отчёт. */
    public static void note(String where, Throwable e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        lastError = "[" + ts() + "] " + where + ": " + sw;
    }

    /** Ставит общий перехватчик падений приложения — пишет файл и честно падает дальше. */
    public static void installCrashHandler(final Context app) {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    File f = new File(app.getFilesDir(), "last_crash.txt");
                    FileOutputStream fo = new FileOutputStream(f);
                    fo.write(("Крэш " + ts() + "\n\n" + sw).getBytes());
                    fo.close();
                } catch (Exception ignore) {
                    // хуже уже некуда — просто падаем дальше
                }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    private static String ts() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    /** Полный текстовый отчёт для отправки. */
    public static String build(Context ctx) {
        StringBuilder r = new StringBuilder();
        r.append("Отчёт лаунчера — ").append(ts()).append("\n");
        r.append("================================\n\n");

        r.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        r.append("Сборка: ").append(Build.DISPLAY).append("\n");
        r.append("Устройство: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append(" / ").append(Build.HARDWARE).append("\n\n");

        r.append("-- Подпись установленного APK --\n");
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(
                    ctx.getPackageName(), PackageManager.GET_SIGNATURES);
            for (Signature sg : pi.signatures) {
                MessageDigest md = MessageDigest.getInstance("SHA-1");
                byte[] d = md.digest(sg.toByteArray());
                StringBuilder hex = new StringBuilder();
                for (byte x : d) hex.append(String.format("%02X:", x));
                if (hex.length() > 0) hex.setLength(hex.length() - 1);
                r.append("SHA-1: ").append(hex).append("\n");
            }
        } catch (Exception e) {
            r.append("не удалось прочитать: ").append(e).append("\n");
        }
        r.append("\n-- Системные права (выданы по факту) --\n");
        r.append("WRITE_SECURE_SETTINGS: ").append(has(ctx, android.Manifest.permission.WRITE_SECURE_SETTINGS)).append("\n");
        r.append("BLUETOOTH_PRIVILEGED: ").append(has(ctx, android.Manifest.permission.BLUETOOTH_PRIVILEGED)).append("\n");
        r.append("PACKAGE_USAGE_STATS/notification access и т.п. проверяются отдельно в приложении\n");

        r.append("\n-- Оконный режим --\n");
        try {
            boolean f = ctx.getPackageManager().hasSystemFeature("android.software.freeform_window_management");
            int g = android.provider.Settings.Global.getInt(ctx.getContentResolver(), "enable_freeform_support", -1);
            int rz = android.provider.Settings.Global.getInt(ctx.getContentResolver(), "force_resizable_activities", -1);
            r.append("hasSystemFeature(freeform): ").append(f).append("\n");
            r.append("enable_freeform_support: ").append(g).append("\n");
            r.append("force_resizable_activities: ").append(rz).append("\n");
        } catch (Exception e) {
            r.append("ошибка чтения: ").append(e).append("\n");
        }

        r.append("\n-- Отладка по USB (переключатель; подтверждение на экране всё равно нужно) --\n");
        try {
            int dev = android.provider.Settings.Global.getInt(ctx.getContentResolver(), android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, -1);
            int adb = android.provider.Settings.Global.getInt(ctx.getContentResolver(), android.provider.Settings.Global.ADB_ENABLED, -1);
            r.append("development_settings_enabled: ").append(dev).append("\n");
            r.append("adb_enabled: ").append(adb).append("\n");
        } catch (Exception e) {
            r.append("ошибка чтения: ").append(e).append("\n");
        }

        r.append("\n-- Одолженные права shell (EmbedInstrument) --\n");
        r.append("Активна сейчас: ").append(EmbedInstrument.active).append("\n");
        r.append("Проверка разрешений:\n").append(EmbedInstrument.permissionReport).append("\n");
        if (!EmbedInstrument.lastError.isEmpty()) {
            r.append("Последняя ошибка: ").append(EmbedInstrument.lastError).append("\n");
        }

        r.append("\n-- Тюнер FM/AM через RadioManager (проверка без зависимости от SDK) --\n");
        try {
            // RadioManager отсутствует в части Android SDK, поэтому обращаемся
            // к нему только через reflection. Это сохраняет совместимость сборки.
            Class<?> radioClass = Class.forName("android.hardware.radio.RadioManager");
            Object rm = ctx.getSystemService("broadcastradio");
            if (rm == null) {
                // На некоторых прошивках имя сервиса отличается; пробуем получить
                // его по имени класса, если ContextImpl это поддерживает.
                try {
                    java.lang.reflect.Method getSystemService =
                            ctx.getClass().getMethod("getSystemService", Class.class);
                    rm = getSystemService.invoke(ctx, radioClass);
                } catch (Throwable ignored) { }
            }
            if (rm == null) {
                r.append("RadioManager/служба broadcastradio недоступны на этом устройстве\n");
            } else {
                java.util.List<Object> mods = new java.util.ArrayList<Object>();
                java.lang.reflect.Method listModules = radioClass.getMethod("listModules", java.util.List.class);
                Object result = listModules.invoke(rm, mods);
                r.append("listModules() код: ").append(result)
                        .append(", найдено модулей: ").append(mods.size()).append("\n");
                for (Object m : mods) {
                    Class<?> mc = m.getClass();
                    Object id = mc.getMethod("getId").invoke(m);
                    Object implementor = mc.getMethod("getImplementor").invoke(m);
                    Object product = mc.getMethod("getProductName").invoke(m);
                    r.append(" - id=").append(id)
                            .append(" implementor=").append(implementor)
                            .append(" product=").append(product).append("\n");
                }
                if (mods.isEmpty()) {
                    r.append("Модулей нет — системный API не обнаружил радиотюнер.\n");
                }
            }
        } catch (ClassNotFoundException e) {
            r.append("RadioManager отсутствует в прошивке/SDK этого устройства\n");
        } catch (Throwable e) {
            r.append("ошибка проверки: ").append(e).append("\n");
        }

        r.append("\n-- Последняя ошибка в работе (если была) --\n");
        r.append(lastError.isEmpty() ? "нет\n" : lastError + "\n");

        r.append("\n-- Крэш с предыдущего запуска (если был) --\n");
        try {
            File f = new File(ctx.getFilesDir(), "last_crash.txt");
            if (f.exists()) {
                byte[] b = new byte[(int) f.length()];
                new java.io.FileInputStream(f).read(b);
                r.append(new String(b)).append("\n");
            } else {
                r.append("нет\n");
            }
        } catch (Exception e) {
            r.append("нет\n");
        }

        r.append("\n-- Системный лог (последние строки, относящиеся к лаунчеру) --\n");
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-t", "400"});
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream()));
            String line;
            StringBuilder log = new StringBuilder();
            int kept = 0;
            while ((line = br.readLine()) != null && kept < 200) {
                String lo = line.toLowerCase(Locale.US);
                if (lo.contains("carlauncher") || lo.contains("androidruntime")
                        || lo.contains(ctx.getPackageName())) {
                    log.append(line).append("\n");
                    kept++;
                }
            }
            r.append(kept == 0 ? "логи не прочитались (нет прав — ожидаемо без подписи прошивки) или пусто\n" : log.toString());
        } catch (Exception e) {
            r.append("logcat недоступен: ").append(e).append("\n");
        }
        return r.toString();
    }

    private static boolean has(Context ctx, String perm) {
        return ctx.checkCallingOrSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }
}

package com.carlauncher;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.os.Bundle;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * Диагностический эксперимент: запускается из ADB и остаётся активным,
 * пока работает instrumentation. Это не постоянная выдача прав приложению.
 * Команда для Android 10:
 * adb shell am instrument -w com.carlauncher.hu/com.carlauncher.EmbedInstrument
 */
public class EmbedInstrument extends Instrumentation {
    public static volatile boolean active = false;
    public static volatile String lastError = "";
    public static volatile String permissionReport = "Проверка ещё не запускалась";

    private static final String[] REQUESTED = new String[] {
            "android.permission.INJECT_EVENTS",
            "android.permission.INTERNAL_SYSTEM_WINDOW",
            "android.permission.MANAGE_ACTIVITY_STACKS",
            "android.permission.REAL_GET_TASKS",
            "android.permission.START_ACTIVITIES_FROM_BACKGROUND"
    };

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        super.onStart();
        active = false;
        lastError = "";
        List<String> accepted = new ArrayList<String>();
        StringBuilder report = new StringBuilder();
        UiAutomation ua = null;
        try {
            ua = getUiAutomation();
            for (String permission : REQUESTED) {
                try {
                    ua.dropShellPermissionIdentity();
                    ua.adoptShellPermissionIdentity(permission);
                    accepted.add(permission);
                    report.append("OK: ").append(permission).append("\n");
                } catch (Throwable e) {
                    report.append("DENIED: ").append(permission)
                            .append(" -> ").append(e.getClass().getSimpleName())
                            .append(": ").append(String.valueOf(e.getMessage())).append("\n");
                }
            }
            ua.dropShellPermissionIdentity();
            if (!accepted.isEmpty()) {
                ua.adoptShellPermissionIdentity(accepted.toArray(new String[accepted.size()]));
            }
            active = accepted.contains("android.permission.MANAGE_ACTIVITY_STACKS");
            report.append("Итог: MANAGE_ACTIVITY_STACKS ")
                    .append(active ? "ПОЛУЧЕНО" : "НЕ ПОЛУЧЕНО").append("\n");
            report.append("Активно принято разрешений: ").append(accepted.size());
            if (!active) {
                lastError = "Shell не смог предоставить MANAGE_ACTIVITY_STACKS; смотри отчёт разрешений";
            }
        } catch (Throwable e) {
            active = false;
            lastError = e.getClass().getName() + ": " + String.valueOf(e.getMessage());
            report.append("FATAL: ").append(lastError);
            try { if (ua != null) ua.dropShellPermissionIdentity(); } catch (Throwable ignored) { }
        }
        permissionReport = report.toString();
        Diag.note("EmbedInstrument permissions", new RuntimeException(permissionReport));

        // Instrumentation должна оставаться живой, пока нужен временный shell identity.
        Looper.prepare();
        Looper.loop();
    }
}

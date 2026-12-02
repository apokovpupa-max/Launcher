package com.carlauncher;

import android.content.Context;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Безопасный этап обнаружения API фирменного PIP FYT/TEYES.
 * Ничего не запускает, не меняет системные свойства и не вызывает неизвестные
 * vendor-методы. Собирает только доступные приложению сведения для выбора
 * точного Binder/API-контракта на конкретной прошивке.
 */
public final class TeyesPipDiscovery {
    private static final List<String> TOKENS = Arrays.asList("syu", "fyt", "navi", "map", "pip", "launcher");
    private TeyesPipDiscovery() {}

    public static String report(Context context) {
        JSONObject out = new JSONObject();
        try {
            out.put("stage", "discovery_only");
            out.put("device", Build.MANUFACTURER + " " + Build.MODEL);
            out.put("android", Build.VERSION.RELEASE);
            out.put("sdk", Build.VERSION.SDK_INT);
            out.put("package", context.getPackageName());
            out.put("navigatorInstalled", installed(context, "ru.yandex.yandexnavi"));
            out.put("frontApp", packageReport(context, "ru.fytmods.frontapp"));
            out.put("services", serviceNames());
            out.put("properties", properties());
            out.put("note", "Read-only discovery. No PIP command has been sent.");
        } catch (Throwable e) {
            try { out.put("error", e.getClass().getName() + ": " + String.valueOf(e.getMessage())); }
            catch (Exception ignored) {}
        }
        return out.toString();
    }

    /** Read-only inspection of FrontApp's exported entry points; no component is started. */
    private static JSONObject packageReport(Context context, String packageName) {
        JSONObject result = new JSONObject();
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            int flags = android.content.pm.PackageManager.GET_ACTIVITIES
                    | android.content.pm.PackageManager.GET_SERVICES
                    | android.content.pm.PackageManager.GET_RECEIVERS
                    | android.content.pm.PackageManager.GET_PROVIDERS
                    | android.content.pm.PackageManager.GET_PERMISSIONS;
            android.content.pm.PackageInfo info = pm.getPackageInfo(packageName, flags);
            result.put("installed", true);
            result.put("versionName", info.versionName == null ? "" : info.versionName);
            result.put("versionCode", info.versionCode);
            result.put("launchIntentAvailable", pm.getLaunchIntentForPackage(packageName) != null);
            JSONArray activities = new JSONArray();
            if (info.activities != null) for (android.content.pm.ActivityInfo item : info.activities) {
                JSONObject row = new JSONObject();
                row.put("name", item.name); row.put("exported", item.exported);
                row.put("permission", item.permission == null ? "" : item.permission);
                activities.put(row);
            }
            result.put("activities", activities);
            JSONArray services = new JSONArray();
            if (info.services != null) for (android.content.pm.ServiceInfo item : info.services) {
                JSONObject row = new JSONObject();
                row.put("name", item.name); row.put("exported", item.exported);
                row.put("permission", item.permission == null ? "" : item.permission);
                services.put(row);
            }
            result.put("services", services);
            JSONArray receivers = new JSONArray();
            if (info.receivers != null) for (android.content.pm.ActivityInfo item : info.receivers) {
                JSONObject row = new JSONObject();
                row.put("name", item.name); row.put("exported", item.exported);
                row.put("permission", item.permission == null ? "" : item.permission);
                receivers.put(row);
            }
            result.put("receivers", receivers);
            JSONArray permissions = new JSONArray();
            if (info.requestedPermissions != null) for (String permission : info.requestedPermissions)
                permissions.put(permission);
            result.put("requestedPermissions", permissions);
        } catch (android.content.pm.PackageManager.NameNotFoundException missing) {
            try { result.put("installed", false); } catch (Exception ignored) {}
        } catch (Throwable error) {
            try { result.put("error", error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage())); }
            catch (Exception ignored) {}
        }
        return result;
    }

    private static boolean installed(Context c, String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (Throwable ignored) { return false; }
    }

    private static JSONArray serviceNames() {
        JSONArray result = new JSONArray();
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method list = sm.getDeclaredMethod("listServices");
            list.setAccessible(true);
            Object value = list.invoke(null);
            if (value instanceof String[]) {
                for (String name : (String[]) value) {
                    String lower = name.toLowerCase(java.util.Locale.ROOT);
                    for (String token : TOKENS) {
                        if (lower.contains(token)) { result.put(name); break; }
                    }
                }
            }
        } catch (Throwable e) {
            result.put("<service-list-unavailable: " + e.getClass().getSimpleName() + ">");
        }
        return result;
    }

    private static JSONObject properties() {
        JSONObject result = new JSONObject();
        String[] keys = {
            "persist.syu.launcher.haspip",
            "persist.sys.navi.packagename",
            "sys.navi.packagename",
            "persist.launcher.packagename",
            "persist.sys.navi.carmarkmini"
        };
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            for (String key : keys) result.put(key, String.valueOf(get.invoke(null, key, "")));
        } catch (Throwable e) {
            try { result.put("read_error", e.getClass().getSimpleName()); }
            catch (Exception ignored) {}
        }
        return result;
    }
}

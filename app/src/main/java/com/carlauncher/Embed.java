package com.carlauncher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.android.AndroidClassLoadingStrategy;
import net.bytebuddy.implementation.InvocationHandlerAdapter;
import net.bytebuddy.matcher.ElementMatchers;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Встраивает окно чужого приложения (навигатор, радио) по-настоящему внутрь
 * нашего экрана — через скрытый системный класс android.app.ActivityView.
 * Это не обычный публичный API Android: его нет в стандартном SDK, поэтому
 * всё ниже собрано через рефлексию. Такой класс есть в Android 26–30; у вас
 * подтверждён Android 10 (API 29), это как раз его диапазон.
 *
 * StateCallback внутри ActivityView — абстрактный класс, а не интерфейс,
 * поэтому обычная Java-рефлексия (Proxy) не подходит: ей нужны интерфейсы.
 * Вместо этого здесь используется ByteBuddy — библиотека, которая умеет
 * на лету, прямо на телефоне, собрать настоящий класс-наследник для любого
 * класса, включая скрытые системные. Тем же способом пользуется, например,
 * Mockito, когда «мокает» системные классы Android в тестах.
 *
 * Если на этой конкретной прошивке скрытый класс недоступен, урезан или
 * ведёт себя иначе — любой шаг здесь может упасть. Это ожидаемо: без
 * реального устройства и логов я не могу это проверить заранее. Каждый
 * метод поэтому гарантированно возвращает false при любой ошибке, ничего
 * не ломая, и пишет причину через Diag.note(), чтобы её было видно в
 * отчёте «Собрать и отправить».
 */
public class Embed {
    private static final Map<String, View> active = new HashMap<String, View>();
    /**
     * Ключи, для которых реально дошло до onActivityViewReady — то есть
     * встраивание не просто «не упало с ошибкой», а подало признак жизни.
     * На некоторых прошивках ActivityView создаётся без ошибок, но этот
     * колбэк так и не срабатывает — тогда получается пустой чёрный
     * прямоугольник вместо приложения. JS проверяет это через isReady()
     * и откатывается на старое окно, если за несколько секунд ничего
     * не произошло.
     */
    private static final java.util.Set<String> ready =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private static final java.util.Set<String> started =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** Контейнер создал виртуальный дисплей и вызвал onActivityViewReady. */
    public static boolean isReady(String key) { return ready.contains(key); }
    /** Вызов startActivity(Intent) завершился без исключения. */
    public static boolean isStarted(String key) { return started.contains(key); }

    /** Проверяем не только наличие класса, но и реально нужные методы API Android 10. */
    public static boolean supported() {
        try {
            Class<?> c = Class.forName("android.app.ActivityView");
            c.getConstructor(Context.class);
            c.getMethod("setCallback", Class.forName("android.app.ActivityView$StateCallback"));
            c.getMethod("startActivity", Intent.class);
            c.getMethod("release");
            return true;
        } catch (Throwable e) {
            Diag.note("embed.probe", e);
            return false;
        }
    }

    /**
     * Встраивает пакет pkg в прямоугольник (l,t,r,b) экрана, в пикселях.
     * key — "nav" или "radio", чтобы не перепутать два разных встраивания.
     * Возвращает true, если дошли хотя бы до старта процесса встраивания
     * (сам показ подтверждается уже на экране).
     */
    public static boolean show(final Activity act, final FrameLayout overlay,
                                final String key, final String pkg,
                                final int l, final int t, final int r, final int b) {
        try {
            View existing = active.get(key);
            if (existing != null) {
                // уже встроено — просто передвигаем/меняем размер
                // вызов приходит из потока JS-моста, а менять View можно только в UI-потоке
                final View ev = existing;
                act.runOnUiThread(new Runnable() {
                    public void run() {
                        try {
                            FrameLayout.LayoutParams elp = (FrameLayout.LayoutParams) ev.getLayoutParams();
                            elp.width = r - l;
                            elp.height = b - t;
                            elp.leftMargin = l;
                            elp.topMargin = t;
                            ev.setLayoutParams(elp);
                        } catch (Throwable e) {
                            Diag.note("embed.move(" + key + ")", e);
                        }
                    }
                });
                return true;
            }

            final Class<?> avClass = Class.forName("android.app.ActivityView");
            Constructor<?> ctor = avClass.getConstructor(Context.class);
            final Object av = ctor.newInstance(act);
            final View avView = (View) av;

            Class<?> cbClass = Class.forName("android.app.ActivityView$StateCallback");
            Object callback = buildCallback(act, cbClass, new Runnable() {
                public void run() {
                    ready.add(key);
                    act.runOnUiThread(new Runnable() {
                        public void run() {
                            try {
                                Intent i = act.getPackageManager().getLaunchIntentForPackage(pkg);
                                if (i == null) {
                                    Diag.note("embed(" + key + ")", new Exception("нет intent для " + pkg));
                                    return;
                                }
                                // ActivityView сам направляет запуск на свой виртуальный дисплей.
                                // NEW_TASK|MULTIPLE_TASK здесь вредны: могут создать отдельную
                                // задачу поверх лаунчера вместо задачи внутри контейнера.
                                Method start = avClass.getMethod("startActivity", Intent.class);
                                start.invoke(av, i);
                                started.add(key);
                            } catch (Throwable e) {
                                Diag.note("embed.start(" + key + ")", e);
                            }
                        }
                    });
                }
            }, new Runnable() {
                public void run() {
                    // контейнер уничтожен системой — забываем про него и его состояние
                    active.remove(key);
                    ready.remove(key);
                    started.remove(key);
                }
            });
            Method setCallback = avClass.getMethod("setCallback", cbClass);
            setCallback.invoke(av, callback);

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(r - l, b - t);
            lp.leftMargin = l;
            lp.topMargin = t;
            act.runOnUiThread(new Runnable() {
                public void run() {
                    overlay.addView(avView, lp);
                }
            });
            active.put(key, avView);
            return true;
        } catch (Throwable e) {
            Diag.note("embed.show(" + key + ")", e);
            return false;
        }
    }

    /** Убирает встроенное окно и освобождает его (если оно было). */
    public static void hide(final Activity act, final FrameLayout overlay, final String key) {
        ready.remove(key);
        started.remove(key);
        final View v = active.remove(key);
        if (v == null) return;
        act.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    Method release = v.getClass().getMethod("release");
                    release.invoke(v);
                } catch (Throwable e) {
                    Diag.note("embed.hide(" + key + ")", e);
                }
                try {
                    overlay.removeView(v);
                } catch (Throwable ignore) {
                    // уже не было — не страшно
                }
            }
        });
    }

    /** Собирает «на лету» рабочий наследник скрытого абстрактного StateCallback. */
    private static Object buildCallback(Context ctx, Class<?> cbClass,
                                         final Runnable onReady, final Runnable onDestroyed) throws Throwable {
        InvocationHandler h = new InvocationHandler() {
            public Object invoke(Object proxy, Method m, Object[] args) {
                String n = m.getName();
                if ("onActivityViewReady".equals(n)) onReady.run();
                else if ("onActivityViewDestroyed".equals(n)) onDestroyed.run();
                return null;
            }
        };
        File dexDir = ctx.getDir("bytebuddy", Context.MODE_PRIVATE);
        Class<?> made = new ByteBuddy()
                .subclass(cbClass)
                .method(ElementMatchers.isAbstract())
                .intercept(InvocationHandlerAdapter.of(h))
                .make()
                .load(cbClass.getClassLoader(), new AndroidClassLoadingStrategy.Wrapping(dexDir))
                .getLoaded();
        Constructor<?> c = made.getDeclaredConstructor();
        c.setAccessible(true);
        return c.newInstance();
    }
}

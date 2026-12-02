package com.carlauncher;

import android.media.audiofx.Visualizer;

/**
 * Спектр общего звукового микса (аудиосессия 0) для анимации плеера.
 * Любая ошибка (нет разрешения, прошивка не даёт) гасится: тогда read() вернёт пустую строку,
 * а страница переключится на запасную анимацию.
 */
final class AudioViz {
    private static final int BANDS = 32;
    private static Visualizer vz;
    private static byte[] fft;
    private static long retryAt;

    private AudioViz() {
    }

    /** 32 числа 0..100 через запятую или "" если спектр недоступен. */
    static synchronized String read() {
        try {
            if (vz == null) {
                if (System.currentTimeMillis() < retryAt) return "";
                Visualizer v = new Visualizer(0);
                try {
                    int[] range = Visualizer.getCaptureSizeRange();
                    int size = Math.max(range[0], Math.min(512, range[1]));
                    v.setCaptureSize(size);
                    v.setEnabled(true);
                } catch (RuntimeException e) {
                    v.release();
                    throw e;
                }
                vz = v;
                fft = new byte[v.getCaptureSize()];
            }
            if (vz.getFft(fft) != Visualizer.SUCCESS) return "";
            int n = fft.length;
            int top = Math.max(8, Math.min(n / 2 - 1, n * 140 / 512));
            StringBuilder sb = new StringBuilder();
            for (int b = 0; b < BANDS; b++) {
                int lo = (int) Math.round(Math.pow(top, (double) b / BANDS));
                int hi = (int) Math.round(Math.pow(top, (double) (b + 1) / BANDS));
                if (lo < 1) lo = 1;
                if (hi < lo) hi = lo;
                if (hi > n / 2 - 1) hi = n / 2 - 1;
                double sum = 0;
                for (int k = lo; k <= hi; k++) {
                    int re = fft[2 * k];
                    int im = fft[2 * k + 1];
                    sum += Math.sqrt(re * re + im * im);
                }
                double level = Math.sqrt(sum / (hi - lo + 1) / 100.0);
                level *= 0.75 + 0.9 * b / (double) BANDS;
                if (level > 1.0) level = 1.0;
                if (b > 0) sb.append(',');
                sb.append((int) (level * 100));
            }
            return sb.toString();
        } catch (Throwable t) {
            drop();
            retryAt = System.currentTimeMillis() + 15000;
            return "";
        }
    }

    /** Сбросить паузу между попытками (например, после выдачи разрешения). */
    static synchronized void reset() {
        retryAt = 0;
    }

    static synchronized void stop() {
        drop();
    }

    private static void drop() {
        Visualizer v = vz;
        vz = null;
        if (v == null) return;
        try {
            v.setEnabled(false);
        } catch (Throwable ignored) {
            // уже закрыт
        }
        try {
            v.release();
        } catch (Throwable ignored) {
            // уже закрыт
        }
    }
}

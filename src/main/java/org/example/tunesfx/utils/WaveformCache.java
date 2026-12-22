package org.example.tunesfx.utils;

import org.example.tunesfx.audio.Sample;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Calcula y guarda los picos (mínimo y máximo por columna) de un sample para
 * dibujar su forma de onda en la Playlist, sin recorrer el audio entero en
 * cada repintado.
 */
public final class WaveformCache {
    /** Resolución horizontal máxima de la forma de onda. */
    public static final int COLUMNS = 1024;

    // Referencias débiles: cuando un sample deja de usarse, su caché se libera.
    private static final Map<Sample, float[]> CACHE = new WeakHashMap<>();

    private WaveformCache() {
    }

    /**
     * Devuelve pares [min, max] normalizados entre -1 y 1 (uno por columna).
     * Un sample vacío o nulo devuelve un array vacío.
     */
    public static float[] peaks(Sample sample) {
        if (sample == null) {
            return new float[0];
        }
        synchronized (CACHE) {
            float[] cached = CACHE.get(sample);
            if (cached != null) {
                return cached;
            }
        }

        short[] data = sample.getData();
        if (data == null || data.length == 0) {
            return new float[0];
        }

        int columns = Math.min(COLUMNS, data.length);
        float[] peaks = new float[columns * 2];
        float maxAbs = 0f;

        for (int c = 0; c < columns; c++) {
            int start = (int) ((long) c * data.length / columns);
            int end = (int) ((long) (c + 1) * data.length / columns);
            if (end <= start) {
                end = Math.min(data.length, start + 1);
            }
            short min = Short.MAX_VALUE;
            short max = Short.MIN_VALUE;
            for (int i = start; i < end; i++) {
                short value = data[i];
                if (value < min) {
                    min = value;
                }
                if (value > max) {
                    max = value;
                }
            }
            if (min == Short.MAX_VALUE) {
                min = 0;
                max = 0;
            }
            float lo = min / 32768f;
            float hi = max / 32768f;
            peaks[c * 2] = lo;
            peaks[c * 2 + 1] = hi;
            maxAbs = Math.max(maxAbs, Math.max(Math.abs(lo), Math.abs(hi)));
        }

        // Normaliza para que cada sample se vea con un tamaño parecido aunque
        // haya sido grabado con poco volumen.
        if (maxAbs > 1e-6f) {
            for (int i = 0; i < peaks.length; i++) {
                peaks[i] /= maxAbs;
            }
        }

        synchronized (CACHE) {
            CACHE.put(sample, peaks);
        }
        return peaks;
    }
}

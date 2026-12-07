package org.example.tunesfx.synth; 

public class AudioDSP {

    // ~1 ms a 44100 Hz: rampa mínima en los extremos para evitar chasquidos.
    private static final int DECLICK_FADE_SAMPLES = 44;

    /**
     * Aplica un fade-in/fade-out muy corto en los extremos del buffer para que
     * el sample no empiece ni termine en un valor distinto de cero (lo que
     * produce un chasquido). Modifica el array recibido.
     */
    public static void applyDeclickFades(short[] data) {
        if (data == null || data.length < 4) return;
        int fade = Math.min(DECLICK_FADE_SAMPLES, data.length / 2);
        if (fade <= 0) return;

        for (int i = 0; i < fade; i++) {
            double factor = (double) i / fade;
            data[i] = (short) (data[i] * factor);
            int end = data.length - 1 - i;
            data[end] = (short) (data[end] * factor);
        }
    }

    /**
     * Aplica Attack, Release y Volumen a un array de audio crudo.
     * @param originalData Los datos originales (short[])
     * @param attackFactor 0.0 a 1.0 (Porcentaje del sample dedicado al ataque)
     * @param releaseFactor 0.0 a 1.0 (Porcentaje del sample dedicado al release)
     * @param volume 0.0 a 1.0
     * @return Un NUEVO array procesado.
     */
    public static short[] applyEnvelope(short[] originalData, double attackFactor, double releaseFactor, double volume, double durationFactor) {
// 1. Calcular la longitud final del array
        int targetLength = (int) (originalData.length * durationFactor);
        // Aseguramos una duración mínima (ej. 10ms o 100 muestras) para evitar fallos
        if (targetLength < 100) targetLength = 100;
        if (targetLength > originalData.length) targetLength = originalData.length;

        short[] processed = new short[targetLength];

        // 2. Definir longitudes en muestras basadas en la LONGITUD OBJETIVO
        int attackSamples = (int) (targetLength * attackFactor);
        int releaseSamples = (int) (targetLength * releaseFactor);

        // Manejar superposición (reutilizando la lógica anterior)
        if (attackSamples + releaseSamples > targetLength) {
            double factor = (double) targetLength / (attackSamples + releaseSamples);
            attackSamples = (int)(attackSamples * factor);
            releaseSamples = (int)(releaseSamples * factor);
        }

        int releaseStartIndex = targetLength - releaseSamples;

        // 3. Aplicar envolvente y truncar
        for (int i = 0; i < targetLength; i++) { // Bucle hasta la longitud objetivo
            double envelope = 1.0;

            // Lógica de Attack (Fade In)
            if (i < attackSamples) {
                envelope = (double) i / attackSamples;
            }
            // Lógica de Release (Fade Out)
            else if (i >= releaseStartIndex) {
                int samplesIntoRelease = i - releaseStartIndex;
                envelope = 1.0 - ((double) samplesIntoRelease / releaseSamples);
            }

            // Aplicar Volumen, Envolvente y Truncamiento
            // Usamos originalData[i] pero solo hasta targetLength
            double val = originalData[i] * volume * envelope;

            // Clamping (asegurar que no nos pasamos del límite de short)
            if (val > Short.MAX_VALUE) val = Short.MAX_VALUE;
            if (val < Short.MIN_VALUE) val = Short.MIN_VALUE;

            processed[i] = (short) val;
        }

        return processed; // Devolvemos el array truncado
    }
}
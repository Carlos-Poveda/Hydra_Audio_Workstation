package org.example.tunesfx.mixer;

import java.util.List;

/**
 * Aplica los efectos, el volumen y el paneo del mixer a buffers de audio. La
 * reproducción procesa cada voz antes de subirla a OpenAL, lo que mantiene el
 * mixer independiente del dispositivo OpenAL y también funciona con el
 * exportador WAV.
 */
public final class MixerEffects {

    private static final int SAMPLE_RATE = 44100;
    private static final int[] COMB_DELAYS = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
    private static final int[] ALLPASS_DELAYS = {556, 441, 341, 225};
    private static final int MAX_TAIL_SECONDS = 2;

    private MixerEffects() {
    }

    /**
     * Procesa un buffer mono para una voz del Channel Rack / Playlist. El
     * volumen/paneo del slot y el canal master se aplican aquí; quien llama
     * solo tiene que usar {@link #combinedPan(double, int)} para la posición
     * de la fuente.
     */
    public static short[] processShort(short[] input, int slotIndex) {
        if (input == null || input.length == 0) {
            return input;
        }

        MixerManager manager = MixerManager.getInstance();
        MixerSlot master = manager.getMasterSlot();
        MixerSlot slot = slotIndex >= 0 ? manager.getSlot(slotIndex) : null;

        boolean slotHasFx = slot != null && !slot.isMaster() && slot.isFxEnabled()
                && !slot.getEffects().isEmpty();
        boolean masterHasFx = master != null && master.isFxEnabled()
                && !master.getEffects().isEmpty();
        double gain = (master != null ? master.getVolume() : 1.0)
                * (slot != null ? slot.getVolume() : 1.0);
        if (!slotHasFx && !masterHasFx && Math.abs(gain - 1.0) < 1e-9) {
            return input;
        }

        float[] buffer = new float[input.length];
        for (int i = 0; i < input.length; i++) {
            buffer[i] = input[i] / 32768.0f;
        }

        if (slotHasFx) {
            buffer = applyMono(buffer, slot.getEffects(), input.length + MAX_TAIL_SECONDS * SAMPLE_RATE);
        }
        if (masterHasFx) {
            buffer = applyMono(buffer, master.getEffects(), input.length + MAX_TAIL_SECONDS * SAMPLE_RATE);
        }

        short[] output = new short[buffer.length];
        for (int i = 0; i < buffer.length; i++) {
            double value = buffer[i] * gain;
            if (value > 1.0) {
                value = 1.0;
            } else if (value < -1.0) {
                value = -1.0;
            }
            output[i] = (short) Math.round(value * 32767.0);
        }
        return output;
    }

    /** Paneo final para una voz: paneo del paso + paneo del slot + paneo del master, limitado. */
    public static double combinedPan(double stepPan, int slotIndex) {
        MixerManager manager = MixerManager.getInstance();
        double pan = stepPan;
        MixerSlot slot = slotIndex >= 0 ? manager.getSlot(slotIndex) : null;
        if (slot != null && !slot.isMaster()) {
            pan += slot.getPan();
        }
        MixerSlot master = manager.getMasterSlot();
        if (master != null) {
            pan += master.getPan();
        }
        return Math.max(-1.0, Math.min(1.0, pan));
    }

    /**
     * Aplica una cadena de efectos a un buffer mono. El buffer devuelto puede
     * ser más largo que la entrada cuando un efecto (reverb o delay) añade una
     * cola.
     */
    public static float[] applyMono(float[] input, List<MixerEffect> effects, int maxLength) {
        float[] buffer = input;
        if (effects == null || effects.isEmpty()) {
            return buffer;
        }
        for (MixerEffect effect : effects) {
            buffer = applyEffect(buffer, effect, maxLength);
        }
        return buffer;
    }

    private static float[] applyEffect(float[] input, MixerEffect effect, int maxLength) {
        if (input == null || input.length == 0 || effect == null) {
            return input;
        }
        String type = effect.getType();
        if (MixerEffect.TYPE_REVERB.equals(type)) {
            return reverb(input, effect.getMix(), effect.getRoomSize(),
                    effect.getDamping(), maxLength);
        }
        if (MixerEffect.TYPE_EQ.equals(type)) {
            return equalizer(input, effect.getLowGain(), effect.getMidGain(), effect.getHighGain());
        }
        if (MixerEffect.TYPE_DELAY.equals(type)) {
            return delay(input, effect.getDelayTime(), effect.getFeedback(),
                    effect.getMix(), maxLength);
        }
        if (MixerEffect.TYPE_DISTORTION.equals(type)) {
            return distortion(input, effect.getDrive(), effect.getTone(), effect.getMix());
        }
        if (MixerEffect.TYPE_COMPRESSOR.equals(type)) {
            return compressor(input, effect.getThreshold(), effect.getRatio(),
                    effect.getAttack(), effect.getRelease());
        }
        if (MixerEffect.TYPE_PITCH.equals(type)) {
            return pitchShift(input, effect.getPitch(), effect.getFine(), effect.getMix());
        }
        if (MixerEffect.TYPE_LIMITER.equals(type)) {
            return limiter(input, effect.getLimiterGain(), effect.getLimiterCeiling(),
                    effect.getLimiterRelease());
        }
        if (MixerEffect.TYPE_CHORUS.equals(type)) {
            return chorus(input, effect.getChorusRate(), effect.getChorusDepth(),
                    effect.getChorusDelay(), effect.getMix(), 0.0);
        }
        return input;
    }

    /**
     * Aplica los efectos, el volumen y el paneo del master a un buffer de
     * mezcla estéreo entrelazado in situ (usado por el exportador WAV).
     */
    public static void applyMasterToStereo(float[] mixBuffer, int totalFrames, MixerSlot master) {
        if (master == null || mixBuffer == null) {
            return;
        }
        if (master.isFxEnabled() && !master.getEffects().isEmpty()) {
            float[] left = new float[totalFrames];
            float[] right = new float[totalFrames];
            for (int frame = 0; frame < totalFrames; frame++) {
                left[frame] = mixBuffer[frame * 2];
                right[frame] = mixBuffer[frame * 2 + 1];
            }
            for (MixerEffect effect : master.getEffects()) {
                if (effect == null) {
                    continue;
                }
                if (MixerEffect.TYPE_CHORUS.equals(effect.getType())) {
                    left = fitLength(chorus(left, effect.getChorusRate(), effect.getChorusDepth(),
                            effect.getChorusDelay(), effect.getMix(), 0.0), totalFrames);
                    right = fitLength(chorus(right, effect.getChorusRate(), effect.getChorusDepth(),
                            effect.getChorusDelay(), effect.getMix(), Math.PI * 0.5), totalFrames);
                } else {
                    left = fitLength(applyEffect(left, effect, totalFrames), totalFrames);
                    right = fitLength(applyEffect(right, effect, totalFrames), totalFrames);
                }
            }
            for (int frame = 0; frame < totalFrames; frame++) {
                mixBuffer[frame * 2] = left[frame];
                mixBuffer[frame * 2 + 1] = right[frame];
            }
        }

        double volume = master.getVolume();
        double pan = master.getPan();
        double leftGain = volume * (pan <= 0 ? 1.0 : 1.0 - pan);
        double rightGain = volume * (pan >= 0 ? 1.0 : 1.0 + pan);
        for (int frame = 0; frame < totalFrames; frame++) {
            mixBuffer[frame * 2] = (float) (mixBuffer[frame * 2] * leftGain);
            mixBuffer[frame * 2 + 1] = (float) (mixBuffer[frame * 2 + 1] * rightGain);
        }
    }

    private static float[] fitLength(float[] buffer, int length) {
        if (buffer.length == length) {
            return buffer;
        }
        float[] fitted = new float[length];
        System.arraycopy(buffer, 0, fitted, 0, Math.min(buffer.length, length));
        return fitted;
    }

    // ------------------------------------------------------------------ EQ

    /**
     * EQ de tres bandas: estante de graves a 200 Hz, banda de campana a 1 kHz
     * y estante de agudos a 4 kHz. Usa coeficientes biquad estándar RBJ.
     */
    private static float[] equalizer(float[] input, double lowDb, double midDb, double highDb) {
        if (Math.abs(lowDb) < 0.01 && Math.abs(midDb) < 0.01 && Math.abs(highDb) < 0.01) {
            return input;
        }
        float[] output = input.clone();
        if (Math.abs(lowDb) >= 0.01) {
            applyLowShelf(output, 200.0, lowDb);
        }
        if (Math.abs(midDb) >= 0.01) {
            applyPeaking(output, 1000.0, 0.9, midDb);
        }
        if (Math.abs(highDb) >= 0.01) {
            applyHighShelf(output, 4000.0, highDb);
        }
        return output;
    }

    private static void applyLowShelf(float[] buffer, double freq, double gainDb) {
        double a = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * freq / SAMPLE_RATE;
        double cos = Math.cos(w0);
        double sin = Math.sin(w0);
        double alpha = sin / 2.0 * Math.sqrt(2.0);
        double sqrtA = Math.sqrt(a);

        double b0 = a * ((a + 1.0) - (a - 1.0) * cos + 2.0 * sqrtA * alpha);
        double b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cos);
        double b2 = a * ((a + 1.0) - (a - 1.0) * cos - 2.0 * sqrtA * alpha);
        double a0 = (a + 1.0) + (a - 1.0) * cos + 2.0 * sqrtA * alpha;
        double a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cos);
        double a2 = (a + 1.0) + (a - 1.0) * cos - 2.0 * sqrtA * alpha;
        applyBiquad(buffer, b0, b1, b2, a0, a1, a2);
    }

    private static void applyHighShelf(float[] buffer, double freq, double gainDb) {
        double a = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * freq / SAMPLE_RATE;
        double cos = Math.cos(w0);
        double sin = Math.sin(w0);
        double alpha = sin / 2.0 * Math.sqrt(2.0);
        double sqrtA = Math.sqrt(a);

        double b0 = a * ((a + 1.0) + (a - 1.0) * cos + 2.0 * sqrtA * alpha);
        double b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cos);
        double b2 = a * ((a + 1.0) + (a - 1.0) * cos - 2.0 * sqrtA * alpha);
        double a0 = (a + 1.0) - (a - 1.0) * cos + 2.0 * sqrtA * alpha;
        double a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cos);
        double a2 = (a + 1.0) - (a - 1.0) * cos - 2.0 * sqrtA * alpha;
        applyBiquad(buffer, b0, b1, b2, a0, a1, a2);
    }

    private static void applyPeaking(float[] buffer, double freq, double q, double gainDb) {
        double a = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * freq / SAMPLE_RATE;
        double cos = Math.cos(w0);
        double sin = Math.sin(w0);
        double alpha = sin / (2.0 * q);

        double b0 = 1.0 + alpha * a;
        double b1 = -2.0 * cos;
        double b2 = 1.0 - alpha * a;
        double a0 = 1.0 + alpha / a;
        double a1 = -2.0 * cos;
        double a2 = 1.0 - alpha / a;
        applyBiquad(buffer, b0, b1, b2, a0, a1, a2);
    }

    private static void applyBiquad(float[] buffer, double b0, double b1, double b2,
                                    double a0, double a1, double a2) {
        double nb0 = b0 / a0;
        double nb1 = b1 / a0;
        double nb2 = b2 / a0;
        double na1 = a1 / a0;
        double na2 = a2 / a0;
        double z1 = 0.0;
        double z2 = 0.0;
        for (int i = 0; i < buffer.length; i++) {
            double x = buffer[i];
            double y = nb0 * x + z1;
            z1 = nb1 * x - na1 * y + z2;
            z2 = nb2 * x - na2 * y;
            buffer[i] = (float) y;
        }
    }

    // --------------------------------------------------------------- Delay

    private static float[] delay(float[] input, double delayTime, double feedback,
                                 double mix, int maxLength) {
        double mixClamped = clamp01(mix);
        if (input == null || input.length == 0 || mixClamped <= 0.0001) {
            return input;
        }
        double time = Math.max(MixerEffect.MIN_DELAY_TIME,
                Math.min(MixerEffect.MAX_DELAY_TIME, delayTime));
        double fb = Math.max(0.0, Math.min(MixerEffect.MAX_FEEDBACK, feedback));
        int delaySamples = Math.max(1, (int) Math.round(time * SAMPLE_RATE));

        int cap = Math.max(maxLength, input.length);
        int maxTail = Math.max(0, cap - input.length);
        int wantedTail = (int) Math.min(Integer.MAX_VALUE,
                Math.round(delaySamples * (1.0 + 3.0 * fb)));
        int outLength = input.length + Math.min(maxTail, wantedTail);
        if (outLength <= 0) {
            return input;
        }

        float[] line = new float[delaySamples];
        float[] output = new float[outLength];
        int writeIndex = 0;
        float wet = (float) mixClamped;
        float dry = 1.0f - wet;

        for (int i = 0; i < outLength; i++) {
            float drySample = i < input.length ? input[i] : 0.0f;
            float delayed = line[writeIndex];
            line[writeIndex] = (float) (drySample + delayed * fb);
            writeIndex = (writeIndex + 1) % delaySamples;
            output[i] = drySample * dry + delayed * wet;
        }
        return output;
    }

    // ---------------------------------------------------------- Distorsión

    private static float[] distortion(float[] input, double drive, double tone, double mix) {
        double mixClamped = clamp01(mix);
        if (input == null || input.length == 0 || mixClamped <= 0.0001) {
            return input;
        }
        double driveClamped = clamp01(drive);
        double toneClamped = clamp01(tone);
        float gain = (float) (1.0 + driveClamped * 24.0);
        double cutoff = 500.0 + toneClamped * 7500.0;
        float filterCoef = (float) Math.exp(-2.0 * Math.PI * cutoff / SAMPLE_RATE);
        float filterState = 0.0f;
        float wet = (float) mixClamped;
        float dry = 1.0f - wet;
        float[] output = new float[input.length];

        for (int i = 0; i < input.length; i++) {
            float x = input[i];
            float shaped = (float) Math.tanh(x * gain);
            filterState = (1.0f - filterCoef) * shaped + filterCoef * filterState;
            output[i] = x * dry + filterState * wet;
        }
        return output;
    }

    // ---------------------------------------------------------- Compresor

    private static float[] compressor(float[] input, double thresholdDb, double ratio,
                                      double attackMs, double releaseMs) {
        if (input == null || input.length == 0) {
            return input;
        }
        double thresholdLin = Math.pow(10.0, thresholdDb / 20.0);
        double ratioClamped = Math.max(1.0, ratio);
        double attackSeconds = Math.max(0.0001, attackMs / 1000.0);
        double releaseSeconds = Math.max(0.001, releaseMs / 1000.0);
        double attackCoef = Math.exp(-1.0 / (attackSeconds * SAMPLE_RATE));
        double releaseCoef = Math.exp(-1.0 / (releaseSeconds * SAMPLE_RATE));
        double envelope = 0.0;
        float[] output = new float[input.length];

        for (int i = 0; i < input.length; i++) {
            float x = input[i];
            double level = Math.abs(x);
            if (level > envelope) {
                envelope = attackCoef * envelope + (1.0 - attackCoef) * level;
            } else {
                envelope = releaseCoef * envelope + (1.0 - releaseCoef) * level;
            }

            double gain = 1.0;
            if (envelope > thresholdLin && thresholdLin > 0.0) {
                double overDb = 20.0 * Math.log10(envelope / thresholdLin);
                double gainDb = -overDb * (1.0 - 1.0 / ratioClamped);
                gain = Math.pow(10.0, gainDb / 20.0);
            }
            output[i] = (float) (x * gain);
        }
        return output;
    }

    // -------------------------------------------------------------- Reverb

    /**
     * Reverb mono sencilla estilo Freeverb: 8 filtros comb con amortiguación
     * seguidos de 4 filtros all-pass. Es intencionalmente ligera en
     * asignaciones de memoria y sin estado entre llamadas, para que cada voz
     * tenga una cola limpia y predecible.
     */
    private static float[] reverb(float[] input, double mix, double roomSize,
                                  double damping, int maxLength) {
        double mixClamped = clamp01(mix);
        if (input == null || input.length == 0 || mixClamped <= 0.0001) {
            return input;
        }
        double room = clamp01(roomSize);
        double damp = clamp01(damping) * 0.85;
        double feedback = 0.70 + room * 0.28;

        int tailFrames = (int) (SAMPLE_RATE * (0.15 + room * 1.35));
        int cap = Math.max(maxLength, input.length);
        int outLength = Math.min(cap, input.length + tailFrames);
        if (outLength <= 0) {
            return input;
        }

        float[][] combBuffers = new float[COMB_DELAYS.length][];
        int[] combIndices = new int[COMB_DELAYS.length];
        float[] combFilters = new float[COMB_DELAYS.length];
        for (int c = 0; c < COMB_DELAYS.length; c++) {
            combBuffers[c] = new float[COMB_DELAYS[c]];
        }

        float[][] allpassBuffers = new float[ALLPASS_DELAYS.length][];
        int[] allpassIndices = new int[ALLPASS_DELAYS.length];
        for (int a = 0; a < ALLPASS_DELAYS.length; a++) {
            allpassBuffers[a] = new float[ALLPASS_DELAYS[a]];
        }

        float[] output = new float[outLength];
        double dryGain = 1.0 - mixClamped * 0.45;
        double wetGain = mixClamped * 0.90;

        for (int i = 0; i < outLength; i++) {
            float dry = i < input.length ? input[i] : 0.0f;
            double wetSum = 0.0;

            for (int c = 0; c < combBuffers.length; c++) {
                float[] comb = combBuffers[c];
                int index = combIndices[c];
                float delayed = comb[index];
                combFilters[c] = (float) (delayed * (1.0 - damp) + combFilters[c] * damp);
                comb[index] = (float) (dry + combFilters[c] * feedback);
                combIndices[c] = (index + 1) % comb.length;
                wetSum += delayed;
            }
            wetSum /= combBuffers.length;

            double allpassOutput = wetSum;
            for (int a = 0; a < allpassBuffers.length; a++) {
                float[] allpass = allpassBuffers[a];
                int index = allpassIndices[a];
                float delayed = allpass[index];
                float in = (float) allpassOutput;
                allpass[index] = in + delayed * 0.5f;
                allpassIndices[a] = (index + 1) % allpass.length;
                allpassOutput = delayed - in;
            }

            output[i] = (float) (dry * dryGain + allpassOutput * wetGain);
        }
        return output;
    }

    // --------------------------------------------------------------- Pitch

    private static final int PITCH_GRAIN = 1024;
    private static final int PITCH_SEARCH_STEP = 4;
    private static final int PITCH_CORR_COARSE = 128;
    private static final int PITCH_CORR_FINE = 256;

    /**
     * Desplazador de tono granular: dos granos Hann solapados de 2 *
     * PITCH_GRAIN muestras con un salto de PITCH_GRAIN. Cada grano lee la
     * entrada a 2^(semitones/12) mientras los granos se reinician en cada
     * salto, de modo que la salida conserva la duración original. Cada grano
     * nuevo se alinea en fase con la continuación del grano anterior mediante
     * una pequeña búsqueda estilo WSOLA alrededor de su inicio nominal, lo que
     * evita la desafinación y el filtrado en peine de un desplazador
     * overlap-add simple.
     */
    private static float[] pitchShift(float[] input, double semitones, double cents, double mix) {
        if (input == null || input.length == 0) {
            return input;
        }
        double mixClamped = clamp01(mix);
        if (mixClamped <= 0.0001) {
            return input;
        }
        double totalSemitones = Math.max(MixerEffect.MIN_PITCH,
                Math.min(MixerEffect.MAX_PITCH, semitones))
                + Math.max(MixerEffect.MIN_FINE,
                Math.min(MixerEffect.MAX_FINE, cents)) / 100.0;
        if (Math.abs(totalSemitones) < 0.0001) {
            return input;
        }
        double rate = Math.pow(2.0, totalSemitones / 12.0);
        int hop = PITCH_GRAIN;
        double shift = hop * (rate - 1.0);
        float wet = (float) mixClamped;
        float dry = 1.0f - wet;
        float[] output = new float[input.length];

        int length = input.length;
        int firstLength = Math.min(hop, length);
        for (int local = 0; local < firstLength; local++) {
            float shifted = sampleLinear(input, local * rate);
            output[local] = mixClamped >= 0.9999
                    ? shifted : input[local] * dry + shifted * wet;
        }

        double previousStart = 0.0;
        for (int grain = 1; grain * (long) hop < length; grain++) {
            double nominalStart = grain * (double) hop - shift;
            int lag = findAlignmentLag(input, previousStart + hop * rate,
                    nominalStart, rate);
            double currentStart = nominalStart + lag;
            int base = grain * hop;
            int segmentLength = Math.min(hop, length - base);
            for (int local = 0; local < segmentLength; local++) {
                double window = 0.5 * (1.0 - Math.cos(Math.PI * local / hop));
                float current = sampleLinear(input, currentStart + local * rate);
                float previous = sampleLinear(input,
                        previousStart + (local + hop) * rate);
                float shifted = (float) (window * current + (1.0 - window) * previous);
                int index = base + local;
                output[index] = mixClamped >= 0.9999
                        ? shifted : input[index] * dry + shifted * wet;
            }
            previousStart = currentStart;
        }
        return output;
    }

    /**
     * Busca el desfase cerca del inicio nominal del grano cuya forma de onda
     * coincide mejor con la continuación del grano anterior. Las señales
     * periódicas tienen varias coincidencias equivalentes; preferir el desfase
     * más pequeño mantiene los inicios de grano cerca de sus posiciones
     * nominales y, por tanto, conserva la duración total.
     */
    private static int findAlignmentLag(float[] input, double previousContinuation,
                                        double nominalStart, double rate) {
        double bestScore = -2.0;
        int bestLag = 0;
        for (int distance = 0; distance <= PITCH_GRAIN; distance += PITCH_SEARCH_STEP) {
            int[] candidates = distance == 0
                    ? new int[]{0} : new int[]{distance, -distance};
            for (int lag : candidates) {
                double score = alignmentScore(input, previousContinuation,
                        nominalStart + lag, rate, PITCH_CORR_COARSE);
                if (score > bestScore + 0.01
                        || (score > bestScore && Math.abs(lag) < Math.abs(bestLag))) {
                    bestScore = score;
                    bestLag = lag;
                }
            }
        }
        int from = Math.max(-PITCH_GRAIN, bestLag - PITCH_SEARCH_STEP + 1);
        int to = Math.min(PITCH_GRAIN, bestLag + PITCH_SEARCH_STEP - 1);
        double fineBest = -2.0;
        int fineLag = bestLag;
        for (int lag = from; lag <= to; lag++) {
            double score = alignmentScore(input, previousContinuation,
                    nominalStart + lag, rate, PITCH_CORR_FINE);
            if (score > fineBest + 0.002
                    || (score > fineBest - 0.002 && Math.abs(lag) < Math.abs(fineLag))) {
                fineBest = score;
                fineLag = lag;
            }
        }
        return fineLag;
    }

    private static double alignmentScore(float[] input, double previousBase,
                                         double candidateBase, double rate, int length) {
        double dot = 0.0;
        double previousEnergy = 0.0;
        double candidateEnergy = 0.0;
        for (int i = 0; i < length; i++) {
            float previous = sampleLinear(input, previousBase + i * rate);
            float candidate = sampleLinear(input, candidateBase + i * rate);
            dot += previous * candidate;
            previousEnergy += previous * previous;
            candidateEnergy += candidate * candidate;
        }
        double denominator = Math.sqrt(previousEnergy * candidateEnergy);
        return denominator > 1e-12 ? dot / denominator : 0.0;
    }

    private static float sampleLinear(float[] input, double position) {
        if (position < 0.0) {
            return 0.0f;
        }
        int index = (int) position;
        if (index >= input.length) {
            return 0.0f;
        }
        if (index == input.length - 1) {
            return input[index];
        }
        double fraction = position - index;
        return (float) (input[index] + (input[index + 1] - input[index]) * fraction);
    }

    // -------------------------------------------------------------- Limitador

    private static final int LIMITER_LOOKAHEAD = 220; // ~5 ms a 44,1 kHz

    /**
     * Limitador brickwall con anticipación (lookahead). La entrada se amplifica
     * con la etapa de ganancia, se retrasa la ventana de anticipación y se
     * atenúa con una envolvente de ganancia suave para que ningún pico supere
     * el techo (ceiling). El ataque se rampa durante la ventana de anticipación
     * y la recuperación sigue un release exponencial.
     */
    private static float[] limiter(float[] input, double inputGainDb, double ceilingDb,
                                   double releaseMs) {
        if (input == null || input.length == 0) {
            return input;
        }
        double gainDb = Math.max(MixerEffect.MIN_LIMITER_GAIN,
                Math.min(MixerEffect.MAX_LIMITER_GAIN, inputGainDb));
        double ceiling = Math.max(MixerEffect.MIN_LIMITER_CEILING,
                Math.min(MixerEffect.MAX_LIMITER_CEILING, ceilingDb));
        double release = Math.max(MixerEffect.MIN_LIMITER_RELEASE,
                Math.min(MixerEffect.MAX_LIMITER_RELEASE, releaseMs));
        double inputGain = Math.pow(10.0, gainDb / 20.0);
        double ceilingLin = Math.pow(10.0, ceiling / 20.0);
        int length = input.length;

        double[] required = new double[length];
        for (int i = 0; i < length; i++) {
            double peak = Math.abs(input[i]) * inputGain;
            required[i] = peak > ceilingLin ? ceilingLin / peak : 1.0;
        }

        // target[i] es la ganancia mínima requerida en [i, i + lookahead].
        double[] target = new double[length];
        int lookahead = LIMITER_LOOKAHEAD;
        int window = lookahead + 1;
        int[] deque = new int[window];
        int head = 0;
        int size = 0;
        int initialEnd = Math.min(length - 1, lookahead);
        for (int index = 0; index <= initialEnd; index++) {
            while (size > 0) {
                int last = deque[(head + size - 1) % window];
                if (required[last] <= required[index]) {
                    break;
                }
                size--;
            }
            deque[(head + size) % window] = index;
            size++;
        }
        for (int i = 0; i < length; i++) {
            while (size > 0 && deque[head] < i) {
                head = (head + 1) % window;
                size--;
            }
            target[i] = required[deque[head]];
            while (size > 0 && deque[head] <= i) {
                head = (head + 1) % window;
                size--;
            }
            int next = i + lookahead + 1;
            if (next < length) {
                while (size > 0) {
                    int last = deque[(head + size - 1) % window];
                    if (required[last] <= required[next]) {
                        break;
                    }
                    size--;
                }
                deque[(head + size) % window] = next;
                size++;
            }
        }

        double releaseCoef = Math.exp(-1.0 / ((release / 1000.0) * SAMPLE_RATE));
        float[] output = new float[length];
        double running = 0.0;
        double gain = 1.0;
        for (int i = 0; i < length; i++) {
            running += target[i];
            if (i >= lookahead) {
                running -= target[i - lookahead];
            }
            double smoothed = running / Math.min(i + 1, lookahead);
            if (smoothed < gain) {
                gain = smoothed;
            } else {
                gain = releaseCoef * gain + (1.0 - releaseCoef) * smoothed;
            }
            double value = input[i] * inputGain * gain;
            if (value > ceilingLin) {
                value = ceilingLin;
            } else if (value < -ceilingLin) {
                value = -ceilingLin;
            }
            output[i] = (float) value;
        }
        return output;
    }

    // --------------------------------------------------------------- Chorus

    /**
     * Chorus de dos voces con un LFO senoidal que modula una línea de retardo
     * fraccional. La segunda voz está 90 grados desfasada respecto a la
     * primera. El procesado estéreo del master añade un desfase extra al canal
     * derecho para dar anchura, mientras que los slots mono se mantienen
     * centrados.
     */
    private static float[] chorus(float[] input, double rateHz, double depthMs,
                                  double delayMs, double mix, double phaseOffset) {
        if (input == null || input.length == 0) {
            return input;
        }
        double mixClamped = clamp01(mix);
        if (mixClamped <= 0.0001) {
            return input;
        }
        double rate = Math.max(MixerEffect.MIN_CHORUS_RATE,
                Math.min(MixerEffect.MAX_CHORUS_RATE, rateHz));
        double depth = Math.max(MixerEffect.MIN_CHORUS_DEPTH,
                Math.min(MixerEffect.MAX_CHORUS_DEPTH, depthMs));
        double baseDelay = Math.max(MixerEffect.MIN_CHORUS_DELAY,
                Math.min(MixerEffect.MAX_CHORUS_DELAY, delayMs));
        double maxDelaySamples = (baseDelay + depth) * SAMPLE_RATE / 1000.0;
        int bufferLength = Math.max(2, (int) Math.ceil(maxDelaySamples) + 2);
        float[] delayLine = new float[bufferLength];
        float[] output = new float[input.length];
        float wetGain = (float) mixClamped;
        float dryGain = 1.0f - wetGain;
        double angleStep = 2.0 * Math.PI * rate / SAMPLE_RATE;
        int writeIndex = 0;

        for (int i = 0; i < input.length; i++) {
            delayLine[writeIndex] = input[i];
            double angle = angleStep * i + phaseOffset;
            double lfo1 = Math.sin(angle);
            double lfo2 = Math.sin(angle + Math.PI * 0.5);
            double delay1 = (baseDelay + depth * lfo1) * SAMPLE_RATE / 1000.0;
            double delay2 = (baseDelay + depth * lfo2) * SAMPLE_RATE / 1000.0;
            float tap1 = readDelay(delayLine, writeIndex, delay1);
            float tap2 = readDelay(delayLine, writeIndex, delay2);
            float wet = (tap1 + tap2) * 0.5f;
            output[i] = input[i] * dryGain + wet * wetGain;
            writeIndex++;
            if (writeIndex >= bufferLength) {
                writeIndex = 0;
            }
        }
        return output;
    }

    private static float readDelay(float[] delayLine, int writeIndex, double delaySamples) {
        int length = delayLine.length;
        double readPosition = writeIndex - delaySamples;
        if (readPosition < 0.0) {
            readPosition += length;
        }
        int index = (int) readPosition;
        if (index >= length) {
            index %= length;
        }
        double fraction = readPosition - Math.floor(readPosition);
        int next = (index + 1) % length;
        return (float) (delayLine[index] + (delayLine[next] - delayLine[index]) * fraction);
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }
}

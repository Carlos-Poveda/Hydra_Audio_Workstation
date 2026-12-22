package org.example.tunesfx.audio;

import org.example.tunesfx.mixer.MixerEffects;
import org.example.tunesfx.synth.Sintetizador;
import org.example.tunesfx.synth.AudioDSP;
import org.lwjgl.openal.AL10;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.lwjgl.openal.AL10.*;

public class SamplePlayer {

    /**
     * Reproduce un Sample (one-shot) en un nuevo hilo.
     * Reutiliza el contexto de OpenAL que 'Audio.java' ya inicializó.
     * @param sample El sample a reproducir.
     */

    private static final Map<Sample, List<Integer>> activeSources = new ConcurrentHashMap<>();
    private static final Map<Integer, Object> sourceOwners = new ConcurrentHashMap<>();
    private static final Map<Integer, AtomicBoolean> stopRequests = new ConcurrentHashMap<>();
    private static final Map<Object, AtomicLong> ownerEpochs = new ConcurrentHashMap<>();

    // Fade de salida muy corto para evitar chasquidos al cortar una voz.
    // Se hace con nanoTime para que no dependa de la resolución de Thread.sleep.
    private static final long DECLICK_DURATION_NS = 5_000_000L; // 5 ms
    private static final int DECLICK_UPDATES = 10;

    public static void playStep(Sample sample, StepData stepData, double stepDurationMillis) {
        playStep(sample, stepData, stepDurationMillis, null);
    }

    /**
     * Reproduce un step etiquetado con un origen. Permite detener únicamente
     * las voces de ese origen (por ejemplo, al reiniciar el bucle del Channel Rack).
     */
    public static void playStep(Sample sample, StepData stepData, double stepDurationMillis, Object owner) {
        playStep(sample, stepData, stepDurationMillis, owner, -1);
    }

    /**
     * Reproduce un step pasando por el mixer. {@code mixerSlot} es el índice
     * interno del slot (1..99) o -1 si la fila no está enviada al mixer; el
     * master (slot 0) se aplica siempre.
     */
    public static void playStep(Sample sample, StepData stepData, double stepDurationMillis,
                                Object owner, int mixerSlot) {
        if (sample == null || sample.getLength() == 0) return;
        long epoch = epochOf(owner);

        new Thread(() -> {
            // --- LÓGICA DE DELAY ---
            if (stepData.getDelay() > 0) {
                try {
                    // Calculamos el tiempo de espera: % del paso * duración del paso
                    long delayMillis = (long) (stepData.getDelay() * stepDurationMillis);

                    // Limitamos para evitar errores si el delay es extremo
                    if (delayMillis > 0) {
                        Thread.sleep(delayMillis);
                    }
                } catch (InterruptedException e) {
                    return; // Si el hilo se interrumpe, salimos
                }
                // El bucle se reinició mientras este sonido esperaba: no debe sonar.
                if (epoch != epochOf(owner)) return;
            }

            // Generar buffer y procesar DSP
            int buffer = alGenBuffers();
            boolean needsEnvelope = stepData.getAttack() > 0
                    || stepData.getRelease() > 0
                    || stepData.getVolume() < 1.0
                    || stepData.getDurationFactor() < 1.0;
            short[] audioData = needsEnvelope
                    ? AudioDSP.applyEnvelope(sample.getData(), stepData.getAttack(),
                            stepData.getRelease(), stepData.getVolume(), stepData.getDurationFactor())
                    : sample.getData().clone();
            // Evita chasquidos si el sample empieza o acaba en un valor no nulo.
            AudioDSP.applyDeclickFades(audioData);

            // Mixer: efectos del slot, efectos master, volumen y paneo.
            audioData = MixerEffects.processShort(audioData, mixerSlot);
            float pan = (float) MixerEffects.combinedPan(stepData.getPan(), mixerSlot);

            AL10.alBufferData(buffer, AL_FORMAT_MONO16, audioData, Sintetizador.AudioInfo.SAMPLE_RATE);

            int source = alGenSources();

            // --- REGISTRO DE LA FUENTE ---
            AtomicBoolean stopRequested = new AtomicBoolean(false);
            stopRequests.put(source, stopRequested);
            activeSources.computeIfAbsent(sample, k -> new CopyOnWriteArrayList<>()).add(source);
            if (owner != null) {
                sourceOwners.put(source, owner);
            }

            alSource3f(source, AL_POSITION, pan, 0f, 0f);
            alSourcef(source, AL_PITCH, stepData.getPitchMultiplier());
            alSourcei(source, AL_BUFFER, buffer);

            // Si el origen se limpió mientras preparábamos la fuente, se descarta.
            if (epoch == epochOf(owner)) {
                alSourcePlay(source);
                // Cubre el caso de que la limpieza ocurra justo antes del play:
                // se atenúa en vez de cortar en seco.
                if (epoch != epochOf(owner)) {
                    fadeOutAndStop(source);
                }
            }

            // Bucle de espera
            while (alGetSourcei(source, AL_SOURCE_STATE) == AL_PLAYING) {
                if (stopRequested.get()) {
                    fadeOutAndStop(source);
                    break;
                }
                try { Thread.sleep(1); } catch (InterruptedException ignored) {
                    fadeOutAndStop(source);
                    break;
                }
            }

            // --- LIMPIEZA ---
            List<Integer> sources = activeSources.get(sample);
            if (sources != null) {
                sources.remove(Integer.valueOf(source));
            }
            sourceOwners.remove(source);
            stopRequests.remove(source);
            alDeleteSources(source);
            alDeleteBuffers(buffer);

        }).start();
    }

    private static void fadeOutAndStop(int source) {
        float startGain = 1.0f;
        try {
            startGain = alGetSourcef(source, AL_GAIN);
        } catch (RuntimeException ignored) {
            // Si la fuente ya no es válida, no hay nada que atenuar.
        }

        long start = System.nanoTime();
        for (int i = DECLICK_UPDATES - 1; i >= 0; i--) {
            if (!alIsSource(source)
                    || alGetSourcei(source, AL_SOURCE_STATE) != AL_PLAYING) {
                return;
            }
            alSourcef(source, AL_GAIN, startGain * i / DECLICK_UPDATES);

            long target = start + DECLICK_DURATION_NS * (DECLICK_UPDATES - i) / DECLICK_UPDATES;
            while (System.nanoTime() < target) {
                Thread.onSpinWait();
            }
        }

        if (alIsSource(source)) {
            alSourceStop(source);
        }
    }

    private static long epochOf(Object owner) {
        if (owner == null) return 0L;
        return ownerEpochs.computeIfAbsent(owner, k -> new AtomicLong()).get();
    }

    private static void nextEpoch(Object owner) {
        if (owner == null) return;
        ownerEpochs.computeIfAbsent(owner, k -> new AtomicLong()).incrementAndGet();
    }

    /**
     * Detiene todas las voces lanzadas por un origen concreto y cancela las
     * que estuvieran esperando su delay.
     */
    public static void stopAll(Object owner) {
        if (owner == null) return;
        nextEpoch(owner);
        for (Map.Entry<Integer, Object> entry : sourceOwners.entrySet()) {
            if (entry.getValue() == owner) {
                requestStop(entry.getKey());
            }
        }
    }

    public static void stopSample(Sample sample) {
        if (sample == null) return;

        List<Integer> sources = activeSources.get(sample);
        if (sources != null) {
            for (Integer sourceId : sources) {
                requestStop(sourceId);
            }
        }
    }

    private static void requestStop(int sourceId) {
        AtomicBoolean request = stopRequests.get(sourceId);
        if (request != null) {
            request.set(true);
        }
    }

    private static void catchInternalException() {
        int err = alGetError();
        if (err != AL_NO_ERROR) {
            System.err.println("Error de OpenAL en SamplePlayer: " + err);
        }
    }
}
package org.example.tunesfx.utils;

import org.example.tunesfx.controller.ChannelRackController;
import org.example.tunesfx.controller.ChannelRackRowController;
import org.example.tunesfx.audio.PianoRollNote;
import org.example.tunesfx.audio.PlaylistItem;
import org.example.tunesfx.audio.Sample;
import org.example.tunesfx.audio.StepData;
import org.example.tunesfx.mixer.MixerEffects;
import org.example.tunesfx.mixer.MixerManager;
import org.example.tunesfx.mixer.MixerSlot;

import javax.sound.sampled.*;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AudioExporter {

    private static final float SAMPLE_RATE = 44100.0f;
    private static final int CHANNELS = 2;

    /**
     * Una voz es un step activo ya situado en el tiempo absoluto de la canción.
     * Se calcula primero cuándo debe terminar (fin de su bloque o corte por
     * "Cut itself") y después se mezcla, para que los bloques solapados de una
     * misma pista no se sumen unos encima de otros.
     */
    private static final class Voice {
        final float[] source;
        final StepData stepData;
        final int startFrame;
        final int nominalFrame;
        final int mixerSlot;
        int endFrame;

        Voice(float[] source, StepData stepData, int startFrame, int nominalFrame,
              int endFrame, int mixerSlot) {
            this.source = source;
            this.stepData = stepData;
            this.startFrame = startFrame;
            this.nominalFrame = nominalFrame;
            this.endFrame = endFrame;
            this.mixerSlot = mixerSlot;
        }
    }

    public static void exportSong(File outputFile, List<PlaylistItem> playlist, double bpm, ChannelRackController rackController) throws Exception {

        // --- CALIBRACIÓN DE TIEMPO ---
        // 1. Duración de un solo tiempo (una negra)
        double secondsPerBeat = 60.0 / bpm;

        // 2. Duración de un compás (4 tiempos o negras)
        double secondsPerBar = secondsPerBeat * 4.0;

        // 3. Duración de un paso (Step) del Channel Rack (1 paso = 0.25 beats)
        double secondsPerStep = secondsPerBeat / 4.0;

        // --- CÁLCULO DE DURACIÓN TOTAL ---
        double maxEndTime = 0;
        for (PlaylistItem item : playlist) {
            double itemStart = (item.getStartBeat() - 1) * secondsPerBeat;
            double itemEnd = itemStart + item.getDurationBars() * secondsPerBar;
            if (itemEnd > maxEndTime) maxEndTime = itemEnd;
        }
        // Añadimos un margen de 2 compases (para que las colas de sonido no se corten abruptamente)
        double totalSeconds = maxEndTime + (2 * secondsPerBar);
        int totalFrames = (int) (totalSeconds * SAMPLE_RATE);
        float[] mixBuffer = new float[totalFrames * CHANNELS];

        // --- RECOLECTAR VOCES POR PISTA ---
        // Agrupamos por fila para poder aplicar el "Cut itself" entre bloques
        // distintos de la misma pista (y no solo dentro de un bloque).
        Map<ChannelRackRowController, List<Voice>> voicesByRow = new HashMap<>();

        for (PlaylistItem item : playlist) {
            ChannelRackRowController row = rackController.findRowController(item.getPatternName());
            if (row == null || row.getSample() == null) continue;

            int mixerSlot = row.getMixerSlot();
            float[] sourceAudio = convertSampleToFloat(row.getSample());
            if (sourceAudio == null) continue;

            double blockStartTime = (item.getStartBeat() - 1) * secondsPerBeat;
            double blockEndTime = blockStartTime + (item.getDurationBars() * secondsPerBar);

            int blockEndFrame = Math.min((int) (blockEndTime * SAMPLE_RATE), totalFrames);
            if (blockEndFrame <= 0) continue;

            List<Voice> rowVoices = voicesByRow.computeIfAbsent(row, r -> new ArrayList<>());

            int stepsInRow = row.getStepCount();
            if (row.hasPianoRoll()) {
                for (PianoRollNote note : row.getPianoRollNotes()) {
                    int step = note.getStartStep();
                    if (step < 0 || step >= stepsInRow) continue;

                    double nominalTime = blockStartTime + (step * secondsPerStep);
                    if (nominalTime >= blockEndTime) continue;

                    int nominalFrame = (int) (nominalTime * SAMPLE_RATE);
                    if (nominalFrame >= totalFrames) continue;

                    StepData noteData = row.buildPianoRollStepData(
                            note, secondsPerStep * 1000.0);
                    rowVoices.add(new Voice(sourceAudio, noteData, nominalFrame,
                            nominalFrame, blockEndFrame, mixerSlot));
                }
            } else {
                for (int i = 0; i < stepsInRow; i++) {
                    StepData stepData = row.getCombinedStepData(i);
                    if (stepData == null || !stepData.isActive()) continue;

                    double nominalTime = blockStartTime + (i * secondsPerStep);
                    if (nominalTime >= blockEndTime) continue;

                    double startTime = nominalTime + (stepData.getDelay() * secondsPerStep);

                    int nominalFrame = (int) (nominalTime * SAMPLE_RATE);
                    int startFrame = (int) (startTime * SAMPLE_RATE);
                    if (startFrame >= totalFrames) continue;

                    rowVoices.add(new Voice(sourceAudio, stepData, startFrame,
                            nominalFrame, blockEndFrame, mixerSlot));
                }
            }
        }

        // --- CALCULAR FIN DE CADA VOZ (CUT ITSELF) ---
        for (Map.Entry<ChannelRackRowController, List<Voice>> entry : voicesByRow.entrySet()) {
            ChannelRackRowController row = entry.getKey();
            List<Voice> voices = entry.getValue();

            if (row.isMono()) {
                // En una fila mono, cada step nuevo corta todas las voces
                // anteriores de esa fila, aunque vengan de otro bloque.
                voices.sort((a, b) -> Integer.compare(a.nominalFrame, b.nominalFrame));

                List<Voice> active = new ArrayList<>();
                int currentGroupFrame = Integer.MIN_VALUE;
                for (Voice voice : voices) {
                    // Notes that start at the same time form a chord: they
                    // must not cut each other, only the previous chord/step.
                    if (voice.nominalFrame != currentGroupFrame) {
                        int cutFrame = voice.nominalFrame;
                        for (Voice previous : active) {
                            if (previous.endFrame > cutFrame) {
                                previous.endFrame = cutFrame;
                            }
                        }
                        active.clear();
                        currentGroupFrame = voice.nominalFrame;
                    }
                    active.add(voice);
                }
            }

            for (Voice voice : voices) {
                renderVoice(mixBuffer, voice, totalFrames);
            }
        }

        // Master channel: effects, volume and pan for the whole project.
        MixerEffects.applyMasterToStereo(mixBuffer, totalFrames,
                MixerManager.getInstance().getMasterSlot());

        saveToFile(outputFile, mixBuffer, totalFrames);
    }

    private static void renderVoice(float[] mixBuffer, Voice voice, int totalFrames) {
        int startFrame = Math.max(0, voice.startFrame);
        int endFrame = Math.min(voice.endFrame, totalFrames);
        if (endFrame <= startFrame) return;

        StepData stepData = voice.stepData;
        float[] source = voice.source;

        // 1. Parámetros del step
        float speed = (float) Math.pow(2, stepData.getSemitoneOffset() / 12.0);
        MixerSlot mixerChannel = voice.mixerSlot >= 0
                ? MixerManager.getInstance().getSlot(voice.mixerSlot) : null;
        float stepVolume = (float) stepData.getVolume();
        double attack = stepData.getAttack();
        double release = stepData.getRelease();
        double durationFactor = stepData.getDurationFactor();

        // 3. Duración y envolvente
        int totalSourceSamples = source.length;
        int targetSamples = (int) (totalSourceSamples * durationFactor);
        int attackSamples = (int) (targetSamples * attack);
        int releaseSamples = (int) (targetSamples * release);

        // 4. Fade muy corto al final para evitar chasquidos al cortar la voz
        int fadeFrames = Math.min((int) (0.005 * SAMPLE_RATE), endFrame - startFrame);
        if (fadeFrames < 1) fadeFrames = 1;

        // Fade-in mínimo en el arranque (como SamplePlayer.applyDeclickFades)
        int fadeInFrames = Math.min((int) (0.001 * SAMPLE_RATE), endFrame - startFrame);

        // La voz se renderiza primero en mono; después se aplican los efectos
        // del slot y se coloca en el estéreo con su volumen y paneo.
        float[] voiceBuffer = new float[endFrame - startFrame];
        double readIndex = 0;

        for (int frame = startFrame; frame < endFrame; frame++) {
            if (readIndex >= targetSamples) break;

            int indexInt = (int) readIndex;
            if (indexInt + 1 >= source.length) break;

            double frac = readIndex - indexInt;

            // Leer el audio original con interpolación (Pitch)
            float s1 = source[indexInt];
            float s2 = source[indexInt + 1];
            float rawSample = (float) (s1 + (s2 - s1) * frac);

            // Envolvente Attack / Release
            float envelope = 1.0f;
            if (readIndex < attackSamples && attackSamples > 0) {
                envelope = (float) (readIndex / attackSamples);
            } else if (readIndex > targetSamples - releaseSamples && releaseSamples > 0) {
                envelope = (float) ((targetSamples - readIndex) / releaseSamples);
            }

            // Fade-in inicial
            float fadeInGain = 1.0f;
            int frameOffset = frame - startFrame;
            if (fadeInFrames > 0 && frameOffset < fadeInFrames) {
                fadeInGain = (float) frameOffset / fadeInFrames;
            }

            // Fade final (declick / corte)
            int framesRemaining = endFrame - frame;
            float fadeGain = 1.0f;
            if (framesRemaining <= fadeFrames) {
                fadeGain = (float) framesRemaining / fadeFrames;
            }

            voiceBuffer[frame - startFrame] = rawSample * stepVolume * envelope
                    * fadeInGain * fadeGain;

            readIndex += speed;
        }

        if (mixerChannel != null && mixerChannel.isFxEnabled()
                && !mixerChannel.getEffects().isEmpty()) {
            int maxLength = Math.max(1, totalFrames - startFrame);
            voiceBuffer = MixerEffects.applyMono(voiceBuffer,
                    mixerChannel.getEffects(), maxLength);
        }

        float mixerVolume = mixerChannel != null ? (float) mixerChannel.getVolume() : 1.0f;
        float mixerPan = mixerChannel != null ? (float) mixerChannel.getPan() : 0.0f;
        float pan = (float) Math.max(-1.0, Math.min(1.0, stepData.getPan() + mixerPan));
        float leftPanGain = pan <= 0 ? 1.0f : 1.0f - pan;
        float rightPanGain = pan >= 0 ? 1.0f : 1.0f + pan;

        int framesToMix = Math.min(voiceBuffer.length, totalFrames - startFrame);
        for (int i = 0; i < framesToMix; i++) {
            float processedSample = voiceBuffer[i] * mixerVolume;
            int mixIndex = (startFrame + i) * CHANNELS;
            mixBuffer[mixIndex] += processedSample * leftPanGain;
            mixBuffer[mixIndex + 1] += processedSample * rightPanGain;
        }
    }

    private static float[] convertSampleToFloat(Sample sample) {
        short[] data = sample.getData();
        if (data == null) return null;
        float[] floatData = new float[data.length];
        for (int i = 0; i < data.length; i++) floatData[i] = data[i] / 32768.0f;
        return floatData;
    }

    private static void saveToFile(File outputFile, float[] mixBuffer, int totalFrames) throws Exception {
        // Ganancia con headroom. Si la mezcla suma por encima de ese margen,
        // bajamos la ganancia en vez de recortar (evita distorsión dura).
        float peak = 0.0f;
        for (float sample : mixBuffer) {
            float abs = Math.abs(sample);
            if (abs > peak) peak = abs;
        }
        float gain = 0.8f;
        if (peak > 0.0f) {
            gain = Math.min(0.8f, 0.95f / peak);
        }

        byte[] outputBytes = new byte[mixBuffer.length * 2];
        int byteIndex = 0;
        for (float sample : mixBuffer) {
            float clamped = Math.max(-1.0f, Math.min(1.0f, sample * gain));
            short s = (short) (clamped * 32767);
            outputBytes[byteIndex++] = (byte) (s & 0xFF);
            outputBytes[byteIndex++] = (byte) ((s >> 8) & 0xFF);
        }
        AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, CHANNELS, true, false);
        AudioInputStream audioStream = new AudioInputStream(new ByteArrayInputStream(outputBytes), format, totalFrames);
        AudioSystem.write(audioStream, AudioFileFormat.Type.WAVE, outputFile);
    }
}

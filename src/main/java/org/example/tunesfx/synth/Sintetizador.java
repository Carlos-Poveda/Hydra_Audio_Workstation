package org.example.tunesfx.synth;

import org.example.tunesfx.audio.Audio;
import org.example.tunesfx.utils.Utils;

import java.util.HashMap;

public class Sintetizador {

    private static final HashMap<Character,Double> KEY_FREQUENCIES = new HashMap<>();
    private boolean shouldGenerate;

    // Componentes
    private Oscilator[] oscillators;
    private WaveViewer waveViewer;
    private Filter filtro;
    private LFO lfo;
    private ADSR adsr = new ADSR();
    private boolean noteIsPressed = false;

    // Estados
    private volatile boolean filtroActivado = false;
    private volatile boolean lfoActivado = false;
    private int octaveShift = 0;

    // Variables para Modulación Estable
    // Volátiles: la UI las modifica y el hilo de audio las lee.
    private volatile double baseFilterCutoff = 1000.0;
    private volatile double baseFilterResonance = 0.5;
    private double lfoVolumeGain = 1.0; // Multiplicador de volumen (1.0 = normal)
    private double currentBaseFrequency = 440.0;

    // Rangos de Modulación ---
    private static final double LFO_CUTOFF_OCTAVES = 2.0; // ±2 octavas
    private static final double LFO_RESONANCE_RANGE = 0.5;
    private static final double LFO_VOLUME_RANGE = 0.8; // Modula el volumen un 80%
    private static final double LFO_PITCH_RANGE = 12.0; // Modulación máxima de Pitch

    // Suavizado de parámetros 

    private static final double PARAM_SMOOTHING = 0.3;
    private volatile double smoothedCutoff = 1000.0;
    private volatile double smoothedResonance = 0.5;

    // --- Etapa de salida ---
    // Drive: saturación suave que genera armónicos (hace audibles los graves).
    private double driveGain = 1.0;
    private static final double MAX_DRIVE = 10.0;
    // Por encima de este nivel la señal se limita de forma progresiva.
    private static final double SOFT_CLIP_THRESHOLD = 0.8;

    // --- Sub-oscilador y compresor ---
    private final SubOscillator subOscillator = new SubOscillator();
    private final DcBlocker dcBlocker = new DcBlocker();
    private final Compressor compressor = new Compressor();
    private double subLevel = 0.0;
    private int subOctave = -1;

    private int controlCounter = 0;
    private static final int CONTROL_RATE_SAMPLES = 64;

    private Runnable updateCallback;
    // Envolvente de Filtro
    private ADSR filterAdsr = new ADSR();
    // Profundidad de la envolvente en octavas: cutoff = base * 2^(env * amount).
    // Así el barrido es proporcional y audible en cualquier cutoff base.
    private volatile double filterEnvelopeAmount = 0.0;

    public ADSR getFilterAdsr() { return filterAdsr; }
    public void setFilterEnvelopeAmount(double amount) { this.filterEnvelopeAmount = amount; }
    public double getFilterEnvelopeAmount() { return filterEnvelopeAmount; }

    // Hilo de Audio
    private final Audio hiloAudio = new Audio(() -> {
        if (!noteIsPressed && adsr.isIdle()) {
            return null;
        }
        short[] s = new short[Audio.BUFFER_SIZE];
        for (int i = 0; i < Audio.BUFFER_SIZE; i++) {
            double d = nextSample();
            s[i] = (short) (Short.MAX_VALUE * d);
        }
        return s;
    });

    static {
        final char[] PIANO_KEYS = "-<zsxdcvgbhnjmq2w3er5t6y7ui9o0p".toCharArray();
        final int STARTING_NOTE = 46;
        for (int i = 0; i < PIANO_KEYS.length; i++) {
            int currentNote = STARTING_NOTE + i;
            KEY_FREQUENCIES.put(PIANO_KEYS[i], Utils.getKeyFrequency(currentNote));
        }
    }

    public Sintetizador(Oscilator[] oscillators, WaveViewer waveViewer) {
        this.oscillators = oscillators;
        this.waveViewer = waveViewer;

        this.filtro = new Filter();
        this.lfo = new LFO();

        this.waveViewer.setOscillators(this.oscillators);
    }

    public void updateWaveviewer() {
        if (updateCallback != null) {
            updateCallback.run();
        }
    }

    public void setUpdateCallback(Runnable callback) {
        this.updateCallback = callback;
    }

    // LÓGICA DE AUDIO PRINCIPAL

    public void setFrequency(double frequency) {
        for (Oscilator osc : oscillators) {
            osc.setKeyFrequency(frequency);
        }
    }

    /**
     * Modo Chord: cada tecla hace sonar todas las notas del acorde elegido.
     * Con OFF cada oscilador vuelve a su Unison normal.
     */
    public void setChord(Chord chord) {
        for (Oscilator osc : oscillators) {
            osc.setChord(chord);
        }
    }

    public Chord getChord() {
        return oscillators.length > 0 ? oscillators[0].getChord() : Chord.OFF;
    }

    /**
     * Drive / saturación de salida. 1.0 deja la señal limpia; cuanto más alto,
     * más armónicos y más presencia (especialmente en graves).
     */
    public void setDriveGain(double gain) {
        this.driveGain = Math.max(1.0, Math.min(MAX_DRIVE, gain));
    }

    public double getDriveGain() { return driveGain; }

    /**
     * Nivel del sub-oscilador (0.0 a 1.0). Sigue al primer oscilador, una o
     * dos octavas por debajo.
     */
    public void setSubLevel(double level) {
        this.subLevel = Math.max(0.0, Math.min(1.0, level));
    }

    public double getSubLevel() { return subLevel; }

    /**
     * Octava del sub-oscilador respecto al oscilador principal (-1 o -2).
     */
    public void setSubOctave(int octave) {
        this.subOctave = Math.max(-2, Math.min(-1, octave));
        updateSubFrequency();
    }

    public int getSubOctave() { return subOctave; }

    /**
     * Compresión de salida: 0.0 = desactivada, 1.0 = máxima.
     */
    public void setCompressorAmount(double amount) {
        compressor.setAmount(amount);
    }

    public double getCompressorAmount() { return compressor.getAmount(); }

    private void updateSubFrequency() {
        if (oscillators.length == 0) {
            return;
        }
        double octaveMultiplier = Math.pow(2.0, subOctave);
        subOscillator.setFrequency(oscillators[0].getSoundingFrequency() * octaveMultiplier);
    }

    public double nextSample() {
        double ampEnv = adsr.getNextEnvelope();
        double filterEnv = filterAdsr.getNextEnvelope();

        if (controlCounter++ >= CONTROL_RATE_SAMPLES) {
            controlCounter = 0;

            double lfoModValue = 0.0;

            // Procesar LFO
            boolean lfoActive = lfoActivado && lfo.getTarget() != LFO.Target.NONE;
            if (lfoActive) {
                lfoModValue = lfo.getModulationValue(CONTROL_RATE_SAMPLES);

                switch (lfo.getTarget()) {
                    case OSC_VOLUME:
                        double volMod = lfoModValue * LFO_VOLUME_RANGE;
                        lfoVolumeGain = Math.max(0.0, Math.min(1.0, 1.0 - Math.abs(volMod)));
                        break;
                    case PITCH:
                        double pitchMod = lfoModValue * LFO_PITCH_RANGE;
                        double pitchMultiplier = Math.pow(2.0, pitchMod / 12.0);
                        for (Oscilator osc : oscillators) {
                            osc.setPitchModulation(pitchMultiplier);
                        }
                        break;
                    default: break; 
                }
            } else {
                lfoVolumeGain = 1.0;
            }

            double lfoOctaves = 0.0;
            if (lfoActive && lfo.getTarget() == LFO.Target.FILTER_CUTOFF) {
                lfoOctaves = lfoModValue * LFO_CUTOFF_OCTAVES;
            }
            double envOctaves = filterEnv * filterEnvelopeAmount;
            double finalCutoff = baseFilterCutoff * Math.pow(2.0, envOctaves + lfoOctaves);
            finalCutoff = Math.max(20.0, Math.min(20000.0, finalCutoff));
            smoothedCutoff += (finalCutoff - smoothedCutoff) * PARAM_SMOOTHING;
            filtro.setFrecuenciaCorte(smoothedCutoff);

            // RESONANCIA: modulación + suavizado
            double targetResonance = baseFilterResonance;
            if (lfoActive && lfo.getTarget() == LFO.Target.FILTER_RESONANCE) {
                targetResonance += lfoModValue * LFO_RESONANCE_RANGE;
            }
            targetResonance = Math.max(0.1, Math.min(1.0, targetResonance));
            smoothedResonance += (targetResonance - smoothedResonance) * PARAM_SMOOTHING;
            filtro.setResonancia(smoothedResonance);

            // El sub sigue al primer oscilador, incluido su control Tone
            if (subLevel > 0.0) {
                updateSubFrequency();
            }
        }
        // 3. Mezcla y procesamiento de audio
        double totalSample = 0;
        for (Oscilator osc : oscillators) {
            totalSample += osc.getNextSample();
        }
        // Un oscilador muteado cuenta como silencio, igual que el volumen a 0:
        // el nivel baja al silenciarlo y el visualizador lo refleja.
        double mix = totalSample / Math.max(1, oscillators.length);

        // SUB: seno una o dos octavas por debajo, con su propio nivel
        if (subLevel > 0.0) {
            mix += subOscillator.getNextSample() * subLevel;
        }

        double muestraMezclada = mix * ampEnv;
        if (lfoActivado && lfo.getTarget() == LFO.Target.OSC_VOLUME) {
            muestraMezclada *= lfoVolumeGain;
        }

        // Quitamos la continua antes de filtrar y comprimir
        muestraMezclada = dcBlocker.process(muestraMezclada);

        if (filtroActivado) {
            muestraMezclada = filtro.procesar(muestraMezclada);
        }

        // DRIVE: saturación suave. Genera armónicos, así que un grave se oye
        // mucho más sin necesidad de subir el pico. La normalización evita que
        // el nivel se dispare al subir el control.
        if (driveGain > 1.0) {
            muestraMezclada = Math.tanh(muestraMezclada * driveGain) / Math.tanh(driveGain);
        }

        // COMPRESOR: sube el nivel medio (RMS) antes de limitar los picos
        muestraMezclada = compressor.process(muestraMezclada);

        if (!Double.isFinite(muestraMezclada)) {
            filtro.reset();
            dcBlocker.reset();
            compressor.reset();
            return 0.0;
        }
        return softClip(muestraMezclada);
    }

    /**
     * Limitador suave: deja pasar la señal intacta por debajo del umbral y la
     * comprime de forma progresiva por encima, evitando los armónicos duros
     * del recorte a ±1.
     */
    private double softClip(double sample) {
        double magnitude = Math.abs(sample);
        if (magnitude <= SOFT_CLIP_THRESHOLD) {
            return sample;
        }

        double excess = (magnitude - SOFT_CLIP_THRESHOLD) / (1.0 - SOFT_CLIP_THRESHOLD);
        double limited = SOFT_CLIP_THRESHOLD + (1.0 - SOFT_CLIP_THRESHOLD) * Math.tanh(excess);
        return Math.copySign(limited, sample);
    }

    public short[] generateSample(int numSamples) {
        for (Oscilator osc : oscillators) osc.resetPhase();
        // Arrancar filtro y suavizados desde los valores base para que el
        // sample no dependa de la nota que se estaba tocando antes.
        smoothedCutoff = Math.max(20.0, Math.min(20000.0, baseFilterCutoff));
        smoothedResonance = Math.max(0.1, Math.min(1.0, baseFilterResonance));
        filtro.setFrecuenciaCorte(smoothedCutoff);
        filtro.setResonancia(smoothedResonance);
        filtro.reset();
        lfo.reset();
        subOscillator.reset();
        dcBlocker.reset();
        compressor.reset();

        updateSubFrequency();

        adsr.noteOn();
        filterAdsr.noteOn();

        // Reserva el tramo final del sample para el release, de modo que el fade
        // termine en silencio dentro de la duración elegida. Si el release no
        // cabe entero, se limita para que la nota siga sonando.
        int releaseSamples = (int) Math.round(
                adsr.getReleaseTimeMs() * AudioInfo.SAMPLE_RATE / 1000.0);
        if (releaseSamples >= numSamples) {
            releaseSamples = Math.max(1, numSamples / 2);
        }
        int noteOffSample = numSamples - releaseSamples;
        double releaseMs = releaseSamples * 1000.0 / AudioInfo.SAMPLE_RATE;

        short[] s = new short[numSamples];
        for (int i = 0; i < numSamples; i++) {
            if (i == noteOffSample) {
                adsr.noteOffWithReleaseTime(releaseMs);
                filterAdsr.noteOff();
            }
            double d = nextSample();
            s[i] = (short) (Short.MAX_VALUE * d);
        }
        return s;
    }

    // MANEJO DE TECLADO

    public boolean onKeyPressed(char keyChar) {
        return onKeyPressed(keyChar, 0);
    }

    /**
     * Pulsa una nota. octaveShift permite transportarla (por ejemplo +1 al
     * mantener Alt y -1 con Shift) sin reiniciar la envolvente.
     *
     * @return true si la tecla corresponde a una nota.
     */
    public boolean onKeyPressed(char keyChar, int octaveShift) {
        if (!KEY_FREQUENCIES.containsKey(keyChar)) return false;
        this.octaveShift = Math.max(-2, Math.min(2, octaveShift));
        currentBaseFrequency = KEY_FREQUENCIES.get(keyChar);
        aplicarFrecuenciaConOctava();
        updateSubFrequency();
        noteIsPressed = true;

        adsr.noteOn();
        filterAdsr.noteOn();

        if (hiloAudio.isInitialized() && !hiloAudio.isRunning()) {
            hiloAudio.triggerPlayBack();
        }
        return true;
    }

    /**
     * Transpone la nota que está sonando, sin volver a disparar el ADSR.
     * Se usa al pulsar o soltar Alt/Shift mientras se mantiene una tecla.
     */
    public void setOctaveShift(int octaveShift) {
        int nuevo = Math.max(-2, Math.min(2, octaveShift));
        if (this.octaveShift == nuevo) {
            return;
        }
        this.octaveShift = nuevo;
        if (noteIsPressed) {
            aplicarFrecuenciaConOctava();
            updateSubFrequency();
        }
    }

    public int getOctaveShift() {
        return octaveShift;
    }

    private void aplicarFrecuenciaConOctava() {
        setFrequency(currentBaseFrequency * Math.pow(2.0, octaveShift));
    }

    public void onKeyReleased() {
        noteIsPressed = false;
        adsr.noteOff();
        filterAdsr.noteOff(); 
    }

    public ADSR getAdsr() { return adsr; }


    public Oscilator[] getOscillatorsFX() { return oscillators; }
    public WaveViewer getWaveViewerFX() { return waveViewer; }

    // FILTRO
    public void setFiltroActivado(boolean activado) {
        this.filtroActivado = activado;

        filtro.reset();
    }
    public boolean isFiltroActivado() { return filtroActivado; }

    public void setTipoFiltro(Filter.Tipo tipo) {
        filtro.setTipo(tipo);
        filtro.reset();
    }
    public Filter.Tipo getTipoFiltro() { return filtro.getTipo(); }

    public void setFrecuenciaCorteFiltro(double frecuencia) {
        this.baseFilterCutoff = frecuencia;
        if (!lfoActivado || lfo.getTarget() != LFO.Target.FILTER_CUTOFF) {
            smoothedCutoff = Math.max(20.0, Math.min(20000.0, frecuencia));
            filtro.setFrecuenciaCorte(smoothedCutoff);
        }
    }
    public double getFrecuenciaCorteFiltro() { return baseFilterCutoff; } 

    public void setResonanciaFiltro(double resonancia) {
        this.baseFilterResonance = resonancia; // Guardamos la base
        if (!lfoActivado || lfo.getTarget() != LFO.Target.FILTER_RESONANCE) {
            smoothedResonance = Math.max(0.1, Math.min(1.0, resonancia));
            filtro.setResonancia(smoothedResonance);
        }
    }
    public double getResonanciaFiltro() { return baseFilterResonance; } 

    // LFO
    public void setLFOActivado(boolean activado) {
        this.lfoActivado = activado;
        if (!activado) {
            lfo.reset();

            lfoVolumeGain = 1.0;

            setFrequency(currentBaseFrequency);
        }
    }

    public boolean isLFOActivado() { return lfoActivado; }

    public void setLFWaveform(LFO.Waveform waveform) { lfo.setWaveform(waveform); }
    public LFO.Waveform getLFWaveform() { return lfo.getWaveform(); }

    public void setLFORate(double rate) { lfo.setRate(rate); }
    public double getLFORate() { return lfo.getRate(); }

    public void setLFOAmount(double amount) { lfo.setAmount(amount); }
    public double getLFOAmount() { return lfo.getAmount(); }

    public void setLFOTarget(LFO.Target target) {

        if (lfoActivado) {
            lfoVolumeGain = 1.0;

            setFrequency(currentBaseFrequency);
        }
        lfo.setTarget(target);
    }

    public LFO.Target getLFOTarget() { return lfo.getTarget(); }

    // Info interna
    public static class AudioInfo {
        public static final int SAMPLE_RATE = 44100;
    }
}

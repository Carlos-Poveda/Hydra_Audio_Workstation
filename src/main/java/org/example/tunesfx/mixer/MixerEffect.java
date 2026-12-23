package org.example.tunesfx.mixer;

/**
 * Un efecto de inserción asignado a un slot del mixer. Cada tipo de efecto usa
 * sus propios parámetros con unidades reales (dB, ms, segundos, ratios) y
 * rangos seguros, para que la UI pueda editarlos directamente y la persistencia
 * siga siendo simple.
 */
public class MixerEffect {

    public static final String TYPE_REVERB = "reverb";
    public static final String TYPE_EQ = "eq";
    public static final String TYPE_DELAY = "delay";
    public static final String TYPE_DISTORTION = "distortion";
    public static final String TYPE_COMPRESSOR = "compressor";
    public static final String TYPE_PITCH = "pitch";
    public static final String TYPE_LIMITER = "limiter";
    public static final String TYPE_CHORUS = "chorus";

    public static final double MIN_EQ_GAIN = -12.0;
    public static final double MAX_EQ_GAIN = 12.0;
    public static final double MIN_DELAY_TIME = 0.02;
    public static final double MAX_DELAY_TIME = 0.75;
    public static final double MAX_FEEDBACK = 0.85;
    public static final double MIN_THRESHOLD = -60.0;
    public static final double MAX_THRESHOLD = 0.0;
    public static final double MIN_RATIO = 1.0;
    public static final double MAX_RATIO = 20.0;
    public static final double MIN_ATTACK = 1.0;
    public static final double MAX_ATTACK = 200.0;
    public static final double MIN_RELEASE = 20.0;
    public static final double MAX_RELEASE = 1000.0;
    public static final double MIN_PITCH = -12.0;
    public static final double MAX_PITCH = 12.0;
    public static final double MIN_FINE = -100.0;
    public static final double MAX_FINE = 100.0;
    public static final double MIN_LIMITER_GAIN = 0.0;
    public static final double MAX_LIMITER_GAIN = 24.0;
    public static final double MIN_LIMITER_CEILING = -24.0;
    public static final double MAX_LIMITER_CEILING = 0.0;
    public static final double MIN_LIMITER_RELEASE = 20.0;
    public static final double MAX_LIMITER_RELEASE = 500.0;
    public static final double MIN_CHORUS_RATE = 0.1;
    public static final double MAX_CHORUS_RATE = 5.0;
    public static final double MIN_CHORUS_DEPTH = 0.0;
    public static final double MAX_CHORUS_DEPTH = 12.0;
    public static final double MIN_CHORUS_DELAY = 5.0;
    public static final double MAX_CHORUS_DELAY = 30.0;

    private String type = TYPE_REVERB;

    // Mezcla wet/dry compartida para Reverb, Delay, Distortion y Pitch.
    private double mix = 0.30;

    // Reverb.
    private double roomSize = 0.60;
    private double damping = 0.40;

    // EQ (dB).
    private double lowGain = 0.0;
    private double midGain = 0.0;
    private double highGain = 0.0;

    // Delay.
    private double delayTime = 0.25;
    private double feedback = 0.35;

    // Distorsión.
    private double drive = 0.50;
    private double tone = 0.60;

    // Compresor.
    private double threshold = -18.0;
    private double ratio = 4.0;
    private double attack = 10.0;
    private double release = 120.0;

    // Pitch shifter (semitonos y cents).
    private double pitch = 0.0;
    private double fine = 0.0;

    // Limitador (ganancia de entrada y techo en dB, release en ms).
    private double limiterGain = 6.0;
    private double limiterCeiling = -0.3;
    private double limiterRelease = 80.0;

    // Chorus (frecuencia del LFO en Hz, profundidad y retardo base en ms).
    private double chorusRate = 0.8;
    private double chorusDepth = 4.0;
    private double chorusDelay = 12.0;

    public MixerEffect() {
    }

    public MixerEffect(String type) {
        if (type != null && !type.isBlank()) {
            this.type = type;
        }
        if (TYPE_DISTORTION.equals(this.type)) {
            mix = 0.50;
        } else if (TYPE_PITCH.equals(this.type)) {
            mix = 1.0;
        } else if (TYPE_CHORUS.equals(this.type)) {
            mix = 0.50;
        }
    }

    public static String displayName(String type) {
        if (TYPE_EQ.equals(type)) {
            return "EQ";
        }
        if (TYPE_DELAY.equals(type)) {
            return "Delay";
        }
        if (TYPE_DISTORTION.equals(type)) {
            return "Distortion";
        }
        if (TYPE_COMPRESSOR.equals(type)) {
            return "Compressor";
        }
        if (TYPE_PITCH.equals(type)) {
            return "Pitch";
        }
        if (TYPE_LIMITER.equals(type)) {
            return "Limiter";
        }
        if (TYPE_CHORUS.equals(type)) {
            return "Chorus";
        }
        return "Reverb";
    }

    public String getDisplayName() {
        return displayName(type);
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        if (type != null && !type.isBlank()) {
            this.type = type;
        }
    }

    public double getMix() {
        return mix;
    }

    public void setMix(double mix) {
        this.mix = clamp(mix, 0.0, 1.0, 0.0);
    }

    public double getRoomSize() {
        return roomSize;
    }

    public void setRoomSize(double roomSize) {
        this.roomSize = clamp(roomSize, 0.0, 1.0, 0.0);
    }

    public double getDamping() {
        return damping;
    }

    public void setDamping(double damping) {
        this.damping = clamp(damping, 0.0, 1.0, 0.0);
    }

    public double getLowGain() {
        return lowGain;
    }

    public void setLowGain(double lowGain) {
        this.lowGain = clamp(lowGain, MIN_EQ_GAIN, MAX_EQ_GAIN, 0.0);
    }

    public double getMidGain() {
        return midGain;
    }

    public void setMidGain(double midGain) {
        this.midGain = clamp(midGain, MIN_EQ_GAIN, MAX_EQ_GAIN, 0.0);
    }

    public double getHighGain() {
        return highGain;
    }

    public void setHighGain(double highGain) {
        this.highGain = clamp(highGain, MIN_EQ_GAIN, MAX_EQ_GAIN, 0.0);
    }

    public double getDelayTime() {
        return delayTime;
    }

    public void setDelayTime(double delayTime) {
        this.delayTime = clamp(delayTime, MIN_DELAY_TIME, MAX_DELAY_TIME, 0.25);
    }

    public double getFeedback() {
        return feedback;
    }

    public void setFeedback(double feedback) {
        this.feedback = clamp(feedback, 0.0, MAX_FEEDBACK, 0.0);
    }

    public double getDrive() {
        return drive;
    }

    public void setDrive(double drive) {
        this.drive = clamp(drive, 0.0, 1.0, 0.0);
    }

    public double getTone() {
        return tone;
    }

    public void setTone(double tone) {
        this.tone = clamp(tone, 0.0, 1.0, 0.0);
    }

    public double getThreshold() {
        return threshold;
    }

    public void setThreshold(double threshold) {
        this.threshold = clamp(threshold, MIN_THRESHOLD, MAX_THRESHOLD, MIN_THRESHOLD);
    }

    public double getRatio() {
        return ratio;
    }

    public void setRatio(double ratio) {
        this.ratio = clamp(ratio, MIN_RATIO, MAX_RATIO, MIN_RATIO);
    }

    public double getAttack() {
        return attack;
    }

    public void setAttack(double attack) {
        this.attack = clamp(attack, MIN_ATTACK, MAX_ATTACK, MIN_ATTACK);
    }

    public double getRelease() {
        return release;
    }

    public void setRelease(double release) {
        this.release = clamp(release, MIN_RELEASE, MAX_RELEASE, MIN_RELEASE);
    }

    public double getPitch() {
        return pitch;
    }

    public void setPitch(double pitch) {
        this.pitch = clamp(pitch, MIN_PITCH, MAX_PITCH, 0.0);
    }

    public double getFine() {
        return fine;
    }

    public void setFine(double fine) {
        this.fine = clamp(fine, MIN_FINE, MAX_FINE, 0.0);
    }

    public double getLimiterGain() {
        return limiterGain;
    }

    public void setLimiterGain(double limiterGain) {
        this.limiterGain = clamp(limiterGain, MIN_LIMITER_GAIN, MAX_LIMITER_GAIN, 0.0);
    }

    public double getLimiterCeiling() {
        return limiterCeiling;
    }

    public void setLimiterCeiling(double limiterCeiling) {
        this.limiterCeiling = clamp(limiterCeiling, MIN_LIMITER_CEILING,
                MAX_LIMITER_CEILING, MAX_LIMITER_CEILING);
    }

    public double getLimiterRelease() {
        return limiterRelease;
    }

    public void setLimiterRelease(double limiterRelease) {
        this.limiterRelease = clamp(limiterRelease, MIN_LIMITER_RELEASE,
                MAX_LIMITER_RELEASE, MIN_LIMITER_RELEASE);
    }

    public double getChorusRate() {
        return chorusRate;
    }

    public void setChorusRate(double chorusRate) {
        this.chorusRate = clamp(chorusRate, MIN_CHORUS_RATE, MAX_CHORUS_RATE, 0.8);
    }

    public double getChorusDepth() {
        return chorusDepth;
    }

    public void setChorusDepth(double chorusDepth) {
        this.chorusDepth = clamp(chorusDepth, MIN_CHORUS_DEPTH, MAX_CHORUS_DEPTH, 0.0);
    }

    public double getChorusDelay() {
        return chorusDelay;
    }

    public void setChorusDelay(double chorusDelay) {
        this.chorusDelay = clamp(chorusDelay, MIN_CHORUS_DELAY, MAX_CHORUS_DELAY, 12.0);
    }

    public MixerEffect copy() {
        MixerEffect copy = new MixerEffect(type);
        copy.mix = mix;
        copy.roomSize = roomSize;
        copy.damping = damping;
        copy.lowGain = lowGain;
        copy.midGain = midGain;
        copy.highGain = highGain;
        copy.delayTime = delayTime;
        copy.feedback = feedback;
        copy.drive = drive;
        copy.tone = tone;
        copy.threshold = threshold;
        copy.ratio = ratio;
        copy.attack = attack;
        copy.release = release;
        copy.pitch = pitch;
        copy.fine = fine;
        copy.limiterGain = limiterGain;
        copy.limiterCeiling = limiterCeiling;
        copy.limiterRelease = limiterRelease;
        copy.chorusRate = chorusRate;
        copy.chorusDepth = chorusDepth;
        copy.chorusDelay = chorusDelay;
        return copy;
    }

    private static double clamp(double value, double min, double max, double fallback) {
        if (Double.isNaN(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }
}

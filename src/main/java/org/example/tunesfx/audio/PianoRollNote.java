package org.example.tunesfx.audio;

import java.util.Objects;

/**
 * Nota dentro del piano roll
 *
* La posición se mide en pasos equivalentes a semicorcheas, la misma unidad que utiliza
 * el Channel Rack (4 pasos = 1 tiempo, 16 pasos = 1 compás). El tono se almacena
 * como un desplazamiento en semitonos respecto a la muestra original, por tanto, una nota con un desplazamiento de 0
 * suena exactamente igual que la muestra sin modificar. Cada nota incluye además su propia
 * intensidad o velocidad (de 0,0 a 1,0), que ajusta el volumen al que se reproduce.
 */
public class PianoRollNote {

    private int startStep;
    private int lengthSteps;
    private int semitoneOffset;
    private double velocity = 1.0;

    public PianoRollNote() {
        this(0, 1, 0);
    }

    public PianoRollNote(int startStep, int lengthSteps, int semitoneOffset) {
        this(startStep, lengthSteps, semitoneOffset, 1.0);
    }

    public PianoRollNote(int startStep, int lengthSteps, int semitoneOffset, double velocity) {
        this.startStep = Math.max(0, startStep);
        this.lengthSteps = Math.max(1, lengthSteps);
        this.semitoneOffset = semitoneOffset;
        this.velocity = clampVelocity(velocity);
    }

    public int getStartStep() {
        return startStep;
    }

    public void setStartStep(int startStep) {
        this.startStep = Math.max(0, startStep);
    }

    public int getLengthSteps() {
        return lengthSteps;
    }

    public void setLengthSteps(int lengthSteps) {
        this.lengthSteps = Math.max(1, lengthSteps);
    }

    public int getEndStep() {
        return startStep + lengthSteps;
    }

    public int getSemitoneOffset() {
        return semitoneOffset;
    }

    public void setSemitoneOffset(int semitoneOffset) {
        this.semitoneOffset = semitoneOffset;
    }

    public double getVelocity() {
        return velocity;
    }

    public void setVelocity(double velocity) {
        this.velocity = clampVelocity(velocity);
    }

    public PianoRollNote copy() {
        return new PianoRollNote(startStep, lengthSteps, semitoneOffset, velocity);
    }

    private static double clampVelocity(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PianoRollNote note)) {
            return false;
        }
        return startStep == note.startStep
                && lengthSteps == note.lengthSteps
                && semitoneOffset == note.semitoneOffset
                && Double.compare(velocity, note.velocity) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(startStep, lengthSteps, semitoneOffset, velocity);
    }
}

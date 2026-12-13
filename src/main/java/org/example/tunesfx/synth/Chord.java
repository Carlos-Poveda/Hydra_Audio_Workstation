package org.example.tunesfx.synth;

/**
 * Acordes disponibles en el modo Chord del sintetizador.
 *
 * Cada intervalo es un desplazamiento en semitonos respecto a la nota pulsada.
 * El modo Chord reutiliza las voces del unison: una sola tecla hace sonar
 * todas las notas del acorde a la vez. El límite de voces por oscilador es 7,
 * así que los acordes de trecena usan como máximo siete notas.
 */
public enum Chord {
    OFF("Off", new int[]{0}),

    // Tríadas y variantes
    MAJOR("Major", new int[]{0, 4, 7}),
    MINOR("Minor", new int[]{0, 3, 7}),
    DIMINISHED("Dim", new int[]{0, 3, 6}),
    AUGMENTED("Aug", new int[]{0, 4, 8}),
    SUS2("Sus2", new int[]{0, 2, 7}),
    SUS4("Sus4", new int[]{0, 5, 7}),
    POWER("Power", new int[]{0, 7, 12}),
    OCTAVE("Octave", new int[]{0, 12}),

    // Sextas
    SIXTH("6", new int[]{0, 4, 7, 9}),
    MINOR_SIXTH("m6", new int[]{0, 3, 7, 9}),

    // Cuatro notas
    DOMINANT_7("Dom7", new int[]{0, 4, 7, 10}),
    MAJOR_7("Maj7", new int[]{0, 4, 7, 11}),
    MINOR_7("Min7", new int[]{0, 3, 7, 10}),
    HALF_DIMINISHED_7("m7b5", new int[]{0, 3, 6, 10}),
    DIMINISHED_7("Dim7", new int[]{0, 3, 6, 9}),
    MINOR_MAJOR_7("mMaj7", new int[]{0, 3, 7, 11}),
    SEVENTH_SUS4("7sus4", new int[]{0, 5, 7, 10}),

    // Novenas y add9
    ADD_9("add9", new int[]{0, 4, 7, 14}),
    MINOR_ADD_9("madd9", new int[]{0, 3, 7, 14}),
    DOMINANT_9("Dom9", new int[]{0, 4, 7, 10, 14}),
    MAJOR_9("Maj9", new int[]{0, 4, 7, 11, 14}),
    MINOR_9("Min9", new int[]{0, 3, 7, 10, 14}),
    SIX_NINE("6/9", new int[]{0, 4, 7, 9, 14}),

    // Oncenas y trecenas
    DOMINANT_11("Dom11", new int[]{0, 4, 7, 10, 14, 17}),
    MINOR_11("Min11", new int[]{0, 3, 7, 10, 14, 17}),
    DOMINANT_13("Dom13", new int[]{0, 4, 7, 10, 14, 17, 21}),
    MAJOR_13("Maj13", new int[]{0, 4, 7, 11, 14, 21}),
    MINOR_13("Min13", new int[]{0, 3, 7, 10, 14, 21});

    private final String label;
    private final int[] intervals;

    Chord(String label, int[] intervals) {
        this.label = label;
        this.intervals = intervals;
    }

    /** Etiqueta corta que se muestra en el selector. */
    public String getLabel() {
        return label;
    }

    /** Copia de los semitonos del acorde, siempre empezando por 0 (la raíz). */
    public int[] getIntervals() {
        return intervals.clone();
    }

    @Override
    public String toString() {
        return label;
    }
}

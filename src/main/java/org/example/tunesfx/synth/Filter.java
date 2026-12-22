package org.example.tunesfx.synth;

/**
 * Filtro de estado variable (SVF) con topología TPT.
 *
 * Se usa esta topología en lugar de un biquad clásico porque es estable
 * cuando los coeficientes cambian mientras suena una nota (al arrastrar el
 * cutoff). El biquad podía desestabilizarse si la UI actualizaba los
 * coeficientes justo mientras el hilo de audio los leía, generando picos y
 * "petardazos" al pasar por las frecuencias bajas.
 *
 * Los parámetros se guardan en campos volátiles (lectura atómica desde el
 * hilo de audio) y se suavizan muestra a muestra para evitar el ruido de
 * escalón al mover los controles.
 */
public class Filter {
    public enum Tipo {
        LOW_PASS, HIGH_PASS, BAND_PASS, OFF
    }

    // Suavizado por muestra: ~9 ms de constante de tiempo a 44.1 kHz.
    private static final double PARAM_SMOOTHING = 0.0025;

    private volatile Tipo tipo = Tipo.OFF;

    // Valores pedidos desde la UI (también los lee el hilo de audio).
    private volatile double frecuenciaCorte = 1000.0;
    private volatile double resonancia = 0.5;

    // Destinos suavizados y estado interno del filtro (solo hilo de audio).
    private volatile double objetivoCutoff = 1000.0;
    private volatile double objetivoQ = 0.707 + (0.5 * 3.3);
    private double actualCutoff = 1000.0;
    private double actualQ = 0.707 + (0.5 * 3.3);
    private double ic1eq, ic2eq;

    // El reset se pide desde cualquier hilo y se aplica al inicio del
    // siguiente sample, sin tocar el estado mientras el audio lo usa.
    private volatile boolean resetPendiente = false;

    public Filter() {
        setTipo(Tipo.OFF);
    }

    public void setTipo(Tipo tipo) {
        this.tipo = tipo;
        if (this.frecuenciaCorte == 0) this.frecuenciaCorte = 1000;
        if (this.resonancia == 0) this.resonancia = 0.5;
        actualizarObjetivos();
    }

    public void setFrecuenciaCorte(double frecuencia) {
        // Limitamos entre 20Hz y 20kHz
        this.frecuenciaCorte = Math.max(20.0, Math.min(20000.0, frecuencia));
        this.objetivoCutoff = this.frecuenciaCorte;
    }

    public void setResonancia(double resonancia) {
        // Limitamos entre 0 y 1 (desde la UI)
        this.resonancia = Math.max(0.0, Math.min(1.0, resonancia));
        actualizarObjetivos();
    }

    /**
     * Mapea la resonancia (0.0 - 1.0) a una Q útil. Q = 0.707 es plano;
     * limitamos a ~4 para que el pico resonante no sature la salida.
     */
    private void actualizarObjetivos() {
        this.objetivoQ = 0.707 + (this.resonancia * 3.3);
    }

    public double procesar(double entrada) {
        if (resetPendiente) {
            resetPendiente = false;
            ic1eq = 0;
            ic2eq = 0;
            // Arrancar desde el cutoff/Q objetivo evita que un render nuevo
            // herede el suavizado del cutoff modulado de la nota anterior.
            actualCutoff = objetivoCutoff;
            actualQ = objetivoQ;
        }
        if (tipo == Tipo.OFF) {
            return entrada;
        }

        // Suavizado por muestra de cutoff y Q.
        actualCutoff += (objetivoCutoff - actualCutoff) * PARAM_SMOOTHING;
        actualQ += (objetivoQ - actualQ) * PARAM_SMOOTHING;

        double sampleRate = Sintetizador.AudioInfo.SAMPLE_RATE;
        double cutoff = Math.min(actualCutoff, sampleRate * 0.45);
        double g = Math.tan(Math.PI * cutoff / sampleRate);
        double k = 1.0 / Math.max(0.5, actualQ);

        double a1 = 1.0 / (1.0 + g * (g + k));
        double a2 = g * a1;
        double a3 = g * a2;

        double v3 = entrada - ic2eq;
        double v1 = a1 * ic1eq + a2 * v3;
        double v2 = ic2eq + a2 * ic1eq + a3 * v3;

        ic1eq = 2.0 * v1 - ic1eq;
        ic2eq = 2.0 * v2 - ic2eq;

        double salida;
        switch (tipo) {
            case LOW_PASS:
                salida = v2;
                break;
            case HIGH_PASS:
                salida = entrada - k * v1 - v2;
                break;
            case BAND_PASS:
                // k * v1 deja ganancia unidad en el pico (igual que el RBJ).
                salida = k * v1;
                break;
            default:
                return entrada;
        }

        // Red de seguridad: un SVF es estable, pero si llega un valor no
        // finito se limpia el estado sin propagar el error.
        if (!Double.isFinite(salida)) {
            ic1eq = 0;
            ic2eq = 0;
            return 0.0;
        }
        return salida;
    }

    public void reset() {
        resetPendiente = true;
    }

    // Getters
    public Tipo getTipo() { return tipo; }
    public double getFrecuenciaCorte() { return frecuenciaCorte; }
    public double getResonancia() { return resonancia; }
}

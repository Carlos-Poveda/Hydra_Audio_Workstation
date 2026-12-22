package org.example.tunesfx.ui;

/**
 * Un evento de un patrón tal como se dibuja dentro de un bloque de la Playlist.
 *
 * @param startStep   posición inicial en pasos de semicorchea (puede ser
 *                    fraccionaria si el step tiene delay)
 * @param lengthSteps duración en pasos de semicorchea
 * @param pitch       desplazamiento en semitonos respecto al sonido original
 * @param velocity    intensidad/volumen entre 0 y 1
 */
public record PlaylistClipEvent(double startStep, double lengthSteps, int pitch, double velocity) {
}

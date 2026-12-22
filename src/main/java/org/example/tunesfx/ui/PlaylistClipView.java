package org.example.tunesfx.ui;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;
import org.example.tunesfx.audio.Sample;
import org.example.tunesfx.utils.WaveformCache;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Bloque de la Playlist. Si el patrón tiene eventos (pasos activos o notas del
 * Piano Roll) dibuja un rectángulo por cada uno, con su posición y duración
 * reales; si no hay eventos disponibles cae a la forma de onda del sample.
 */
public class PlaylistClipView extends Pane {
    private static final double CORNER_RADIUS = 2.0;
    private static final int STEPS_PER_BEAT = 4;

    private final Canvas canvas = new Canvas();
    private final Label nameLabel = new Label();
    private final Rectangle canvasClip = new Rectangle();
    private final String patternName;
    private final double beatWidth;
    private Color accent;
    private float[] peaks;
    private List<PlaylistClipEvent> patternEvents;
    private double drawnWidth = -1;
    private double drawnHeight = -1;

    public PlaylistClipView(String name, Sample sample, double beatWidth) {
        this(name, sample, beatWidth, null, null);
    }

    public PlaylistClipView(String name, Sample sample, double beatWidth, String clipColor) {
        this(name, sample, beatWidth, clipColor, null);
    }

    public PlaylistClipView(String name, Sample sample, double beatWidth, String clipColor,
                            List<PlaylistClipEvent> patternEvents) {
        String label = name == null ? "" : name;
        this.patternName = label;
        this.accent = ClipColors.resolve(label, clipColor);
        this.beatWidth = beatWidth > 0 ? beatWidth : 40.0;
        this.peaks = WaveformCache.peaks(sample);
        this.patternEvents = patternEvents == null ? null : List.copyOf(patternEvents);

        getStyleClass().add("playlist-clip");

        canvas.setManaged(false);
        canvas.setMouseTransparent(true);
        canvas.setClip(canvasClip);
        getChildren().add(canvas);

        nameLabel.setText(label);
        nameLabel.setManaged(false);
        nameLabel.setMouseTransparent(true);
        nameLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
        nameLabel.setStyle("-fx-text-fill: white; -fx-font-size: 10px;"
                + " -fx-font-weight: bold;"
                + " -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.9), 3, 0.8, 0, 0);");
        getChildren().add(nameLabel);
        applyBackground();
    }

    /** Cambia el color del bloque (null o vacío vuelve al color automático). */
    public void setClipColor(String clipColor) {
        Color next = ClipColors.resolve(patternName, clipColor);
        if (next.equals(accent)) {
            return;
        }
        accent = next;
        applyBackground();
        drawnWidth = -1;
        drawnHeight = -1;
        requestLayout();
    }

    private void applyBackground() {
        Color top = accent.deriveColor(0, 0.55, 0.33, 0.96);
        Color bottom = accent.deriveColor(0, 0.62, 0.21, 0.96);
        Color border = accent.deriveColor(0, 0.55, 0.72, 0.9);
        setStyle("-fx-background-color: linear-gradient(to bottom, "
                + toCss(top) + ", " + toCss(bottom) + ");"
                + " -fx-background-radius: " + CORNER_RADIUS + ";"
                + " -fx-border-color: " + toCss(border) + ";"
                + " -fx-border-width: 1;"
                + " -fx-border-radius: " + CORNER_RADIUS + ";");
    }

    /** Cambia el sample mostrado (por ejemplo, si se sustituye el de la fila). */
    public void setSample(Sample sample) {
        this.peaks = WaveformCache.peaks(sample);
        drawnWidth = -1;
        drawnHeight = -1;
        requestLayout();
    }

    /**
     * Actualiza los eventos del patrón. Una lista nula o vacía hace que el
     * bloque vuelva a dibujar la forma de onda del sample.
     */
    public void setPatternEvents(List<PlaylistClipEvent> events) {
        List<PlaylistClipEvent> next = events == null ? null : List.copyOf(events);
        if (Objects.equals(patternEvents, next)) {
            return;
        }
        patternEvents = next;
        drawnWidth = -1;
        drawnHeight = -1;
        requestLayout();
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (canvas.getWidth() != w || canvas.getHeight() != h) {
            canvas.setWidth(w);
            canvas.setHeight(h);
            canvasClip.setWidth(w);
            canvasClip.setHeight(h);
            canvasClip.setArcWidth(CORNER_RADIUS * 2.0);
            canvasClip.setArcHeight(CORNER_RADIUS * 2.0);
        }
        double labelWidth = Math.max(0.0, w - 10.0);
        double labelHeight = Math.min(14.0, h);
        if (nameLabel.getWidth() != labelWidth || nameLabel.getHeight() != labelHeight
                || nameLabel.getLayoutX() != 5.0 || nameLabel.getLayoutY() != 2.0) {
            nameLabel.resizeRelocate(5.0, 2.0, labelWidth, labelHeight);
        }
        if (w != drawnWidth || h != drawnHeight) {
            drawnWidth = w;
            drawnHeight = h;
            redraw(w, h);
        }
    }

    private void redraw(double w, double h) {
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        drawGrid(g, w, h);

        if (patternEvents != null && !patternEvents.isEmpty()) {
            drawPatternEvents(g, w, h);
        } else {
            drawWaveform(g, w, h);
        }
    }

    private void drawGrid(GraphicsContext g, double w, double h) {
        double stepWidth = beatWidth / STEPS_PER_BEAT;
        g.setLineWidth(1.0);
        if (stepWidth >= 4.0) {
            g.setStroke(Color.color(1, 1, 1, 0.04));
            for (double x = stepWidth; x < w - 0.5; x += stepWidth) {
                double sx = Math.floor(x) + 0.5;
                g.strokeLine(sx, 0, sx, h);
            }
        }
        // Líneas de tiempo: un pulso cada beatWidth, igual que la rejilla.
        g.setStroke(Color.color(1, 1, 1, 0.11));
        for (double x = beatWidth; x < w - 0.5; x += beatWidth) {
            double sx = Math.floor(x) + 0.5;
            g.strokeLine(sx, 0, sx, h);
        }
    }

    private void drawPatternEvents(GraphicsContext g, double w, double h) {
        double minPitch = Double.POSITIVE_INFINITY;
        double maxPitch = Double.NEGATIVE_INFINITY;
        for (PlaylistClipEvent event : patternEvents) {
            minPitch = Math.min(minPitch, event.pitch());
            maxPitch = Math.max(maxPitch, event.pitch());
        }
        double pitchRange = maxPitch - minPitch;

        // Debajo del nombre queda la zona de notas, como en un mini piano roll.
        double top = Math.min(18.0, h * 0.42);
        double bottom = Math.max(top + 6.0, h - 4.0);
        double areaHeight = bottom - top;
        double noteHeight = Math.min(12.0, areaHeight);
        double travel = Math.max(0.0, areaHeight - noteHeight);

        double stepWidth = beatWidth / STEPS_PER_BEAT;
        for (PlaylistClipEvent event : patternEvents) {
            double x = event.startStep() * stepWidth;
            double width = Math.max(3.0, event.lengthSteps() * stepWidth);
            if (x >= w || x + width <= 0) {
                continue;
            }

            double pitchT = pitchRange > 0
                    ? (event.pitch() - minPitch) / pitchRange
                    : 0.5;
            double y = top + (1.0 - pitchT) * travel;

            double velocity = Math.max(0.0, Math.min(1.0, event.velocity()));
            double alpha = 0.55 + 0.40 * velocity;
            Color bright = accent.interpolate(Color.WHITE, 0.68);
            Color mid = accent.interpolate(Color.WHITE, 0.30);
            LinearGradient fill = new LinearGradient(0, y, 0, y + noteHeight,
                    false, CycleMethod.NO_CYCLE,
                    new Stop(0.0, bright.deriveColor(0, 1, 1, alpha)),
                    new Stop(1.0, mid.deriveColor(0, 1, 1, alpha)));

            double drawWidth = Math.max(1.0, width - 1.0);
            double drawHeight = Math.max(1.0, noteHeight - 1.0);
            g.setFill(fill);
            g.fillRoundRect(x + 0.5, y + 0.5, drawWidth, drawHeight, 3, 3);
            g.setStroke(bright.deriveColor(0, 1, 1, 0.88));
            g.setLineWidth(1.0);
            g.strokeRoundRect(x + 0.5, y + 0.5, drawWidth, drawHeight, 3, 3);
        }
    }

    private void drawWaveform(GraphicsContext g, double w, double h) {
        double mid = h / 2.0;
        g.setStroke(Color.color(1, 1, 1, 0.18));
        g.strokeLine(0, mid + 0.5, w, mid + 0.5);

        int cols = peaks.length / 2;
        if (cols <= 0) {
            return;
        }

        int pixels = Math.max(1, (int) Math.ceil(w));
        double[] top = new double[pixels];
        double[] bottom = new double[pixels];
        double amplitude = h * 0.42;

        for (int px = 0; px < pixels; px++) {
            int start = (int) ((long) px * cols / pixels);
            int end = (int) ((long) (px + 1) * cols / pixels);
            if (end <= start) {
                end = Math.min(cols, start + 1);
            }
            if (start >= cols) {
                start = cols - 1;
                end = cols;
            }
            float min = Float.MAX_VALUE;
            float max = -Float.MAX_VALUE;
            for (int c = start; c < end; c++) {
                float lo = peaks[c * 2];
                float hi = peaks[c * 2 + 1];
                if (lo < min) {
                    min = lo;
                }
                if (hi > max) {
                    max = hi;
                }
            }
            if (min > max) {
                min = 0f;
                max = 0f;
            }
            top[px] = mid - max * amplitude;
            bottom[px] = mid - min * amplitude;
        }

        LinearGradient fill = new LinearGradient(0, mid - amplitude, 0, mid + amplitude,
                false, CycleMethod.NO_CYCLE,
                new Stop(0.0, accent.interpolate(Color.WHITE, 0.45).deriveColor(0, 1, 1, 0.95)),
                new Stop(0.5, accent.deriveColor(0, 1, 1, 0.9)),
                new Stop(1.0, accent.deriveColor(0, 1, 0.9, 0.82)));

        g.setFill(fill);
        g.beginPath();
        g.moveTo(0.5, mid);
        for (int px = 0; px < pixels; px++) {
            g.lineTo(px + 0.5, top[px]);
        }
        for (int px = pixels - 1; px >= 0; px--) {
            g.lineTo(px + 0.5, bottom[px]);
        }
        g.closePath();
        g.fill();
    }

    private static String toCss(Color color) {
        return String.format(Locale.ROOT, "rgba(%d,%d,%d,%.3f)",
                (int) Math.round(color.getRed() * 255.0),
                (int) Math.round(color.getGreen() * 255.0),
                (int) Math.round(color.getBlue() * 255.0),
                color.getOpacity());
    }
}

package org.example.tunesfx.controller;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcTo;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.util.Duration;
import org.example.tunesfx.audio.PianoRollNote;
import org.example.tunesfx.audio.PlaylistItem;
import org.example.tunesfx.audio.Sample;
import org.example.tunesfx.audio.StepData;
import org.example.tunesfx.project.ProjectData;
import org.example.tunesfx.ui.PlaylistClipEvent;
import org.example.tunesfx.ui.PlaylistClipView;
import org.example.tunesfx.utils.Dialogs;
import org.example.tunesfx.utils.GlobalState;
import org.example.tunesfx.utils.Styles;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Lógica y estado de la Playlist: rejilla, bloques, reproducción, seek,
 * eventos visuales de los patrones y persistencia de sus datos.
 */
public class PlaylistController {

    private final ScrollPane playlistScrollPane;
    private final HBox timelineHeader;
    private final VBox trackHeadersContainer;
    private final Pane playlistGridContent;
    private final ListView<String> patternListView;
    private final Runnable onMarkDirty;
    private final Consumer<Boolean> onPlayingChanged;

    private static final double PLAYLIST_CORNER_RADIUS = 13.0;

    private final List<PlaylistItem> songData = new ArrayList<>();
    private Line playheadLine; // La línea visual del cursor
    private Timeline songTimeline; // El "reloj" maestro de la Playlist
    private double currentPlayheadX = 0; // Posición X actual del cursor
    private double previousPlayheadX = 0; // Para recordar dónde estábamos antes
    // Último bloque que arrancó cada patrón. Sirve para que el final de un
    // bloque antiguo no detenga a otro bloque del mismo patrón que ya empezó.
    private final Map<String, PlaylistItem> activePatternClips = new HashMap<>();

    // Variables para el diseño de la rejilla
    private final int CELL_WIDTH = 40;   // Ancho de cada celda de tiempo (1 tiempo/beat)
    private static final int BEATS_PER_BAR = 4; // Tiempos que forman un compás
    private final int TRACK_HEIGHT = 60; // Alto de cada pista
    private final int NUM_TRACKS = 40;   // Pistas iniciales
    private final int NUM_BEATS = 400;    // Celdas de tiempo iniciales (400 tiempos = 100 compases)

    // Variables para la gestión del ratón en la Playlist
    private double mouseAnchorX;
    private double mouseAnchorY;
    private double initialLayoutX;
    private double initialLayoutY;
    private boolean isResizing = false;
    private final double RESIZE_MARGIN = 10.0;
    // Detección de click vs drag en la rejilla de la Playlist
    private double gridPressedX;
    private double gridPressedY;
    private boolean gridPressed = false;
    private static final double DRAG_TOLERANCE_PX = 5.0;
    private long lastBlockCreationTime = 0;
    private int lastBlockCol = -1;
    private int lastBlockRow = -1;

    public PlaylistController(ScrollPane playlistScrollPane,
                              HBox timelineHeader,
                              VBox trackHeadersContainer,
                              Pane playlistGridContent,
                              ListView<String> patternListView,
                              Runnable onMarkDirty,
                              Consumer<Boolean> onPlayingChanged) {
        this.playlistScrollPane = playlistScrollPane;
        this.timelineHeader = timelineHeader;
        this.trackHeadersContainer = trackHeadersContainer;
        this.playlistGridContent = playlistGridContent;
        this.patternListView = patternListView;
        this.onMarkDirty = onMarkDirty != null ? onMarkDirty : () -> { };
        this.onPlayingChanged = onPlayingChanged != null ? onPlayingChanged : playing -> { };
    }

    /** Inicializa la rejilla visual, la línea de tiempo y los eventos de la Playlist. */
    public void initialize() {
        setupPlaylist();
        setupPlaylistCornerClip();
        enablePatternPainting();
        setupTimelineSeeking();
        initializeSongTimeline();
        setupPatternListViewContextMenu();
    }

    public void refreshAllPatterns() {
        if (playlistGridContent == null) {
            return;
        }
        Set<String> patterns = new HashSet<>();
        for (javafx.scene.Node node : playlistGridContent.getChildren()) {
            if (node.getUserData() instanceof PlaylistItem item
                    && item.getPatternName() != null && !item.getPatternName().isBlank()) {
                patterns.add(item.getPatternName());
            }
        }
        for (String pattern : patterns) {
            refreshPlaylistWaveform(pattern);
        }
    }

    /**
     * Actualiza el color de los bloques de la Playlist de un patrón cuando se
     * elige un color distinto en su fila del Channel Rack.
     */
    public void refreshPlaylistClipColor(String patternName) {
        if (patternName == null || patternName.isBlank() || playlistGridContent == null) {
            return;
        }
        ChannelRackController rack = GlobalState.getChannelRackController();
        ChannelRackRowController row = rack == null ? null : rack.findRowController(patternName);
        String color = row == null ? null : row.getClipColor();
        for (javafx.scene.Node node : playlistGridContent.getChildren()) {
            if (node instanceof PlaylistClipView clip
                    && node.getUserData() instanceof PlaylistItem item
                    && patternName.equals(item.getPatternName())) {
                clip.setClipColor(color);
            }
        }
    }

    public void addPatternFromSample(String patternName) {
        if (!patternListView.getItems().contains(patternName)) {
            patternListView.getItems().add(patternName);
            onMarkDirty.run();
        }
    }

    /**
     * Actualiza la representación de los bloques de la Playlist de un patrón
     * cuando cambia su fila en el Channel Rack, el Piano Roll o su sample.
     */
    public void refreshPlaylistWaveform(String patternName) {
        if (patternName == null || patternName.isBlank() || playlistGridContent == null) {
            return;
        }
        ChannelRackController rack = GlobalState.getChannelRackController();
        ChannelRackRowController row = rack == null ? null : rack.findRowController(patternName);
        Sample sample = row == null ? null : row.getSample();
        List<PlaylistClipEvent> events = row == null ? null : buildPatternEvents(row);
        for (javafx.scene.Node node : playlistGridContent.getChildren()) {
            if (node instanceof PlaylistClipView clip
                    && node.getUserData() instanceof PlaylistItem item
                    && patternName.equals(item.getPatternName())) {
                clip.setSample(sample);
                clip.setPatternEvents(events);
            }
        }
    }

    /**
     * Convierte el contenido actual de una fila en eventos visuales: pasos
     * activos del Channel Rack o notas del Piano Roll. Las duraciones se
     * calculan como suenan realmente (longitud del sample, durationFactor,
     * pitch y corte mono al siguiente disparo).
     */
    private static List<PlaylistClipEvent> buildPatternEvents(ChannelRackRowController row) {
        List<PlaylistClipEvent> events = new ArrayList<>();
        if (row == null) {
            return events;
        }

        double bpm = Math.max(1.0, GlobalState.getBpm());
        double stepSeconds = (60.0 / bpm) / 4.0;
        Sample sample = row.getSample();

        if (row.hasPianoRoll()) {
            List<PianoRollNote> notes = row.getPianoRollNotes();
            if (notes.isEmpty()) {
                return events;
            }
            List<Integer> starts = new ArrayList<>();
            for (PianoRollNote note : notes) {
                if (!starts.contains(note.getStartStep())) {
                    starts.add(note.getStartStep());
                }
            }
            Collections.sort(starts);

            for (PianoRollNote note : notes) {
                int startStep = note.getStartStep();
                double pitch = Math.pow(2.0, note.getSemitoneOffset() / 12.0);
                double lengthSteps = note.getLengthSteps();
                if (sample != null && sample.getLength() > 0) {
                    double sampleSeconds = sample.getLength() / 44100.0;
                    double noteSeconds = note.getLengthSteps() * stepSeconds;
                    double factor = sampleSeconds > 0
                            ? Math.max(0.01, Math.min(1.0, noteSeconds / sampleSeconds))
                            : 1.0;
                    factor *= row.getPianoRollDurationFactor();
                    lengthSteps = effectiveSampleSeconds(sample, factor, pitch) / stepSeconds;
                }
                if (row.isMono()) {
                    Integer nextStart = nextStartStep(starts, startStep);
                    if (nextStart != null) {
                        lengthSteps = Math.min(lengthSteps, nextStart - startStep);
                    }
                }
                events.add(new PlaylistClipEvent(startStep, Math.max(0.05, lengthSteps),
                        note.getSemitoneOffset(), note.getVelocity()));
            }
            return events;
        }

        List<Integer> activeSteps = new ArrayList<>();
        for (int i = 0; i < row.getStepCount(); i++) {
            StepData data = row.getStepData(i);
            if (data != null && data.isActive()) {
                activeSteps.add(i);
            }
        }
        for (int idx = 0; idx < activeSteps.size(); idx++) {
            int step = activeSteps.get(idx);
            StepData data = row.getStepData(step);
            double delay = Math.max(0.0, Math.min(1.0, data.getDelay()));
            double startStep = step + delay;
            double lengthSteps = 1.0;
            if (sample != null && sample.getLength() > 0) {
                double seconds = effectiveSampleSeconds(sample,
                        data.getDurationFactor(), data.getPitchMultiplier());
                lengthSteps = seconds / stepSeconds;
            }
            if (row.isMono() && idx + 1 < activeSteps.size()) {
                double nextStep = activeSteps.get(idx + 1);
                lengthSteps = Math.min(lengthSteps, nextStep - startStep);
            }
            events.add(new PlaylistClipEvent(startStep, Math.max(0.05, lengthSteps),
                    data.getSemitoneOffset(), data.getVolume()));
        }
        return events;
    }

    private static Integer nextStartStep(List<Integer> sortedStarts, int current) {
        for (Integer start : sortedStarts) {
            if (start > current) {
                return start;
            }
        }
        return null;
    }

    /** Duración real en segundos de un sample tras el envelope y el pitch. */
    private static double effectiveSampleSeconds(Sample sample, double durationFactor,
                                                 double pitchMultiplier) {
        if (sample == null || sample.getLength() <= 0 || pitchMultiplier <= 0) {
            return 0.0;
        }
        int length = sample.getLength();
        int targetLength = (int) (length * Math.max(0.0, Math.min(1.0, durationFactor)));
        if (targetLength < 100) {
            targetLength = 100;
        }
        if (targetLength > length) {
            targetLength = length;
        }
        return (targetLength / 44100.0) / pitchMultiplier;
    }

    private void setupPlaylist() {
        timelineHeader.getChildren().clear();
        trackHeadersContainer.getChildren().clear();
        playlistGridContent.getChildren().clear();
        double totalWidth = NUM_BEATS * CELL_WIDTH;
        double totalHeight = NUM_TRACKS * TRACK_HEIGHT;
        playlistGridContent.setMinWidth(totalWidth);
        playlistGridContent.setPrefSize(totalWidth, totalHeight);
        // --- 1. GENERAR TIMELINE (Eje X) ---
        for (int i = 1; i <= NUM_BEATS; i++) {
            Label barLabel = new Label(String.valueOf(i));
            barLabel.setPrefWidth(CELL_WIDTH);
            barLabel.setMinWidth(CELL_WIDTH);
            barLabel.setAlignment(Pos.CENTER);
            barLabel.setStyle("-fx-text-fill: #888888; -fx-font-size: 10px; -fx-border-color: #333333; -fx-border-width: 0 1 0 0;");
            timelineHeader.getChildren().add(barLabel);
            boolean isBarLine = (i % BEATS_PER_BAR == 0);
            Line vLine = new Line(i * CELL_WIDTH, 0, i * CELL_WIDTH, totalHeight);
            vLine.setStroke(Color.web(isBarLine ? "#3A3A3A" : "#242424"));
            if (!isBarLine) {
                vLine.getStrokeDashArray().addAll(2d, 2d);
            }
            playlistGridContent.getChildren().add(vLine);
        }

        // --- 2. GENERAR TRACK HEADERS (Eje Y) ---
        for (int j = 0; j < NUM_TRACKS; j++) {
            Label trackLabel = new Label("Track " + (j + 1));
            trackLabel.setPrefHeight(TRACK_HEIGHT);
            trackLabel.setMinHeight(TRACK_HEIGHT);
            trackLabel.setMaxWidth(Double.MAX_VALUE);
            trackLabel.setPadding(new Insets(0, 0, 0, 10));
            trackLabel.setAlignment(Pos.CENTER_LEFT);
            String bg = (j % 2 == 0) ? "#262626" : "#232323";
            trackLabel.setStyle("-fx-text-fill: #aaaaaa; -fx-background-color: " + bg + "; -fx-border-color: #1A1A1A; -fx-border-width: 0 0 1 0;");
            // Menú contextual para el track
            ContextMenu trackMenu = new ContextMenu();
            MenuItem renameItem = new MenuItem("Rename track");

            renameItem.setOnAction(e -> {
                TextInputDialog dialog = new TextInputDialog(trackLabel.getText());
                dialog.setTitle("Rename");
                dialog.setHeaderText(null);
                dialog.setContentText("New name:");
                dialog.setGraphic(null);
                try {
                    DialogPane dialogPane = dialog.getDialogPane();
                    Styles.apply(dialogPane);
                    dialogPane.getStyleClass().add("my-dialog");
                    Dialogs.applyEnglishButtons(dialogPane);
                } catch (Exception ex) {
                }
                dialog.showAndWait().ifPresent(newName -> {
                    if (!newName.trim().isEmpty()) {
                        trackLabel.setText(newName);
                        onMarkDirty.run();
                    }
                });
            });

            trackMenu.getItems().add(renameItem);
            trackLabel.setContextMenu(trackMenu);
            trackLabel.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && e.getButton() == MouseButton.PRIMARY) {
                    renameItem.fire();
                }
            });
            trackHeadersContainer.getChildren().add(trackLabel);
            Line hLine = new Line(0, (j + 1) * TRACK_HEIGHT, totalWidth, (j + 1) * TRACK_HEIGHT);
            hLine.setStroke(Color.web("#1A1A1A"));

            playlistGridContent.getChildren().add(hLine);
        }
        playheadLine = new Line(0, 0, 0, totalHeight);
        playheadLine.setStroke(Color.RED);
        playheadLine.setStrokeWidth(2);
        playheadLine.setOpacity(0.8);
        playheadLine.setMouseTransparent(true);

        playlistGridContent.getChildren().add(playheadLine);
    }

    /**
     * Recorta la esquina inferior derecha del ScrollPane de la Playlist con el mismo
     * radio que el panel redondeado, para que el contenido no forme un pico cuadrado.
     */
    private void setupPlaylistCornerClip() {
        javafx.scene.shape.Path clip = new javafx.scene.shape.Path();
        clip.setFill(Color.BLACK);
        Runnable updateClip = () -> {
            double width = playlistScrollPane.getWidth();
            double height = playlistScrollPane.getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            double radius = Math.min(PLAYLIST_CORNER_RADIUS, Math.min(width, height) / 2.0);
            clip.getElements().setAll(
                    new MoveTo(0, 0),
                    new LineTo(width, 0),
                    new LineTo(width, height - radius),
                    new ArcTo(radius, radius, 0,
                            width - radius, height, false, true),
                    new LineTo(0, height),
                    new ClosePath()
            );
        };
        playlistScrollPane.widthProperty().addListener((obs, oldValue, newValue) -> updateClip.run());
        playlistScrollPane.heightProperty().addListener((obs, oldValue, newValue) -> updateClip.run());
        updateClip.run();
        playlistScrollPane.setClip(clip);
    }

    /**
     * Clic sobre la regla de tiempos: coloca ahí la línea roja y empieza a
     * reproducir desde ese punto. La regla está en el mismo GridPane que la
     * rejilla, así que su X coincide con la posición real de la Playlist.
     */
    private void setupTimelineSeeking() {
        timelineHeader.setCursor(javafx.scene.Cursor.CROSSHAIR);
        Tooltip.install(timelineHeader, new Tooltip("Click to play from here"));
        timelineHeader.setOnMousePressed(event -> {
            if (event.getButton() != MouseButton.PRIMARY) {
                return;
            }
            seekTo(event.getX());
            event.consume();
        });
    }

    private void enablePatternPainting() {
        playlistGridContent.setOnMousePressed(event -> {
            if (event.getButton() != javafx.scene.input.MouseButton.PRIMARY) return;
            gridPressedX = event.getX();
            gridPressedY = event.getY();
            gridPressed = true;
        });
        playlistGridContent.setOnMouseReleased(event -> {
            if (event.getButton() != javafx.scene.input.MouseButton.PRIMARY) return;
            if (!gridPressed) return;
            double dx = Math.abs(event.getX() - gridPressedX);
            double dy = Math.abs(event.getY() - gridPressedY);
            if (dx < DRAG_TOLERANCE_PX && dy < DRAG_TOLERANCE_PX) {
                String selectedPattern = patternListView.getSelectionModel().getSelectedItem();
                if (selectedPattern != null) {
                    int beatIndex = (int) (gridPressedX / CELL_WIDTH);
                    int rowIndex = (int) (gridPressedY / TRACK_HEIGHT);
                    long now = System.currentTimeMillis();
                    if (beatIndex == lastBlockCol && rowIndex == lastBlockRow
                            && (now - lastBlockCreationTime) < 150) {
                        gridPressed = false;
                        return;
                    }
                    lastBlockCol = beatIndex;
                    lastBlockRow = rowIndex;
                    lastBlockCreationTime = now;
                    double snapX = beatIndex * CELL_WIDTH;
                    double snapY = rowIndex * TRACK_HEIGHT;
                    createClip(selectedPattern, snapX, snapY);
                } else {
                    // Sin patrón seleccionado, un clic en la rejilla también
                    // sirve para saltar a ese punto de la canción.
                    seekTo(gridPressedX);
                }
            }
            gridPressed = false;
        });
    }

    /**
     * Mueve el cursor a la posición indicada y reproduce la canción desde ahí.
     * Si el punto cae dentro de un bloque, el patrón continúa desde el paso
     * correspondiente en lugar de empezar desde el principio.
     */
    private void seekTo(double x) {
        if (playheadLine == null) {
            return;
        }

        double totalWidth = NUM_BEATS * CELL_WIDTH;
        double seekX = Math.max(0.0, Math.min(totalWidth - 0.001, x));

        stopPatternPlayback();
        currentPlayheadX = seekX;
        previousPlayheadX = seekX;
        playheadLine.setStartX(seekX);
        playheadLine.setEndX(seekX);

        startPatternsAt(seekX);

        if (songTimeline == null) {
            initializeSongTimeline();
        }
        if (songTimeline.getStatus() != Animation.Status.RUNNING) {
            songTimeline.play();
            onPlayingChanged.accept(true);
        }
    }

    /** Arranca los bloques que están sonando en la posición indicada. */
    private void startPatternsAt(double x) {
        ChannelRackController rack = GlobalState.getChannelRackController();
        if (rack == null) {
            return;
        }

        for (PlaylistItem item : songData) {
            double startX = (item.getStartBeat() - 1) * CELL_WIDTH;
            double endX = startX + (item.getDurationBars() * CELL_WIDTH * BEATS_PER_BAR);
            // En el inicio exacto lo deja al siguiente tick, para no dispararlo
            // dos veces (la colisión normal también lo detecta).
            if (x > startX && x < endX) {
                double offsetBeats = (x - startX) / CELL_WIDTH;
                activePatternClips.put(item.getPatternName(), item);
                rack.playSoundByName(item.getPatternName(),
                        offsetBeats * BEATS_PER_BAR);
            }
        }
    }

    private void stopPatternPlayback() {
        activePatternClips.clear();
        ChannelRackController rack = GlobalState.getChannelRackController();
        if (rack != null) {
            rack.stopAllPatternPlayback();
        }
    }

    private void createClip(String patternName, double x, double y) {
        int durationBars = 1;

        if (GlobalState.getChannelRackController() != null) {
            ChannelRackRowController row = GlobalState.getChannelRackController().findRowController(patternName);
            if (row != null) {
                int lastStep = row.getLastActiveStepIndex();
                if (lastStep >= 0) {
                    durationBars = (lastStep / 16) + 1;
                }
            }
        }

        int beatIndex = (int) Math.round(x / CELL_WIDTH);
        if (beatIndex < 0) beatIndex = 0;

        int trackIndex = (int) (y / TRACK_HEIGHT);

        PlaylistItem item = new PlaylistItem(patternName, beatIndex + 1, trackIndex);
        item.setDurationBars(durationBars);
        songData.add(item);

        renderClip(item);
        onMarkDirty.run();
    }

    /**
     * Crea el nodo visual de un bloque de la Playlist a partir de su modelo.
     * Se usa tanto al pintar un bloque nuevo como al restaurar un proyecto.
     */
    private void renderClip(PlaylistItem item) {
        double initialWidth = item.getDurationBars() * (CELL_WIDTH * BEATS_PER_BAR);
        double snapX = (item.getStartBeat() - 1) * CELL_WIDTH;
        double snapY = item.getTrackIndex() * TRACK_HEIGHT;

        ChannelRackController rack = GlobalState.getChannelRackController();
        ChannelRackRowController row = rack == null ? null
                : rack.findRowController(item.getPatternName());
        Sample sample = row == null ? null : row.getSample();

        String clipColor = row == null ? null : row.getClipColor();
        List<PlaylistClipEvent> patternEvents = row == null ? null : buildPatternEvents(row);
        PlaylistClipView clipContainer = new PlaylistClipView(
                item.getPatternName(), sample, CELL_WIDTH, clipColor, patternEvents);

        clipContainer.setMinWidth(initialWidth);
        clipContainer.setPrefWidth(initialWidth);
        clipContainer.setMaxWidth(initialWidth);

        clipContainer.setMinHeight(TRACK_HEIGHT);
        clipContainer.setPrefHeight(TRACK_HEIGHT);
        clipContainer.setMaxHeight(TRACK_HEIGHT);
        clipContainer.setLayoutX(snapX);
        clipContainer.setLayoutY(snapY);
        clipContainer.setUserData(item);

        // LÓGICA DE INTERACCIÓN (MOUSE EVENTS)

        // --- 1. MOUSE MOVED (Cambiar cursor) ---
        clipContainer.setOnMouseMoved(e -> {
            if (e.getX() > clipContainer.getWidth() - RESIZE_MARGIN) {
                clipContainer.setCursor(javafx.scene.Cursor.H_RESIZE);
            } else {
                clipContainer.setCursor(javafx.scene.Cursor.HAND);
            }
        });
        // --- 2. MOUSE PRESSED (Iniciar acción) ---
        clipContainer.setOnMousePressed(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                mouseAnchorX = e.getSceneX();
                mouseAnchorY = e.getSceneY();
                initialLayoutX = clipContainer.getLayoutX();
                initialLayoutY = clipContainer.getLayoutY();
                isResizing = (e.getX() > clipContainer.getWidth() - RESIZE_MARGIN);
                clipContainer.toFront();
                e.consume();
            }
        });
        // --- 3. MOUSE DRAGGED (Arrastrar) ---
        clipContainer.setOnMouseDragged(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                if (isResizing) {
                    // MODO REDIMENSIONAR
                    double newWidth = e.getX();
                    clipContainer.setMaxWidth(newWidth);
                    if (newWidth < CELL_WIDTH) newWidth = CELL_WIDTH;
                    clipContainer.setPrefWidth(newWidth);
                } else {
                    // MODO MOVER
                    double dragX = e.getSceneX() - mouseAnchorX;
                    double dragY = e.getSceneY() - mouseAnchorY;

                    clipContainer.setLayoutX(initialLayoutX + dragX);
                    clipContainer.setLayoutY(initialLayoutY + dragY);
                }
                e.consume();
            }
        });
        // --- 4. MOUSE RELEASED (Soltar y Ajustar a Rejilla - SNAP) ---
        clipContainer.setOnMouseReleased(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {

                if (isResizing) {
                    double currentWidth = clipContainer.getPrefWidth();

                    int numBeats = (int) Math.round(currentWidth / CELL_WIDTH);
                    if (numBeats < 1) numBeats = 1;

                    double snappedWidth = numBeats * CELL_WIDTH;
                    clipContainer.setPrefWidth(snappedWidth);
                    clipContainer.setMinWidth(snappedWidth);
                    clipContainer.setMaxWidth(snappedWidth);

                    item.setDurationBars(numBeats / (double) BEATS_PER_BAR);

                } else {
                    double rawX = clipContainer.getLayoutX();
                    double rawY = clipContainer.getLayoutY();

                    int finalBeat = (int) Math.round(rawX / CELL_WIDTH);
                    if (finalBeat < 0) finalBeat = 0;
                    double snappedX = finalBeat * CELL_WIDTH;

                    int finalRow = (int) Math.round(rawY / TRACK_HEIGHT);
                    if (finalRow < 0) finalRow = 0;
                    if (finalRow >= NUM_TRACKS) finalRow = NUM_TRACKS - 1;
                    double snappedY = finalRow * TRACK_HEIGHT;

                    clipContainer.setLayoutX(snappedX);
                    clipContainer.setLayoutY(snappedY);

                    item.setStartBeat(finalBeat + 1);
                    item.setTrackIndex(finalRow);
                }
                onMarkDirty.run();
            }
        });
        // --- 5. CLIC DERECHO (Borrar) ---
        clipContainer.addEventFilter(MouseEvent.MOUSE_CLICKED, e -> {
            if (e.getButton() == MouseButton.SECONDARY) {
                playlistGridContent.getChildren().remove(clipContainer);
                songData.remove(item);
                onMarkDirty.run();
                e.consume();
            }
        });
        playlistGridContent.getChildren().add(clipContainer);
    }

    private void initializeSongTimeline() {
        songTimeline = new Timeline(new KeyFrame(Duration.millis(20), e -> {
            updatePlayhead();
        }));
        songTimeline.setCycleCount(Animation.INDEFINITE);
    }

    private void updatePlayhead() {
        double bpm = GlobalState.getBpm();
        double oldX = currentPlayheadX;

        double pixelsPerTick = ((bpm / 60.0) * CELL_WIDTH) / 50.0;

        currentPlayheadX += pixelsPerTick;

        checkCollisions(oldX, currentPlayheadX);

        double totalWidth = NUM_BEATS * CELL_WIDTH;
        if (currentPlayheadX >= totalWidth) {
            currentPlayheadX = 0;
            previousPlayheadX = 0;
        }

        playheadLine.setStartX(currentPlayheadX);
        playheadLine.setEndX(currentPlayheadX);
    }

    private void checkCollisions(double oldX, double newX) {
        // Primero se cierran los bloques que terminan y después se arrancan
        // los que empiezan. Si dos bloques del mismo patrón son consecutivos,
        // el stop del anterior no debe cancelar al que acaba de empezar.
        for (PlaylistItem item : songData) {
            double itemEndX = (item.getStartBeat() - 1) * CELL_WIDTH
                    + (item.getDurationBars() * CELL_WIDTH * BEATS_PER_BAR);
            if (itemEndX >= oldX && itemEndX < newX) {
                stopPattern(item);
            }
        }
        for (PlaylistItem item : songData) {
            double itemStartX = (item.getStartBeat() - 1) * CELL_WIDTH;
            if (itemStartX >= oldX && itemStartX < newX) {
                triggerPattern(item);
            }
        }
    }

    // MÉTODO PARA PARAR EL PATRÓN
    private void stopPattern(PlaylistItem item) {
        String name = item.getPatternName();
        // Si otro bloque del mismo patrón ya arrancó, este final es de un
        // bloque anterior y no debe silenciar al que está sonando ahora.
        if (activePatternClips.get(name) != item) {
            return;
        }
        activePatternClips.remove(name);
        ChannelRackController rack = GlobalState.getChannelRackController();
        if (rack != null) {
            rack.stopSoundByName(name);
        }
    }

    private void triggerPattern(PlaylistItem item) {
        activePatternClips.put(item.getPatternName(), item);
        // Pedimos al Channel Rack que suene
        ChannelRackController rack = GlobalState.getChannelRackController();
        if (rack != null) {
            // Sonido
            rack.playSoundByName(item.getPatternName());
        }
    }

    // Menú contextual de la lista de patterns
    private void setupPatternListViewContextMenu() {
        patternListView.setCellFactory(lv -> {
            ListCell<String> cell = new ListCell<>();
            ContextMenu contextMenu = new ContextMenu();
            MenuItem deleteItem = new MenuItem("Delete pattern");
            deleteItem.setStyle("-fx-text-fill: #ff5555;");
            deleteItem.setOnAction(event -> {
                String itemToRemove = cell.getItem();
                if (itemToRemove != null) {
                    patternListView.getItems().remove(itemToRemove);
                    onMarkDirty.run();
                }
            });

            contextMenu.getItems().add(deleteItem);
            cell.textProperty().bind(cell.itemProperty());
            cell.emptyProperty().addListener((obs, wasEmpty, isNowEmpty) -> {
                if (isNowEmpty) {
                    cell.setContextMenu(null);
                } else {
                    cell.setContextMenu(contextMenu);
                }
            });
            return cell;
        });
    }

    /** Indica si la canción se está reproduciendo en este momento. */
    public boolean isPlaying() {
        return songTimeline != null && songTimeline.getStatus() == Animation.Status.RUNNING;
    }

    /** Alterna entre reproducir y pausar la canción desde el playhead actual. */
    public void togglePlayback() {
        if (songTimeline == null) initializeSongTimeline();

        if (songTimeline.getStatus() == Animation.Status.RUNNING) {
            songTimeline.pause();
            // Los patrones se programan con PauseTransition independientes del
            // timeline: hay que pararlos también al pausar o seguirían sonando.
            stopPatternPlayback();
            onPlayingChanged.accept(false);
        } else {
            songTimeline.play();
            startPatternsAt(currentPlayheadX);
            onPlayingChanged.accept(true);
        }
    }

    /** Detiene la reproducción y devuelve el cursor al inicio de la Playlist. */
    public void stopPlayback() {
        if (songTimeline == null) {
            return;
        }
        songTimeline.stop();
        stopPatternPlayback();
        currentPlayheadX = 0;
        previousPlayheadX = 0;
        playheadLine.setStartX(0);
        playheadLine.setEndX(0);
        onPlayingChanged.accept(false);
    }

    public List<PlaylistItem> getSongData() {
        return songData;
    }

    public List<String> capturePatterns() {
        List<String> patterns = new ArrayList<>();
        for (String pattern : patternListView.getItems()) {
            if (pattern != null) {
                patterns.add(pattern);
            }
        }
        return patterns;
    }

    public List<String> captureTrackNames() {
        List<String> names = new ArrayList<>();
        for (javafx.scene.Node node : trackHeadersContainer.getChildren()) {
            if (node instanceof Label label) {
                names.add(label.getText());
            }
        }
        return names;
    }

    public List<ProjectData.ClipData> captureClips() {
        List<ProjectData.ClipData> clips = new ArrayList<>();
        for (PlaylistItem item : songData) {
            ProjectData.ClipData clip = new ProjectData.ClipData();
            clip.patternName = item.getPatternName();
            clip.startBeat = item.getStartBeat();
            clip.trackIndex = item.getTrackIndex();
            clip.durationBars = item.getDurationBars();
            clips.add(clip);
        }
        return clips;
    }

    public void restorePatterns(List<String> patterns) {
        patternListView.getItems().clear();
        if (patterns == null) {
            return;
        }
        for (String pattern : patterns) {
            if (pattern != null && !pattern.isBlank()
                    && !patternListView.getItems().contains(pattern)) {
                patternListView.getItems().add(pattern);
            }
        }
    }

    public void clearClips() {
        songData.clear();
        clearClipNodes();
    }

    private void clearClipNodes() {
        playlistGridContent.getChildren().removeIf(node -> node.getUserData() instanceof PlaylistItem);
    }

    public void restoreClips(List<ProjectData.ClipData> clips) {
        if (clips == null) {
            return;
        }
        for (ProjectData.ClipData clip : clips) {
            if (clip == null || clip.patternName == null || clip.patternName.isBlank()) {
                continue;
            }
            if (!patternListView.getItems().contains(clip.patternName)) {
                patternListView.getItems().add(clip.patternName);
            }
            PlaylistItem item = new PlaylistItem(clip.patternName,
                    Math.max(1, clip.startBeat), Math.max(0, clip.trackIndex));
            item.setDurationBars(clip.durationBars > 0 ? clip.durationBars : 1.0);
            songData.add(item);
            renderClip(item);
        }
    }

    public void restoreTrackNames(List<String> names) {
        if (names == null) {
            return;
        }
        int trackCount = Math.min(names.size(), trackHeadersContainer.getChildren().size());
        for (int i = 0; i < trackCount; i++) {
            if (trackHeadersContainer.getChildren().get(i) instanceof Label label) {
                String name = names.get(i);
                if (name != null && !name.isBlank()) {
                    label.setText(name);
                }
            }
        }
    }
}

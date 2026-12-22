package org.example.tunesfx.controller;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.example.tunesfx.audio.PianoRollNote;
import org.example.tunesfx.audio.Sample;
import org.example.tunesfx.audio.SamplePlayer;
import org.example.tunesfx.audio.StepData;
import org.example.tunesfx.utils.GlobalState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * El eje vertical corresponde al tono (cuatro octavas en torno a la muestra original),
 * mientras que el eje horizontal representa el tiempo, medido en pasos de semicorchea (8 compases). Las notas pueden
 * dibujarse, desplazarse, redimensionarse y eliminarse mediante el ratón. Al cerrar la ventana o guardar mediante el botón,
 * el patrón se aplica a la fila correspondiente en el Channel Rack, sustituyendo su patrón de pasos.
 */
public class PianoRollController {

    public static final int MAX_STEPS = 128;
    private static final int STEPS_PER_BAR = 16;
    private static final double CELL_WIDTH = 24.0;
    private static final double ROW_HEIGHT = 18.0;
    private static final double KEY_COLUMN_WIDTH = 88.0;
    private static final int HIGHEST_SEMITONE = 24;
    private static final int LOWEST_SEMITONE = -24;
    private static final int ROW_COUNT = HIGHEST_SEMITONE - LOWEST_SEMITONE + 1;
    private static final int RESIZE_EDGE = 8;
    private static final double FALLBACK_VELOCITY_HEIGHT = 120.0;
    private static final double MIN_VELOCITY_BAR_HEIGHT = 3.0;

    private static final String[] NOTE_NAMES = {
            "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
    };

    @FXML private Label titleLabel;
    @FXML private Label statusLabel;
    @FXML private VBox pianoKeys;
    @FXML private Pane gridPane;
    @FXML private Pane velocityPane;
    @FXML private Button previewButton;
    @FXML private ScrollPane keysScroll;
    @FXML private ScrollPane gridScroll;
    @FXML private ScrollPane velocityScroll;
    @FXML private VBox velocityLane;
    @FXML private Region keysSpacer;
    @FXML private Region velocityLeftSpacer;
    @FXML private Region velocitySpacer;

    private final List<PianoRollNote> notes = new ArrayList<>();
    private final List<Region> noteNodes = new ArrayList<>();
    private final List<Region> velocityNodes = new ArrayList<>();
    private final Object previewVoiceOwner = new Object();

    private ChannelRackRowController row;
    private Line playheadLine;

    private PianoRollNote draftNote;
    private Region draftNode;
    private int draftStartStep;

    private PianoRollNote draggingNote;
    private Region draggingNode;
    private double dragAnchorSceneX;
    private double dragAnchorSceneY;
    private int dragStartStep;
    private int dragStartLength;
    private int dragStartOffset;
    private boolean dragResizing;

    private PianoRollNote velocityDraggingNote;

    private Timeline previewTimeline;
    private int previewStep;
    private boolean previewEnabled = true;
    private boolean modified;
    private boolean initialViewCentered;

    @FXML
    public void initialize() {
        buildKeyboard();
        buildGrid();
        setupScrollSynchronization();

        gridPane.setOnMousePressed(this::handleGridPressed);
        gridPane.setOnMouseDragged(this::handleGridDragged);
        gridPane.setOnMouseReleased(this::handleGridReleased);

        if (velocityPane != null) {
            velocityPane.setOnMousePressed(this::handleVelocityPressed);
            velocityPane.setOnMouseDragged(this::handleVelocityDragged);
            velocityPane.setOnMouseReleased(this::handleVelocityReleased);
            velocityPane.heightProperty().addListener(
                    (observable, oldValue, newValue) -> refreshVelocityLane());
        }
    }

    /** Connects the editor to a Channel Rack row and loads its current notes. */
    public void init(ChannelRackRowController row) {
        this.row = row;
        titleLabel.setText("Piano Roll - " + row.getTrackName());

        notes.clear();
        for (PianoRollNote note : row.getPianoRollNotes()) {
            notes.add(note.copy());
        }
        for (PianoRollNote note : notes) {
            addNoteNode(note);
        }
        refreshVelocityLane();
        updateStatus();
    }

    public void setPreviewEnabled(boolean enabled) {
        this.previewEnabled = enabled;
    }

    public void requestFocus() {
        gridPane.requestFocus();
    }

    /** True when the user changed the pattern (so closing should apply it). */
    public boolean isModified() {
        return modified;
    }

    /** Copies of the current notes, ready to be stored in the row/project. */
    public List<PianoRollNote> getNotes() {
        List<PianoRollNote> copy = new ArrayList<>(notes.size());
        for (PianoRollNote note : notes) {
            copy.add(note.copy());
        }
        return copy;
    }

    /** Applies the melody to the Channel Rack row (the row now uses it). */
    public void applyToChannelRack() {
        if (row != null) {
            row.setPianoRollNotes(getNotes());
        }
    }

    public void stopPreview() {
        if (previewTimeline != null) {
            previewTimeline.stop();
            previewTimeline = null;
        }
        SamplePlayer.stopAll(previewVoiceOwner);
        if (playheadLine != null) {
            playheadLine.setVisible(false);
        }
        if (previewButton != null) {
            previewButton.setText("Play");
        }
    }

    @FXML
    private void handleTogglePreview() {
        if (previewTimeline != null && previewTimeline.getStatus() == Animation.Status.RUNNING) {
            stopPreview();
            return;
        }
        startPreview();
    }

    @FXML
    private void handleClear() {
        stopPreview();
        for (Region node : new ArrayList<>(noteNodes)) {
            gridPane.getChildren().remove(node);
        }
        noteNodes.clear();
        notes.clear();
        draftNote = null;
        draftNode = null;
        draggingNote = null;
        draggingNode = null;
        velocityDraggingNote = null;
        modified = true;
        refreshVelocityLane();
        updateStatus();
    }

    @FXML
    private void handleApplyAndClose() {
        if (gridPane.getScene() != null) {
            ((Stage) gridPane.getScene().getWindow()).close();
        }
    }

    // --------------------------------------------------------------- keyboard

    private void buildKeyboard() {
        pianoKeys.getChildren().clear();
        for (int semitone = HIGHEST_SEMITONE; semitone >= LOWEST_SEMITONE; semitone--) {
            Label key = new Label(noteName(semitone));
            key.setAlignment(Pos.CENTER_LEFT);
            key.setMinSize(KEY_COLUMN_WIDTH, ROW_HEIGHT);
            key.setPrefSize(KEY_COLUMN_WIDTH, ROW_HEIGHT);
            key.setMaxSize(KEY_COLUMN_WIDTH, ROW_HEIGHT);
            key.getStyleClass().add("piano-roll-key");
            key.getStyleClass().add(isBlackKey(semitone)
                    ? "piano-roll-key-black"
                    : "piano-roll-key-white");
            if (Math.floorMod(semitone, 12) == 0) {
                key.getStyleClass().add("piano-roll-key-c");
            }
            final int offset = semitone;
            key.setOnMousePressed(event -> previewPitch(offset, 2));
            pianoKeys.getChildren().add(key);
        }
        pianoKeys.setMinHeight(ROW_COUNT * ROW_HEIGHT);
        pianoKeys.setPrefHeight(ROW_COUNT * ROW_HEIGHT);
        pianoKeys.setMaxHeight(ROW_COUNT * ROW_HEIGHT);
    }

    private String noteName(int semitone) {
        int midi = 72 + semitone; // The sample's original pitch is treated as C5.
        int pitchClass = Math.floorMod(midi, 12);
        int octave = midi / 12 - 1;
        return NOTE_NAMES[pitchClass] + octave;
    }

    private boolean isBlackKey(int semitone) {
        int pitchClass = Math.floorMod(72 + semitone, 12);
        return pitchClass == 1 || pitchClass == 3 || pitchClass == 6
                || pitchClass == 8 || pitchClass == 10;
    }

    // ------------------------------------------------------------------- grid

    /**
     * Keeps the piano keys vertically aligned with the note grid and centers
     * the initial view around the existing melody (or the original pitch when
     * the pattern is empty).
     */
    private void setupScrollSynchronization() {
        if (keysScroll != null && gridScroll != null) {
            keysScroll.vvalueProperty().bindBidirectional(gridScroll.vvalueProperty());
            gridScroll.viewportBoundsProperty().addListener((observable, oldBounds, bounds) -> {
                if (!initialViewCentered && bounds.getHeight() > 0) {
                    initialViewCentered = true;
                    centerInitialView();
                }
            });
        }
        if (velocityScroll != null && gridScroll != null) {
            velocityScroll.hvalueProperty().bindBidirectional(gridScroll.hvalueProperty());
        }
        if (keysSpacer != null && gridScroll != null) {
            // The grid has a horizontal scrollbar; extend the keys column by
            // that same amount so both vertical scroll ranges match exactly.
            keysSpacer.prefHeightProperty().bind(Bindings.createDoubleBinding(() ->
                            Math.max(0.0, gridScroll.getHeight()
                                    - gridScroll.getViewportBounds().getHeight()),
                    gridScroll.heightProperty(), gridScroll.viewportBoundsProperty()));
            keysSpacer.minHeightProperty().bind(keysSpacer.prefHeightProperty());
            keysSpacer.maxHeightProperty().bind(keysSpacer.prefHeightProperty());
        }
        if (velocitySpacer != null && gridScroll != null) {
            // Compensate for the grid's vertical scrollbar so the velocity lane
            // keeps the exact same horizontal scroll range.
            velocitySpacer.prefWidthProperty().bind(Bindings.createDoubleBinding(() ->
                            Math.max(0.0, gridScroll.getWidth()
                                    - gridScroll.getViewportBounds().getWidth()),
                    gridScroll.widthProperty(), gridScroll.viewportBoundsProperty()));
            velocitySpacer.minWidthProperty().bind(velocitySpacer.prefWidthProperty());
            velocitySpacer.maxWidthProperty().bind(velocitySpacer.prefWidthProperty());
        }
        if (velocityLeftSpacer != null && keysScroll != null) {
            velocityLeftSpacer.prefWidthProperty().bind(keysScroll.widthProperty());
            velocityLeftSpacer.minWidthProperty().bind(keysScroll.widthProperty());
            velocityLeftSpacer.maxWidthProperty().bind(keysScroll.widthProperty());
        }
    }

    private void centerInitialView() {
        if (gridScroll == null) {
            return;
        }
        double viewportHeight = gridScroll.getViewportBounds().getHeight();
        if (viewportHeight <= 0) {
            return;
        }
        int focusSemitone = 0;
        if (!notes.isEmpty()) {
            double sum = 0.0;
            for (PianoRollNote note : notes) {
                sum += note.getSemitoneOffset();
            }
            focusSemitone = (int) Math.round(sum / notes.size());
        }
        double contentHeight = ROW_COUNT * ROW_HEIGHT;
        double maxScroll = Math.max(0.0, contentHeight - viewportHeight);
        if (maxScroll <= 0) {
            gridScroll.setVvalue(0);
            return;
        }
        double target = noteY(focusSemitone) + ROW_HEIGHT / 2.0 - viewportHeight / 2.0;
        gridScroll.setVvalue(Math.max(0.0, Math.min(1.0, target / maxScroll)));
    }

    private void buildGrid() {
        double width = MAX_STEPS * CELL_WIDTH;
        double height = ROW_COUNT * ROW_HEIGHT;

        gridPane.getChildren().clear();
        gridPane.setMinSize(width, height);
        gridPane.setPrefSize(width, height);
        gridPane.setMaxSize(width, height);

        if (velocityPane != null) {
            velocityPane.setMinWidth(width);
            velocityPane.setPrefWidth(width);
        }

        for (int rowIndex = 0; rowIndex <= ROW_COUNT; rowIndex++) {
            Line line = new Line(0, rowIndex * ROW_HEIGHT, width, rowIndex * ROW_HEIGHT);
            line.getStyleClass().add(rowIndex % 12 == 0
                    ? "piano-roll-octave-line"
                    : "piano-roll-row-line");
            line.setMouseTransparent(true);
            gridPane.getChildren().add(line);
        }

        for (int step = 0; step <= MAX_STEPS; step++) {
            Line line = new Line(step * CELL_WIDTH, 0, step * CELL_WIDTH, height);
            if (step % STEPS_PER_BAR == 0) {
                line.getStyleClass().add("piano-roll-bar-line");
            } else if (step % 4 == 0) {
                line.getStyleClass().add("piano-roll-beat-line");
            } else {
                line.getStyleClass().add("piano-roll-step-line");
            }
            line.setMouseTransparent(true);
            gridPane.getChildren().add(line);
        }

        for (int bar = 0; bar < MAX_STEPS / STEPS_PER_BAR; bar++) {
            Label label = new Label(String.valueOf(bar + 1));
            label.getStyleClass().add("piano-roll-bar-label");
            label.setLayoutX(bar * STEPS_PER_BAR * CELL_WIDTH + 4);
            label.setLayoutY(1);
            label.setMouseTransparent(true);
            gridPane.getChildren().add(label);
        }

        playheadLine = new Line(0, 0, 0, height);
        playheadLine.setStroke(Color.RED);
        playheadLine.setStrokeWidth(2);
        playheadLine.setMouseTransparent(true);
        playheadLine.setVisible(false);
        gridPane.getChildren().add(playheadLine);
    }

    private void handleGridPressed(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        int step = clamp((int) (event.getX() / CELL_WIDTH), 0, MAX_STEPS - 1);
        int offset = clamp(HIGHEST_SEMITONE - (int) (event.getY() / ROW_HEIGHT),
                LOWEST_SEMITONE, HIGHEST_SEMITONE);

        draftNote = new PianoRollNote(step, 1, offset);
        draftStartStep = step;
        notes.add(draftNote);
        addNoteNode(draftNote);
        draftNode = noteNodes.get(noteNodes.size() - 1);
        modified = true;
        refreshVelocityLane();

        previewPitch(offset, 1);
        updateStatus();
        event.consume();
    }

    private void handleGridDragged(MouseEvent event) {
        if (draftNote == null || event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        int endStep = clamp((int) (event.getX() / CELL_WIDTH),
                draftStartStep, MAX_STEPS - 1);
        draftNote.setLengthSteps(endStep - draftStartStep + 1);
        layoutNoteNode(draftNode, draftNote);
        modified = true;
        updateStatus();
        event.consume();
    }

    private void handleGridReleased(MouseEvent event) {
        if (draftNote != null) {
            draftNote = null;
            draftNode = null;
            updateStatus();
        }
    }

    // ------------------------------------------------------------------ notes

    private void addNoteNode(PianoRollNote note) {
        Region node = new Region();
        node.getStyleClass().add("piano-roll-note");
        node.setUserData(note);
        node.setOnMousePressed(this::handleNotePressed);
        node.setOnMouseDragged(this::handleNoteDragged);
        node.setOnMouseReleased(this::handleNoteReleased);
        layoutNoteNode(node, note);
        gridPane.getChildren().add(node);
        noteNodes.add(node);
        if (playheadLine != null) {
            playheadLine.toFront();
        }
    }

    private void layoutNoteNode(Region node, PianoRollNote note) {
        if (node == null || note == null) {
            return;
        }
        double width = Math.max(CELL_WIDTH - 2, note.getLengthSteps() * CELL_WIDTH - 2);
        double height = ROW_HEIGHT - 2;
        node.setLayoutX(note.getStartStep() * CELL_WIDTH + 1);
        node.setLayoutY(noteY(note.getSemitoneOffset()) + 1);
        node.setMinSize(width, height);
        node.setPrefSize(width, height);
        node.setMaxSize(width, height);
        node.setOpacity(0.35 + 0.65 * note.getVelocity());
    }

    private double noteY(int semitoneOffset) {
        return (HIGHEST_SEMITONE - semitoneOffset) * ROW_HEIGHT;
    }

    private void handleNotePressed(MouseEvent event) {
        Region node = (Region) event.getSource();
        PianoRollNote note = (PianoRollNote) node.getUserData();

        if (event.getButton() == MouseButton.SECONDARY) {
            removeNote(note, node);
            event.consume();
            return;
        }
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }

        draggingNote = note;
        draggingNode = node;
        dragAnchorSceneX = event.getSceneX();
        dragAnchorSceneY = event.getSceneY();
        dragStartStep = note.getStartStep();
        dragStartLength = note.getLengthSteps();
        dragStartOffset = note.getSemitoneOffset();
        dragResizing = event.getX() > node.getWidth() - RESIZE_EDGE;
        previewPitch(note.getSemitoneOffset(), note.getLengthSteps());
        event.consume();
    }

    private void handleNoteDragged(MouseEvent event) {
        if (draggingNote == null) {
            return;
        }
        double stepDelta = (event.getSceneX() - dragAnchorSceneX) / CELL_WIDTH;
        double rowDelta = (event.getSceneY() - dragAnchorSceneY) / ROW_HEIGHT;

        if (dragResizing) {
            int newLength = (int) Math.round(dragStartLength + stepDelta);
            newLength = clamp(newLength, 1, MAX_STEPS - dragStartStep);
            draggingNote.setLengthSteps(newLength);
        } else {
            int newStart = (int) Math.round(dragStartStep + stepDelta);
            newStart = clamp(newStart, 0, MAX_STEPS - draggingNote.getLengthSteps());
            int newOffset = clamp(dragStartOffset - (int) Math.round(rowDelta),
                    LOWEST_SEMITONE, HIGHEST_SEMITONE);
            draggingNote.setStartStep(newStart);
            draggingNote.setSemitoneOffset(newOffset);
        }

        layoutNoteNode(draggingNode, draggingNote);
        modified = true;
        refreshVelocityLane();
        updateStatus();
        event.consume();
    }

    private void handleNoteReleased(MouseEvent event) {
        draggingNote = null;
        draggingNode = null;
        updateStatus();
    }

    private void removeNote(PianoRollNote note, Region node) {
        if (draftNote == note) {
            draftNote = null;
            draftNode = null;
        }
        if (draggingNote == note) {
            draggingNote = null;
            draggingNode = null;
        }
        if (velocityDraggingNote == note) {
            velocityDraggingNote = null;
        }
        notes.remove(note);
        noteNodes.remove(node);
        gridPane.getChildren().remove(node);
        modified = true;
        refreshVelocityLane();
        updateStatus();
    }

    // --------------------------------------------------------- velocity lane

    /**
     * Rebuilds the velocity lane: one bar per note, aligned with the step that
     * starts the note. Notes sharing a step (chords) are drawn side by side so
     * every note keeps its own velocity.
     */
    private void refreshVelocityLane() {
        if (velocityPane == null) {
            return;
        }
        updateNoteVisuals();

        velocityPane.getChildren().clear();
        velocityNodes.clear();

        double width = MAX_STEPS * CELL_WIDTH;
        double height = velocityPane.getHeight();
        if (height <= 0) {
            height = FALLBACK_VELOCITY_HEIGHT;
        }

        for (int step = 0; step <= MAX_STEPS; step++) {
            Line line = new Line(step * CELL_WIDTH, 0, step * CELL_WIDTH, height);
            if (step % STEPS_PER_BAR == 0) {
                line.getStyleClass().add("piano-roll-bar-line");
            } else if (step % 4 == 0) {
                line.getStyleClass().add("piano-roll-beat-line");
            } else {
                line.getStyleClass().add("piano-roll-step-line");
            }
            line.setMouseTransparent(true);
            velocityPane.getChildren().add(line);
        }

        for (int guide = 1; guide <= 3; guide++) {
            Line line = new Line(0, height * guide / 4.0, width, height * guide / 4.0);
            line.getStyleClass().add("piano-roll-velocity-guide");
            line.setMouseTransparent(true);
            velocityPane.getChildren().add(line);
        }

        double barArea = Math.max(1.0, height - 6.0);
        for (int i = 0; i < notes.size(); i++) {
            PianoRollNote note = notes.get(i);
            int siblings = 0;
            int slotIndex = 0;
            for (int j = 0; j < notes.size(); j++) {
                PianoRollNote other = notes.get(j);
                if (other.getStartStep() == note.getStartStep()) {
                    if (j < i) {
                        slotIndex++;
                    }
                    siblings++;
                }
            }
            if (siblings <= 0) {
                siblings = 1;
            }

            double slotWidth = CELL_WIDTH / siblings;
            double barWidth = Math.max(4.0, slotWidth - 3.0);
            double barHeight = Math.max(MIN_VELOCITY_BAR_HEIGHT,
                    barArea * note.getVelocity());

            Region bar = new Region();
            bar.getStyleClass().add("piano-roll-velocity-bar");
            bar.setLayoutX(note.getStartStep() * CELL_WIDTH + slotIndex * slotWidth + 1.5);
            bar.setLayoutY(height - 3.0 - barHeight);
            bar.setMinSize(barWidth, barHeight);
            bar.setPrefSize(barWidth, barHeight);
            bar.setMaxSize(barWidth, barHeight);
            bar.setOpacity(0.45 + 0.55 * note.getVelocity());
            bar.setMouseTransparent(true);
            bar.setUserData(note);
            velocityPane.getChildren().add(bar);
            velocityNodes.add(bar);
        }
    }

    private void updateNoteVisuals() {
        int count = Math.min(notes.size(), noteNodes.size());
        for (int i = 0; i < count; i++) {
            noteNodes.get(i).setOpacity(0.35 + 0.65 * notes.get(i).getVelocity());
        }
    }

    private void handleVelocityPressed(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        PianoRollNote note = findVelocityNote(event.getX(), event.getY());
        if (note == null) {
            return;
        }
        velocityDraggingNote = note;
        applyVelocityFromMouse(event);
        event.consume();
    }

    private void handleVelocityDragged(MouseEvent event) {
        if (velocityDraggingNote == null || event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        applyVelocityFromMouse(event);
        event.consume();
    }

    private void handleVelocityReleased(MouseEvent event) {
        velocityDraggingNote = null;
    }

    private void applyVelocityFromMouse(MouseEvent event) {
        double height = velocityPane.getHeight();
        if (height <= 0) {
            return;
        }
        double velocity = 1.0 - (event.getY() / height);
        velocityDraggingNote.setVelocity(velocity);
        modified = true;
        refreshVelocityLane();
        updateStatus();
    }

    /**
     * Finds the note whose velocity bar is under the pointer, falling back to
     * the note that starts at the pointed step. Bar nodes are transparent to
     * mouse events, so the search is done by geometry.
     */
    private PianoRollNote findVelocityNote(double x, double y) {
        for (int i = velocityNodes.size() - 1; i >= 0; i--) {
            Region bar = velocityNodes.get(i);
            if (x >= bar.getLayoutX() && x <= bar.getLayoutX() + bar.getWidth()
                    && y >= bar.getLayoutY() && y <= bar.getLayoutY() + bar.getHeight()) {
                return (PianoRollNote) bar.getUserData();
            }
        }
        int step = clamp((int) (x / CELL_WIDTH), 0, MAX_STEPS - 1);
        PianoRollNote candidate = null;
        for (PianoRollNote note : notes) {
            if (note.getStartStep() == step) {
                candidate = note;
            }
        }
        return candidate;
    }

    // ---------------------------------------------------------------- preview

    private void previewPitch(int semitoneOffset, int lengthSteps) {
        if (!previewEnabled || row == null || !row.isAudibleInChannelRack()) {
            return;
        }
        Sample sample = row.getSample();
        if (sample == null) {
            return;
        }
        double stepMillis = stepDurationMillis();
        PianoRollNote previewNote = new PianoRollNote(0, lengthSteps, semitoneOffset);
        StepData data = row.buildPianoRollStepData(previewNote, stepMillis);
        if (row.isMono()) {
            SamplePlayer.stopAll(previewVoiceOwner);
        }
        SamplePlayer.playStep(sample, data, stepMillis, previewVoiceOwner, row.getMixerSlot());
    }

    private void startPreview() {
        stopPreview();
        if (row == null || row.getSample() == null) {
            return;
        }

        final double stepMillis = stepDurationMillis();
        final int loopLength = loopLengthSteps();
        previewStep = 0;
        triggerPreviewStep(stepMillis);

        previewTimeline = new Timeline(new KeyFrame(Duration.millis(stepMillis), event -> {
            previewStep = (previewStep + 1) % loopLength;
            triggerPreviewStep(stepMillis);
        }));
        previewTimeline.setCycleCount(Animation.INDEFINITE);
        previewTimeline.play();

        previewButton.setText("Stop");
        playheadLine.setVisible(true);
    }

    private void triggerPreviewStep(double stepMillis) {
        movePlayhead(previewStep);
        if (row == null || row.getSample() == null || !row.isAudibleInChannelRack()) {
            return;
        }

        boolean hasNotes = false;
        for (PianoRollNote note : notes) {
            if (note.getStartStep() == previewStep) {
                hasNotes = true;
                break;
            }
        }
        if (!hasNotes) {
            return;
        }

        if (row.isMono()) {
            SamplePlayer.stopAll(previewVoiceOwner);
        }
        for (PianoRollNote note : notes) {
            if (note.getStartStep() == previewStep) {
                StepData data = row.buildPianoRollStepData(note, stepMillis);
                SamplePlayer.playStep(row.getSample(), data, stepMillis,
                        previewVoiceOwner, row.getMixerSlot());
            }
        }
    }

    private void movePlayhead(int step) {
        if (playheadLine == null) {
            return;
        }
        playheadLine.setStartX(step * CELL_WIDTH);
        playheadLine.setEndX(step * CELL_WIDTH);
        playheadLine.toFront();
    }

    private double stepDurationMillis() {
        double bpm = Math.max(1.0, GlobalState.getBpm());
        return (60000.0 / bpm) / 4.0;
    }

    private int loopLengthSteps() {
        int last = 0;
        for (PianoRollNote note : notes) {
            last = Math.max(last, note.getEndStep());
        }
        if (last <= 0) {
            return STEPS_PER_BAR;
        }
        int rounded = ((last + 3) / 4) * 4;
        return Math.max(STEPS_PER_BAR, Math.min(MAX_STEPS, rounded));
    }

    private void updateStatus() {
        int end = 0;
        for (PianoRollNote note : notes) {
            end = Math.max(end, note.getEndStep());
        }
        int bars = Math.max(1, (end + STEPS_PER_BAR - 1) / STEPS_PER_BAR);
        String noteWord = notes.size() == 1 ? " note" : " notes";
        String barWord = bars == 1 ? " bar" : " bars";
        statusLabel.setText(notes.size() + noteWord + "  |  " + bars + barWord
                + "  |  Drag on the grid to draw, drag a note to move/resize, "
                + "right-click to delete, drag the bottom lane to set note velocity");
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}

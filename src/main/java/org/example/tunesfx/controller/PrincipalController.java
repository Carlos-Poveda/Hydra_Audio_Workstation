package org.example.tunesfx.controller;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcTo;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;
import org.example.tunesfx.audio.AudioCoordinator;
import org.example.tunesfx.audio.AudioSettingsDialog;
import org.example.tunesfx.audio.PianoRollNote;
import org.example.tunesfx.audio.PlaylistItem;
import org.example.tunesfx.audio.Sample;
import org.example.tunesfx.audio.StepData;
import org.example.tunesfx.mixer.MixerManager;
import org.example.tunesfx.project.ProjectData;
import org.example.tunesfx.project.ProjectStorage;
import org.example.tunesfx.ui.PlaylistClipEvent;
import org.example.tunesfx.ui.PlaylistClipView;
import org.example.tunesfx.utils.AudioExporter;
import org.example.tunesfx.utils.GlobalState;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.prefs.Preferences;

public class PrincipalController {
    @FXML private Button btnAddToLibrary;
    @FXML private TreeView libraryTreeView;
    @FXML private Spinner bpmSpinner;
    @FXML private Button btnStopSong;
    @FXML private Button btnPlaySong;
    @FXML private GridPane playlistGrid;
    @FXML private ListView patternListView; // lista de patterns
    @FXML private ScrollPane playlistScrollPane;
    @FXML private HBox timelineHeader;
    @FXML private VBox trackHeadersContainer;
    @FXML private Pane playlistGridContent;
    @FXML private MenuButton fileMenu;
    @FXML private ComboBox<String> projectComboBox;

    private Stage rackStage;
    private ChannelRackController rackController;
    private Stage mixerStage;
    private MixerController mixerController;
    private static final File SAMPLES_DIRECTORY = defaultSamplesDirectory();
    private static final Preferences LIBRARY_PREFERENCES =
            Preferences.userNodeForPackage(PrincipalController.class);
    private static final String PREF_LIBRARY_FOLDERS = "libraryFolders";
    private static final double PLAYLIST_CORNER_RADIUS = 13.0;
    private static final double MIN_BPM = 10.0;
    private static final double MAX_BPM = 999.0;

    // Samples del usuario
    private static File defaultSamplesDirectory() {
        File base = new File(System.getProperty("user.home"), "Hydra");
        File samples = new File(base, "samples");
        if (!samples.exists()) {
            samples.mkdirs();
        }
        return samples;
    }

    private final List<File> externalLibraryFolders = new ArrayList<>();
    private List<PlaylistItem> songData = new ArrayList<>();
    private Line playheadLine; // La línea visual del cursor
    private Timeline songTimeline; // El "reloj" maestro de la Playlist
    private double currentPlayheadX = 0; // Posición X actual del cursor
    private double previousPlayheadX = 0; // Para recordar dónde estábamos antes
    // Último bloque que arrancó cada patrón. Sirve para que el final de un
    // bloque antiguo no detenga a otro bloque del mismo patrón que ya empezó.
    private final Map<String, PlaylistItem> activePatternClips = new HashMap<>();

    // Persistencia de proyectos
    private String currentProjectName = "Default";
    private boolean loadingProject = false;
    private boolean projectDirty = false;
    private boolean suppressProjectSelection = false;
    private Timeline autoSaveTimeline;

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

    @FXML
    public void initialize() {
        GlobalState.setPrincipalController(this);
        SpinnerValueFactory<Double> bpmFactory =
                new SpinnerValueFactory.DoubleSpinnerValueFactory(MIN_BPM, MAX_BPM, 120.0, 1.0);
        // Solo enteros dentro del rango permitido, sin importar cómo se introduzca el valor.
        bpmFactory.setConverter(new StringConverter<Double>() {
            @Override
            public String toString(Double value) {
                return value == null ? "" : String.valueOf(value.intValue());
            }

            @Override
            public Double fromString(String text) {
                String trimmed = text == null ? "" : text.trim();
                if (trimmed.isEmpty()) {
                    return bpmFactory.getValue();
                }
                try {
                    int parsed = Integer.parseInt(trimmed);
                    return Math.max(MIN_BPM, Math.min(MAX_BPM, parsed));
                } catch (NumberFormatException ex) {
                    return bpmFactory.getValue();
                }
            }
        });
        bpmSpinner.setValueFactory(bpmFactory);
        // Rechaza letras, signos y decimales; como máximo 3 dígitos (hasta 999).
        bpmSpinner.getEditor().setTextFormatter(new TextFormatter<String>(change -> {
            if (change.isContentChange() && !change.getControlNewText().matches("\\d{0,3}")) {
                return null;
            }
            return change;
        }));
        // Al salir del editor o pulsar Enter, restaura el texto si quedó vacío o fuera de rango.
        Runnable normalizeBpmText = () -> bpmSpinner.getEditor().setText(
                bpmFactory.getConverter().toString(bpmFactory.getValue()));
        bpmSpinner.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused) {
                bpmSpinner.commitValue();
                normalizeBpmText.run();
            }
        });
        bpmSpinner.getEditor().addEventHandler(ActionEvent.ACTION, event -> {
            bpmSpinner.commitValue();
            normalizeBpmText.run();
        });
        bpmSpinner.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                GlobalState.setBpm((Double) newVal);
                markProjectDirty();
            }
        });
        // La duración dibujada de los samples en pasos depende del BPM.
        GlobalState.bpmProperty().addListener((obs, oldVal, newVal) -> refreshAllPlaylistPatterns());

        // Shortcuts del teclado
        Platform.runLater(() -> {
            Scene scene = btnPlaySong.getScene();
            if (scene == null) {
                return;
            }
            // Atajo: CTRL + S para el Sintetizador
            scene.getAccelerators().put(
                    new KeyCodeCombination(KeyCode.S, KeyCombination.CONTROL_DOWN),
                    () -> handleOpenSynth(null)
            );
            // Atajo: CTRL + C para el Channel Rack
            scene.getAccelerators().put(
                    new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN),
                    () -> handleOpenChannelRack(null)
            );
        });
        setupPlaylist();
        setupPlaylistCornerClip();
        enablePatternPainting();
        setupTimelineSeeking();
        initializeSongTimeline();
        setupPatternListViewContextMenu();
        setupLibrary();
        setupProjectPersistence();
    }

    @FXML
    private void handleOpenSynth(ActionEvent event) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/org/example/tunesfx/SintetizadorView.fxml"));
            Pane synthRoot = loader.load();
            SintetizadorController synthController = loader.getController();

            // Aplicar los estilos minimalistas solo a los sliders y ComboBoxes
            // del sintetizador, sin cambiar la fuente del resto de la ventana.
            String synthCss = getClass().getResource("/org/example/tunesfx/styles.css").toExternalForm();
            synthRoot.lookupAll(".slider").forEach(node -> ((Parent) node).getStylesheets().add(synthCss));
            synthRoot.lookupAll(".combo-box").forEach(node -> ((Parent) node).getStylesheets().add(synthCss));
            synthRoot.lookupAll(".spinner").forEach(node -> ((Parent) node).getStylesheets().add(synthCss));
            synthRoot.lookupAll(".button").forEach(node -> ((Parent) node).getStylesheets().add(synthCss));

            Stage synthStage = new Stage();
            setWindowIcon(synthStage);
            Scene synthScene = new Scene(synthRoot);
//            synthStage.setAlwaysOnTop(true);

            synthScene.setOnKeyPressed(synthController::handleKeyPressed);
            synthScene.setOnKeyReleased(synthController::handleKeyReleased);

            synthStage.setTitle("Synth");
//            synthStage.initStyle(StageStyle.UNDECORATED);
            synthStage.setScene(synthScene);
            synthStage.setResizable(false);
            synthStage.setX(1070);
            synthStage.setY(285);
            synthStage.show();

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @FXML
    public void handleOpenChannelRack(ActionEvent actionEvent) {
        ensureRackLoaded();
        if (rackStage != null) {
            rackStage.show();
            rackStage.toFront();
            rackStage.requestFocus();
        }
    }

    @FXML
    public void handleOpenMixer(ActionEvent actionEvent) {
        ensureMixerLoaded();
        if (mixerStage != null) {
            mixerStage.show();
            mixerStage.toFront();
            mixerStage.requestFocus();
        }
    }

    /** Loads the mixer window once and keeps it alive while hidden. */
    private void ensureMixerLoaded() {
        if (mixerStage != null) {
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/org/example/tunesfx/MixerView.fxml"));
            Pane mixerRoot = loader.load();
            mixerController = loader.getController();

            mixerStage = new Stage();
            setWindowIcon(mixerStage);
            Scene mixerScene = new Scene(mixerRoot, 1282, 346);
            String css = getClass().getResource("/org/example/tunesfx/styles.css").toExternalForm();
            mixerScene.getStylesheets().add(css);

            mixerStage.setTitle("Mixer");
            mixerStage.setScene(mixerScene);
            mixerStage.setResizable(false);
            mixerStage.centerOnScreen();

            mixerStage.setOnCloseRequest(e -> {
                e.consume();
                mixerStage.hide();
            });
        } catch (IOException e) {
            e.printStackTrace();
        } catch (NullPointerException e) {
            System.err.println("Could not load the mixer window resources.");
            e.printStackTrace();
        }
    }

    /**
     * Carga el Channel Rack una sola vez y lo mantiene vivo (oculto si hace
     * falta). Así sus filas no se pierden al cerrar la ventana y el proyecto
     * puede guardarse/restaurarse aunque el usuario no lo tenga abierto.
     */
    private void ensureRackLoaded() {
        if (rackStage != null) {
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/org/example/tunesfx/ChannelRackView.fxml"));
            Pane rackRoot = loader.load();
            rackController = loader.getController();

            rackStage = new Stage();
            setWindowIcon(rackStage);
            Scene rackScene = new Scene(rackRoot);

            String css = this.getClass().getResource("/org/example/tunesfx/styles.css").toExternalForm();
            rackScene.getStylesheets().add(css);

            rackStage.setTitle("Channel Rack");
            rackStage.setScene(rackScene);
            rackStage.setResizable(false);
            rackStage.setY(150);
            rackStage.setX(270);

            // Al cerrar la ventana solo la ocultamos: el estado se conserva.
            rackStage.setOnCloseRequest(e -> {
                e.consume();
                rackController.shutdown();
                rackStage.hide();
            });
        } catch (IOException e) {
            e.printStackTrace();
        } catch (NullPointerException e) {
            System.err.println("No se pudo encontrar el archivo CSS. Revisa el nombre.");
            e.printStackTrace();
        }
    }

    @FXML
    private void handlePlaySong() {
        if (songTimeline == null) initializeSongTimeline();

        if (songTimeline.getStatus() == Animation.Status.RUNNING) {
            songTimeline.pause();
            // Los patrones se programan con PauseTransition independientes del
            // timeline: hay que pararlos también al pausar o seguirían sonando.
            stopPatternPlayback();
            setSongPlaying(false);
        } else {
            songTimeline.play();
            startPatternsAt(currentPlayheadX);
            setSongPlaying(true);
        }
    }

    @FXML
    private void handleStopSong() {
        if (songTimeline != null) {
            songTimeline.stop();
            stopPatternPlayback();
            currentPlayheadX = 0;
            previousPlayheadX = 0;
            playheadLine.setStartX(0);
            playheadLine.setEndX(0);
            setSongPlaying(false);
        }
    }

    private void setSongPlaying(boolean playing) {
        btnPlaySong.getStyleClass().remove("transport-active");
        if (playing) {
            btnPlaySong.getStyleClass().add("transport-active");
        }
    }

    @FXML
    private void handleAudioSettings(ActionEvent event) {
        Stage stage = (Stage) btnPlaySong.getScene().getWindow();
        String chosen = AudioSettingsDialog.showDialog(stage);
        if (chosen != null && !chosen.isEmpty()) {
            AudioCoordinator.switchToDevice(chosen);
        }
    }

    @FXML
    private void handleAbout(ActionEvent event) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("About Hydra");
        alert.setHeaderText("HYDRA");
        alert.setContentText("Step sequencer and synthesizer.\n\n"
                + "Use Tools to open the Channel Rack, Mixer or Synth, and File to switch projects, save, or export your song.");

        DialogPane dialogPane = alert.getDialogPane();
        dialogPane.getStyleClass().add("about-dialog");
        java.net.URL css = getClass().getResource("/org/example/tunesfx/styles.css");
        if (css != null) {
            dialogPane.getStylesheets().add(css.toExternalForm());
        }
        dialogPane.setGraphic(null);
        applyEnglishDialogButtons(dialogPane);

        alert.showAndWait();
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
            markProjectDirty();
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

    private void refreshAllPlaylistPatterns() {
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
                    String css = this.getClass().getResource("styles.css").toExternalForm();
                    dialogPane.getStylesheets().add(css);
                    dialogPane.getStyleClass().add("my-dialog");
                    applyEnglishDialogButtons(dialogPane);
                } catch (Exception ex) {
                }
                dialog.showAndWait().ifPresent(newName -> {
                    if (!newName.trim().isEmpty()) {
                        trackLabel.setText(newName);
                        markProjectDirty();
                    }
                });
            });

            trackMenu.getItems().add(renameItem);
            trackLabel.setContextMenu(trackMenu);
            trackLabel.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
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
                String selectedPattern = (String) patternListView.getSelectionModel().getSelectedItem();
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
            setSongPlaying(true);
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
        markProjectDirty();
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
            if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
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
            if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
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
            if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {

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
                markProjectDirty();
            }
        });
        // --- 5. CLICK DERECHO (Borrar) ---
        clipContainer.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_CLICKED, e -> {
            if (e.getButton() == javafx.scene.input.MouseButton.SECONDARY) {
                playlistGridContent.getChildren().remove(clipContainer);
                songData.remove(item);
                markProjectDirty();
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
                    markProjectDirty();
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

    @FXML
    private void handleExportWav(ActionEvent event) {
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Export song");
        fileChooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("Archivo WAV", "*.wav")
        );

        fileChooser.setInitialFileName("my_hydra_project.wav");

        File file = fileChooser.showSaveDialog(btnPlaySong.getScene().getWindow());

        if (file != null) {
            double bpm = GlobalState.getBpm();
            ChannelRackController rack = GlobalState.getChannelRackController(); 
            new Thread(() -> {
                try {
                    AudioExporter.exportSong(file, songData, bpm, rack);
                    Platform.runLater(() -> {
                        Alert alert = new Alert(Alert.AlertType.INFORMATION);
                        alert.setContentText("Exported song to " + file.getAbsolutePath());
                        alert.setHeaderText("Your song has been succesfully exported.");
                        alert.setTitle("Successful export");
                        alert.getDialogPane().setGraphic(null);
                        alert.showAndWait();
                    });
                } catch (Exception e) {
                    e.printStackTrace();
                    Platform.runLater(() -> {
                        Alert alert = new Alert(Alert.AlertType.INFORMATION);
                        alert.setContentText("An error has occurred while exporting your song");
                        alert.setHeaderText("Exporting error.");
                        alert.setTitle("Error");
                        alert.getDialogPane().setGraphic(null);
                        alert.showAndWait();
                    });
                }
            }).start();
        }
    }

    // Librería de samples
    private void setupLibrary() {
        // 1. Ruta Raíz
        File rootDir = SAMPLES_DIRECTORY;

        // 2. Crear el nodo raíz del árbol (invisible si showRoot es false)
        TreeItem<File> rootItem = new TreeItem<>(rootDir);
        rootItem.setExpanded(true);

        // 3. Llenar el árbol recursivamente
        populateTree(rootDir, rootItem);

        // 4. Añadir las carpetas externas que el usuario haya agregado
        loadLibraryFolders();
        for (File folder : externalLibraryFolders) {
            rootItem.getChildren().add(createFolderNode(folder));
        }

        // 5. Asignar al componente visual
        libraryTreeView.setRoot(rootItem);
        libraryTreeView.setShowRoot(false); 

        // 6. PERSONALIZAR CÓMO SE VE CADA FILA (CellFactory)
        libraryTreeView.setCellFactory(tv -> new TreeCell<File>() {
            private final ContextMenu contextMenu = new ContextMenu();
            private final MenuItem refreshItem = new MenuItem("Refresh");
            private final SeparatorMenuItem separatorItem = new SeparatorMenuItem();
            private final MenuItem removeItem = new MenuItem("Remove from library");

            {
                refreshItem.setOnAction(event -> refreshLibraryFolder(getTreeItem()));

                removeItem.setStyle("-fx-text-fill: #ff5555;");
                removeItem.setOnAction(event -> removeLibraryFolder(getTreeItem()));

                contextMenu.getItems().addAll(refreshItem, separatorItem, removeItem);
            }

            @Override
            protected void updateItem(File item, boolean empty) {
                super.updateItem(item, empty);

                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    setContextMenu(null);
                } else {
                    setText(item.getName());
                    // Añadir iconos simples si es carpeta o archivo
                    // setGraphic(new ImageView(...));
                    if (item.isDirectory()) {
                        setStyle("-fx-text-fill: #ffffff; -fx-font-weight: bold;"); // Carpetas en blanco negrita

                        // Solo las carpetas externas se pueden quitar de la Library
                        boolean canRemove = isManagedLibraryFolder(item);
                        separatorItem.setVisible(canRemove);
                        removeItem.setVisible(canRemove);
                        setContextMenu(contextMenu);
                    } else {
                        setStyle("-fx-text-fill: #aaaaaa;"); // Archivos en gris
                        setContextMenu(null);
                    }
                }
            }
        });
        // 7. Evento de Doble Clic
        libraryTreeView.setOnMouseClicked(this::handleLibraryClick);
    }

    private TreeItem<File> createFolderNode(File folder) {
        TreeItem<File> item = new TreeItem<>(folder);
        populateTree(folder, item);
        item.setExpanded(true);
        return item;
    }

    private void populateTree(File dir, TreeItem<File> parentItem) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                boolean isWav = file.isFile() && file.getName().toLowerCase().endsWith(".wav");
                boolean isDir = file.isDirectory();

                if (isWav || isDir) {
                    TreeItem<File> item = new TreeItem<>(file);
                    parentItem.getChildren().add(item);

                    if (isDir) {
                        populateTree(file, item);
                    }
                }
            }
        }
    }

    private void handleLibraryClick(MouseEvent event) {
        if (event.getClickCount() == 2) {
            TreeItem<File> selectedItem = (TreeItem<File>) libraryTreeView.getSelectionModel().getSelectedItem();

            if (selectedItem != null && selectedItem.getValue().isFile()) {
                File selectedFile = selectedItem.getValue();
                loadSampleToRack(selectedFile);
            }
        }
    }

    @FXML
    private void handleAddToLibrary(ActionEvent event) {
        DirectoryChooser directoryChooser = new DirectoryChooser();
        directoryChooser.setTitle("Add sample folder");
        directoryChooser.setInitialDirectory(SAMPLES_DIRECTORY.isDirectory()
                ? SAMPLES_DIRECTORY
                : new File(System.getProperty("user.home")));

        File selectedFolder = directoryChooser.showDialog(btnAddToLibrary.getScene().getWindow());
        if (selectedFolder == null || !selectedFolder.isDirectory()) {
            return;
        }

        File folder = selectedFolder.getAbsoluteFile();
        if (isFolderInLibrary(folder)) {
            showLibraryAlert(Alert.AlertType.INFORMATION, "Folder already in the library",
                    "That folder is already shown in the Library.");
            return;
        }

        externalLibraryFolders.add(folder);
        saveLibraryFolders();

        TreeItem<File> rootItem = (TreeItem<File>) libraryTreeView.getRoot();
        if (rootItem == null) {
            return;
        }

        TreeItem<File> folderNode = createFolderNode(folder);
        rootItem.getChildren().add(folderNode);
        libraryTreeView.getSelectionModel().select(folderNode);
    }

    private void refreshLibraryFolder(TreeItem<File> item) {
        if (item == null || item.getValue() == null) {
            return;
        }

        File folder = item.getValue();
        if (!folder.isDirectory()) {
            showLibraryAlert(Alert.AlertType.ERROR, "Folder not available",
                    "The folder \"" + folder.getPath() + "\" no longer exists.");
            return;
        }

        item.getChildren().clear();
        populateTree(folder, item);
        item.setExpanded(true);
    }

    private void removeLibraryFolder(TreeItem<File> item) {
        if (item == null || item.getValue() == null) {
            return;
        }

        File folder = item.getValue().getAbsoluteFile();
        boolean removed = externalLibraryFolders.removeIf(
                existing -> existing.getAbsoluteFile().equals(folder));
        if (!removed) {
            return;
        }

        saveLibraryFolders();

        TreeItem<File> rootItem = item.getParent();
        if (rootItem != null) {
            rootItem.getChildren().remove(item);
        }
    }

    private boolean isFolderInLibrary(File folder) {
        Path samplesPath = SAMPLES_DIRECTORY.toPath().toAbsolutePath().normalize();
        Path folderPath = folder.toPath().toAbsolutePath().normalize();
        if (folderPath.startsWith(samplesPath)) {
            return true;
        }
        return isManagedLibraryFolder(folder);
    }

    private boolean isManagedLibraryFolder(File folder) {
        for (File existing : externalLibraryFolders) {
            if (existing.getAbsoluteFile().equals(folder.getAbsoluteFile())) {
                return true;
            }
        }
        return false;
    }

    private void loadLibraryFolders() {
        externalLibraryFolders.clear();

        String saved;
        try {
            saved = LIBRARY_PREFERENCES.get(PREF_LIBRARY_FOLDERS, "");
        } catch (RuntimeException e) {
            System.err.println("Could not read the library folders: " + e.getMessage());
            return;
        }

        for (String path : saved.split("\n")) {
            if (path.isBlank()) {
                continue;
            }

            File folder = new File(path);
            // Ignore folders that were moved or deleted since the last run
            if (folder.isDirectory()) {
                externalLibraryFolders.add(folder.getAbsoluteFile());
            }
        }
    }

    private void saveLibraryFolders() {
        StringBuilder builder = new StringBuilder();
        for (File folder : externalLibraryFolders) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(folder.getAbsolutePath());
        }

        try {
            LIBRARY_PREFERENCES.put(PREF_LIBRARY_FOLDERS, builder.toString());
        } catch (RuntimeException e) {
            System.err.println("Could not save the library folders: " + e.getMessage());
        }
    }

    private void showLibraryAlert(Alert.AlertType type, String header, String content) {
        Alert alert = new Alert(type);
        alert.setTitle("Library");
        alert.setHeaderText(header);
        alert.setContentText(content);
        alert.getDialogPane().setGraphic(null);
        applyEnglishDialogButtons(alert.getDialogPane());
        alert.showAndWait();
    }

    private void loadSampleToRack(File sampleFile) {
        ChannelRackController rack = GlobalState.getChannelRackController();
        if (rack != null) {
            String fileName = sampleFile.getName();
            String trackName = fileName.replace(".wav", "");
            rack.addTrackFromLibrary(trackName, sampleFile);
        } else {
            handleOpenChannelRack(null);
            ChannelRackController opened = GlobalState.getChannelRackController();
            if (opened != null) {
                String fileName = sampleFile.getName();
                String trackName = fileName.replace(".wav", "");
                opened.addTrackFromLibrary(trackName, sampleFile);
            }
        }
    }

    // =====================================================================
    // PROYECTOS: guardado, carga, autoguardado y selector
    // =====================================================================

    private void setupProjectPersistence() {
        if (projectComboBox != null) {
            projectComboBox.setEditable(false);
            projectComboBox.setOnAction(e -> {
                if (suppressProjectSelection || loadingProject) {
                    return;
                }
                String selected = projectComboBox.getValue();
                if (selected != null && !selected.equals(currentProjectName)) {
                    switchProject(selected);
                }
            });
        }

        // Autoguardado periódico: si hubo cambios, se escribe el proyecto.
        autoSaveTimeline = new Timeline(new KeyFrame(Duration.seconds(20), e -> saveProjectIfDirty()));
        autoSaveTimeline.setCycleCount(Animation.INDEFINITE);
        autoSaveTimeline.play();

        Platform.runLater(this::loadStartupProject);
    }

    private void loadStartupProject() {
        List<String> names = ProjectStorage.listProjectNames();
        String lastName = ProjectStorage.readLastProjectName();
        String target = null;
        if (lastName != null && names.contains(lastName)) {
            target = lastName;
        } else if (!names.isEmpty()) {
            target = names.get(0);
        }

        if (target == null) {
            currentProjectName = "Default";
            restoreProject(new ProjectData());
            refreshProjectComboBox();
            saveCurrentProjectNow();
            return;
        }

        try {
            ProjectData data = ProjectStorage.load(ProjectStorage.fileForName(target));
            currentProjectName = target;
            restoreProject(data);
            projectDirty = false;
            ProjectStorage.writeLastProjectName(currentProjectName);
            refreshProjectComboBox();
            updateWindowTitle();
        } catch (IOException ex) {
            ex.printStackTrace();
            currentProjectName = target;
            restoreProject(new ProjectData());
            refreshProjectComboBox();
            showProjectError("Could not open project \"" + target + "\".\n" + ex.getMessage());
        }
    }

    private void switchProject(String name) {
        if (name == null || name.equals(currentProjectName)) {
            return;
        }

        // Nunca se pierde el proyecto actual: se guarda antes de cambiar.
        saveCurrentProjectNow();

        File file = ProjectStorage.fileForName(name);
        if (!file.isFile()) {
            refreshProjectComboBox();
            return;
        }

        try {
            ProjectData data = ProjectStorage.load(file);
            currentProjectName = name;
            restoreProject(data);
            projectDirty = false;
            ProjectStorage.writeLastProjectName(currentProjectName);
            refreshProjectComboBox();
            updateWindowTitle();
        } catch (IOException ex) {
            ex.printStackTrace();
            showProjectError("Could not open project \"" + name + "\".\n" + ex.getMessage());
            refreshProjectComboBox();
        }
    }

    @FXML
    private void handleNewProject(ActionEvent event) {
        TextInputDialog dialog = new TextInputDialog("New project");
        dialog.setTitle("New project");
        dialog.setHeaderText(null);
        dialog.setContentText("Project name:");
        dialog.setGraphic(null);
        styleProjectDialog(dialog);

        dialog.showAndWait().ifPresent(raw -> {
            String name = raw == null ? "" : raw.trim();
            if (!ProjectStorage.isValidProjectName(name)) {
                showProjectError("Invalid project name. Avoid these characters: \\ / : * ? \" < > |");
                return;
            }
            if (ProjectStorage.listProjectNames().stream().anyMatch(n -> n.equalsIgnoreCase(name))) {
                showProjectError("A project named \"" + name + "\" already exists.");
                return;
            }

            saveCurrentProjectNow();
            currentProjectName = name;
            restoreProject(new ProjectData());
            projectDirty = true;
            saveCurrentProjectNow();
            refreshProjectComboBox();
            updateWindowTitle();
        });
    }

    @FXML
    private void handleRenameCurrentProject(ActionEvent event) {
        String oldName = currentProjectName;
        if (oldName == null || oldName.isBlank()) {
            return;
        }

        TextInputDialog dialog = new TextInputDialog(oldName);
        dialog.setTitle("Rename project");
        dialog.setHeaderText(null);
        dialog.setContentText("New project name:");
        dialog.setGraphic(null);
        styleProjectDialog(dialog);

        dialog.showAndWait().ifPresent(raw -> {
            String newName = raw == null ? "" : raw.trim();
            if (newName.equals(oldName)) {
                return;
            }
            if (!ProjectStorage.isValidProjectName(newName)) {
                showProjectError("Invalid project name. Avoid these characters: \\ / : * ? \" < > |");
                return;
            }
            if (ProjectStorage.listProjectNames().stream()
                    .anyMatch(n -> n.equalsIgnoreCase(newName)
                            && !n.equalsIgnoreCase(oldName))) {
                showProjectError("A project named \"" + newName + "\" already exists.");
                return;
            }

            // Make sure the file on disk matches the open project before the
            // rename, so no pending change is lost.
            saveCurrentProjectNow();
            try {
                ProjectStorage.renameProject(oldName, newName);
            } catch (IOException ex) {
                ex.printStackTrace();
                showProjectError("Could not rename project \"" + oldName + "\".\n" + ex.getMessage());
                refreshProjectComboBox();
                return;
            }

            currentProjectName = newName;
            ProjectStorage.writeLastProjectName(currentProjectName);
            refreshProjectComboBox();
            updateWindowTitle();
        });
    }

    @FXML
    private void handleSaveProject(ActionEvent event) {
        saveCurrentProjectNow();
    }

    @FXML
    private void handleDeleteCurrentProject(ActionEvent event) {
        deleteProject(currentProjectName);
    }

    /**
     * Pide confirmación y borra un proyecto del disco.
     */
    private void deleteProject(String name) {
        if (name == null || name.isBlank()) {
            return;
        }

        File file = ProjectStorage.fileForName(name);
        if (!file.isFile()) {
            refreshProjectComboBox();
            return;
        }

        boolean isCurrent = name.equals(currentProjectName);
        // Se cierran los desplegables para que el aviso modal se vea limpio.
        if (projectComboBox != null) {
            projectComboBox.hide();
        }
        if (fileMenu != null) {
            fileMenu.hide();
        }
        if (!confirmDeleteProject(name, isCurrent)) {
            return;
        }

        performDeleteProject(name);
    }

    private boolean confirmDeleteProject(String name, boolean isCurrent) {
        ButtonType deleteButton = new ButtonType("Delete", ButtonBar.ButtonData.OK_DONE);

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Delete project");
        alert.setHeaderText("Delete project \"" + name + "\"?");
        alert.setGraphic(null);

        StringBuilder content = new StringBuilder(
                "This will permanently delete the project and all of its samples.\n"
                        + "This action cannot be undone.");
        if (isCurrent) {
            content.append("\n\n");
            content.append(hasOtherProject(name)
                    ? "This project is currently open. The app will switch to another project."
                    : "This is the only project. A new empty project will be created.");
        }
        alert.setContentText(content.toString());

        alert.getButtonTypes().setAll(ButtonType.CANCEL, deleteButton);
        alert.getDialogPane().setGraphic(null);

        // La opción segura (Cancel) es la predeterminada.
        if (alert.getDialogPane().lookupButton(ButtonType.CANCEL) instanceof Button cancelButton) {
            cancelButton.setDefaultButton(true);
        }
        if (alert.getDialogPane().lookupButton(deleteButton) instanceof Button dangerButton) {
            dangerButton.setDefaultButton(false);
            dangerButton.setStyle("-fx-text-fill: #ff5555;");
        }

        styleProjectDialog(alert);
        return alert.showAndWait().filter(deleteButton::equals).isPresent();
    }

    private boolean hasOtherProject(String name) {
        return ProjectStorage.listProjectNames().stream().anyMatch(n -> !n.equals(name));
    }

    /**
     * Borra el archivo del proyecto. Si es el que está abierto, primero se
     * cambia a otro (o se crea uno vacío) para que el autoguardado no lo
     * vuelva a crear.
     */
    private void performDeleteProject(String name) {
        File file = ProjectStorage.fileForName(name);
        boolean isCurrent = name.equals(currentProjectName);

        if (isCurrent) {
            List<String> others = ProjectStorage.listProjectNames().stream()
                    .filter(n -> !n.equals(name))
                    .toList();

            if (!others.isEmpty()) {
                switchProject(others.get(0));
                // Si el cambio falló, no se borra nada.
                if (name.equals(currentProjectName)) {
                    return;
                }
            } else {
                String freshName = createUntitledProjectName();
                currentProjectName = freshName;
                restoreProject(new ProjectData());
                projectDirty = false;
                saveCurrentProjectNow();
            }
        }

        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException ex) {
            ex.printStackTrace();
            showProjectError("Could not delete project \"" + name + "\".\n" + ex.getMessage());
            refreshProjectComboBox();
            return;
        }

        if (name.equals(ProjectStorage.readLastProjectName())) {
            ProjectStorage.writeLastProjectName(currentProjectName);
        }

        refreshProjectComboBox();
        updateWindowTitle();
    }

    private String createUntitledProjectName() {
        String base = "Untitled";
        String candidate = base;
        int counter = 2;
        while (ProjectStorage.fileForName(candidate).exists()) {
            candidate = base + " " + counter++;
        }
        return candidate;
    }

    public void markProjectDirty() {
        if (!loadingProject) {
            projectDirty = true;
        }
    }

    /**
     * Guarda el proyecto actual. Es seguro llamarlo varias veces: se usa en el
     * autoguardado, al cambiar de proyecto, al cerrar y desde FILE > Save.
     */
    public void saveCurrentProjectNow() {
        if (loadingProject) {
            return;
        }

        String name = currentProjectName == null || currentProjectName.isBlank()
                ? "Default"
                : currentProjectName;

        try {
            ProjectStorage.save(ProjectStorage.fileForName(name), captureProject());
            projectDirty = false;
            ProjectStorage.writeLastProjectName(name);
            updateWindowTitle();
        } catch (IOException ex) {
            System.err.println("Could not save project: " + ex.getMessage());
            ex.printStackTrace();
        }
    }

    private void saveProjectIfDirty() {
        if (projectDirty) {
            saveCurrentProjectNow();
        }
    }

    /**
     * Guarda solo si hay cambios pendientes. Se usa al cerrar la ventana para
     * no recomprimir samples que ya están a salvo.
     */
    public void saveProjectIfDirtyNow() {
        if (!loadingProject) {
            saveProjectIfDirty();
        }
    }

    private ProjectData captureProject() {
        ProjectData data = new ProjectData();
        data.bpm = GlobalState.getBpm();

        for (Object pattern : patternListView.getItems()) {
            if (pattern != null) {
                data.patterns.add(String.valueOf(pattern));
            }
        }

        for (javafx.scene.Node node : trackHeadersContainer.getChildren()) {
            if (node instanceof Label label) {
                data.playlistTracks.add(label.getText());
            }
        }

        for (PlaylistItem item : songData) {
            ProjectData.ClipData clip = new ProjectData.ClipData();
            clip.patternName = item.getPatternName();
            clip.startBeat = item.getStartBeat();
            clip.trackIndex = item.getTrackIndex();
            clip.durationBars = item.getDurationBars();
            data.clips.add(clip);
        }

        ChannelRackController rack = GlobalState.getChannelRackController();
        if (rack != null) {
            data.rows = rack.captureRows();
        }
        data.mixerSlots = MixerManager.getInstance().captureSlots();
        return data;
    }

    private void restoreProject(ProjectData data) {
        loadingProject = true;
        try {
            if (songTimeline != null && songTimeline.getStatus() == Animation.Status.RUNNING) {
                handleStopSong();
            }

            double bpm = data.bpm > 0 ? data.bpm : 120.0;
            bpm = Math.max(MIN_BPM, Math.min(MAX_BPM, bpm));
            bpmSpinner.getValueFactory().setValue(bpm);
            GlobalState.setBpm(bpm);

            patternListView.getItems().clear();
            for (String pattern : data.patterns) {
                if (pattern != null && !pattern.isBlank() && !patternListView.getItems().contains(pattern)) {
                    patternListView.getItems().add(pattern);
                }
            }

            songData.clear();
            clearClipNodes();

            // Restaura primero el mixer y las filas del rack para que los
            // bloques de la Playlist puedan dibujar la forma de onda.
            MixerManager.getInstance().restoreSlots(data.mixerSlots);
            ensureRackLoaded();
            ChannelRackController rack = GlobalState.getChannelRackController();
            if (rack != null) {
                rack.restoreRows(data.rows);
            }

            for (ProjectData.ClipData clip : data.clips) {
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

            int trackCount = Math.min(data.playlistTracks.size(),
                    trackHeadersContainer.getChildren().size());
            for (int i = 0; i < trackCount; i++) {
                if (trackHeadersContainer.getChildren().get(i) instanceof Label label) {
                    String name = data.playlistTracks.get(i);
                    if (name != null && !name.isBlank()) {
                        label.setText(name);
                    }
                }
            }
        } finally {
            loadingProject = false;
        }
    }

    private void clearClipNodes() {
        playlistGridContent.getChildren().removeIf(node -> node.getUserData() instanceof PlaylistItem);
    }

    private void refreshProjectComboBox() {
        if (projectComboBox == null) {
            return;
        }
        suppressProjectSelection = true;
        try {
            List<String> names = ProjectStorage.listProjectNames();
            if (!names.contains(currentProjectName)) {
                names.add(currentProjectName);
            }
            Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
            projectComboBox.getItems().setAll(names);
            projectComboBox.setValue(currentProjectName);
        } finally {
            suppressProjectSelection = false;
        }
    }

    private void updateWindowTitle() {
        if (btnPlaySong == null || btnPlaySong.getScene() == null) {
            return;
        }
        if (btnPlaySong.getScene().getWindow() instanceof Stage stage) {
            stage.setTitle("Hydra - " + currentProjectName);
        }
    }

    private void styleProjectDialog(Dialog<?> dialog) {
        try {
            DialogPane pane = dialog.getDialogPane();
            // Misma apariencia oscura que el diálogo About: si no se aplica,
            // el encabezado queda con texto blanco sobre fondo claro.
            if (!pane.getStyleClass().contains("about-dialog")) {
                pane.getStyleClass().add("about-dialog");
            }
            java.net.URL css = getClass().getResource("/org/example/tunesfx/styles.css");
            if (css != null) {
                pane.getStylesheets().add(css.toExternalForm());
            }
            applyEnglishDialogButtons(pane);
        } catch (RuntimeException ignored) {
            // El diálogo funciona igual sin estilos.
        }
    }

    /**
     * Los botones estándar de JavaFX se traducen según el idioma del sistema.
     * Se fuerzan a inglés para que todos los diálogos de la app sean coherentes.
     */
    private void applyEnglishDialogButtons(DialogPane pane) {
        for (ButtonType type : pane.getButtonTypes()) {
            if (!(pane.lookupButton(type) instanceof Button button)) {
                continue;
            }
            if (type.getButtonData() == ButtonBar.ButtonData.CANCEL_CLOSE) {
                button.setText("Cancel");
            } else if (type.getButtonData() == ButtonBar.ButtonData.OK_DONE
                    && !"Delete".equals(button.getText())) {
                button.setText("Accept");
            }
        }
    }

    private void showProjectError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Hydra");
        alert.setHeaderText("Project error");
        alert.setContentText(message);
        alert.getDialogPane().setGraphic(null);
        styleProjectDialog(alert);
        alert.showAndWait();
    }

    private void setWindowIcon(Stage stage) {
        try {
            Image icon = new Image(getClass().getResourceAsStream("/images/logo.png"));
            stage.getIcons().add(icon);
        } catch (Exception e) {
            System.err.println("No se pudo cargar el icono de la ventana.");
        }
    }

    public void salir(ActionEvent actionEvent) {
        saveCurrentProjectNow();
        System.exit(0);
    }
}
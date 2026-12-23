package org.example.tunesfx.controller;

import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import org.example.tunesfx.audio.AudioCoordinator;
import org.example.tunesfx.audio.AudioSettingsDialog;
import org.example.tunesfx.utils.Dialogs;
import org.example.tunesfx.utils.GlobalState;

import java.io.File;

public class PrincipalController {
    @FXML private Button btnAddToLibrary;
    @FXML private TreeView libraryTreeView;
    @FXML private Spinner bpmSpinner;
    @FXML private Button btnStopSong;
    @FXML private Button btnPlaySong;
    @FXML private ListView<String> patternListView; // lista de patterns
    @FXML private ScrollPane playlistScrollPane;
    @FXML private HBox timelineHeader;
    @FXML private VBox trackHeadersContainer;
    @FXML private Pane playlistGridContent;
    @FXML private MenuButton fileMenu;
    @FXML private ComboBox<String> projectComboBox;

    private WindowManager windowManager;
    private PlaylistController playlistController;
    private LibraryController libraryController;
    private ProjectController projectController;
    private ExportController exportController;
    private static final double MIN_BPM = 10.0;
    private static final double MAX_BPM = 999.0;

    public PlaylistController getPlaylistController() {
        return playlistController;
    }

    public LibraryController getLibraryController() {
        return libraryController;
    }

    public ProjectController getProjectController() {
        return projectController;
    }

    public WindowManager getWindowManager() {
        return windowManager;
    }

    @FXML
    public void initialize() {
        GlobalState.setPrincipalController(this);
        windowManager = new WindowManager();
        playlistController = new PlaylistController(
                playlistScrollPane,
                timelineHeader,
                trackHeadersContainer,
                playlistGridContent,
                patternListView,
                this::markProjectDirty,
                this::setSongPlaying
        );
        libraryController = new LibraryController(
                libraryTreeView,
                btnAddToLibrary,
                this::loadSampleToRack
        );
        projectController = new ProjectController(
                projectComboBox,
                fileMenu,
                playlistController,
                this::applyProjectBpm,
                windowManager::ensureRackLoaded,
                this::updateWindowTitle
        );
        exportController = new ExportController(playlistController, btnPlaySong);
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
        GlobalState.bpmProperty().addListener((obs, oldVal, newVal) -> playlistController.refreshAllPatterns());

        // Atajos de teclado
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
        playlistController.initialize();
        libraryController.initialize();
        projectController.initialize();
    }

    @FXML
    private void handleOpenSynth(ActionEvent event) {
        windowManager.showSynth();
    }

    @FXML
    public void handleOpenChannelRack(ActionEvent actionEvent) {
        windowManager.showChannelRack();
    }

    @FXML
    public void handleOpenMixer(ActionEvent actionEvent) {
        windowManager.showMixer();
    }


    @FXML
    private void handlePlaySong() {
        playlistController.togglePlayback();
    }

    @FXML
    private void handleStopSong() {
        playlistController.stopPlayback();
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
        Dialogs.showAbout();
    }

    /**
     * Actualiza el color de los bloques de la Playlist de un patrón cuando se
     * elige un color distinto en su fila del Channel Rack.
     */
    public void refreshPlaylistClipColor(String patternName) {
        playlistController.refreshPlaylistClipColor(patternName);
    }

    public void addPatternFromSample(String patternName) {
        playlistController.addPatternFromSample(patternName);
    }

    /**
     * Actualiza la representación de los bloques de la Playlist de un patrón
     * cuando cambia su fila en el Channel Rack, el Piano Roll o su sample.
     */
    public void refreshPlaylistWaveform(String patternName) {
        playlistController.refreshPlaylistWaveform(patternName);
    }

    @FXML
    private void handleExportWav(ActionEvent event) {
        exportController.exportWithDialog();
    }

    // Librería de samples
    @FXML
    private void handleAddToLibrary(ActionEvent event) {
        libraryController.addFolderFromChooser();
    }

    private void loadSampleToRack(File sampleFile) {
        ChannelRackController rack = GlobalState.getChannelRackController();
        if (rack != null) {
            String fileName = sampleFile.getName();
            String trackName = fileName.replace(".wav", "");
            rack.addTrackFromLibrary(trackName, sampleFile);
        } else {
            windowManager.showChannelRack();
            ChannelRackController opened = GlobalState.getChannelRackController();
            if (opened != null) {
                String fileName = sampleFile.getName();
                String trackName = fileName.replace(".wav", "");
                opened.addTrackFromLibrary(trackName, sampleFile);
            }
        }
    }

    // =====================================================================
    // PROYECTOS: los handlers FXML delegan en ProjectController
    // =====================================================================

    @FXML
    private void handleNewProject(ActionEvent event) {
        projectController.newProjectFromDialog();
    }

    @FXML
    private void handleRenameCurrentProject(ActionEvent event) {
        projectController.renameCurrentProjectFromDialog();
    }

    @FXML
    private void handleSaveProject(ActionEvent event) {
        saveCurrentProjectNow();
    }

    @FXML
    private void handleDeleteCurrentProject(ActionEvent event) {
        projectController.deleteCurrentProject();
    }

    public void markProjectDirty() {
        projectController.markProjectDirty();
    }

    /** Guarda el proyecto actual. Es seguro llamarlo varias veces. */
    public void saveCurrentProjectNow() {
        projectController.saveCurrentProjectNow();
    }

    /** Guarda solo si hay cambios pendientes (se usa al cerrar la ventana). */
    public void saveProjectIfDirtyNow() {
        projectController.saveProjectIfDirtyNow();
    }

    /** Aplica el BPM restaurado al spinner y al estado global. */
    private void applyProjectBpm(double bpm) {
        bpmSpinner.getValueFactory().setValue(bpm);
        GlobalState.setBpm(bpm);
    }

    private void updateWindowTitle(String projectName) {
        if (btnPlaySong == null || btnPlaySong.getScene() == null) {
            return;
        }
        if (btnPlaySong.getScene().getWindow() instanceof Stage stage) {
            stage.setTitle("Hydra - " + projectName);
        }
    }

    public void salir(ActionEvent actionEvent) {
        saveCurrentProjectNow();
        System.exit(0);
    }
}

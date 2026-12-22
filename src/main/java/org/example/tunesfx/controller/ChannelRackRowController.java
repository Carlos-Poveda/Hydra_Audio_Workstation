package org.example.tunesfx.controller;

import javafx.animation.PauseTransition;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import org.example.tunesfx.audio.PianoRollNote;
import org.example.tunesfx.audio.Sample;
import org.example.tunesfx.audio.SamplePlayer;
import org.example.tunesfx.audio.StepData;
import org.example.tunesfx.mixer.MixerManager;
import org.example.tunesfx.mixer.MixerSlot;
import org.example.tunesfx.ui.ClipColors;
import org.example.tunesfx.utils.AudioFileLoader;
import org.example.tunesfx.utils.GlobalState;

import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

public class ChannelRackRowController {

    @FXML private Button playRowButtom;
    @FXML private Button muteRowButtom;
    @FXML private Button deleteRowButton;
    @FXML private Label trackNameLabel;
    @FXML private Label pianoRollBadge;
    @FXML private Button stepBtn1, stepBtn2, stepBtn3, stepBtn4;
    @FXML private Button stepBtn5, stepBtn6, stepBtn7, stepBtn8;
    @FXML private Button stepBtn9, stepBtn10, stepBtn11, stepBtn12;
    @FXML private Button stepBtn13, stepBtn14, stepBtn15, stepBtn16;
    @FXML private Button stepBtn17, stepBtn18, stepBtn19, stepBtn20;
    @FXML private Button stepBtn21, stepBtn22, stepBtn23, stepBtn24;
    @FXML private Button stepBtn25, stepBtn26, stepBtn27, stepBtn28;
    @FXML private Button stepBtn29, stepBtn30, stepBtn31, stepBtn32;
    @FXML private Button stepBtn33, stepBtn34, stepBtn35, stepBtn36;
    @FXML private Button stepBtn37, stepBtn38, stepBtn39, stepBtn40;
    @FXML private Button stepBtn41, stepBtn42, stepBtn43, stepBtn44;
    @FXML private Button stepBtn45, stepBtn46, stepBtn47, stepBtn48;
    @FXML private Button stepBtn49, stepBtn50, stepBtn51, stepBtn52;
    @FXML private Button stepBtn53, stepBtn54, stepBtn55, stepBtn56;
    @FXML private Button stepBtn57, stepBtn58, stepBtn59, stepBtn60;
    @FXML private Button stepBtn61, stepBtn62, stepBtn63, stepBtn64;
    // Lista para acceder a los botones por índice
    private List<Button> stepButtons;

    // El sample que esta fila debe reproducir
    private Sample mySample;

    private Runnable deleteCallback;
    private boolean mute = false;
    private boolean mono = true;
    private String clipColor = "";
    private final Object sequencerVoiceOwner = new Object();
    private final Object patternVoiceOwner = new Object();
    private final Object previewVoiceOwner = new Object();

    // Melodic pattern created in the piano roll. While it is enabled it
    // replaces this row's 16th-note step pattern.
    private final List<PianoRollNote> pianoRollNotes = new ArrayList<>();
    private boolean pianoRollEnabled = false;

    private Stage pianoRollStage;
    private PianoRollController pianoRollController;
    private final List<PauseTransition> pianoRollPreviewSchedulers = new ArrayList<>();
    private int previewReferenceStep = 0;
    /** Internal mixer slot index (1..99), or -1 when not sent to the mixer. */
    private int mixerSlot = -1;

    public static final int NUM_STEPS = 64;

    @FXML
    public void initialize() {
        stepButtons = Arrays.asList(
                stepBtn1, stepBtn2, stepBtn3, stepBtn4, stepBtn5, stepBtn6, stepBtn7, stepBtn8,
                stepBtn9, stepBtn10, stepBtn11, stepBtn12, stepBtn13, stepBtn14, stepBtn15, stepBtn16,
                stepBtn17, stepBtn18, stepBtn19, stepBtn20, stepBtn21, stepBtn22, stepBtn23, stepBtn24,
                stepBtn25, stepBtn26, stepBtn27, stepBtn28, stepBtn29, stepBtn30, stepBtn31, stepBtn32,
                stepBtn33, stepBtn34, stepBtn35, stepBtn36, stepBtn37, stepBtn38, stepBtn39, stepBtn40,
                stepBtn41, stepBtn42, stepBtn43, stepBtn44, stepBtn45, stepBtn46, stepBtn47, stepBtn48,
                stepBtn49, stepBtn50, stepBtn51, stepBtn52, stepBtn53, stepBtn54, stepBtn55, stepBtn56,
                stepBtn57, stepBtn58, stepBtn59, stepBtn60, stepBtn61, stepBtn62, stepBtn63, stepBtn64
        );

        for (Button btn : stepButtons) {
            btn.setUserData(new StepData());
            btn.setOnMouseClicked(this::handleMouseClick);
        }
        updatePianoRollBadge();
    }

    private void markDirty() {
        PrincipalController principal = GlobalState.getPrincipalController();
        if (principal != null) {
            principal.markProjectDirty();
        }
    }

    private void refreshPlaylistPattern() {
        PrincipalController principal = GlobalState.getPrincipalController();
        if (principal != null && trackNameLabel != null) {
            principal.refreshPlaylistWaveform(trackNameLabel.getText());
        }
    }

    private void handleMouseClick(MouseEvent event) {
        Button clickedButton = (Button) event.getSource();
        StepData data = (StepData) clickedButton.getUserData();

        if (event.getButton() == MouseButton.PRIMARY) {
            // --- CLICK IZQUIERDO: Encender/Apagar ---
            boolean newState = !data.isActive();
            data.setActive(newState);

            if (newState) {
                clickedButton.getStyleClass().add("step-button-on");
            } else {
                clickedButton.getStyleClass().remove("step-button-on");
            }
            markDirty();
            refreshPlaylistPattern();

        } else if (event.getButton() == MouseButton.SECONDARY) {
            showMenu(clickedButton, data, event.getScreenX(), event.getScreenY());
        }
    }

    // MENÚ DE STEPS

    private void showMenu(Button btn, StepData data, double x, double y) {
        // The row preview uses the last step whose menu was opened, so
        // auditioning the sample reflects changes such as pitch or duration.
        int stepIndex = stepButtons.indexOf(btn);
        if (stepIndex >= 0) {
            previewReferenceStep = stepIndex;
        }

        ContextMenu menu = new ContextMenu();
        menu.getStyleClass().add("context-menu");

        // --- SECCIÓN 1: PITCH ---
        Menu pitchMenu = new Menu("Pitch");

        MenuItem resetItem = new MenuItem("Reset (Original)");
        resetItem.setOnAction(e -> {
            data.setSemitoneOffset(0);
            updateButtonText(btn, data);
        });
        pitchMenu.getItems().add(resetItem);

        for (int i = 12; i >= -12; i--) {
            if (i == 0) continue;
            final int offset = i;
            MenuItem item = new MenuItem((offset > 0 ? "+" : "") + offset + " Semi");
            item.setOnAction(e -> {
                data.setSemitoneOffset(offset);
                updateButtonText(btn, data);
                if (!data.isActive()) { data.setActive(true); btn.getStyleClass().add("step-button-on"); }
            });
            pitchMenu.getItems().add(item);
        }
        menu.getItems().add(pitchMenu);

        menu.getItems().add(new SeparatorMenuItem());

        // --- SECCIÓN 2: ATTACK (Slider) ---
        Slider attackSlider = new Slider(0, 0.5, data.getAttack()); // Máx 50% del sample
        attackSlider.setShowTickLabels(false);
        Label attackLabel = new Label("Attack: " + String.format("%.2f", data.getAttack()));
        attackSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            data.setAttack(newVal.doubleValue());
            attackLabel.setText("Attack: " + String.format("%.2f", newVal));
        });

        VBox attackBox = new VBox(attackLabel, attackSlider);
        attackBox.setPadding(new Insets(5));
        CustomMenuItem attackItem = new CustomMenuItem(attackBox);
        attackItem.setHideOnClick(false); // ¡Importante para poder arrastrar!
        menu.getItems().add(attackItem);

        // --- SECCIÓN 3: RELEASE (Slider) ---
        Slider releaseSlider = new Slider(0, 0.5, data.getRelease()); // Máx 50% del sample
        Label releaseLabel = new Label("Release: " + String.format("%.2f", data.getRelease()));
        releaseSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            data.setRelease(newVal.doubleValue());
            releaseLabel.setText("Release: " + String.format("%.2f", newVal));
        });

        VBox releaseBox = new VBox(releaseLabel, releaseSlider);
        releaseBox.setPadding(new Insets(5));
        CustomMenuItem releaseItem = new CustomMenuItem(releaseBox);
        releaseItem.setHideOnClick(false);
        menu.getItems().add(releaseItem);

        // --- SECCIÓN 4: VOLUMEN (Slider) ---
        Slider volSlider = new Slider(0, 1.0, data.getVolume());
        Label volLabel = new Label("Volume: " + (int)(data.getVolume()*100) + "%");
        volSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            data.setVolume(newVal.doubleValue());
            volLabel.setText("Vol: " + (int)(newVal.doubleValue()*100) + "%");
        });

        VBox volBox = new VBox(volLabel, volSlider);
        volBox.setPadding(new Insets(5));
        CustomMenuItem volItem = new CustomMenuItem(volBox);
        volItem.setHideOnClick(false);
        menu.getItems().add(volItem);

        menu.show(btn, x, y);
        menu.setOnHidden(e -> {
            markDirty();
            refreshPlaylistPattern();
        });

        // --- SECCIÓN 5: DURACIÓN (Slider) ---
        // Rango: 0.01 (1%) a 1.0 (100%)
        Slider durationSlider = new Slider(0.01, 1.0, data.getDurationFactor());
        Label durationLabel = new Label("Duration: " + (int)(data.getDurationFactor()*100) + "%");

        durationSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            double value = newVal.doubleValue();
            if (pianoRollEnabled) {
                // Piano-roll patterns have no per-step duration: the slider
                // acts as the row-wide duration scale for the melody.
                applyToAllSteps(d -> d.setDurationFactor(value));
            } else {
                data.setDurationFactor(value);
            }
            durationLabel.setText("Duración: " + (int) (value * 100) + "%");
            refreshPlaylistPattern();
        });

        VBox durationBox = new VBox(durationLabel, durationSlider);
        durationBox.setPadding(new Insets(5));
        CustomMenuItem durationItem = new CustomMenuItem(durationBox);
        durationItem.setHideOnClick(false);
        menu.getItems().add(durationItem);

        // --- SECCIÓN 6: DELAY (Slider) ---
        // Rango: 0.0 (0%) a 1.0 (100% del paso, es decir, sonar casi en el siguiente paso)
        Slider delaySlider = new Slider(0.0, 1.0, data.getDelay());
        Label delayLabel = new Label("Delay: " + (int)(data.getDelay()*100) + "%");
        delayLabel.setStyle("-fx-text-fill: white;");

        delaySlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            data.setDelay(newVal.doubleValue());
            delayLabel.setText("Delay: " + (int)(newVal.doubleValue()*100) + "%");
        });

        VBox delayBox = new VBox(delayLabel, delaySlider);
        delayBox.setPadding(new Insets(5));
        CustomMenuItem delayItem = new CustomMenuItem(delayBox);
        delayItem.setHideOnClick(false);
        delayItem.setStyle("-fx-background-color: transparent;");
        menu.getItems().add(delayItem);

        // --- SECCIÓN 7: PANNING (Slider) ---
        // Rango: -1.0 (L) a 1.0 (R)
        Slider panSlider = new Slider(-1.0, 1.0, data.getPan());

        // Etiqueta dinámica para saber si está Left, Right o Center
        Label panLabel = new Label(formatPanLabel(data.getPan()));
        panLabel.setStyle("-fx-text-fill: white;");

        panSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            data.setPan(newVal.doubleValue());
            panLabel.setText(formatPanLabel(newVal.doubleValue()));
        });

        VBox panBox = new VBox(panLabel, panSlider);
        panBox.setPadding(new Insets(5));
        CustomMenuItem panItem = new CustomMenuItem(panBox);
        panItem.setHideOnClick(false);
        panItem.setStyle("-fx-background-color: transparent;");
        menu.getItems().add(panItem);
    }

    // Numerito en el botón si tiene pitch
    private void updateButtonText(Button btn, StepData data) {
        int offset = data.getSemitoneOffset();
        if (offset == 0) {
            btn.setText("");
        } else {
            btn.setText(String.valueOf(offset));
            btn.setStyle("-fx-font-size: 9px; -fx-padding: 0;");
        }
    }

    public void handleLabelClick(MouseEvent event) {
        if (event.getButton() == MouseButton.SECONDARY) {
            showTrackSettingsMenu(event.getScreenX(), event.getScreenY());
        }
    }

    // MENÚ GENERAL

    private void showTrackSettingsMenu(double x, double y) {
        ContextMenu menu = new ContextMenu();
        menu.getStyleClass().add("context-menu"); 

        TextField renameField = new TextField(trackNameLabel.getText());
        renameField.setPromptText("Renombrar pista...");
        renameField.setStyle("-fx-background-color: #333333; -fx-text-fill: white;"); // Estilo oscuro

        Label titleLabel = new Label("Track Settings / Rename:");
        titleLabel.setStyle("-fx-text-fill: white; -fx-font-weight: bold;");

        VBox renameBox = new VBox(5, titleLabel, renameField);
        renameBox.setPadding(new Insets(10));

        CustomMenuItem renameItem = new CustomMenuItem(renameBox);
        renameItem.setHideOnClick(false);
        renameItem.setStyle("-fx-background-color: transparent;");
        menu.getItems().add(renameItem);

        renameField.setOnAction(e -> {
            String newName = renameField.getText();
            if (newName != null && !newName.trim().isEmpty()) {
                setTrackName(newName.trim());
                menu.hide();
            }
        });

        menu.getItems().add(new SeparatorMenuItem());

        addClipColorSelector(menu);

        menu.getItems().add(new SeparatorMenuItem());

        MenuItem pianoRollItem = new MenuItem("Open in Piano Roll...");
        pianoRollItem.setOnAction(e -> {
            menu.hide();
            openPianoRoll();
        });
        menu.getItems().add(pianoRollItem);

        CheckMenuItem pianoRollPatternItem = new CheckMenuItem("Use piano roll pattern");
        pianoRollPatternItem.setSelected(pianoRollEnabled);
        pianoRollPatternItem.setOnAction(e ->
                setPianoRollEnabled(pianoRollPatternItem.isSelected()));
        menu.getItems().add(pianoRollPatternItem);

        menu.getItems().add(new SeparatorMenuItem());

        MenuItem duplicateItem = new MenuItem("Duplicate Sound");
        duplicateItem.setOnAction(e -> {
            menu.hide();
            ChannelRackController rack = GlobalState.getChannelRackController();
            if (rack != null) {
                rack.duplicateRow(this);
            }
        });
        menu.getItems().add(duplicateItem);

        StepData referenceData = (StepData) stepBtn1.getUserData();

        // 1. Botón Enviar a Playlist
        MenuItem sendToPlaylistItem = new MenuItem("Send to Playlist as Pattern");

        sendToPlaylistItem.setOnAction(e -> {

            String nameToSend = renameField.getText().trim();
            if (nameToSend.isEmpty()) {
                nameToSend = trackNameLabel.getText();
            } else {
                setTrackName(nameToSend);
            }

            PrincipalController pc = GlobalState.getPrincipalController();
            if (pc != null) {
                pc.addPatternFromSample(nameToSend);
                menu.hide(); 
            } else {
                System.err.println("Error: No se encontró la ventana principal.");
            }
        });

        menu.getItems().add(sendToPlaylistItem);

        MenuItem sendToMixerItem = new MenuItem(mixerSlot >= 0
                ? "Send to Mixer... (Slot " + (mixerSlot + 1) + ")"
                : "Send to Mixer...");
        sendToMixerItem.setOnAction(e -> {
            String nameToSend = renameField.getText().trim();
            if (!nameToSend.isEmpty()) {
                setTrackName(nameToSend);
            }
            menu.hide();
            showSendToMixerDialog();
        });
        menu.getItems().add(sendToMixerItem);
        menu.getItems().add(new SeparatorMenuItem());

        CheckMenuItem monoItem = new CheckMenuItem("Cut itself (mono)");
        monoItem.setSelected(mono);
        monoItem.setOnAction(e -> setMono(monoItem.isSelected()));
        menu.getItems().add(monoItem);
        menu.getItems().add(new SeparatorMenuItem());

        // --- PARTE 2: CONTROLES GLOBALES ---

        // 2.1 PITCH GLOBAL
        Menu pitchMenu = new Menu("Set All Pitch");

        MenuItem resetItem = new MenuItem("Reset All (C5)");
        resetItem.setOnAction(e -> applyToAllSteps(d -> d.setSemitoneOffset(0)));
        pitchMenu.getItems().add(resetItem);

        for (int i = 12; i >= -12; i--) {
            if (i == 0) continue;
            final int offset = i;
            MenuItem item = new MenuItem((offset > 0 ? "+" : "") + offset + " Semi");
            item.setOnAction(e -> applyToAllSteps(d -> d.setSemitoneOffset(offset)));
            pitchMenu.getItems().add(item);
        }
        menu.getItems().add(pitchMenu);
        // 2.2 ATTACK GLOBAL
        Slider attackSlider = new Slider(0, 0.5, referenceData.getAttack());
        Label attackLabel = new Label("All Attack: " + String.format("%.2f", referenceData.getAttack()));
        attackLabel.setStyle("-fx-text-fill: white;");

        attackSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            double val = newVal.doubleValue();
            attackLabel.setText("All Attack: " + String.format("%.2f", val));
            applyToAllSteps(d -> d.setAttack(val));
        });
        addSliderToMenu(menu, attackLabel, attackSlider);
        // 2.3 RELEASE GLOBAL
        Slider releaseSlider = new Slider(0, 0.5, referenceData.getRelease());
        Label releaseLabel = new Label("All Release: " + String.format("%.2f", referenceData.getRelease()));
        releaseLabel.setStyle("-fx-text-fill: white;");

        releaseSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            double val = newVal.doubleValue();
            releaseLabel.setText("All Release: " + String.format("%.2f", val));
            applyToAllSteps(d -> d.setRelease(val));
        });
        addSliderToMenu(menu, releaseLabel, releaseSlider);
        // 2.4 VOLUME GLOBAL
        Slider volSlider = new Slider(0, 1.0, referenceData.getVolume());
        Label volLabel = new Label("All Volume: " + (int)(referenceData.getVolume()*100) + "%");
        volLabel.setStyle("-fx-text-fill: white;");

        volSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            double val = newVal.doubleValue();
            volLabel.setText("All Volume: " + (int)(val*100) + "%");
            applyToAllSteps(d -> d.setVolume(val));
        });
        addSliderToMenu(menu, volLabel, volSlider);
        // 2.5 DURATION GLOBAL
        Slider durSlider = new Slider(0.01, 1.0, referenceData.getDurationFactor());
        Label durLabel = new Label("All Duration: " + (int)(referenceData.getDurationFactor()*100) + "%");
        durLabel.setStyle("-fx-text-fill: white;");

        durSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            double val = newVal.doubleValue();
            durLabel.setText("All Duration: " + (int)(val*100) + "%");
            applyToAllSteps(d -> d.setDurationFactor(val));
            refreshPlaylistPattern();
        });
        addSliderToMenu(menu, durLabel, durSlider);
        // 2.6 DELAY GLOBAL
        Slider delaySlider = new Slider(0.0, 1.0, referenceData.getDelay());
        Label delayLabel = new Label("All Delay: " + (int)(referenceData.getDelay()*100) + "%");
        delayLabel.setStyle("-fx-text-fill: white;");

        delaySlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            double val = newVal.doubleValue();
            delayLabel.setText("All Delay: " + (int)(val*100) + "%");
            applyToAllSteps(d -> d.setDelay(val));
        });
        addSliderToMenu(menu, delayLabel, delaySlider);
        // 2.7 PANNING GLOBAL
        Slider panSlider = new Slider(-1.0, 1.0, referenceData.getPan());
        Label panLabel = new Label("All Pan: " + formatPanLabel(referenceData.getPan()));
        panLabel.setStyle("-fx-text-fill: white;");
        panSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            double val = newVal.doubleValue();
            panLabel.setText("All Pan: " + formatPanLabel(val));
            applyToAllSteps(d -> d.setPan(val));
        });
        addSliderToMenu(menu, panLabel, panSlider);
        menu.show(trackNameLabel, x, y);
        menu.setOnHidden(e -> {
            markDirty();
            refreshPlaylistPattern();
        });
        renameField.requestFocus();
    }

    /**
     * Pequeña paleta de colores para los bloques de este sonido en la Playlist.
     * "Auto" vuelve al color derivado del nombre del patrón.
     */
    private void addClipColorSelector(ContextMenu menu) {
        String current = ClipColors.normalize(clipColor);
        boolean autoSelected = current == null;

        Label title = new Label("Block color");
        title.setStyle("-fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 11px;");

        Button autoButton = new Button("Auto");
        autoButton.setStyle("-fx-background-color: transparent; -fx-text-fill: "
                + (autoSelected ? "#FFFFFF" : "#8A8A8A")
                + "; -fx-font-size: 10px; -fx-padding: 0 2 0 2; -fx-cursor: hand;"
                + (autoSelected ? " -fx-underline: true;" : ""));
        autoButton.setOnAction(e -> {
            setClipColor("");
            menu.hide();
        });

        HBox header = new HBox(8, title, autoButton);
        header.setAlignment(Pos.CENTER_LEFT);

        FlowPane swatches = new FlowPane(5, 5);
        swatches.setPrefWrapLength(100);
        for (String hex : ClipColors.PALETTE) {
            Button swatch = new Button();
            boolean selected = hex.equals(current);
            swatch.setMinSize(16, 16);
            swatch.setPrefSize(16, 16);
            swatch.setMaxSize(16, 16);
            swatch.setStyle("-fx-background-color: " + hex + ";"
                    + " -fx-background-radius: 3; -fx-border-radius: 3;"
                    + " -fx-border-color: " + (selected ? "#FFFFFF" : "#1E1E1E") + ";"
                    + " -fx-border-width: " + (selected ? 2 : 1) + ";"
                    + " -fx-padding: 0; -fx-cursor: hand;");
            swatch.setTooltip(new Tooltip(hex));
            swatch.setOnAction(e -> {
                setClipColor(hex);
                menu.hide();
            });
            swatches.getChildren().add(swatch);
        }

        VBox colorBox = new VBox(6, header, swatches);
        colorBox.setPadding(new Insets(8, 10, 8, 10));
        CustomMenuItem colorItem = new CustomMenuItem(colorBox);
        colorItem.setHideOnClick(false);
        colorItem.setStyle("-fx-background-color: transparent;");
        menu.getItems().add(colorItem);
    }

    private void addSliderToMenu(ContextMenu menu, Label label, Slider slider) {
        VBox box = new VBox(label, slider);
        box.setPadding(new Insets(5));
        CustomMenuItem item = new CustomMenuItem(box);
        item.setHideOnClick(false);
        item.setStyle("-fx-background-color: transparent;");
        menu.getItems().add(item);
    }
 
    public StepData getStepData(int step) {
        if (stepButtons == null || step < 0 || step >= stepButtons.size()) return null;
        return (StepData) stepButtons.get(step).getUserData();
    }

    public void setOnDelete(Runnable callback) {
        this.deleteCallback = callback;
    }

    @FXML
    private void handleDeleteRow() {
        if (deleteCallback != null) {
            deleteCallback.run();
        } else {
            System.err.println("Error al borrar la fila.");
        }
    }

    public void setSample(Sample sample) {
        this.mySample = sample;
        if (trackNameLabel != null) {
            refreshPlaylistPattern();
        }
    }
 
    public Sample getSample() {
        return mySample;
    }

    public boolean isMono() {
        return mono;
    }

    public void setMono(boolean mono) {
        this.mono = mono;
        markDirty();
        refreshPlaylistPattern();
    }

    public String getClipColor() {
        return clipColor;
    }

    /** Color elegido para los bloques en la Playlist ("" = automático). */
    public void setClipColor(String color) {
        String normalized = ClipColors.normalize(color);
        String next = normalized == null ? "" : normalized;
        if (next.equals(clipColor)) {
            return;
        }
        clipColor = next;
        markDirty();
        PrincipalController principal = GlobalState.getPrincipalController();
        if (principal != null && trackNameLabel != null) {
            principal.refreshPlaylistClipColor(trackNameLabel.getText());
        }
    }

    /** Restaura el color guardado en un proyecto sin marcar cambios. */
    public void restoreClipColor(String color) {
        String normalized = ClipColors.normalize(color);
        clipColor = normalized == null ? "" : normalized;
    }

    public boolean isMuted() {
        return mute;
    }

    /**
     * Aplica el estado de mute sin tocar los volúmenes de los steps.
     * Se usa al restaurar un proyecto (los volúmenes ya vienen guardados).
     */
    public void setMuted(boolean muted) {
        this.mute = muted;
        updateMuteButtonStyle();
    }

    /** Updates the mute button appearance through CSS classes so hover works. */
    private void updateMuteButtonStyle() {
        if (muteRowButtom == null) {
            return;
        }
        if (mute) {
            muteRowButtom.getStyleClass().add("channel-rack-action-button-muted");
        } else {
            muteRowButtom.getStyleClass().remove("channel-rack-action-button-muted");
        }
    }

    /**
     * Repinta los botones de step a partir de su StepData, tras restaurar
     * un proyecto (activo, pitch, etc.).
     */
    public void refreshStepVisuals() {
        for (Button button : stepButtons) {
            StepData data = (StepData) button.getUserData();
            if (data == null) {
                continue;
            }
            button.getStyleClass().remove("step-button-on");
            if (data.isActive()) {
                button.getStyleClass().add("step-button-on");
            }
            updateButtonText(button, data);
        }
    }

    public Object getSequencerVoiceOwner() {
        return sequencerVoiceOwner;
    }

    public Object getPatternVoiceOwner() {
        return patternVoiceOwner;
    }

    public Object getPreviewVoiceOwner() {
        return previewVoiceOwner;
    }

    public boolean isStepOn(int step) {
        if (step < 0 || step >= stepButtons.size()) return false;
        return stepButtons.get(step).getStyleClass().contains("step-button-on");
    }

    public void setPlayhead(int step) {
        if (step < 0 || step >= stepButtons.size()) return;
        stepButtons.get(step).getStyleClass().add("step-button-playhead");
    }

    public void clearPlayhead(int step) {
        if (step < 0 || step >= stepButtons.size()) return;
        stepButtons.get(step).getStyleClass().remove("step-button-playhead");
    }

    public int getLastActiveStepIndex() {
        int last = -1;
        for (int i = stepButtons.size() - 1; i >= 0; i--) {
            StepData data = getStepData(i);
            if (data != null && data.isActive()) {
                last = i;
                break;
            }
        }
        if (pianoRollEnabled) {
            last = Math.max(last, getPianoRollLengthSteps() - 1);
        }
        return last;
    }

    // ----------------------------------------------------------- piano roll

    public boolean hasPianoRoll() {
        return pianoRollEnabled;
    }

    public void setPianoRollEnabled(boolean enabled) {
        this.pianoRollEnabled = enabled;
        updatePianoRollBadge();
        markDirty();
        refreshPlaylistPattern();
    }

    public List<PianoRollNote> getPianoRollNotes() {
        List<PianoRollNote> copy = new ArrayList<>(pianoRollNotes.size());
        for (PianoRollNote note : pianoRollNotes) {
            copy.add(note.copy());
        }
        return copy;
    }

    public void setPianoRollNotes(List<PianoRollNote> notes) {
        replacePianoRollNotes(notes);
        pianoRollEnabled = true;
        updatePianoRollBadge();
        markDirty();
        refreshPlaylistPattern();
    }

    /** Restores a project without marking it as modified. */
    public void restorePianoRoll(List<PianoRollNote> notes, boolean enabled) {
        replacePianoRollNotes(notes);
        pianoRollEnabled = enabled;
        updatePianoRollBadge();
    }

    private void replacePianoRollNotes(List<PianoRollNote> notes) {
        pianoRollNotes.clear();
        if (notes != null) {
            for (PianoRollNote note : notes) {
                if (note != null) {
                    pianoRollNotes.add(note.copy());
                }
            }
        }
    }

    public int getPianoRollLengthSteps() {
        int end = 0;
        for (PianoRollNote note : pianoRollNotes) {
            end = Math.max(end, note.getEndStep());
        }
        return end;
    }

    /**
     * Builds the StepData used to play a piano-roll note. The note length is
     * converted to a duration factor so the sample is cut at the end of the
     * drawn note, scaled by the row's Duration setting; volume, attack, release
     * and pan follow the row's global settings (step 1 is the reference).
     */
    public StepData buildPianoRollStepData(PianoRollNote note, double stepDurationMillis) {
        StepData data = new StepData();
        if (note == null) {
            return data;
        }

        StepData reference = getStepData(0);
        if (reference != null) {
            data.setAttack(reference.getAttack());
            data.setRelease(reference.getRelease());
            data.setVolume((mute ? 0.0 : reference.getVolume()) * note.getVelocity());
            data.setPan(reference.getPan());
        } else {
            data.setVolume((mute ? 0.0 : 1.0) * note.getVelocity());
        }

        data.setActive(true);
        data.setSemitoneOffset(note.getSemitoneOffset());
        data.setDelay(0.0);

        if (mySample != null && mySample.getLength() > 0 && stepDurationMillis > 0) {
            double noteSeconds = note.getLengthSteps() * stepDurationMillis / 1000.0;
            double sampleSeconds = mySample.getLength() / 44100.0;
            double factor = (noteSeconds / sampleSeconds) * getPianoRollDurationFactor();
            data.setDurationFactor(Math.max(0.01, Math.min(1.0, factor)));
        }
        return data;
    }

    /**
     * Row-wide Duration scale applied to piano-roll notes. Step 1 is the
     * reference used for the row's global envelope settings.
     */
    public double getPianoRollDurationFactor() {
        StepData reference = getStepData(0);
        if (reference == null) {
            return 1.0;
        }
        return Math.max(0.01, Math.min(1.0, reference.getDurationFactor()));
    }

    /**
     * Plays the notes starting at the given 16th-note step. Chord notes at the
     * same step are started together, and a mono row cuts the previous step.
     */
    public void playPianoRollNotesAt(int step, double stepDurationMillis, Object voiceOwner) {
        if (!pianoRollEnabled || mySample == null) {
            return;
        }

        boolean hasNotes = false;
        for (PianoRollNote note : pianoRollNotes) {
            if (note.getStartStep() == step) {
                hasNotes = true;
                break;
            }
        }
        if (!hasNotes) {
            return;
        }

        if (mono) {
            SamplePlayer.stopAll(voiceOwner);
        }
        for (PianoRollNote note : pianoRollNotes) {
            if (note.getStartStep() == step) {
                SamplePlayer.playStep(mySample, buildPianoRollStepData(note, stepDurationMillis),
                        stepDurationMillis, voiceOwner, mixerSlot);
            }
        }
    }

    private void updatePianoRollBadge() {
        if (pianoRollBadge != null) {
            pianoRollBadge.setVisible(pianoRollEnabled);
            pianoRollBadge.setManaged(pianoRollEnabled);
        }
        if (stepButtons != null) {
            for (Button button : stepButtons) {
                if (pianoRollEnabled) {
                    if (!button.getStyleClass().contains("piano-roll-step-inactive")) {
                        button.getStyleClass().add("piano-roll-step-inactive");
                    }
                } else {
                    button.getStyleClass().remove("piano-roll-step-inactive");
                }
            }
        }
    }

    public void openPianoRoll() {
        if (pianoRollStage != null && pianoRollStage.isShowing()) {
            pianoRollStage.toFront();
            pianoRollStage.requestFocus();
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/org/example/tunesfx/PianoRollView.fxml"));
            Parent root = loader.load();
            PianoRollController controller = loader.getController();
            controller.init(this);

            Stage stage = new Stage();
            Window owner = trackNameLabel.getScene() == null
                    ? null
                    : trackNameLabel.getScene().getWindow();
            if (owner != null) {
                stage.initOwner(owner);
            }
            stage.setTitle("Piano Roll - " + getTrackName());

            Scene scene = new Scene(root, 1280, 800);
            java.net.URL css = getClass().getResource("/org/example/tunesfx/styles.css");
            if (css != null) {
                scene.getStylesheets().add(css.toExternalForm());
            }
            stage.setScene(scene);
            stage.setResizable(true);
            stage.setMinWidth(900);
            stage.setMinHeight(520);
            stage.setOnHidden(e -> {
                controller.stopPreview();
                // Opening and closing without changes must not replace the
                // step pattern with an empty melody.
                if (controller.isModified()) {
                    controller.applyToChannelRack();
                }
                pianoRollStage = null;
                pianoRollController = null;
            });

            pianoRollStage = stage;
            pianoRollController = controller;
            stage.show();
            controller.requestFocus();
        } catch (IOException e) {
            System.err.println("Could not open the piano roll: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /** Closes the editor (applying its melody) when the row is deleted. */
    public void closePianoRoll() {
        cancelPianoRollPreview();
        if (pianoRollStage != null) {
            pianoRollStage.close();
        }
        pianoRollStage = null;
        pianoRollController = null;
    }

    private void applyToAllSteps(java.util.function.Consumer<StepData> action) {
        for (Button btn : stepButtons) {
            StepData data = (StepData) btn.getUserData();
            if (data != null) {
                action.accept(data);

                updateButtonText(btn, data);
            }
        }
    }

    public StepData getCombinedStepData(int stepIndex) {
        StepData step = getStepData(stepIndex);
        if (step == null || !step.isActive()) return null;
        return step;
    }

    public void setTrackName(String name) {
        if (this.trackNameLabel != null) {
            String previous = this.trackNameLabel.getText();
            this.trackNameLabel.setText(name);
            if (mixerSlot >= 0 && name != null && !name.isBlank() && !name.equals(previous)) {
                MixerManager.getInstance().renameSound(mixerSlot, name);
            }
        }
    }

    public int getMixerSlot() {
        return mixerSlot;
    }

    /** Restores the mixer slot assignment without touching the mixer state. */
    public void setMixerSlot(int slotIndex) {
        this.mixerSlot = MixerManager.getInstance().isSoundSlot(slotIndex) ? slotIndex : -1;
    }

    /** Clears this row's mixer slot when the row is deleted. */
    public void detachFromMixer() {
        if (mixerSlot >= 0) {
            int slot = mixerSlot;
            mixerSlot = -1;
            MixerManager.getInstance().clearSlot(slot);
        }
    }

    /** True when the Channel Rack solo state allows this row to sound. */
    public boolean isAudibleInChannelRack() {
        return MixerManager.getInstance().isAudibleInChannelRack(mixerSlot);
    }

    /**
     * Sends this sound to a mixer slot (1-based UI number, 2..100). Any
     * previous slot of this row is released and the target slot is reset
     * before receiving the new sound.
     */
    public boolean assignToMixerSlot(int slotNumber) {
        int slotIndex = slotNumber - 1;
        MixerManager mixer = MixerManager.getInstance();
        if (!mixer.isSoundSlot(slotIndex)) {
            return false;
        }

        ChannelRackController rack = GlobalState.getChannelRackController();
        if (rack != null) {
            for (ChannelRackRowController other : rack.getRows()) {
                if (other != this && other.getMixerSlot() == slotIndex) {
                    other.mixerSlot = -1;
                }
            }
        }

        if (this.mixerSlot >= 0 && this.mixerSlot != slotIndex) {
            mixer.clearSlot(this.mixerSlot);
        }
        this.mixerSlot = slotIndex;
        mixer.assignSound(slotIndex, getTrackName());
        markDirty();
        return true;
    }

    private void showSendToMixerDialog() {
        MixerManager mixer = MixerManager.getInstance();
        int initialSlotNumber;
        if (mixerSlot >= 0) {
            initialSlotNumber = mixerSlot + 1;
        } else {
            initialSlotNumber = 2;
            for (int i = MixerManager.FIRST_SOUND_SLOT; i < MixerManager.SLOT_COUNT; i++) {
                if (mixer.getSlot(i).isEmpty()) {
                    initialSlotNumber = i + 1;
                    break;
                }
            }
        }

        Dialog<Integer> dialog = new Dialog<>();
        dialog.setTitle("Send to Mixer");
        dialog.setHeaderText("Send \"" + getTrackName() + "\" to a mixer slot");
        if (trackNameLabel != null && trackNameLabel.getScene() != null) {
            dialog.initOwner(trackNameLabel.getScene().getWindow());
        }
        ButtonType sendType = new ButtonType("Send", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(sendType, ButtonType.CANCEL);

        Label hint = new Label("Slot number (2 - 100). Slot 1 is reserved for Master.");
        hint.setWrapText(true);
        TextField slotField = new TextField(String.valueOf(initialSlotNumber));
        slotField.setPrefWidth(90);
        slotField.setMaxWidth(90);
        slotField.setTextFormatter(new TextFormatter<String>(change ->
                change.isContentChange() && !change.getControlNewText().matches("\\d{0,3}")
                        ? null : change));
        Label error = new Label();
        error.setStyle("-fx-text-fill: #FF6B6B;");
        VBox content = new VBox(8, hint, new Label("Mixer slot:"), slotField, error);
        content.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(content);
        styleMixerDialog(dialog);

        Button sendButton = (Button) dialog.getDialogPane().lookupButton(sendType);
        sendButton.addEventFilter(ActionEvent.ACTION, event -> {
            Integer number = parseMixerSlotNumber(slotField.getText());
            if (number == null) {
                error.setText("Enter a slot number between 2 and 100.");
                event.consume();
            }
        });
        dialog.setResultConverter(button -> {
            if (button == sendType) {
                return parseMixerSlotNumber(slotField.getText());
            }
            return null;
        });

        Optional<Integer> result = dialog.showAndWait();
        if (result.isEmpty() || result.get() == null) {
            return;
        }
        int slotNumber = result.get();
        int slotIndex = slotNumber - 1;
        if (slotIndex == mixerSlot) {
            return;
        }

        MixerSlot target = mixer.getSlot(slotIndex);
        if (target != null && !target.isEmpty()) {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Slot in use");
            confirm.setHeaderText("Slot " + slotNumber + " is already in use by \""
                    + target.getDisplayName() + "\"");
            confirm.setContentText("Do you want to overwrite it?");
            confirm.setGraphic(null);
            if (trackNameLabel != null && trackNameLabel.getScene() != null) {
                confirm.initOwner(trackNameLabel.getScene().getWindow());
            }
            ButtonType overwrite = new ButtonType("Overwrite", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
            confirm.getButtonTypes().setAll(overwrite, cancel);
            styleMixerDialog(confirm);
            Optional<ButtonType> answer = confirm.showAndWait();
            if (answer.isEmpty() || answer.get() != overwrite) {
                return;
            }
        }
        assignToMixerSlot(slotNumber);
    }

    private static Integer parseMixerSlotNumber(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (!trimmed.matches("\\d{1,3}")) {
            return null;
        }
        try {
            int value = Integer.parseInt(trimmed);
            return (value >= 2 && value <= MixerManager.SLOT_COUNT) ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void styleMixerDialog(Dialog<?> dialog) {
        try {
            DialogPane pane = dialog.getDialogPane();
            if (!pane.getStyleClass().contains("about-dialog")) {
                pane.getStyleClass().add("about-dialog");
            }
            java.net.URL css = getClass().getResource("/org/example/tunesfx/styles.css");
            if (css != null) {
                pane.getStylesheets().add(css.toExternalForm());
            }
            for (ButtonType type : pane.getButtonTypes()) {
                if (pane.lookupButton(type) instanceof Button button) {
                    if (type.getButtonData() == ButtonBar.ButtonData.CANCEL_CLOSE) {
                        button.setText("Cancel");
                    } else if (type.getButtonData() == ButtonBar.ButtonData.OK_DONE
                            && !"Send".equals(button.getText())
                            && !"Overwrite".equals(button.getText())) {
                        button.setText("Accept");
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // The dialog still works without custom styling.
        }
    }


    public void loadSample(File file) {
        if (file == null) return;

        try {
            short[] data = AudioFileLoader.loadSample(file);

            Sample newSample = new Sample(data);
            this.setSample(newSample);

        } catch (IOException | UnsupportedAudioFileException e) {
            System.err.println("Error al cargar el sample en la fila: " + file.getName());
            e.printStackTrace();
        }
    }

    public int getStepCount() {
        int steps = NUM_STEPS;
        if (pianoRollEnabled) {
            steps = Math.max(steps, getPianoRollLengthSteps());
        }
        return steps;
    }

    private String formatPanLabel(double val) {
        if (Math.abs(val) < 0.05) return "Center"; 
        if (val < 0) return "L " + (int)(Math.abs(val) * 100) + "%";
        return "R " + (int)(val * 100) + "%";
    }

    public String getTrackName() {
        return trackNameLabel.getText();
    }

    public void handleMuteRow(ActionEvent actionEvent) {
        if (mute) {
            applyToAllSteps(d -> d.setVolume(1));
            mute = false;
        } else {
            applyToAllSteps(d -> d.setVolume(0));
            mute = true;
        }
        updateMuteButtonStyle();
        markDirty();
        refreshPlaylistPattern();
    }

    public void handlePlayRow(ActionEvent actionEvent) {
        if (mySample == null || mySample.getData() == null) {
            System.out.println("No hay sample cargado en esta fila.");
            return;
        }
        if (!isAudibleInChannelRack()) {
            return;
        }
        if (pianoRollEnabled) {
            previewPianoRollPattern();
            return;
        }
        new Thread(() -> {
            try {
                StepData previewData = buildSamplePreviewStepData();
                Object voiceOwner = previewVoiceOwner;
                if (mono) {
                    org.example.tunesfx.audio.SamplePlayer.stopAll(voiceOwner);
                }
                org.example.tunesfx.audio.SamplePlayer.playStep(
                        mySample, previewData, mySample.getData().length, voiceOwner, mixerSlot);

            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }

    /**
     * Builds the settings used by the row's sample preview button. It mirrors
     * the last step edited from the context menu (pitch, duration, envelope,
     * volume and pan), falling back to step 1.
     */
    private StepData buildSamplePreviewStepData() {
        StepData preview = new StepData();
        StepData reference = getStepData(previewReferenceStep);
        if (reference == null) {
            reference = getStepData(0);
        }
        if (reference != null) {
            preview.setAttack(reference.getAttack());
            preview.setRelease(reference.getRelease());
            preview.setVolume(mute ? 0.0 : reference.getVolume());
            preview.setDurationFactor(reference.getDurationFactor());
            preview.setPan(reference.getPan());
            preview.setSemitoneOffset(reference.getSemitoneOffset());
        }
        return preview;
    }

    private void previewPianoRollPattern() {
        cancelPianoRollPreview();
        if (!isAudibleInChannelRack()) {
            return;
        }

        double stepMillis = (60000.0 / Math.max(1.0, GlobalState.getBpm())) / 4.0;
        Map<Integer, List<PianoRollNote>> notesByStep = new TreeMap<>();
        for (PianoRollNote note : pianoRollNotes) {
            notesByStep.computeIfAbsent(note.getStartStep(), key -> new ArrayList<>())
                    .add(note);
        }

        for (Map.Entry<Integer, List<PianoRollNote>> entry : notesByStep.entrySet()) {
            PauseTransition scheduler = new PauseTransition(
                    Duration.millis(entry.getKey() * stepMillis));
            final List<PianoRollNote> notesAtStep = entry.getValue();
            scheduler.setOnFinished(event -> {
                if (mono) {
                    SamplePlayer.stopAll(previewVoiceOwner);
                }
                for (PianoRollNote note : notesAtStep) {
                    SamplePlayer.playStep(mySample,
                            buildPianoRollStepData(note, stepMillis),
                            stepMillis, previewVoiceOwner, mixerSlot);
                }
                pianoRollPreviewSchedulers.remove(scheduler);
            });
            pianoRollPreviewSchedulers.add(scheduler);
            scheduler.play();
        }
    }

    private void cancelPianoRollPreview() {
        for (PauseTransition scheduler : pianoRollPreviewSchedulers) {
            scheduler.stop();
        }
        pianoRollPreviewSchedulers.clear();
        SamplePlayer.stopAll(previewVoiceOwner);
    }
}
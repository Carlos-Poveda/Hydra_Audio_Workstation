package org.example.tunesfx.controller;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Button;
import javafx.scene.control.Spinner;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.example.tunesfx.audio.PianoRollNote;
import org.example.tunesfx.audio.Sample;
import org.example.tunesfx.audio.SampleBank;
import org.example.tunesfx.audio.SamplePlayer;
import org.example.tunesfx.audio.StepData;
import org.example.tunesfx.mixer.MixerManager;
import org.example.tunesfx.project.ProjectData;
import org.example.tunesfx.utils.AudioFileLoader;
import org.example.tunesfx.utils.GlobalState;

import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class ChannelRackController {

    @FXML private Button btnEncenderRitmo;
    @FXML private Button btnNuevaPista;
    @FXML private VBox rackContainer;
    @FXML private Spinner<Integer> spinnerBPM;

    private Timeline sequencerTimeline;
    private boolean isPlaying = false;
    private static double referenciaBPM = 120.0; 

    private static final int NUM_STEPS = ChannelRackRowController.NUM_STEPS;
    private int currentStep = -1;
    private List<ChannelRackRowController> allRows = new ArrayList<>();
    private java.util.Map<ChannelRackRowController, List<PauseTransition>> activeSchedulers = new java.util.HashMap<>();

    @FXML
    public void initialize() {
        GlobalState.setChannelRackController(this);

        GlobalState.bpmProperty().addListener((obs, oldVal, newVal) -> {
            updateSequencerRate(newVal.doubleValue());
        });

        initializeSequencer();
        SampleBank.getInstance().setOnSampleSaved(this::addNewRow);
    }

    @FXML
    private void addSample(ActionEvent event) {
        loadExternalSound();
    }

    private void loadExternalSound() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Load sample (WAV)");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Archivos de Audio WAV", "*.wav"));

        Stage stage = (Stage) btnNuevaPista.getScene().getWindow();
        File file = fileChooser.showOpenDialog(stage);

        if (file != null) {
            try {
                short[] data = AudioFileLoader.loadSample(file);
                Sample externalSample = new Sample(data);
                addNewRow(externalSample);
            } catch (IOException | UnsupportedAudioFileException e) {
                e.printStackTrace();
            }
        }
    }

    private void initializeSequencer() {
        double currentBpm = GlobalState.getBpm();
        double beatDurationMillis = 60000.0 / 120.0; 
        double stepDurationMillis = beatDurationMillis / 4.0;

        sequencerTimeline = new Timeline();
        sequencerTimeline.setCycleCount(Animation.INDEFINITE);

        KeyFrame keyFrame = new KeyFrame(Duration.millis(stepDurationMillis), e -> runSequencerStep());
        sequencerTimeline.getKeyFrames().add(keyFrame);

        updateSequencerRate(currentBpm);
    }

    private void updateSequencerRate(double newBPM) {
        if (sequencerTimeline == null) return;
        double newRate = newBPM / 120.0;
        sequencerTimeline.setRate(newRate);
    }

    public void addNewRow(Sample sample) {
        Platform.runLater(() -> {
            if (sample == null) return;
            if (createRow(sample) != null) {
                markDirty();
            }
        });
    }

    private ChannelRackRowController createRow(Sample sample) {
        return createRow(sample, -1);
    }

    private ChannelRackRowController createRow(Sample sample, int insertIndex) {
        if (sample == null) return null;
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/org/example/tunesfx/fxml/ChannelRackRow.fxml"));
            HBox newRowNode = loader.load();
            ChannelRackRowController rowController = loader.getController();
            rowController.setSample(sample);
            rowController.setOnDelete(() -> {
                rowController.closePianoRoll();
                rowController.detachFromMixer();
                SamplePlayer.stopAll(rowController.getSequencerVoiceOwner());
                SamplePlayer.stopAll(rowController.getPatternVoiceOwner());
                SamplePlayer.stopAll(rowController.getPreviewVoiceOwner());
                allRows.remove(rowController);
                rackContainer.getChildren().remove(newRowNode);
                markDirty();
            });
            int targetIndex = (insertIndex >= 0 && insertIndex <= allRows.size())
                    ? insertIndex : allRows.size();
            allRows.add(targetIndex, rowController);
            rackContainer.getChildren().add(targetIndex, newRowNode);
            return rowController;
        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }

    /**
     * Duplicates a row with its sample, steps, envelope settings, piano roll
     * and colour, inserting the copy right after the original. The copy is
     * named "<name>_copy" (or "<name>_copy2", "<name>_copy3"... if taken) and
     * starts without a mixer slot.
     */
    public ChannelRackRowController duplicateRow(ChannelRackRowController source) {
        if (source == null) {
            return null;
        }
        Sample sourceSample = source.getSample();
        if (sourceSample == null || sourceSample.getData() == null) {
            return null;
        }
        int sourceIndex = allRows.indexOf(source);
        int insertIndex = sourceIndex >= 0 ? sourceIndex + 1 : -1;
        ChannelRackRowController copy = createRow(
                new Sample(sourceSample.getData().clone()), insertIndex);
        if (copy == null) {
            return null;
        }
        copy.setTrackName(nextCopyName(source.getTrackName()));
        copy.setMono(source.isMono());
        copy.setMuted(source.isMuted());
        copy.restoreClipColor(source.getClipColor());
        int stepCount = Math.min(source.getStepCount(), NUM_STEPS);
        for (int i = 0; i < stepCount; i++) {
            StepData stepSource = source.getStepData(i);
            StepData stepCopy = copy.getStepData(i);
            if (stepSource == null || stepCopy == null) {
                continue;
            }
            stepCopy.setActive(stepSource.isActive());
            stepCopy.setSemitoneOffset(stepSource.getSemitoneOffset());
            stepCopy.setAttack(stepSource.getAttack());
            stepCopy.setRelease(stepSource.getRelease());
            stepCopy.setVolume(stepSource.getVolume());
            stepCopy.setDurationFactor(stepSource.getDurationFactor());
            stepCopy.setDelay(stepSource.getDelay());
            stepCopy.setPan(stepSource.getPan());
        }
        copy.restorePianoRoll(source.getPianoRollNotes(), source.hasPianoRoll());
        copy.refreshStepVisuals();
        markDirty();
        return copy;
    }

    private String nextCopyName(String originalName) {
        String base = originalName == null ? "" : originalName.trim();
        if (base.isEmpty()) {
            base = "Sample";
        }
        String root = base.replaceFirst("(?i)_copy\\d*$", "");
        if (root.isEmpty()) {
            root = base;
        }
        String candidate = root + "_copy";
        int suffix = 2;
        while (rowNameExists(candidate)) {
            candidate = root + "_copy" + suffix;
            suffix++;
        }
        return candidate;
    }

    private boolean rowNameExists(String name) {
        for (ChannelRackRowController row : allRows) {
            String existing = row.getTrackName();
            if (existing != null && existing.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private void markDirty() {
        PrincipalController principal = GlobalState.getPrincipalController();
        if (principal != null) {
            principal.markProjectDirty();
        }
    }

    public List<ChannelRackRowController> getRows() {
        return new ArrayList<>(allRows);
    }

    /**
     * Copia el estado de todas las filas para guardarlo en un proyecto.
     */
    public List<ProjectData.RowData> captureRows() {
        List<ProjectData.RowData> result = new ArrayList<>();
        for (ChannelRackRowController row : allRows) {
            ProjectData.RowData data = new ProjectData.RowData();
            data.name = row.getTrackName();
            data.mono = row.isMono();
            data.muted = row.isMuted();
            data.clipColor = row.getClipColor();

            Sample sample = row.getSample();
            if (sample != null && sample.getData() != null) {
                data.sample = sample.getData().clone();
            }

            int stepCount = row.getStepCount();
            data.steps = new StepData[stepCount];
            for (int i = 0; i < stepCount; i++) {
                StepData source = row.getStepData(i);
                StepData copy = new StepData();
                if (source != null) {
                    copy.setActive(source.isActive());
                    copy.setSemitoneOffset(source.getSemitoneOffset());
                    copy.setAttack(source.getAttack());
                    copy.setRelease(source.getRelease());
                    copy.setVolume(source.getVolume());
                    copy.setDurationFactor(source.getDurationFactor());
                    copy.setDelay(source.getDelay());
                    copy.setPan(source.getPan());
                }
                data.steps[i] = copy;
            }

            data.pianoRollEnabled = row.hasPianoRoll();
            data.pianoRollNotes = row.getPianoRollNotes();
            data.mixerSlot = row.getMixerSlot();
            result.add(data);
        }
        return result;
    }

    /**
     * Reemplaza todas las filas del rack por las de un proyecto guardado.
     */
    public void restoreRows(List<ProjectData.RowData> rows) {
        stopSequencer();
        for (ChannelRackRowController row : allRows) {
            SamplePlayer.stopAll(row.getSequencerVoiceOwner());
            SamplePlayer.stopAll(row.getPatternVoiceOwner());
            SamplePlayer.stopAll(row.getPreviewVoiceOwner());
        }
        rackContainer.getChildren().clear();
        allRows.clear();

        if (rows == null) {
            return;
        }

        for (ProjectData.RowData data : rows) {
            if (data.sample == null) {
                continue;
            }
            ChannelRackRowController row = createRow(new Sample(data.sample.clone()));
            if (row == null) {
                continue;
            }

            row.setTrackName(data.name == null || data.name.isBlank() ? "Sample" : data.name);
            row.setMono(data.mono);
            row.setMuted(data.muted);
            row.restoreClipColor(data.clipColor);

            if (data.steps != null) {
                int count = Math.min(data.steps.length, row.getStepCount());
                for (int i = 0; i < count; i++) {
                    StepData source = data.steps[i];
                    StepData target = row.getStepData(i);
                    if (source == null || target == null) {
                        continue;
                    }
                    target.setActive(source.isActive());
                    target.setSemitoneOffset(source.getSemitoneOffset());
                    target.setAttack(source.getAttack());
                    target.setRelease(source.getRelease());
                    target.setVolume(source.getVolume());
                    target.setDurationFactor(source.getDurationFactor());
                    target.setDelay(source.getDelay());
                    target.setPan(source.getPan());
                }
            }
            row.restorePianoRoll(data.pianoRollNotes, data.pianoRollEnabled);
            row.setMixerSlot(data.mixerSlot);
            if (row.getMixerSlot() >= 0
                    && MixerManager.getInstance().getSlot(row.getMixerSlot()).isEmpty()) {
                MixerManager.getInstance().assignSound(row.getMixerSlot(), row.getTrackName());
            }
            row.refreshStepVisuals();
        }
    }

    private void runSequencerStep() {
        int maxActiveStep = -1;
        for (ChannelRackRowController row : allRows) {
            int rowLastStep = row.getLastActiveStepIndex();
            if (rowLastStep > maxActiveStep) maxActiveStep = rowLastStep;
        }

        int loopLimit = (maxActiveStep == -1) ? 15 : maxActiveStep;
        if (maxActiveStep != -1) {
            int remainder = (loopLimit + 1) % 4;
            if (remainder != 0) loopLimit += (4 - remainder);
        }

        int prevStep = currentStep;
        if (currentStep >= loopLimit) currentStep = 0;
        else currentStep++;

        double currentBPM = GlobalState.getBpm();
        double stepDuration = (60000.0 / currentBPM) / 4.0;

        // Al empezar una vuelta, corta los sonidos que siguen sonando del bucle
        // anterior para que no se acumulen capa sobre capa.
        if (currentStep == 0) {
            for (ChannelRackRowController row : allRows) {
                SamplePlayer.stopAll(row.getSequencerVoiceOwner());
            }
        }

        for (ChannelRackRowController row : allRows) {
            if (prevStep != -1) row.clearPlayhead(prevStep);
            if (currentStep == 0 && prevStep > 0) row.clearPlayhead(prevStep);

            row.setPlayhead(currentStep);

            if (!row.isAudibleInChannelRack()) {
                continue;
            }

            if (row.hasPianoRoll()) {
                row.playPianoRollNotesAt(currentStep, stepDuration,
                        row.getSequencerVoiceOwner());
                continue;
            }

            StepData stepData = row.getStepData(currentStep);
            if (stepData != null && stepData.isActive()) {
                Sample sampleToPlay = row.getSample();
                if (sampleToPlay != null) {
                    Object voiceOwner = row.getSequencerVoiceOwner();
                    if (row.isMono()) {
                        SamplePlayer.stopAll(voiceOwner);
                    }
                    SamplePlayer.playStep(sampleToPlay, stepData, stepDuration,
                            voiceOwner, row.getMixerSlot());
                }
            }
        }
    }

    @FXML
    private void handlePlayRitmo(ActionEvent event) {
        if (isPlaying) {
            stopSequencer();
        }
        else {
            if (allRows.isEmpty()) return;
            sequencerTimeline.play();
            isPlaying = true;
            btnEncenderRitmo.getStyleClass().add("transport-active");
        }
    }

    private void stopSequencer() {
        sequencerTimeline.stop();
        isPlaying = false;
        btnEncenderRitmo.getStyleClass().remove("transport-active");
        for (ChannelRackRowController row : allRows) {
            SamplePlayer.stopAll(row.getSequencerVoiceOwner());
            if (currentStep != -1) row.clearPlayhead(currentStep);
        }
        currentStep = -1;
    }

    // Busca una fila por nombre y reproduce su sample (como un One-Shot)
    public void playSoundByName(String rowName) {
        playSoundByName(rowName, 0.0);
    }

    /**
     * Reproduce un patrón empezando en un punto concreto, medido en pasos
     * (1 paso = 1/4 de tiempo). Se usa al hacer clic en la Playlist para que
     * un bloque que ya había empezado continúe desde la posición elegida.
     */
    public void playSoundByName(String rowName, double offsetSteps) {
        for (ChannelRackRowController row : allRows) {

            if (row.getTrackName().equals(rowName)) {
                schedulePatternPlayback(row, Math.max(0.0, offsetSteps));
                return;
            }
        }
        System.out.println("No se encontró la pista: " + rowName);
    }

    /** Detiene todos los patrones de la Playlist sin tocar el secuenciador. */
    public void stopAllPatternPlayback() {
        for (ChannelRackRowController row : allRows) {
            stopPatternPlayback(row);
        }
    }

    // Busca una fila por nombre y detiene su reproducción
    public void stopSoundByName(String rowName) {
        for (ChannelRackRowController row : allRows) {
            if (row.getTrackName().equals(rowName)) {
                stopPatternPlayback(row);
                return;
            }
        }
    }

    private void schedulePatternPlayback(ChannelRackRowController row, double offsetSteps) {
        // Un patrón nuevo en la misma fila sustituye al anterior: cancela sus
        // transiciones pendientes y sus voces para no dejar notas huérfanas.
        stopPatternPlayback(row);

        double bpm = GlobalState.getBpm();
        double stepDurationMillis = (60000.0 / bpm) / 4.0;
        Sample sample = row.getSample();
        if (sample == null) return;

        List<PauseTransition> rowTransitions = new ArrayList<>();
        activeSchedulers.put(row, rowTransitions);
        Object voiceOwner = row.getPatternVoiceOwner();

        if (row.hasPianoRoll()) {
            // Piano-roll patterns can have several notes at the same step
            // (chords), so notes are grouped by their start step.
            Map<Integer, List<PianoRollNote>> notesByStep = new TreeMap<>();
            for (PianoRollNote note : row.getPianoRollNotes()) {
                if (note.getStartStep() < 0 || note.getStartStep() >= row.getStepCount()) {
                    continue;
                }
                notesByStep.computeIfAbsent(note.getStartStep(), key -> new ArrayList<>())
                        .add(note);
            }

            for (Map.Entry<Integer, List<PianoRollNote>> entry : notesByStep.entrySet()) {
                int step = entry.getKey();
                double stepsFromOffset = step - offsetSteps;
                if (stepsFromOffset < -1e-9) {
                    continue;
                }
                double delay = Math.max(0.0, stepsFromOffset) * stepDurationMillis;
                PauseTransition scheduler = new PauseTransition(Duration.millis(delay));
                rowTransitions.add(scheduler);

                final List<PianoRollNote> notesAtStep = entry.getValue();
                scheduler.setOnFinished(e -> {
                    if (row.isMono()) {
                        SamplePlayer.stopAll(voiceOwner);
                    }
                    for (PianoRollNote note : notesAtStep) {
                        SamplePlayer.playStep(sample,
                                row.buildPianoRollStepData(note, stepDurationMillis),
                                stepDurationMillis, voiceOwner, row.getMixerSlot());
                    }
                    rowTransitions.remove(scheduler);
                });
                scheduler.play();
            }
            return;
        }

        for (int i = 0; i < row.getStepCount(); i++) {
            StepData stepData = row.getCombinedStepData(i);
            if (stepData != null && stepData.isActive()) {
                // Los pasos anteriores al punto de entrada ya han pasado.
                double stepsFromOffset = i - offsetSteps;
                if (stepsFromOffset < -1e-9) {
                    continue;
                }
                double delay = Math.max(0.0, stepsFromOffset) * stepDurationMillis;
                PauseTransition scheduler = new PauseTransition(Duration.millis(delay));

                rowTransitions.add(scheduler); // <--- REGISTRAMOS

                final StepData finalStepData = stepData;
                scheduler.setOnFinished(e -> {
                    if (row.isMono()) {
                        SamplePlayer.stopAll(voiceOwner);
                    }
                    SamplePlayer.playStep(sample, finalStepData, stepDurationMillis,
                            voiceOwner, row.getMixerSlot());
                    rowTransitions.remove(scheduler); // Limpieza al terminar
                });
                scheduler.play();
            }
        }
    }

    private void stopPatternPlayback(ChannelRackRowController row) {
        List<PauseTransition> transitions = activeSchedulers.get(row);
        if (transitions != null) {
            for (PauseTransition pt : transitions) {
                pt.stop();
            }
            transitions.clear();
            activeSchedulers.remove(row);
        }


        SamplePlayer.stopAll(row.getPatternVoiceOwner());
    }

    public void addTrackFromLibrary(String name, File audioFile) {
        try {
            short[] data = AudioFileLoader.loadSample(audioFile);
            ChannelRackRowController rowController = createRow(new Sample(data));
            if (rowController != null) {
                rowController.setTrackName(name);
                markDirty();
            }
        } catch (IOException | UnsupportedAudioFileException e) {
            System.err.println("Error al cargar el sample en la fila: " + audioFile.getName());
            e.printStackTrace();
        }
    }

    public void shutdown() {
        stopSequencer();
    }

    public ChannelRackRowController findRowController(String name) {
        for (ChannelRackRowController row : allRows) {
            if (row.getTrackName().equals(name)) {
                return row;
            }
        }
        return null;
    }
}
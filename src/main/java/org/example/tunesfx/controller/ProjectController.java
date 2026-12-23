package org.example.tunesfx.controller;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextInputDialog;
import javafx.util.Duration;
import org.example.tunesfx.mixer.MixerManager;
import org.example.tunesfx.project.ProjectData;
import org.example.tunesfx.project.ProjectStorage;
import org.example.tunesfx.utils.Dialogs;
import org.example.tunesfx.utils.GlobalState;
import org.example.tunesfx.utils.Styles;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Persistencia de proyectos: selector, autoguardado, guardar/cargar/renombrar/
 * borrar, captura y restauración del estado completo del proyecto y título de
 * la ventana principal.
 */
public class ProjectController {

    private static final double MIN_BPM = 10.0;
    private static final double MAX_BPM = 999.0;

    private final ComboBox<String> projectComboBox;
    private final MenuButton fileMenu;
    private final PlaylistController playlistController;
    private final Consumer<Double> bpmApplier;
    private final Runnable ensureRackLoaded;
    private final Consumer<String> windowTitleUpdater;

    // Persistencia de proyectos
    private String currentProjectName = "Default";
    private boolean loadingProject = false;
    private boolean projectDirty = false;
    private boolean suppressProjectSelection = false;
    private Timeline autoSaveTimeline;

    public ProjectController(ComboBox<String> projectComboBox,
                             MenuButton fileMenu,
                             PlaylistController playlistController,
                             Consumer<Double> bpmApplier,
                             Runnable ensureRackLoaded,
                             Consumer<String> windowTitleUpdater) {
        this.projectComboBox = projectComboBox;
        this.fileMenu = fileMenu;
        this.playlistController = playlistController;
        this.bpmApplier = bpmApplier != null ? bpmApplier : bpm -> { };
        this.ensureRackLoaded = ensureRackLoaded != null ? ensureRackLoaded : () -> { };
        this.windowTitleUpdater = windowTitleUpdater != null ? windowTitleUpdater : name -> { };
    }

    /** Enlaza el selector de proyectos y arranca el autoguardado y la carga inicial. */
    public void initialize() {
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

    /** Cambia a otro proyecto guardado, guardando antes el actual. */
    public void switchProject(String name) {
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

    /** Pide un nombre y crea un proyecto nuevo vacío. */
    public void newProjectFromDialog() {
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

    /** Pide un nombre nuevo y renombra el proyecto abierto. */
    public void renameCurrentProjectFromDialog() {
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

            // Asegura que el archivo en disco coincide con el proyecto abierto
            // antes de renombrarlo, para no perder ningún cambio pendiente.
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

    /** Borra el proyecto que está abierto, pidiendo confirmación. */
    public void deleteCurrentProject() {
        deleteProject(currentProjectName);
    }

    /**
     * Pide confirmación y borra un proyecto del disco.
     */
    public void deleteProject(String name) {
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
    public void performDeleteProject(String name) {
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

    /** Reúne el estado actual completo (BPM, playlist, rack y mixer). */
    public ProjectData captureProject() {
        ProjectData data = new ProjectData();
        data.bpm = GlobalState.getBpm();

        data.patterns.addAll(playlistController.capturePatterns());
        data.playlistTracks.addAll(playlistController.captureTrackNames());
        data.clips.addAll(playlistController.captureClips());

        ChannelRackController rack = GlobalState.getChannelRackController();
        if (rack != null) {
            data.rows = rack.captureRows();
        }
        data.mixerSlots = MixerManager.getInstance().captureSlots();
        return data;
    }

    /** Restaura el estado completo del proyecto en la interfaz y el motor. */
    public void restoreProject(ProjectData data) {
        loadingProject = true;
        try {
            if (playlistController.isPlaying()) {
                playlistController.stopPlayback();
            }

            double bpm = data.bpm > 0 ? data.bpm : 120.0;
            bpm = Math.max(MIN_BPM, Math.min(MAX_BPM, bpm));
            bpmApplier.accept(bpm);

            playlistController.restorePatterns(data.patterns);
            playlistController.clearClips();

            // Restaura primero el mixer y las filas del rack para que los
            // bloques de la Playlist puedan dibujar la forma de onda.
            MixerManager.getInstance().restoreSlots(data.mixerSlots);
            ensureRackLoaded.run();
            ChannelRackController rack = GlobalState.getChannelRackController();
            if (rack != null) {
                rack.restoreRows(data.rows);
            }

            playlistController.restoreClips(data.clips);
            playlistController.restoreTrackNames(data.playlistTracks);
        } finally {
            loadingProject = false;
        }
    }

    /** Vuelve a llenar la lista desplegable con los proyectos guardados. */
    public void refreshProjectComboBox() {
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
        windowTitleUpdater.accept(currentProjectName);
    }

    public String getCurrentProjectName() {
        return currentProjectName;
    }

    public boolean isProjectDirty() {
        return projectDirty;
    }

    private void styleProjectDialog(Dialog<?> dialog) {
        try {
            DialogPane pane = dialog.getDialogPane();
            // Misma apariencia oscura que el diálogo About: si no se aplica,
            // el encabezado queda con texto blanco sobre fondo claro.
            if (!pane.getStyleClass().contains("about-dialog")) {
                pane.getStyleClass().add("about-dialog");
            }
            Styles.apply(pane);
            Dialogs.applyEnglishButtons(pane);
        } catch (RuntimeException ignored) {
            // El diálogo funciona igual sin estilos.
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
}

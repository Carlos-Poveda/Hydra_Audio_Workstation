package org.example.tunesfx.controller;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.example.tunesfx.utils.AudioExporter;
import org.example.tunesfx.utils.GlobalState;

import java.io.File;

/**
 * Exportación de la canción a WAV desde la interfaz: pide el archivo, lanza la
 * exportación en segundo plano y muestra el aviso de éxito o de error.
 */
public class ExportController {

    private final PlaylistController playlistController;
    private final Node owner;

    public ExportController(PlaylistController playlistController, Node owner) {
        this.playlistController = playlistController;
        this.owner = owner;
    }

    /** Abre el diálogo para guardar el WAV y exporta la canción si se elige un archivo. */
    public void exportWithDialog() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export song");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Archivo WAV", "*.wav")
        );

        fileChooser.setInitialFileName("my_hydra_project.wav");

        Window window = owner != null && owner.getScene() != null
                ? owner.getScene().getWindow()
                : null;
        File file = fileChooser.showSaveDialog(window);

        if (file != null) {
            double bpm = GlobalState.getBpm();
            ChannelRackController rack = GlobalState.getChannelRackController();
            new Thread(() -> {
                try {
                    AudioExporter.exportSong(file, playlistController.getSongData(), bpm, rack);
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
}

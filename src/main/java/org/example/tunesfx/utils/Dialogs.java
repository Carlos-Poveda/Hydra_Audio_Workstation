package org.example.tunesfx.utils;

import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;

/**
 * Utilidades compartidas para los diálogos JavaFX de la aplicación.
 */
public final class Dialogs {

    private Dialogs() {
    }

    /**
     * Los botones estándar de JavaFX se traducen según el idioma del sistema.
     * Se fuerzan a inglés para que todos los diálogos de la app sean coherentes.
     */
    public static void applyEnglishButtons(DialogPane pane) {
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

    /** Muestra el diálogo "About Hydra" con el estilo oscuro de la aplicación. */
    public static void showAbout() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("About Hydra");
        alert.setHeaderText("HYDRA");
        alert.setContentText("Step sequencer and synthesizer.\n\n"
                + "Use Tools to open the Channel Rack, Mixer or Synth, and File to switch projects, save, or export your song.");

        DialogPane dialogPane = alert.getDialogPane();
        dialogPane.getStyleClass().add("about-dialog");
        Styles.apply(dialogPane);
        dialogPane.setGraphic(null);
        applyEnglishButtons(dialogPane);

        alert.showAndWait();
    }
}

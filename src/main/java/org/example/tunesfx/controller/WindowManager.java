package org.example.tunesfx.controller;

import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;
import org.example.tunesfx.utils.Styles;

import java.io.IOException;

/**
 * Gestión de las ventanas secundarias de la aplicación: Synth, Channel Rack
 * y Mixer. Carga cada ventana una sola vez (salvo el Synth, que abre una nueva
 * cada vez) y conserva su estado aunque se oculte.
 */
public class WindowManager {

    private Stage rackStage;
    private ChannelRackController rackController;
    private Stage mixerStage;
    private MixerController mixerController;

    /** Abre una ventana nueva del Sintetizador. */
    public void showSynth() {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/org/example/tunesfx/fxml/SintetizadorView.fxml"));
            Pane synthRoot = loader.load();
            SintetizadorController synthController = loader.getController();

            // Aplica los estilos mínimos del sintetizador solo a sus sliders y
            // combos, sin cambiar la fuente del resto de la ventana.
            synthRoot.lookupAll(".slider").forEach(node -> Styles.apply((Parent) node));
            synthRoot.lookupAll(".combo-box").forEach(node -> Styles.apply((Parent) node));
            synthRoot.lookupAll(".spinner").forEach(node -> Styles.apply((Parent) node));
            synthRoot.lookupAll(".button").forEach(node -> Styles.apply((Parent) node));

            Stage synthStage = new Stage();
            setWindowIcon(synthStage);
            Scene synthScene = new Scene(synthRoot);

            synthScene.setOnKeyPressed(synthController::handleKeyPressed);
            synthScene.setOnKeyReleased(synthController::handleKeyReleased);

            synthStage.setTitle("Synth");
            synthStage.setScene(synthScene);
            synthStage.setResizable(false);
            synthStage.setX(1070);
            synthStage.setY(285);
            synthStage.show();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** Muestra el Channel Rack, cargándolo antes si aún no existe. */
    public void showChannelRack() {
        ensureRackLoaded();
        if (rackStage != null) {
            rackStage.show();
            rackStage.toFront();
            rackStage.requestFocus();
        }
    }

    /** Muestra el Mixer, cargándolo antes si aún no existe. */
    public void showMixer() {
        ensureMixerLoaded();
        if (mixerStage != null) {
            mixerStage.show();
            mixerStage.toFront();
            mixerStage.requestFocus();
        }
    }

    /**
     * Carga el Channel Rack una sola vez y lo mantiene vivo (oculto si hace
     * falta). Así sus filas no se pierden al cerrar la ventana y el proyecto
     * puede guardarse/restaurarse aunque el usuario no lo tenga abierto.
     */
    public void ensureRackLoaded() {
        if (rackStage != null) {
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/org/example/tunesfx/fxml/ChannelRackView.fxml"));
            Pane rackRoot = loader.load();
            rackController = loader.getController();

            rackStage = new Stage();
            setWindowIcon(rackStage);
            Scene rackScene = new Scene(rackRoot);

            Styles.apply(rackScene);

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

    /** Carga la ventana del Mixer una sola vez y la mantiene viva aunque esté oculta. */
    private void ensureMixerLoaded() {
        if (mixerStage != null) {
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/org/example/tunesfx/fxml/MixerView.fxml"));
            Pane mixerRoot = loader.load();
            mixerController = loader.getController();

            mixerStage = new Stage();
            setWindowIcon(mixerStage);
            Scene mixerScene = new Scene(mixerRoot, 1282, 346);
            Styles.apply(mixerScene);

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

    /** Aplica el icono de la aplicación a una ventana. */
    public void setWindowIcon(Stage stage) {
        try {
            Image icon = new Image(getClass().getResourceAsStream("/images/logo.png"));
            stage.getIcons().add(icon);
        } catch (Exception e) {
            System.err.println("No se pudo cargar el icono de la ventana.");
        }
    }

    /** Ventana del Channel Rack (puede ser null si aún no se ha cargado). */
    public Stage getRackStage() {
        return rackStage;
    }

    /** Ventana del Mixer (puede ser null si aún no se ha cargado). */
    public Stage getMixerStage() {
        return mixerStage;
    }
}

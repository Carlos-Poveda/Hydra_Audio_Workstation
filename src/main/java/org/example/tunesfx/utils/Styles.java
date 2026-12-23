package org.example.tunesfx.utils;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;

import java.net.URL;

/**
 * Entry point central para los estilos del programa.
 *
 * El CSS está dividido en módulos bajo {@code /org/example/tunesfx/css/}
 * y {@code app.css} los importa en el orden de la cascada. Cada ventana y dialog
 * debería usar estos helpers en vez de cargar módulos concretos para que el orden se mantenga
 * en toda la app.
 */
public final class Styles {

    public static final String APP_STYLESHEET = "/org/example/tunesfx/css/app.css";

    private Styles() {
    }

    public static void apply(Scene scene) {
        if (scene != null) {
            add(scene.getStylesheets());
        }
    }

    public static void apply(Parent parent) {
        if (parent != null) {
            add(parent.getStylesheets());
        }
    }

    public static void apply(DialogPane dialogPane) {
        if (dialogPane != null) {
            add(dialogPane.getStylesheets());
        }
    }

    private static void add(java.util.List<String> stylesheets) {
        URL css = Styles.class.getResource(APP_STYLESHEET);
        if (css == null) {
            return;
        }
        String url = css.toExternalForm();
        if (!stylesheets.contains(url)) {
            stylesheets.add(url);
        }
    }
}

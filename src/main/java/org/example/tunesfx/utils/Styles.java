package org.example.tunesfx.utils;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;

import java.net.URL;

/**
 * Central entry point for the application stylesheet.
 *
 * <p>The CSS is split into modules under {@code /org/example/tunesfx/css/}
 * and {@code app.css} imports them in cascade order. Every window and dialog
 * should use these helpers instead of loading a concrete module directly, so
 * the order stays consistent across the app.</p>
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

package org.example.tunesfx.ui;

import javafx.scene.paint.Color;

import java.util.List;
import java.util.Locale;

/**
 * Paleta compartida por los bloques de la Playlist y el selector de color del
 * Channel Rack. Si una fila no tiene color propio se usa uno estable derivado
 * del nombre de su patrón.
 */
public final class ClipColors {
    public static final List<String> PALETTE = List.of(
            "#56B4E9",
            "#7BC96F",
            "#F5A623",
            "#E86A6A",
            "#B07CE8",
            "#4DD0E1",
            "#F2D15C",
            "#F07FB3",
            "#7F8CE8",
            "#C49A7A"
    );

    private ClipColors() {
    }

    /** Devuelve el color elegido por el usuario o, si no hay, el automático. */
    public static Color resolve(String patternName, String customColor) {
        String normalized = normalize(customColor);
        if (normalized != null) {
            return Color.web(normalized);
        }
        return defaultFor(patternName == null ? "" : patternName);
    }

    public static Color defaultFor(String patternName) {
        int hash = 0;
        for (int i = 0; i < patternName.length(); i++) {
            hash = 31 * hash + patternName.charAt(i);
        }
        return Color.web(PALETTE.get(Math.floorMod(hash, PALETTE.size())));
    }

    /** Acepta colores #RRGGBB; cualquier otro valor significa color automático. */
    public static String normalize(String color) {
        if (color == null) {
            return null;
        }
        String value = color.trim();
        if (!value.matches("#[0-9a-fA-F]{6}")) {
            return null;
        }
        return value.toUpperCase(Locale.ROOT);
    }
}

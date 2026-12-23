package org.example.tunesfx.mixer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Estado de una tira de canal del mixer. El slot 0 es siempre el canal master;
 * los slots 1..99 pueden contener un sonido enviado desde el Channel Rack.
 */
public class MixerSlot {

    public static final int MAX_EFFECTS = 10;

    private final int index;
    private volatile String soundName = "";
    private volatile double volume = 1.0;
    private volatile double pan = 0.0;
    private volatile boolean solo = false;
    private volatile boolean fxEnabled = true;
    // Copy-on-write para que los hilos de audio puedan recorrer los efectos
    // mientras la UI los edita.
    private final List<MixerEffect> effects = new CopyOnWriteArrayList<>();

    public MixerSlot(int index) {
        this.index = index;
    }

    public int getIndex() {
        return index;
    }

    public boolean isMaster() {
        return index == MixerManager.MASTER_SLOT;
    }

    public String getSoundName() {
        return soundName;
    }

    public void setSoundName(String soundName) {
        this.soundName = soundName == null ? "" : soundName;
    }

    public boolean isEmpty() {
        return !isMaster() && (soundName == null || soundName.isBlank());
    }

    public boolean isOccupied() {
        return isMaster() || !isEmpty();
    }

    public String getDisplayName() {
        if (isMaster()) {
            return "Master";
        }
        return isEmpty() ? "Empty" : soundName;
    }

    public double getVolume() {
        return volume;
    }

    public void setVolume(double volume) {
        if (Double.isNaN(volume)) {
            return;
        }
        this.volume = Math.max(0.0, Math.min(1.0, volume));
    }

    public double getPan() {
        return pan;
    }

    public void setPan(double pan) {
        if (Double.isNaN(pan)) {
            return;
        }
        this.pan = Math.max(-1.0, Math.min(1.0, pan));
    }

    public boolean isSolo() {
        return solo;
    }

    public void setSolo(boolean solo) {
        this.solo = solo && !isMaster() && !isEmpty();
    }

    public boolean isFxEnabled() {
        return fxEnabled;
    }

    public void setFxEnabled(boolean fxEnabled) {
        this.fxEnabled = fxEnabled;
    }

    public List<MixerEffect> getEffects() {
        return effects;
    }

    public boolean addEffect(MixerEffect effect) {
        if (effect == null || effects.size() >= MAX_EFFECTS) {
            return false;
        }
        effects.add(effect);
        return true;
    }

    /** Limpia un slot de sonido y lo devuelve a sus ajustes por defecto. */
    public void reset() {
        soundName = "";
        volume = 1.0;
        pan = 0.0;
        solo = false;
        fxEnabled = true;
        effects.clear();
    }

    /** Reemplaza el sonido asignado a este slot y reinicia sus ajustes. */
    public void assignSound(String name) {
        reset();
        soundName = name == null ? "" : name;
    }
}

package org.example.tunesfx.mixer;

import org.example.tunesfx.project.ProjectData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Estado global del mixer compartido por el Channel Rack, la ventana del
 * Mixer, la reproducción y la persistencia de proyectos. El slot 0 es el canal
 * master; los slots 1..99 son los 99 slots de sonido (mostrados como 2..100
 * en la UI).
 */
public final class MixerManager {

    public static final int SLOT_COUNT = 100;
    public static final int MASTER_SLOT = 0;
    public static final int FIRST_SOUND_SLOT = 1;

    private static final MixerManager INSTANCE = new MixerManager();

    private final List<MixerSlot> slots = new ArrayList<>(SLOT_COUNT);
    private final List<Consumer<MixerManager>> listeners = new CopyOnWriteArrayList<>();

    private MixerManager() {
        for (int i = 0; i < SLOT_COUNT; i++) {
            slots.add(new MixerSlot(i));
        }
    }

    public static MixerManager getInstance() {
        return INSTANCE;
    }

    public List<MixerSlot> getSlots() {
        return Collections.unmodifiableList(slots);
    }

    public MixerSlot getSlot(int index) {
        if (index < 0 || index >= SLOT_COUNT) {
            return null;
        }
        return slots.get(index);
    }

    public MixerSlot getMasterSlot() {
        return slots.get(MASTER_SLOT);
    }

    public boolean isSoundSlot(int index) {
        return index >= FIRST_SOUND_SLOT && index < SLOT_COUNT;
    }

    public void addListener(Consumer<MixerManager> listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(Consumer<MixerManager> listener) {
        listeners.remove(listener);
    }

    public void notifyChanged() {
        for (Consumer<MixerManager> listener : listeners) {
            listener.accept(this);
        }
    }

    /**
     * Envía un sonido a un slot de sonido. Cualquier contenido y ajuste
     * previo de ese slot se reemplaza.
     */
    public boolean assignSound(int slotIndex, String soundName) {
        if (!isSoundSlot(slotIndex) || soundName == null || soundName.isBlank()) {
            return false;
        }
        slots.get(slotIndex).assignSound(soundName);
        notifyChanged();
        return true;
    }

    public void clearSlot(int slotIndex) {
        if (!isSoundSlot(slotIndex)) {
            return;
        }
        slots.get(slotIndex).reset();
        notifyChanged();
    }

    public void renameSound(int slotIndex, String soundName) {
        if (!isSoundSlot(slotIndex) || soundName == null || soundName.isBlank()) {
            return;
        }
        MixerSlot slot = slots.get(slotIndex);
        if (slot.isEmpty() || soundName.equals(slot.getSoundName())) {
            return;
        }
        slot.setSoundName(soundName);
        notifyChanged();
    }

    /** Devuelve true cuando al menos un slot de sonido está en solo. */
    public boolean anySolo() {
        for (int i = FIRST_SOUND_SLOT; i < SLOT_COUNT; i++) {
            MixerSlot slot = slots.get(i);
            if (slot.isSolo() && !slot.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * El solo solo se aplica al Channel Rack: mientras un slot está en solo,
     * solo ese sonido es audible ahí. Las filas que no están enviadas al
     * mixer también quedan silenciadas con un solo activo.
     */
    public boolean isAudibleInChannelRack(int slotIndex) {
        if (!anySolo()) {
            return true;
        }
        if (!isSoundSlot(slotIndex)) {
            return false;
        }
        MixerSlot slot = slots.get(slotIndex);
        return !slot.isEmpty() && slot.isSolo();
    }

    public void resetAll() {
        for (MixerSlot slot : slots) {
            slot.reset();
        }
        notifyChanged();
    }

    public List<ProjectData.MixerSlotData> captureSlots() {
        List<ProjectData.MixerSlotData> result = new ArrayList<>(SLOT_COUNT);
        for (MixerSlot slot : slots) {
            ProjectData.MixerSlotData data = new ProjectData.MixerSlotData();
            data.index = slot.getIndex();
            data.soundName = slot.isMaster() ? "" : slot.getSoundName();
            data.volume = slot.getVolume();
            data.pan = slot.getPan();
            data.solo = slot.isSolo();
            data.fxEnabled = slot.isFxEnabled();
            for (MixerEffect effect : slot.getEffects()) {
                ProjectData.MixerEffectData effectData = new ProjectData.MixerEffectData();
                effectData.type = effect.getType();
                effectData.mix = effect.getMix();
                effectData.roomSize = effect.getRoomSize();
                effectData.damping = effect.getDamping();
                effectData.lowGain = effect.getLowGain();
                effectData.midGain = effect.getMidGain();
                effectData.highGain = effect.getHighGain();
                effectData.delayTime = effect.getDelayTime();
                effectData.feedback = effect.getFeedback();
                effectData.drive = effect.getDrive();
                effectData.tone = effect.getTone();
                effectData.threshold = effect.getThreshold();
                effectData.ratio = effect.getRatio();
                effectData.attack = effect.getAttack();
                effectData.release = effect.getRelease();
                effectData.pitch = effect.getPitch();
                effectData.fine = effect.getFine();
                effectData.limiterGain = effect.getLimiterGain();
                effectData.limiterCeiling = effect.getLimiterCeiling();
                effectData.limiterRelease = effect.getLimiterRelease();
                effectData.chorusRate = effect.getChorusRate();
                effectData.chorusDepth = effect.getChorusDepth();
                effectData.chorusDelay = effect.getChorusDelay();
                data.effects.add(effectData);
            }
            result.add(data);
        }
        return result;
    }

    public void restoreSlots(List<ProjectData.MixerSlotData> savedSlots) {
        for (MixerSlot slot : slots) {
            slot.reset();
        }
        if (savedSlots != null) {
            for (ProjectData.MixerSlotData data : savedSlots) {
                if (data == null || data.index < 0 || data.index >= SLOT_COUNT) {
                    continue;
                }
                MixerSlot slot = slots.get(data.index);
                slot.reset();
                if (!slot.isMaster()) {
                    slot.setSoundName(data.soundName == null ? "" : data.soundName);
                }
                slot.setVolume(data.volume);
                slot.setPan(data.pan);
                slot.setSolo(!slot.isMaster() && data.solo);
                slot.setFxEnabled(data.fxEnabled);
                if (data.effects != null) {
                    for (ProjectData.MixerEffectData effectData : data.effects) {
                        if (effectData == null || slot.getEffects().size() >= MixerSlot.MAX_EFFECTS) {
                            break;
                        }
                        MixerEffect effect = new MixerEffect(effectData.type);
                        effect.setMix(effectData.mix);
                        effect.setRoomSize(effectData.roomSize);
                        effect.setDamping(effectData.damping);
                        effect.setLowGain(effectData.lowGain);
                        effect.setMidGain(effectData.midGain);
                        effect.setHighGain(effectData.highGain);
                        effect.setDelayTime(effectData.delayTime);
                        effect.setFeedback(effectData.feedback);
                        effect.setDrive(effectData.drive);
                        effect.setTone(effectData.tone);
                        effect.setThreshold(effectData.threshold);
                        effect.setRatio(effectData.ratio);
                        effect.setAttack(effectData.attack);
                        effect.setRelease(effectData.release);
                        effect.setPitch(effectData.pitch);
                        effect.setFine(effectData.fine);
                        effect.setLimiterGain(effectData.limiterGain);
                        effect.setLimiterCeiling(effectData.limiterCeiling);
                        effect.setLimiterRelease(effectData.limiterRelease);
                        effect.setChorusRate(effectData.chorusRate);
                        effect.setChorusDepth(effectData.chorusDepth);
                        effect.setChorusDelay(effectData.chorusDelay);
                        slot.addEffect(effect);
                    }
                }
            }
        }
        notifyChanged();
    }
}

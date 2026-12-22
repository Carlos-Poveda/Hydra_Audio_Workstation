package org.example.tunesfx.controller;

import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.example.tunesfx.mixer.MixerEffect;
import org.example.tunesfx.mixer.MixerManager;
import org.example.tunesfx.mixer.MixerSlot;
import org.example.tunesfx.utils.GlobalState;
import org.example.tunesfx.utils.Styles;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/**
 * Mixer window: 100 vertical channel strips (slot 1 is Master, slots 2..100
 * are sound slots) and an effects rack for the selected slot with room for
 * 10 insert effects.
 */
public class MixerController {

    private static final double SLOT_WIDTH = 100.0;
    private static final double SLOT_HEIGHT = 260.0;

    @FXML private ScrollPane slotsScroll;
    @FXML private HBox slotsContainer;
    @FXML private Label mixerHintLabel;
    @FXML private Label soloStatusLabel;
    @FXML private Label effectsTitleLabel;
    @FXML private Label effectsCountLabel;
    @FXML private Button addEffectButton;
    @FXML private VBox effectsSection;
    @FXML private VBox effectsList;

    private final List<SlotStrip> strips = new ArrayList<>();
    private final Consumer<MixerManager> mixerListener = manager -> refreshFromModel();
    private ContextMenu addEffectMenu;
    private int selectedSlot = MixerManager.MASTER_SLOT;
    private boolean refreshing = false;
    private Stage effectStage;
    private MixerEffect openEffect;
    private int openEffectSlot = -1;

    @FXML
    public void initialize() {
        buildAddEffectMenu();
        buildSlots();
        MixerManager.getInstance().addListener(mixerListener);
        selectSlot(MixerManager.MASTER_SLOT);
        refreshFromModel();
    }

    private void buildAddEffectMenu() {
        addEffectMenu = new ContextMenu();
        addEffectMenu.getStyleClass().add("context-menu");
        addEffectMenu.getItems().addAll(
                addEffectMenuItem(MixerEffect.TYPE_REVERB, "Reverb"),
                addEffectMenuItem(MixerEffect.TYPE_EQ, "EQ"),
                addEffectMenuItem(MixerEffect.TYPE_DELAY, "Delay"),
                addEffectMenuItem(MixerEffect.TYPE_DISTORTION, "Distortion"),
                addEffectMenuItem(MixerEffect.TYPE_COMPRESSOR, "Compressor"),
                addEffectMenuItem(MixerEffect.TYPE_PITCH, "Pitch"),
                addEffectMenuItem(MixerEffect.TYPE_LIMITER, "Limiter"),
                addEffectMenuItem(MixerEffect.TYPE_CHORUS, "Chorus"));
    }

    private MenuItem addEffectMenuItem(String type, String label) {
        MenuItem item = new MenuItem(label);
        item.setOnAction(event -> addEffect(type));
        return item;
    }

    private void buildSlots() {
        MixerManager manager = MixerManager.getInstance();
        for (int i = 0; i < MixerManager.SLOT_COUNT; i++) {
            MixerSlot slot = manager.getSlot(i);
            VBox strip = new VBox(4.0);
            strip.setAlignment(Pos.TOP_CENTER);
            strip.setMinWidth(SLOT_WIDTH);
            strip.setPrefWidth(SLOT_WIDTH);
            strip.setMaxWidth(SLOT_WIDTH);
            strip.setPrefHeight(SLOT_HEIGHT);
            strip.getStyleClass().add("mixer-slot");
            if (slot.isMaster()) {
                strip.getStyleClass().add("mixer-master-slot");
            }
            final int index = i;
            strip.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> selectSlot(index));

            Label indexLabel = new Label(slot.isMaster() ? "1 · MASTER" : String.valueOf(i + 1));
            indexLabel.getStyleClass().add("mixer-slot-index");

            Label nameLabel = new Label(slot.getDisplayName());
            nameLabel.getStyleClass().add("mixer-slot-name");
            nameLabel.setWrapText(true);
            nameLabel.setAlignment(Pos.CENTER);
            nameLabel.setMinHeight(34.0);
            nameLabel.setPrefHeight(34.0);
            nameLabel.setMaxWidth(SLOT_WIDTH - 14.0);

            VBox volumeBox = new VBox(2.0);
            volumeBox.setAlignment(Pos.CENTER);
            Label volumeTitle = new Label("VOL");
            volumeTitle.getStyleClass().add("mixer-control-label");
            Slider volumeSlider = new Slider(0.0, 1.0, slot.getVolume());
            volumeSlider.setOrientation(Orientation.VERTICAL);
            volumeSlider.setPrefHeight(120.0);
            configureKeyboardStep(volumeSlider, 0.01);
            volumeSlider.getStyleClass().add("mixer-slider");
            volumeSlider.setTooltip(new Tooltip("Slot volume"));
            Label volumeValue = new Label(formatPercent(slot.getVolume()));
            volumeValue.getStyleClass().add("mixer-value-label");
            volumeBox.getChildren().addAll(volumeTitle, volumeSlider, volumeValue);

            VBox panBox = new VBox(2.0);
            panBox.setAlignment(Pos.CENTER);
            Label panTitle = new Label("PAN");
            panTitle.getStyleClass().add("mixer-control-label");
            Slider panSlider = new Slider(-1.0, 1.0, slot.getPan());
            panSlider.setOrientation(Orientation.VERTICAL);
            panSlider.setPrefHeight(120.0);
            configureKeyboardStep(panSlider, 0.01);
            panSlider.getStyleClass().add("mixer-slider");
            panSlider.setTooltip(new Tooltip("Slot pan"));
            Label panValue = new Label(formatPan(slot.getPan()));
            panValue.getStyleClass().add("mixer-value-label");
            panBox.getChildren().addAll(panTitle, panSlider, panValue);

            HBox sliders = new HBox(8.0, volumeBox, panBox);
            sliders.setAlignment(Pos.CENTER);

            Button soloButton = new Button("S");
            soloButton.getStyleClass().addAll("mixer-slot-button", "mixer-solo-button");
            soloButton.setTooltip(new Tooltip(slot.isMaster()
                    ? "Master cannot be soloed"
                    : "Solo: only this sound plays in the Channel Rack"));
            soloButton.setDisable(slot.isMaster());

            Button fxButton = new Button("FX");
            fxButton.getStyleClass().add("mixer-slot-button");
            fxButton.setTooltip(new Tooltip("Toggle effects for this slot"));

            HBox buttons = new HBox(6.0, soloButton, fxButton);
            buttons.setAlignment(Pos.CENTER);

            strip.getChildren().addAll(indexLabel, nameLabel, sliders, buttons);
            slotsContainer.getChildren().add(strip);

            SlotStrip slotStrip = new SlotStrip(index, strip, nameLabel,
                    volumeSlider, panSlider, volumeValue, panValue, soloButton, fxButton);
            strips.add(slotStrip);

            volumeSlider.valueProperty().addListener((obs, oldValue, newValue) -> {
                if (refreshing || slotStrip.updating) {
                    return;
                }
                slot.setVolume(newValue.doubleValue());
                volumeValue.setText(formatPercent(slot.getVolume()));
                markDirty();
            });
            panSlider.valueProperty().addListener((obs, oldValue, newValue) -> {
                if (refreshing || slotStrip.updating) {
                    return;
                }
                slot.setPan(newValue.doubleValue());
                panValue.setText(formatPan(slot.getPan()));
                markDirty();
            });
            soloButton.setOnAction(event -> {
                slot.setSolo(!slot.isSolo());
                updateStrip(slotStrip);
                updateSoloStatus();
                markDirty();
            });
            fxButton.setOnAction(event -> {
                slot.setFxEnabled(!slot.isFxEnabled());
                updateStrip(slotStrip);
                markDirty();
            });
        }
    }

    @FXML
    private void handleAddEffect() {
        if (addEffectMenu == null || addEffectButton == null || addEffectButton.isDisabled()) {
            return;
        }
        if (addEffectMenu.isShowing()) {
            addEffectMenu.hide();
            return;
        }
        addEffectMenu.show(addEffectButton, Side.BOTTOM, 0, 0);
    }

    private void addEffect(String type) {
        MixerSlot slot = MixerManager.getInstance().getSlot(selectedSlot);
        if (slot == null || slot.getEffects().size() >= MixerSlot.MAX_EFFECTS) {
            return;
        }
        slot.addEffect(new MixerEffect(type));
        rebuildEffectsList();
        updateEffectsHeader();
        markDirty();
    }

    private void selectSlot(int index) {
        if (index < 0 || index >= MixerManager.SLOT_COUNT) {
            return;
        }
        selectedSlot = index;
        if (addEffectMenu != null) {
            addEffectMenu.hide();
        }
        closeEffectWindow();
        for (SlotStrip strip : strips) {
            if (strip.index == index) {
                if (!strip.root.getStyleClass().contains("mixer-slot-selected")) {
                    strip.root.getStyleClass().add("mixer-slot-selected");
                }
            } else {
                strip.root.getStyleClass().remove("mixer-slot-selected");
            }
        }
        updateEffectsHeader();
        rebuildEffectsList();
    }

    /** Full refresh after external changes such as assigning/restoring slots. */
    private void refreshFromModel() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        try {
            closeEffectWindow();
            for (SlotStrip strip : strips) {
                updateStrip(strip);
            }
            updateSoloStatus();
            updateEffectsHeader();
            rebuildEffectsList();
        } finally {
            refreshing = false;
        }
    }

    private void updateStrip(SlotStrip strip) {
        MixerSlot slot = MixerManager.getInstance().getSlot(strip.index);
        if (slot == null) {
            return;
        }
        strip.updating = true;
        try {
            strip.nameLabel.setText(slot.getDisplayName());
            strip.nameLabel.getStyleClass().remove("mixer-slot-empty");
            if (slot.isEmpty()) {
                strip.nameLabel.getStyleClass().add("mixer-slot-empty");
            }
            strip.volumeSlider.setValue(slot.getVolume());
            strip.panSlider.setValue(slot.getPan());
            strip.volumeValue.setText(formatPercent(slot.getVolume()));
            strip.panValue.setText(formatPan(slot.getPan()));

            strip.soloButton.setDisable(slot.isMaster() || slot.isEmpty());
            strip.soloButton.getStyleClass().removeAll("mixer-toggle-on", "mixer-toggle-off");
            strip.soloButton.getStyleClass().add(slot.isSolo() ? "mixer-toggle-on" : "mixer-toggle-off");
            strip.fxButton.getStyleClass().removeAll("mixer-toggle-on", "mixer-toggle-off");
            strip.fxButton.getStyleClass().add(slot.isFxEnabled() ? "mixer-toggle-on" : "mixer-toggle-off");
        } finally {
            strip.updating = false;
        }
    }

    private void updateSoloStatus() {
        if (soloStatusLabel == null) {
            return;
        }
        soloStatusLabel.setText(MixerManager.getInstance().anySolo()
                ? "SOLO active (Channel Rack)" : "");
    }

    private String slotLabel(MixerSlot slot) {
        return slot.isMaster()
                ? "Slot 1: Master"
                : "Slot " + (selectedSlot + 1) + ": " + slot.getDisplayName();
    }

    private void updateEffectsHeader() {
        MixerSlot slot = MixerManager.getInstance().getSlot(selectedSlot);
        if (slot == null) {
            return;
        }
        if (effectsTitleLabel != null) {
            effectsTitleLabel.setText(slotLabel(slot));
        }
        int count = slot.getEffects().size();
        if (effectsCountLabel != null) {
            effectsCountLabel.setText(count + " / " + MixerSlot.MAX_EFFECTS + " effects");
        }
        if (addEffectButton != null) {
            boolean full = count >= MixerSlot.MAX_EFFECTS;
            addEffectButton.setDisable(full);
            if (full && addEffectMenu != null) {
                addEffectMenu.hide();
            }
        }
    }

    private void rebuildEffectsList() {
        if (effectsList == null) {
            return;
        }
        effectsList.getChildren().clear();
        MixerSlot slot = MixerManager.getInstance().getSlot(selectedSlot);
        if (slot == null) {
            return;
        }
        List<MixerEffect> effects = slot.getEffects();
        for (int i = 0; i < MixerSlot.MAX_EFFECTS; i++) {
            if (i < effects.size()) {
                MixerEffect effect = effects.get(i);
                Button entry = new Button(effect.getDisplayName());
                entry.getStyleClass().add("mixer-effect-entry");
                entry.setMaxWidth(Double.MAX_VALUE);
                entry.setAlignment(Pos.CENTER_LEFT);
                entry.setTooltip(new Tooltip("Open " + effect.getDisplayName()));
                entry.setOnAction(event -> openEffectWindow(slot, effect));
                effectsList.getChildren().add(entry);
            } else {
                Label empty = new Label("Empty");
                empty.getStyleClass().add("mixer-effect-entry-empty");
                empty.setMaxWidth(Double.MAX_VALUE);
                empty.setAlignment(Pos.CENTER_LEFT);
                effectsList.getChildren().add(empty);
            }
        }
    }

    private void openEffectWindow(MixerSlot slot, MixerEffect effect) {
        if (effectStage != null && effectStage.isShowing()
                && openEffect == effect && openEffectSlot == selectedSlot) {
            effectStage.toFront();
            effectStage.requestFocus();
            return;
        }
        closeEffectWindow();

        VBox root = new VBox(10.0);
        root.getStyleClass().add("mixer-effect-window");
        root.setPadding(new Insets(12));
        root.setPrefWidth(300.0);

        Label title = new Label(effect.getDisplayName());
        title.getStyleClass().add("mixer-effect-window-title");

        VBox params = buildEffectParams(effect);
        params.setSpacing(4.0);

        Button remove = new Button("Remove Effect");
        remove.getStyleClass().addAll("mixer-button", "mixer-effect-window-remove");
        remove.setOnAction(event -> {
            slot.getEffects().remove(effect);
            closeEffectWindow();
            rebuildEffectsList();
            updateEffectsHeader();
            markDirty();
        });
        Button close = new Button("Close");
        close.getStyleClass().add("mixer-button");
        close.setOnAction(event -> closeEffectWindow());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox footer = new HBox(8.0, remove, spacer, close);
        footer.setAlignment(Pos.CENTER_LEFT);

        root.getChildren().addAll(title, params, footer);

        Scene scene = new Scene(root);
        Styles.apply(scene);
        Stage stage = new Stage();
        Window owner = effectsList.getScene() == null ? null : effectsList.getScene().getWindow();
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.setTitle(effect.getDisplayName() + " — " + slotLabel(slot));
        stage.setScene(scene);
        stage.setResizable(false);
        stage.setOnHidden(event -> {
            if (effectStage == stage) {
                effectStage = null;
                openEffect = null;
                openEffectSlot = -1;
            }
        });
        effectStage = stage;
        openEffect = effect;
        openEffectSlot = selectedSlot;
        stage.sizeToScene();
        stage.show();
    }

    private void closeEffectWindow() {
        Stage stage = effectStage;
        effectStage = null;
        openEffect = null;
        openEffectSlot = -1;
        if (stage != null) {
            stage.close();
        }
    }

    private VBox buildEffectParams(MixerEffect effect) {
        VBox params = new VBox(0.0);
        String type = effect.getType();
        if (MixerEffect.TYPE_EQ.equals(type)) {
            params.getChildren().addAll(
                    effectSlider("Low", MixerEffect.MIN_EQ_GAIN, MixerEffect.MAX_EQ_GAIN,
                            effect.getLowGain(), effect::setLowGain, MixerController::formatDb, 1.0),
                    effectSlider("Mid", MixerEffect.MIN_EQ_GAIN, MixerEffect.MAX_EQ_GAIN,
                            effect.getMidGain(), effect::setMidGain, MixerController::formatDb, 1.0),
                    effectSlider("High", MixerEffect.MIN_EQ_GAIN, MixerEffect.MAX_EQ_GAIN,
                            effect.getHighGain(), effect::setHighGain, MixerController::formatDb, 1.0));
        } else if (MixerEffect.TYPE_DELAY.equals(type)) {
            params.getChildren().addAll(
                    effectSlider("Time", MixerEffect.MIN_DELAY_TIME * 1000.0,
                            MixerEffect.MAX_DELAY_TIME * 1000.0,
                            effect.getDelayTime() * 1000.0,
                            value -> effect.setDelayTime(value / 1000.0),
                            MixerController::formatMillis, 10.0),
                    effectSlider("Feedback", 0.0, MixerEffect.MAX_FEEDBACK * 100.0,
                            effect.getFeedback() * 100.0,
                            value -> effect.setFeedback(value / 100.0),
                            MixerController::formatPercentValue, 1.0),
                    effectSlider("Mix", 0.0, 100.0, effect.getMix() * 100.0,
                            value -> effect.setMix(value / 100.0),
                            MixerController::formatPercentValue, 1.0));
        } else if (MixerEffect.TYPE_DISTORTION.equals(type)) {
            params.getChildren().addAll(
                    effectSlider("Drive", 0.0, 100.0, effect.getDrive() * 100.0,
                            value -> effect.setDrive(value / 100.0),
                            MixerController::formatPercentValue, 1.0),
                    effectSlider("Tone", 0.0, 100.0, effect.getTone() * 100.0,
                            value -> effect.setTone(value / 100.0),
                            MixerController::formatPercentValue, 1.0),
                    effectSlider("Mix", 0.0, 100.0, effect.getMix() * 100.0,
                            value -> effect.setMix(value / 100.0),
                            MixerController::formatPercentValue, 1.0));
        } else if (MixerEffect.TYPE_COMPRESSOR.equals(type)) {
            params.getChildren().addAll(
                    effectSlider("Threshold", MixerEffect.MIN_THRESHOLD, MixerEffect.MAX_THRESHOLD,
                            effect.getThreshold(), effect::setThreshold,
                            MixerController::formatDbRounded, 1.0),
                    effectSlider("Ratio", MixerEffect.MIN_RATIO, MixerEffect.MAX_RATIO,
                            effect.getRatio(), effect::setRatio, MixerController::formatRatio, 0.5),
                    effectSlider("Attack", MixerEffect.MIN_ATTACK, MixerEffect.MAX_ATTACK,
                            effect.getAttack(), effect::setAttack, MixerController::formatMillis, 1.0),
                    effectSlider("Release", MixerEffect.MIN_RELEASE, MixerEffect.MAX_RELEASE,
                            effect.getRelease(), effect::setRelease, MixerController::formatMillis, 10.0));
        } else if (MixerEffect.TYPE_PITCH.equals(type)) {
            params.getChildren().addAll(
                    effectSlider("Pitch", MixerEffect.MIN_PITCH, MixerEffect.MAX_PITCH,
                            effect.getPitch(), effect::setPitch,
                            MixerController::formatSemitones, 1.0),
                    effectSlider("Fine", MixerEffect.MIN_FINE, MixerEffect.MAX_FINE,
                            effect.getFine(), effect::setFine, MixerController::formatCents, 1.0),
                    effectSlider("Mix", 0.0, 100.0, effect.getMix() * 100.0,
                            value -> effect.setMix(value / 100.0),
                            MixerController::formatPercentValue, 1.0));
        } else if (MixerEffect.TYPE_LIMITER.equals(type)) {
            params.getChildren().addAll(
                    effectSlider("Gain", MixerEffect.MIN_LIMITER_GAIN,
                            MixerEffect.MAX_LIMITER_GAIN, effect.getLimiterGain(),
                            effect::setLimiterGain, MixerController::formatDb, 1.0),
                    effectSlider("Ceiling", MixerEffect.MIN_LIMITER_CEILING,
                            MixerEffect.MAX_LIMITER_CEILING, effect.getLimiterCeiling(),
                            effect::setLimiterCeiling, MixerController::formatDb, 0.5),
                    effectSlider("Release", MixerEffect.MIN_LIMITER_RELEASE,
                            MixerEffect.MAX_LIMITER_RELEASE, effect.getLimiterRelease(),
                            effect::setLimiterRelease, MixerController::formatMillis, 10.0));
        } else if (MixerEffect.TYPE_CHORUS.equals(type)) {
            params.getChildren().addAll(
                    effectSlider("Rate", MixerEffect.MIN_CHORUS_RATE,
                            MixerEffect.MAX_CHORUS_RATE, effect.getChorusRate(),
                            effect::setChorusRate, MixerController::formatHz, 0.1),
                    effectSlider("Depth", MixerEffect.MIN_CHORUS_DEPTH,
                            MixerEffect.MAX_CHORUS_DEPTH, effect.getChorusDepth(),
                            effect::setChorusDepth, MixerController::formatMillisDecimal, 0.5),
                    effectSlider("Delay", MixerEffect.MIN_CHORUS_DELAY,
                            MixerEffect.MAX_CHORUS_DELAY, effect.getChorusDelay(),
                            effect::setChorusDelay, MixerController::formatMillisDecimal, 1.0),
                    effectSlider("Mix", 0.0, 100.0, effect.getMix() * 100.0,
                            value -> effect.setMix(value / 100.0),
                            MixerController::formatPercentValue, 1.0));
        } else {
            params.getChildren().addAll(
                    effectSlider("Mix", 0.0, 100.0, effect.getMix() * 100.0,
                            value -> effect.setMix(value / 100.0),
                            MixerController::formatPercentValue, 1.0),
                    effectSlider("Room", 0.0, 100.0, effect.getRoomSize() * 100.0,
                            value -> effect.setRoomSize(value / 100.0),
                            MixerController::formatPercentValue, 1.0),
                    effectSlider("Damp", 0.0, 100.0, effect.getDamping() * 100.0,
                            value -> effect.setDamping(value / 100.0),
                            MixerController::formatPercentValue, 1.0));
        }
        return params;
    }

    private VBox effectSlider(String name, double min, double max, double initial,
                              DoubleConsumer setter, DoubleFunction<String> formatter,
                              double keyboardStep) {
        double clampedInitial = Math.max(min, Math.min(max, initial));
        Label label = new Label(name + ": " + formatter.apply(clampedInitial));
        label.getStyleClass().add("mixer-effect-param-label");
        Slider slider = new Slider(min, max, clampedInitial);
        slider.getStyleClass().add("mixer-effect-slider");
        slider.setMaxWidth(Double.MAX_VALUE);
        configureKeyboardStep(slider, keyboardStep);
        slider.valueProperty().addListener((obs, oldValue, newValue) -> {
            double value = newValue.doubleValue();
            setter.accept(value);
            label.setText(name + ": " + formatter.apply(value));
            markDirty();
        });
        return new VBox(0.0, label, slider);
    }

    /**
     * Makes arrow keys adjust a slider by a small fixed step instead of the
     * default block increment (which jumps 5-10% of the whole range).
     */
    private static void configureKeyboardStep(Slider slider, double step) {
        slider.setBlockIncrement(step);
        slider.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            KeyCode code = event.getCode();
            double delta;
            if (code == KeyCode.LEFT || code == KeyCode.DOWN) {
                delta = -step;
            } else if (code == KeyCode.RIGHT || code == KeyCode.UP) {
                delta = step;
            } else {
                return;
            }
            double next = slider.getValue() + delta;
            next = Math.max(slider.getMin(), Math.min(slider.getMax(), next));
            slider.setValue(next);
            event.consume();
        });
    }

    private void markDirty() {
        PrincipalController principal = GlobalState.getPrincipalController();
        if (principal != null) {
            principal.markProjectDirty();
        }
    }

    private static String formatPercent(double value) {
        return Math.round(value * 100.0) + "%";
    }

    private static String formatPercentValue(double value) {
        return Math.round(value) + "%";
    }

    private static String formatDb(double value) {
        String sign = value > 0.05 ? "+" : "";
        return String.format(Locale.ROOT, "%s%.1f dB", sign, value);
    }

    private static String formatDbRounded(double value) {
        return Math.round(value) + " dB";
    }

    private static String formatMillis(double value) {
        return Math.round(value) + " ms";
    }

    private static String formatMillisDecimal(double value) {
        return String.format(Locale.ROOT, "%.1f ms", value);
    }

    private static String formatHz(double value) {
        return String.format(Locale.ROOT, "%.2f Hz", value);
    }

    private static String formatRatio(double value) {
        return String.format(Locale.ROOT, "%.1f:1", value);
    }

    private static String formatSemitones(double value) {
        double rounded = Math.round(value * 10.0) / 10.0;
        if (Math.abs(rounded) < 0.05) {
            return "0.0 st";
        }
        String sign = rounded > 0 ? "+" : "";
        return String.format(Locale.ROOT, "%s%.1f st", sign, rounded);
    }

    private static String formatCents(double value) {
        long rounded = Math.round(value);
        if (rounded == 0) {
            return "0 ct";
        }
        return (rounded > 0 ? "+" : "") + rounded + " ct";
    }

    private static String formatPan(double value) {
        if (Math.abs(value) < 0.01) {
            return "C";
        }
        int amount = (int) Math.round(Math.abs(value) * 100.0);
        return value < 0 ? "L" + amount : "R" + amount;
    }

    private static final class SlotStrip {
        final int index;
        final VBox root;
        final Label nameLabel;
        final Slider volumeSlider;
        final Slider panSlider;
        final Label volumeValue;
        final Label panValue;
        final Button soloButton;
        final Button fxButton;
        boolean updating = false;

        SlotStrip(int index, VBox root, Label nameLabel, Slider volumeSlider, Slider panSlider,
                  Label volumeValue, Label panValue, Button soloButton, Button fxButton) {
            this.index = index;
            this.root = root;
            this.nameLabel = nameLabel;
            this.volumeSlider = volumeSlider;
            this.panSlider = panSlider;
            this.volumeValue = volumeValue;
            this.panValue = panValue;
            this.soloButton = soloButton;
            this.fxButton = fxButton;
        }
    }
}

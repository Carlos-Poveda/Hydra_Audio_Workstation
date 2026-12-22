package org.example.tunesfx.project;

import org.example.tunesfx.audio.PianoRollNote;
import org.example.tunesfx.audio.StepData;

import java.util.ArrayList;
import java.util.List;

/**
 * Estado completo de un proyecto: BPM, patrones, pistas de la Playlist,
 * filas del Channel Rack (con sus samples y steps) y bloques de la Playlist.
 */
public class ProjectData {

    public double bpm = 120.0;
    public List<String> patterns = new ArrayList<>();
    public List<String> playlistTracks = new ArrayList<>();
    public List<RowData> rows = new ArrayList<>();
    public List<ClipData> clips = new ArrayList<>();
    public List<MixerSlotData> mixerSlots = new ArrayList<>();

    public static class RowData {
        public String name = "";
        public boolean mono = true;
        public boolean muted = false;
        public short[] sample;
        public StepData[] steps;
        public boolean pianoRollEnabled = false;
        public List<PianoRollNote> pianoRollNotes = new ArrayList<>();
        public String clipColor = "";
        public int mixerSlot = -1;
    }

    public static class ClipData {
        public String patternName = "";
        public int startBeat = 1;
        public int trackIndex = 0;
        public double durationBars = 1.0;
    }

    public static class MixerSlotData {
        public int index = 0;
        public String soundName = "";
        public double volume = 1.0;
        public double pan = 0.0;
        public boolean solo = false;
        public boolean fxEnabled = true;
        public List<MixerEffectData> effects = new ArrayList<>();
    }

    public static class MixerEffectData {
        public String type = "reverb";
        public double mix = 0.30;
        public double roomSize = 0.60;
        public double damping = 0.40;
        public double lowGain = 0.0;
        public double midGain = 0.0;
        public double highGain = 0.0;
        public double delayTime = 0.25;
        public double feedback = 0.35;
        public double drive = 0.50;
        public double tone = 0.60;
        public double threshold = -18.0;
        public double ratio = 4.0;
        public double attack = 10.0;
        public double release = 120.0;
        public double pitch = 0.0;
        public double fine = 0.0;
        public double limiterGain = 6.0;
        public double limiterCeiling = -0.3;
        public double limiterRelease = 80.0;
        public double chorusRate = 0.8;
        public double chorusDepth = 4.0;
        public double chorusDelay = 12.0;
    }
}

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

    public static class RowData {
        public String name = "";
        public boolean mono = true;
        public boolean muted = false;
        public short[] sample;
        public StepData[] steps;
        public boolean pianoRollEnabled = false;
        public List<PianoRollNote> pianoRollNotes = new ArrayList<>();
        public String clipColor = "";
    }

    public static class ClipData {
        public String patternName = "";
        public int startBeat = 1;
        public int trackIndex = 0;
        public double durationBars = 1.0;
    }
}

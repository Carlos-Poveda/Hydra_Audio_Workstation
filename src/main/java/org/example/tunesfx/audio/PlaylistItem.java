package org.example.tunesfx.audio;

public class PlaylistItem {
    private String patternName; // Qué suena
    private int startBeat;      // Cuándo empieza (tiempo; 1 = primer tiempo)
    private int trackIndex;     // En qué pista está
    private double durationBars;

    public PlaylistItem(String patternName, int startBeat, int trackIndex) {
        this.patternName = patternName;
        this.startBeat = startBeat;
        this.trackIndex = trackIndex;
    }

    public String getPatternName() { return patternName; }
    public int getStartBeat() { return startBeat; }
    public int getTrackIndex() { return trackIndex; }

    public void setStartBeat(int startBeat) { this.startBeat = startBeat; }
    public void setTrackIndex(int trackIndex) { this.trackIndex = trackIndex; }
    public double getDurationBars() { return durationBars; }
    public void setDurationBars(double durationBars) {this.durationBars = durationBars; }
}

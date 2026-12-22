package org.example.tunesfx.project;

import org.example.tunesfx.audio.PianoRollNote;
import org.example.tunesfx.audio.StepData;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Guarda y carga proyectos en la carpeta del usuario:
 * {@code ~/Hydra/projects/<nombre>.hydra}.
 *
 * El formato es binario y va comprimido con GZIP (los samples se reducen
 * bastante). La escritura es atómica: se genera un archivo temporal y se
 * reemplaza el definitivo, para no dejar un proyecto corrupto a medias.
 */
public final class ProjectStorage {

    private static final int MAGIC = 0x48594452; // "HYDR"
    private static final int FORMAT_VERSION = 9;
    private static final int MIN_FORMAT_VERSION = 1;
    private static final int MAX_PIANO_ROLL_NOTES = 100_000;
    private static final int MAX_MIXER_SLOTS = 100;
    private static final int MAX_MIXER_EFFECTS = 10;
    private static final String PROJECT_EXTENSION = ".hydra";
    private static final String LAST_PROJECT_FILE = "last-project.txt";
    private static final String ILLEGAL_CHARS = "[\\\\/:*?\"<>|]";
    private static final int MAX_STRING_LENGTH = 4096;
    private static final int MAX_ROWS = 512;
    private static final int MAX_CLIPS = 50000;
    private static final int MAX_SAMPLE_SAMPLES = 50_000_000;

    private ProjectStorage() {
    }

    public static File projectsDirectory() {
        String override = System.getProperty("hydra.projects.dir");
        File dir = (override != null && !override.isBlank())
                ? new File(override)
                : new File(new File(System.getProperty("user.home"), "Hydra"), "projects");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static List<File> listProjectFiles() {
        File[] files = projectsDirectory().listFiles(
                (dir, name) -> name.toLowerCase().endsWith(PROJECT_EXTENSION));
        List<File> result = new ArrayList<>();
        if (files != null) {
            result.addAll(Arrays.asList(files));
        }
        result.sort(Comparator.comparing(ProjectStorage::projectName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    public static List<String> listProjectNames() {
        List<String> names = new ArrayList<>();
        for (File file : listProjectFiles()) {
            names.add(projectName(file));
        }
        return names;
    }

    public static String projectName(File file) {
        String name = file.getName();
        if (name.toLowerCase().endsWith(PROJECT_EXTENSION)) {
            name = name.substring(0, name.length() - PROJECT_EXTENSION.length());
        }
        return name;
    }

    public static File fileForName(String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty()) {
            clean = "Untitled";
        }
        clean = clean.replaceAll(ILLEGAL_CHARS, "_");
        return new File(projectsDirectory(), clean + PROJECT_EXTENSION);
    }

    public static boolean isValidProjectName(String name) {
        if (name == null) {
            return false;
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.equals(".") || trimmed.equals("..")) {
            return false;
        }
        return !trimmed.matches(".*" + ILLEGAL_CHARS + ".*");
    }

    /**
     * Renames a project file. On case-insensitive filesystems a rename that
     * only changes the letter case is done in two steps so the file keeps its
     * new spelling.
     */
    public static void renameProject(String oldName, String newName) throws IOException {
        File source = fileForName(oldName);
        File target = fileForName(newName);
        if (!source.isFile()) {
            throw new IOException("Project not found: " + oldName);
        }
        if (source.getCanonicalFile().equals(target.getCanonicalFile())) {
            File temporary = new File(target.getParentFile(), target.getName() + ".rename.tmp");
            Files.move(source.toPath(), temporary.toPath(), StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary.toPath());
            }
        } else {
            Files.move(source.toPath(), target.toPath());
        }
    }

    public static void save(File file, ProjectData data) throws IOException {
        File directory = file.getParentFile();
        if (directory != null && !directory.exists()) {
            //noinspection ResultOfMethodCallIgnored
            directory.mkdirs();
        }

        File temp = new File(file.getAbsolutePath() + ".tmp");

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(new FileOutputStream(temp))))) {

            out.writeInt(MAGIC);
            out.writeInt(FORMAT_VERSION);
            out.writeDouble(data.bpm);

            out.writeInt(data.patterns.size());
            for (String pattern : data.patterns) {
                out.writeUTF(limit(pattern));
            }

            out.writeInt(data.playlistTracks.size());
            for (String track : data.playlistTracks) {
                out.writeUTF(limit(track));
            }

            out.writeInt(data.rows.size());
            for (ProjectData.RowData row : data.rows) {
                out.writeUTF(limit(row.name));
                out.writeBoolean(row.mono);
                out.writeBoolean(row.muted);

                short[] sample = row.sample;
                if (sample == null) {
                    out.writeInt(-1);
                } else {
                    out.writeInt(sample.length);
                    writeSample(out, sample);
                }

                StepData[] steps = row.steps;
                int stepCount = steps == null ? 0 : steps.length;
                out.writeInt(stepCount);
                for (int i = 0; i < stepCount; i++) {
                    StepData step = steps[i] == null ? new StepData() : steps[i];
                    out.writeBoolean(step.isActive());
                    out.writeInt(step.getSemitoneOffset());
                    out.writeDouble(step.getAttack());
                    out.writeDouble(step.getRelease());
                    out.writeDouble(step.getVolume());
                    out.writeDouble(step.getDurationFactor());
                    out.writeDouble(step.getDelay());
                    out.writeDouble(step.getPan());
                }

                out.writeBoolean(row.pianoRollEnabled);
                List<PianoRollNote> pianoNotes = row.pianoRollNotes;
                int noteCount = pianoNotes == null ? 0 : pianoNotes.size();
                out.writeInt(noteCount);
                for (int n = 0; n < noteCount; n++) {
                    PianoRollNote note = pianoNotes.get(n);
                    if (note == null) {
                        note = new PianoRollNote();
                    }
                    out.writeInt(note.getStartStep());
                    out.writeInt(note.getLengthSteps());
                    out.writeInt(note.getSemitoneOffset());
                    out.writeDouble(note.getVelocity());
                }
                out.writeUTF(limit(row.clipColor == null ? "" : row.clipColor));
                out.writeInt(row.mixerSlot);
            }

            out.writeInt(data.clips.size());
            for (ProjectData.ClipData clip : data.clips) {
                out.writeUTF(limit(clip.patternName));
                out.writeInt(clip.startBeat);
                out.writeInt(clip.trackIndex);
                out.writeDouble(clip.durationBars);
            }

            List<ProjectData.MixerSlotData> mixerSlots = data.mixerSlots == null
                    ? List.of() : data.mixerSlots;
            out.writeInt(mixerSlots.size());
            for (ProjectData.MixerSlotData slot : mixerSlots) {
                if (slot == null) {
                    slot = new ProjectData.MixerSlotData();
                }
                out.writeInt(slot.index);
                out.writeUTF(limit(slot.soundName == null ? "" : slot.soundName));
                out.writeDouble(slot.volume);
                out.writeDouble(slot.pan);
                out.writeBoolean(slot.solo);
                out.writeBoolean(slot.fxEnabled);

                List<ProjectData.MixerEffectData> effects = slot.effects == null
                        ? List.of() : slot.effects;
                int effectCount = Math.min(effects.size(), MAX_MIXER_EFFECTS);
                out.writeInt(effectCount);
                for (int e = 0; e < effectCount; e++) {
                    ProjectData.MixerEffectData effect = effects.get(e);
                    if (effect == null) {
                        effect = new ProjectData.MixerEffectData();
                    }
                    out.writeUTF(limit(effect.type == null ? "" : effect.type));
                    out.writeDouble(effect.mix);
                    out.writeDouble(effect.roomSize);
                    out.writeDouble(effect.damping);
                    out.writeDouble(effect.lowGain);
                    out.writeDouble(effect.midGain);
                    out.writeDouble(effect.highGain);
                    out.writeDouble(effect.delayTime);
                    out.writeDouble(effect.feedback);
                    out.writeDouble(effect.drive);
                    out.writeDouble(effect.tone);
                    out.writeDouble(effect.threshold);
                    out.writeDouble(effect.ratio);
                    out.writeDouble(effect.attack);
                    out.writeDouble(effect.release);
                    out.writeDouble(effect.pitch);
                    out.writeDouble(effect.fine);
                    out.writeDouble(effect.limiterGain);
                    out.writeDouble(effect.limiterCeiling);
                    out.writeDouble(effect.limiterRelease);
                    out.writeDouble(effect.chorusRate);
                    out.writeDouble(effect.chorusDepth);
                    out.writeDouble(effect.chorusDelay);
                }
            }
        }

        try {
            Files.move(temp.toPath(), file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (temp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }
    }

    public static ProjectData load(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new FileInputStream(file))))) {

            int magic = in.readInt();
            if (magic != MAGIC) {
                throw new IOException("Not a Hydra project file.");
            }
            int version = in.readInt();
            if (version < MIN_FORMAT_VERSION || version > FORMAT_VERSION) {
                throw new IOException("Unsupported project version: " + version);
            }

            ProjectData data = new ProjectData();
            data.bpm = in.readDouble();

            int patternCount = readCount(in, "patterns");
            for (int i = 0; i < patternCount; i++) {
                data.patterns.add(in.readUTF());
            }

            int trackCount = readCount(in, "playlist tracks");
            for (int i = 0; i < trackCount; i++) {
                data.playlistTracks.add(in.readUTF());
            }

            int rowCount = readCount(in, "rows");
            for (int i = 0; i < rowCount; i++) {
                ProjectData.RowData row = new ProjectData.RowData();
                row.name = in.readUTF();
                row.mono = in.readBoolean();
                row.muted = in.readBoolean();

                int sampleLength = in.readInt();
                if (sampleLength >= 0) {
                    if (sampleLength > MAX_SAMPLE_SAMPLES) {
                        throw new IOException("Sample too large in project file.");
                    }
                    row.sample = readSample(in, sampleLength);
                }

                int stepCount = readCount(in, "steps");
                row.steps = new StepData[stepCount];
                for (int s = 0; s < stepCount; s++) {
                    StepData step = new StepData();
                    step.setActive(in.readBoolean());
                    step.setSemitoneOffset(in.readInt());
                    step.setAttack(in.readDouble());
                    step.setRelease(in.readDouble());
                    step.setVolume(in.readDouble());
                    step.setDurationFactor(in.readDouble());
                    step.setDelay(in.readDouble());
                    step.setPan(in.readDouble());
                    row.steps[s] = step;
                }

                if (version >= 2) {
                    row.pianoRollEnabled = in.readBoolean();
                    int noteCount = readCount(in, "piano roll notes");
                    for (int n = 0; n < noteCount; n++) {
                        PianoRollNote note = new PianoRollNote(
                                in.readInt(), in.readInt(), in.readInt());
                        if (version >= 3) {
                            note.setVelocity(in.readDouble());
                        }
                        row.pianoRollNotes.add(note);
                    }
                }
                if (version >= 4) {
                    row.clipColor = in.readUTF();
                }
                if (version >= 5) {
                    row.mixerSlot = in.readInt();
                }

                data.rows.add(row);
            }

            int clipCount = readCount(in, "clips");
            for (int i = 0; i < clipCount; i++) {
                ProjectData.ClipData clip = new ProjectData.ClipData();
                clip.patternName = in.readUTF();
                clip.startBeat = in.readInt();
                clip.trackIndex = in.readInt();
                clip.durationBars = in.readDouble();
                data.clips.add(clip);
            }

            if (version >= 5) {
                int mixerCount = readCount(in, "mixer slots");
                for (int i = 0; i < mixerCount; i++) {
                    ProjectData.MixerSlotData slot = new ProjectData.MixerSlotData();
                    slot.index = in.readInt();
                    if (slot.index < 0 || slot.index >= MAX_MIXER_SLOTS) {
                        throw new IOException("Invalid mixer slot index: " + slot.index);
                    }
                    slot.soundName = in.readUTF();
                    slot.volume = in.readDouble();
                    slot.pan = in.readDouble();
                    slot.solo = in.readBoolean();
                    slot.fxEnabled = in.readBoolean();

                    int effectCount = readCount(in, "effects");
                    for (int e = 0; e < effectCount; e++) {
                        ProjectData.MixerEffectData effect = new ProjectData.MixerEffectData();
                        effect.type = in.readUTF();
                        effect.mix = in.readDouble();
                        effect.roomSize = in.readDouble();
                        effect.damping = in.readDouble();
                        if (version >= 6) {
                            effect.lowGain = in.readDouble();
                            effect.midGain = in.readDouble();
                            effect.highGain = in.readDouble();
                            effect.delayTime = in.readDouble();
                            effect.feedback = in.readDouble();
                            effect.drive = in.readDouble();
                            effect.tone = in.readDouble();
                            effect.threshold = in.readDouble();
                            effect.ratio = in.readDouble();
                            effect.attack = in.readDouble();
                            effect.release = in.readDouble();
                        }
                        if (version >= 7) {
                            effect.pitch = in.readDouble();
                            effect.fine = in.readDouble();
                        }
                        if (version >= 8) {
                            effect.limiterGain = in.readDouble();
                            effect.limiterCeiling = in.readDouble();
                            effect.limiterRelease = in.readDouble();
                        }
                        if (version >= 9) {
                            effect.chorusRate = in.readDouble();
                            effect.chorusDepth = in.readDouble();
                            effect.chorusDelay = in.readDouble();
                        }
                        slot.effects.add(effect);
                    }
                    data.mixerSlots.add(slot);
                }
            }

            return data;
        }
    }

    public static String readLastProjectName() {
        File file = new File(projectsDirectory(), LAST_PROJECT_FILE);
        if (!file.isFile()) {
            return null;
        }
        try {
            String name = Files.readString(file.toPath()).trim();
            return name.isEmpty() ? null : name;
        } catch (IOException ex) {
            return null;
        }
    }

    public static void writeLastProjectName(String name) {
        File file = new File(projectsDirectory(), LAST_PROJECT_FILE);
        try {
            Files.writeString(file.toPath(), name == null ? "" : name);
        } catch (IOException ex) {
            System.err.println("Could not remember the last project: " + ex.getMessage());
        }
    }

    /**
     * Escribe los samples en bloques de bytes en vez de llamar a writeShort
     * por cada valor (mucho más rápido con samples largos).
     */
    private static void writeSample(DataOutputStream out, short[] sample) throws IOException {
        byte[] buffer = new byte[8192];
        int offset = 0;
        for (short value : sample) {
            buffer[offset++] = (byte) (value >>> 8);
            buffer[offset++] = (byte) value;
            if (offset == buffer.length) {
                out.write(buffer);
                offset = 0;
            }
        }
        if (offset > 0) {
            out.write(buffer, 0, offset);
        }
    }

    private static short[] readSample(DataInputStream in, int length) throws IOException {
        short[] sample = new short[length];
        byte[] buffer = new byte[8192];
        int index = 0;
        while (index < length) {
            int samplesLeft = length - index;
            // Cada short ocupa 2 bytes; se leen siempre en bloques pares.
            int bytesToRead = Math.min(buffer.length, samplesLeft * 2);
            bytesToRead -= bytesToRead % 2;
            in.readFully(buffer, 0, bytesToRead);
            for (int b = 0; b < bytesToRead; b += 2) {
                sample[index++] = (short) (((buffer[b] & 0xFF) << 8) | (buffer[b + 1] & 0xFF));
            }
        }
        return sample;
    }

    private static int readCount(DataInputStream in, String what) throws IOException {
        int count = in.readInt();
        int limit = switch (what) {
            case "rows" -> MAX_ROWS;
            case "clips" -> MAX_CLIPS;
            case "piano roll notes" -> MAX_PIANO_ROLL_NOTES;
            case "mixer slots" -> MAX_MIXER_SLOTS;
            case "effects" -> MAX_MIXER_EFFECTS;
            default -> MAX_STRING_LENGTH;
        };
        if (count < 0 || count > limit) {
            throw new IOException("Invalid " + what + " count in project file: " + count);
        }
        return count;
    }

    private static String limit(String value) {
        if (value == null) {
            return "";
        }
        return value.length() > MAX_STRING_LENGTH ? value.substring(0, MAX_STRING_LENGTH) : value;
    }
}

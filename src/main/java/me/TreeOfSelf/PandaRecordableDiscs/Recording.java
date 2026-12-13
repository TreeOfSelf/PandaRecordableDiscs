package me.TreeOfSelf.PandaRecordableDiscs;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

// Sounds timed in ticks, voice in ms; positions are offsets from the recorder, replayed from the jukebox
public class Recording {
    private static final int MAGIC = 0x50524443; // PRDC
    private static final int VERSION = 2;

    public static final byte KIND_SOUND = 0;
    public static final byte KIND_LEVEL_EVENT = 1;
    // A loop starting: levelEvent is its key, levelEventData how many ticks its file lasts
    public static final byte KIND_LOOP = 2;
    // That loop being cut off early: id is its sound, levelEvent its key
    public static final byte KIND_LOOP_STOP = 3;

    public record Sound(int tick, byte kind, String id, float fixedRange, float dx, float dy, float dz, float volume, float pitch,
                        long seed, int levelEvent, int levelEventData) {
    }

    public record VoiceFrame(int ms, float dx, float dy, float dz, byte[] opus) {
    }

    public record Header(String author, int lengthTicks) {
    }

    public final UUID id;
    public final String author;
    public final int lengthTicks;
    public final List<Sound> sounds;
    // One list per speaker, in order: each speaker needs its own Opus decoder on playback
    public final List<List<VoiceFrame>> voices;

    public Recording(UUID id, String author, int lengthTicks, List<Sound> sounds, List<List<VoiceFrame>> voices) {
        this.id = id;
        this.author = author;
        this.lengthTicks = lengthTicks;
        this.sounds = sounds;
        this.voices = voices;
    }

    // Rough heap cost of one voice frame besides its Opus bytes
    public static final int FRAME_OVERHEAD = 64;

    public long estimatedBytes() {
        long bytes = sounds.size() * 120L;
        for (List<VoiceFrame> voice : voices) {
            for (VoiceFrame frame : voice) {
                bytes += FRAME_OVERHEAD + frame.opus().length;
            }
        }
        return bytes;
    }

    public boolean isEmpty() {
        return sounds.isEmpty() && voices.isEmpty();
    }

    public int lengthMs() {
        int ms = lengthTicks * 50;
        for (List<VoiceFrame> voice : voices) {
            if (!voice.isEmpty()) {
                ms = Math.max(ms, voice.getLast().ms() + 20);
            }
        }
        return ms;
    }

    public void write(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(temp))))) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeUTF(author);
            out.writeInt(lengthTicks);
            out.writeInt(sounds.size());
            for (Sound s : sounds) {
                out.writeInt(s.tick());
                out.writeByte(s.kind());
                out.writeFloat(s.dx());
                out.writeFloat(s.dy());
                out.writeFloat(s.dz());
                if (s.kind() == KIND_SOUND || s.kind() == KIND_LOOP) {
                    out.writeUTF(s.id());
                    out.writeFloat(s.fixedRange());
                    out.writeFloat(s.volume());
                    out.writeFloat(s.pitch());
                    out.writeLong(s.seed());
                }
                if (s.kind() == KIND_LOOP_STOP) {
                    out.writeUTF(s.id());
                }
                if (s.kind() != KIND_SOUND) {
                    out.writeInt(s.levelEvent());
                    out.writeInt(s.levelEventData());
                }
            }
            out.writeInt(voices.size());
            for (List<VoiceFrame> voice : voices) {
                out.writeInt(voice.size());
                for (VoiceFrame f : voice) {
                    out.writeInt(f.ms());
                    out.writeFloat(f.dx());
                    out.writeFloat(f.dy());
                    out.writeFloat(f.dz());
                    out.writeShort(f.opus().length);
                    out.write(f.opus());
                }
            }
        }
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static DataInputStream open(Path file) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))));
        // Version 1 files only differ by not having loops
        int version;
        if (in.readInt() != MAGIC || (version = in.readInt()) < 1 || version > VERSION) {
            in.close();
            throw new IOException("Not a recording: " + file);
        }
        return in;
    }

    public static Header readHeader(Path file) throws IOException {
        try (DataInputStream in = open(file)) {
            return new Header(in.readUTF(), in.readInt());
        }
    }

    public static Recording read(UUID id, Path file) throws IOException {
        try (DataInputStream in = open(file)) {
            String author = in.readUTF();
            int lengthTicks = in.readInt();
            int soundCount = in.readInt();
            List<Sound> sounds = new ArrayList<>(soundCount);
            // A long recording repeats the same few sound ids: keep one copy of each
            java.util.Map<String, String> ids = new java.util.HashMap<>();
            for (int i = 0; i < soundCount; i++) {
                int tick = in.readInt();
                byte kind = in.readByte();
                float dx = in.readFloat(), dy = in.readFloat(), dz = in.readFloat();
                String soundId = null;
                float range = Float.NaN, volume = 0, pitch = 0;
                long seed = 0;
                int type = 0, data = 0;
                if (kind == KIND_SOUND || kind == KIND_LOOP) {
                    soundId = ids.computeIfAbsent(in.readUTF(), k -> k);
                    range = in.readFloat();
                    volume = in.readFloat();
                    pitch = in.readFloat();
                    seed = in.readLong();
                }
                if (kind == KIND_LOOP_STOP) {
                    soundId = ids.computeIfAbsent(in.readUTF(), k -> k);
                }
                if (kind != KIND_SOUND) {
                    type = in.readInt();
                    data = in.readInt();
                }
                sounds.add(new Sound(tick, kind, soundId, range, dx, dy, dz, volume, pitch, seed, type, data));
            }
            int voiceCount = in.readInt();
            List<List<VoiceFrame>> voices = new ArrayList<>(voiceCount);
            for (int v = 0; v < voiceCount; v++) {
                int frameCount = in.readInt();
                List<VoiceFrame> frames = new ArrayList<>(frameCount);
                for (int i = 0; i < frameCount; i++) {
                    int ms = in.readInt();
                    float dx = in.readFloat(), dy = in.readFloat(), dz = in.readFloat();
                    byte[] opus = new byte[in.readUnsignedShort()];
                    in.readFully(opus);
                    frames.add(new VoiceFrame(ms, dx, dy, dz, opus));
                }
                voices.add(frames);
            }
            return new Recording(id, author, lengthTicks, sounds, voices);
        }
    }
}

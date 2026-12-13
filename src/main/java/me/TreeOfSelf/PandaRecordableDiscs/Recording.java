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

// What the recorder heard: every sound with its loudness there, and all voices mixed into one track
public class Recording {
    private static final int MAGIC = 0x50524443; // PRDC
    private static final int VERSION = 3;

    public static final byte KIND_SOUND = 0;
    // A loop starting: key tells loops apart, lengthTicks is how long its file plays
    public static final byte KIND_LOOP = 1;
    // A loop or song being cut off early
    public static final byte KIND_STOP = 2;
    // A vanilla disc starting: like a loop that is never restarted
    public static final byte KIND_SONG = 3;

    // gain: loudness at the recorder, 0 to 1
    public record Sound(int tick, byte kind, String id, float gain, float pitch, long seed, int key, int lengthTicks) {
    }

    public record VoiceFrame(int ms, byte[] opus) {
    }

    public record Header(String author, int lengthTicks) {
    }

    public final UUID id;
    public final String author;
    public final int lengthTicks;
    public final List<Sound> sounds;
    public final List<VoiceFrame> voice;

    public Recording(UUID id, String author, int lengthTicks, List<Sound> sounds, List<VoiceFrame> voice) {
        this.id = id;
        this.author = author;
        this.lengthTicks = lengthTicks;
        this.sounds = sounds;
        this.voice = voice;
    }

    // Rough heap cost of one voice frame besides its Opus bytes
    public static final int FRAME_OVERHEAD = 64;

    public long estimatedBytes() {
        long bytes = sounds.size() * 80L;
        for (VoiceFrame frame : voice) {
            bytes += FRAME_OVERHEAD + frame.opus().length;
        }
        return bytes;
    }

    public int lengthMs() {
        int ms = lengthTicks * 50;
        return voice.isEmpty() ? ms : Math.max(ms, voice.getLast().ms() + 20);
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
                out.writeUTF(s.id());
                if (s.kind() != KIND_STOP) {
                    out.writeFloat(s.gain());
                    out.writeFloat(s.pitch());
                    out.writeLong(s.seed());
                }
                if (s.kind() != KIND_SOUND) {
                    out.writeInt(s.key());
                    out.writeInt(s.lengthTicks());
                }
            }
            out.writeInt(voice.size());
            for (VoiceFrame f : voice) {
                out.writeInt(f.ms());
                out.writeShort(f.opus().length);
                out.write(f.opus());
            }
        }
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static DataInputStream open(Path file) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))));
        if (in.readInt() != MAGIC || in.readInt() != VERSION) {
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
                String soundId = ids.computeIfAbsent(in.readUTF(), k -> k);
                float gain = 0, pitch = 0;
                long seed = 0;
                int key = 0, length = 0;
                if (kind != KIND_STOP) {
                    gain = in.readFloat();
                    pitch = in.readFloat();
                    seed = in.readLong();
                }
                if (kind != KIND_SOUND) {
                    key = in.readInt();
                    length = in.readInt();
                }
                sounds.add(new Sound(tick, kind, soundId, gain, pitch, seed, key, length));
            }
            int frameCount = in.readInt();
            List<VoiceFrame> voice = new ArrayList<>(frameCount);
            for (int i = 0; i < frameCount; i++) {
                int ms = in.readInt();
                byte[] opus = new byte[in.readUnsignedShort()];
                in.readFully(opus);
                voice.add(new VoiceFrame(ms, opus));
            }
            return new Recording(id, author, lengthTicks, sounds, voice);
        }
    }
}

package me.TreeOfSelf.PandaRecordableDiscs.voice;

import me.TreeOfSelf.PandaRecordableDiscs.Recording;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.List;

// Keeps Simple Voice Chat optional: nothing here touches its classes
public class VoiceBridge {
    // 20 ms of one speaker, with how loud it was at the recorder
    public record Heard(int ms, float gain, byte[] opus) {
    }

    public interface Handle {
        void stop();
    }

    public interface Backend {
        Handle play(ServerLevel level, Vec3 center, List<Recording.VoiceFrame> voice);

        List<Recording.VoiceFrame> mix(List<List<Heard>> speakers);

        double range();
    }

    static volatile Backend backend;

    public static Handle play(ServerLevel level, Vec3 center, List<Recording.VoiceFrame> voice) {
        Backend current = backend;
        return current == null ? null : current.play(level, center, voice);
    }

    // All speakers as one track
    public static List<Recording.VoiceFrame> mix(List<List<Heard>> speakers) {
        Backend current = backend;
        return current == null || speakers.isEmpty() ? List.of() : current.mix(speakers);
    }

    // How far voices carry
    public static double range() {
        Backend current = backend;
        return current == null ? 16 : current.range();
    }
}

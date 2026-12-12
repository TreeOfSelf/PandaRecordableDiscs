package me.TreeOfSelf.PandaRecordableDiscs.voice;

import me.TreeOfSelf.PandaRecordableDiscs.Recording;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Keeps Simple Voice Chat optional: nothing here touches its classes. VoicePlugin sets the backend when it loads.
 */
public class VoiceBridge {
    public interface Handle {
        void stop();
    }

    public interface Backend {
        Handle play(ServerLevel level, Vec3 center, List<List<Recording.VoiceFrame>> voices);
    }

    static volatile Backend backend;

    public static Handle play(ServerLevel level, Vec3 center, List<List<Recording.VoiceFrame>> voices) {
        Backend current = backend;
        return current == null ? null : current.play(level, center, voices);
    }
}

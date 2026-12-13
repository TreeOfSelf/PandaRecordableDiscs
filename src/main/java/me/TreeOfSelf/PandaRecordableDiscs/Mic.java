package me.TreeOfSelf.PandaRecordableDiscs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

// How loud the client plays a sound at a distance: volume up to 1, fading in a straight line to nothing at its range
public class Mic {
    // A jukebox carries this far (its songs play at volume 4)
    public static final double JUKEBOX_RANGE = 64;
    // Quieter than this is not worth recording
    public static final float SILENT = 0.005F;

    // From the client's sounds.json: how far a sound carries at volume 1, and the volume built into its files
    private record Traits(float range, float volume) {
    }

    private static final Traits DEFAULT = new Traits(16, 1);
    private static final Map<String, Traits> TRAITS = new HashMap<>();

    static {
        try (InputStream in = Mic.class.getResourceAsStream("/panda-recordable-discs-sounds.json")) {
            JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
                JsonArray values = entry.getValue().getAsJsonArray();
                TRAITS.put("minecraft:" + entry.getKey(), new Traits(values.get(0).getAsFloat(), values.get(1).getAsFloat()));
            }
        } catch (IOException | RuntimeException e) {
            PandaRecordableDiscs.LOGGER.error("Could not read the sound ranges", e);
        }
    }

    private static Traits traits(String id) {
        return TRAITS.getOrDefault(id, DEFAULT);
    }

    // Loudness (0-1) of a game sound at this distance
    public static float hear(String id, float volume, double distance) {
        Traits traits = traits(id);
        float loud = volume * traits.volume;
        return fade(Math.min(loud, 1), distance, traits.range * Math.max(loud, 1));
    }

    public static float fade(float gain, double distance, double range) {
        return distance >= range ? 0 : (float) (gain * (1 - distance / range));
    }

    // Where and how loud to play a sound so it's heard at this loudness from a jukebox this far away.
    // Most sounds only carry 16 blocks, so past that they play closer, in the direction of the jukebox
    public record Placement(double distance, float volume) {
    }

    public static Placement place(String id, float heard, double distance) {
        Traits traits = traits(id);
        double there = distance < traits.range ? heard / (1 - distance / traits.range) : 2;
        if (there <= 1) {
            return new Placement(distance, (float) there / traits.volume);
        }
        return new Placement(traits.range * (1 - heard), 1 / traits.volume);
    }

    // Bedrock fades each sound its own way over distance but follows the volume exactly, so there it plays next to the player
    public static Placement placeBedrock(String id, float heard, double distance) {
        return new Placement(Math.min(distance, 1), Math.min(heard / Math.min(traits(id).volume, 1), 1));
    }
}

package me.TreeOfSelf.PandaRecordableDiscs;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

public class DiscConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final File CONFIG_FILE = FabricLoader.getInstance().getConfigDir().resolve("PandaRecordableDiscs.json").toFile();

    public static ConfigData config = new ConfigData();

    public static class ConfigData {
        // Sounds (and voices) within this many blocks of the recording player are captured
        public double recordRange = 16;
        // A recording stops by itself after this long
        public int maxRecordingSeconds = 600;
        // Record Simple Voice Chat voices (players in a voice chat group are never recorded)
        public boolean recordVoice = true;
        // Show "X is recording nearby" on the action bar of other players in range
        public boolean notifyNearby = true;
        // Most sounds one player gets from all playing discs together in one tick: many jukeboxes next to each other
        // can't flood a client off the server
        public int maxPlaybackSoundsPerPlayerTick = 150;
        // Most discs with voices playing within 64 blocks of each other: more play without their voices
        public int maxVoicePlaybacksNearby = 4;
    }

    public static void load() {
        if (CONFIG_FILE.exists()) {
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                ConfigData loaded = GSON.fromJson(reader, ConfigData.class);
                if (loaded != null) {
                    config = loaded;
                }
            } catch (IOException e) {
                PandaRecordableDiscs.LOGGER.error("Could not read config", e);
            }
        }
        save();
    }

    public static void save() {
        try (FileWriter writer = new FileWriter(CONFIG_FILE)) {
            GSON.toJson(config, writer);
        } catch (IOException e) {
            PandaRecordableDiscs.LOGGER.error("Could not write config", e);
        }
    }
}

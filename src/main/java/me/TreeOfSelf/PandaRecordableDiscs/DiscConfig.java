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
        public double recordRange = 16;
        public int maxRecordingSeconds = 600;
        public int maxVoiceMegabytes = 64;
        public boolean recordVoice = true;
        public boolean notifyNearby = true;
        public int maxPlaybackSoundsPerPlayerTick = 150;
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

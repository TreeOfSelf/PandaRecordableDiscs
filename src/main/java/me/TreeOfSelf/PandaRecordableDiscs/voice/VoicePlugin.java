package me.TreeOfSelf.PandaRecordableDiscs.voice;

import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.VolumeCategory;
import de.maxhenkel.voicechat.api.audiochannel.LocationalAudioChannel;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import me.TreeOfSelf.PandaRecordableDiscs.Mic;
import me.TreeOfSelf.PandaRecordableDiscs.PandaRecordableDiscs;
import me.TreeOfSelf.PandaRecordableDiscs.Recorder;
import me.TreeOfSelf.PandaRecordableDiscs.Recording;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

// Simple Voice Chat entrypoint, only loaded when it is installed
public class VoicePlugin implements VoicechatPlugin {
    private static final String CATEGORY = "recorded_discs";
    private static VoicechatServerApi api;
    private static final Set<Player> PLAYING = ConcurrentHashMap.newKeySet();
    private static ScheduledExecutorService scheduler;

    @Override
    public String getPluginId() {
        return PandaRecordableDiscs.MOD_ID;
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, this::onServerStarted);
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophone);
    }

    private void onServerStarted(VoicechatServerStartedEvent event) {
        api = event.getVoicechat();
        VolumeCategory category = api.volumeCategoryBuilder()
            .setId(CATEGORY)
            .setName("Recorded Discs")
            .setDescription("Voices played back from recorded music discs")
            .build();
        api.registerVolumeCategory(category);
        if (scheduler == null) {
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "PandaRecordableDiscs voice");
                t.setDaemon(true);
                return t;
            });
            scheduler.scheduleAtFixedRate(VoicePlugin::tickAll, 5, 5, TimeUnit.MILLISECONDS);
        }
        VoiceBridge.backend = new Backend();
    }

    private void onMicrophone(MicrophonePacketEvent event) {
        VoicechatConnection sender = event.getSenderConnection();
        // Voice chat groups are private conversations: never record them
        if (sender == null || sender.isInGroup() || !(sender.getPlayer().getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        byte[] opus = event.getPacket().getOpusEncodedData();
        if (opus == null || opus.length == 0) {
            return;
        }
        Recorder.captureVoice(player.getUUID(), player.level(), player.getEyePosition(), voiceDistance(event.getPacket().isWhispering()),
            opus.clone());
    }

    private static void tickAll() {
        if (PLAYING.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        for (Player player : PLAYING) {
            try {
                if (!player.tick(now)) {
                    PLAYING.remove(player);
                }
            } catch (RuntimeException e) {
                PandaRecordableDiscs.LOGGER.error("Voice playback failed", e);
                PLAYING.remove(player);
            }
        }
    }

    // Voice chat's own volume falls off over this distance
    private static double voiceDistance(boolean whispering) {
        return whispering ? api.getServerConfig().getDouble("whisper_distance", 24) : api.getVoiceChatDistance();
    }

    private static class Backend implements VoiceBridge.Backend {
        @Override
        public VoiceBridge.Handle play(ServerLevel level, Vec3 center, List<Recording.VoiceFrame> voice) {
            Player player = new Player(level, center, voice);
            PLAYING.add(player);
            return () -> PLAYING.remove(player);
        }

        @Override
        public List<Recording.VoiceFrame> mix(List<List<VoiceBridge.Heard>> speakers) {
            return VoiceMixer.mix(api, speakers);
        }

        @Override
        public double range() {
            return voiceDistance(false);
        }
    }

    private static class Player {
        private final UUID id = UUID.randomUUID();
        private final long start = System.nanoTime();
        private final ServerLevel level;
        private final Vec3 center;
        private final List<Recording.VoiceFrame> voice;
        private final LocationalAudioChannel channel;
        private int next;

        Player(ServerLevel level, Vec3 center, List<Recording.VoiceFrame> voice) {
            this.level = level;
            this.center = center;
            this.voice = voice;
            this.channel = api.createLocationalAudioChannel(id, api.fromServerLevel(level), api.createPosition(center.x, center.y, center.z));
            channel.setCategory(CATEGORY);
            // Fades like the disc's other sounds
            channel.setDistance((float) Mic.JUKEBOX_RANGE);
        }

        boolean tick(long now) {
            int elapsed = (int) ((now - start) / 1_000_000L);
            while (next < voice.size() && voice.get(next).ms() <= elapsed) {
                if (next > 0 && voice.get(next).ms() - voice.get(next - 1).ms() > VoiceMixer.GAP_MS) {
                    // Nobody talked in between: end that stretch like a live speaker would
                    channel.flush();
                }
                byte[] opus = voice.get(next++).opus();
                channel.send(opus);
                Recorder.captureVoice(id, level, center, Mic.JUKEBOX_RANGE, opus);
            }
            if (next < voice.size()) {
                return true;
            }
            channel.flush();
            return false;
        }
    }
}

package me.TreeOfSelf.PandaRecordableDiscs.voice;

import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.VolumeCategory;
import de.maxhenkel.voicechat.api.audiochannel.LocationalAudioChannel;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import me.TreeOfSelf.PandaRecordableDiscs.PandaRecordableDiscs;
import me.TreeOfSelf.PandaRecordableDiscs.Recorder;
import me.TreeOfSelf.PandaRecordableDiscs.Recording;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Simple Voice Chat entrypoint, only loaded when it is installed. Records microphone packets near a recording player
 * and replays them from the jukebox, one locational channel per recorded speaker. Players without the voice chat
 * mod just hear the game sounds.
 */
public class VoicePlugin implements VoicechatPlugin {
    private static final String CATEGORY = "recorded_discs";
    private static final int GAP_MS = 200;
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
        VoiceBridge.backend = VoicePlugin::play;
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
        Recorder.captureVoice(player, opus);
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

    private static VoiceBridge.Handle play(ServerLevel level, Vec3 center, List<List<Recording.VoiceFrame>> voices) {
        if (api == null) {
            return null;
        }
        Player player = new Player(level, center, voices);
        PLAYING.add(player);
        return () -> PLAYING.remove(player);
    }

    private static class Player {
        private final long start = System.nanoTime();
        private final Vec3 center;
        private final List<List<Recording.VoiceFrame>> voices;
        private final List<LocationalAudioChannel> channels = new ArrayList<>();
        private final int[] next;

        Player(ServerLevel level, Vec3 center, List<List<Recording.VoiceFrame>> voices) {
            this.center = center;
            this.voices = voices;
            this.next = new int[voices.size()];
            for (int i = 0; i < voices.size(); i++) {
                LocationalAudioChannel channel = api.createLocationalAudioChannel(UUID.randomUUID(), api.fromServerLevel(level),
                    api.createPosition(center.x, center.y, center.z));
                channel.setCategory(CATEGORY);
                channel.setDistance((float) api.getVoiceChatDistance());
                channels.add(channel);
            }
        }

        boolean tick(long now) {
            int elapsed = (int) ((now - start) / 1_000_000L);
            boolean more = false;
            for (int i = 0; i < voices.size(); i++) {
                List<Recording.VoiceFrame> frames = voices.get(i);
                LocationalAudioChannel channel = channels.get(i);
                while (next[i] < frames.size() && frames.get(next[i]).ms() <= elapsed) {
                    if (next[i] > 0 && frames.get(next[i]).ms() - frames.get(next[i] - 1).ms() > GAP_MS) {
                        // The speaker stopped talking in between: end that stretch like a live speaker would
                        channel.flush();
                    }
                    Recording.VoiceFrame frame = frames.get(next[i]++);
                    channel.updateLocation(api.createPosition(center.x + frame.dx(), center.y + frame.dy(), center.z + frame.dz()));
                    channel.send(frame.opus());
                }
                if (next[i] < frames.size()) {
                    more = true;
                } else if (next[i] == frames.size()) {
                    channel.flush();
                    next[i]++;
                }
            }
            return more;
        }
    }
}

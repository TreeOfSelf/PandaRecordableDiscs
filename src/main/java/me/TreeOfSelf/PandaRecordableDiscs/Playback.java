package me.TreeOfSelf.PandaRecordableDiscs;

import me.TreeOfSelf.PandaRecordableDiscs.voice.VoiceBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Jukeboxes playing a recorded disc. Sounds are sent on the server tick they were recorded on, relative to the
 * jukebox, in the Jukebox/Note Blocks volume category. Voices go through Simple Voice Chat when it is installed.
 */
public class Playback {
    private record Key(ResourceKey<Level> dimension, BlockPos pos) {
    }

    private static final Map<Key, Playback> PLAYING = new HashMap<>();
    // Players this close to a jukebox get the stop packets for its loops (loop sounds carry under 20 blocks, from
    // up to recordRange blocks away)
    private static final double STOP_RANGE = 64;

    // A looping sound this playback started that has not ended yet. Playback restarts it itself whenever its sound file
    // ends; a recorded restart only brings its newest volume and pitch
    private static class Loop {
        Recording.Sound sound;
        int endTick;
        // The recording restarted it since playback last did: without that, the loop ends with its sound file
        boolean renewed;

        Loop(Recording.Sound sound, int endTick) {
            this.sound = sound;
            this.endTick = endTick;
        }
    }

    private final Map<Integer, Loop> loops = new HashMap<>();

    private final ServerLevel level;
    private final BlockPos pos;
    private final Vec3 center;
    private final UUID id;
    // Read off the server thread: playback starts on the tick it's ready
    private final java.util.concurrent.CompletableFuture<Recording> loading;
    private Recording recording;
    private int startTick;
    private int next;
    private VoiceBridge.Handle voice;

    private Playback(ServerLevel level, BlockPos pos, UUID id) {
        this.level = level;
        this.pos = pos.immutable();
        this.center = Vec3.atCenterOf(pos);
        this.id = id;
        this.loading = RecordingStore.load(id);
    }

    private void begin(Recording recording, int tick) {
        this.recording = recording;
        this.startTick = tick;
        if (!recording.voices.isEmpty() && voicedNearby() < DiscConfig.config.maxVoicePlaybacksNearby) {
            voice = VoiceBridge.play(level, center, recording.voices);
        }
    }

    private int voicedNearby() {
        int count = 0;
        for (Playback other : PLAYING.values()) {
            if (other != this && other.voice != null && other.level == level && other.center.distanceToSqr(center) < 64 * 64) {
                count++;
            }
        }
        return count;
    }

    // Disc sounds each player got this tick, against maxPlaybackSoundsPerPlayerTick
    private static final Map<UUID, Integer> SENT = new HashMap<>();
    private static int sentTick;

    private static boolean budget(ServerPlayer player, int tick) {
        if (tick != sentTick) {
            SENT.clear();
            sentTick = tick;
        }
        int sent = SENT.merge(player.getUUID(), 1, Integer::sum);
        return sent <= DiscConfig.config.maxPlaybackSoundsPerPlayerTick;
    }

    private static void send(ServerLevel level, double x, double y, double z, double range, net.minecraft.network.protocol.Packet<?> packet) {
        int tick = level.getServer().getTickCount();
        for (ServerPlayer player : level.players()) {
            double ddx = x - player.getX(), ddy = y - player.getY(), ddz = z - player.getZ();
            if (ddx * ddx + ddy * ddy + ddz * ddz < range * range && budget(player, tick)) {
                player.connection.send(packet);
            }
        }
    }

    /**
     * Called whenever a jukebox's item changes.
     */
    public static void onJukeboxItem(JukeboxBlockEntity jukebox) {
        if (!(jukebox.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Key key = new Key(level.dimension(), jukebox.getBlockPos());
        Playback old = PLAYING.remove(key);
        if (old != null) {
            old.stop();
        }
        ItemStack stack = jukebox.getTheItem();
        DiscItem.settle(stack);
        if (DiscItem.state(stack) != DiscItem.State.RECORDED) {
            return;
        }
        UUID id = DiscItem.id(stack);
        if (id == null || RecordingStore.header(id) == null) {
            return;
        }
        PLAYING.put(key, new Playback(level, jukebox.getBlockPos(), id));
        Component name = stack.getHoverName();
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(Vec3.atCenterOf(jukebox.getBlockPos())) < 64 * 64) {
                player.sendOverlayMessage(Component.translatable("record.nowPlaying", name));
            }
        }
    }

    private void stop() {
        if (voice != null) {
            voice.stop();
        }
        // Forget this jukebox's loops first, so cutting them doesn't start them again
        int tick = level.getServer().getTickCount();
        java.util.Set<String> running = new java.util.HashSet<>();
        for (Loop loop : loops.values()) {
            if (tick < loop.endTick) {
                running.add(loop.sound.id());
            }
        }
        loops.clear();
        running.forEach(id -> cut(id, tick));
    }

    private record Cut(ServerLevel level, String soundId) {
    }

    // Cuts asked for this tick, with the jukeboxes asking: done together at the end of the tick, one stop and one
    // restart per sound however many loops of it ended
    private static final Map<Cut, java.util.List<Vec3>> CUTS = new HashMap<>();

    private void cut(String soundId, int tick) {
        CUTS.computeIfAbsent(new Cut(level, soundId), k -> new ArrayList<>()).add(center);
    }

    /**
     * Stops every disc-played copy of a sound for players near the jukeboxes that cut it (the stop packet can only
     * pick a sound and a category, and discs play in the Jukebox/Note Blocks category), then starts again the loops
     * of that sound that should still be playing at any jukebox nearby.
     */
    private static void processCuts(int tick) {
        if (CUTS.isEmpty()) {
            return;
        }
        for (Map.Entry<Cut, java.util.List<Vec3>> entry : CUTS.entrySet()) {
            ServerLevel level = entry.getKey().level();
            String soundId = entry.getKey().soundId();
            Identifier id = Identifier.tryParse(soundId);
            if (id == null) {
                continue;
            }
            java.util.List<Vec3> centers = entry.getValue();
            ClientboundStopSoundPacket packet = new ClientboundStopSoundPacket(id, SoundSource.RECORDS);
            for (ServerPlayer player : level.players()) {
                if (near(centers, player.position(), STOP_RANGE) && budget(player, tick)) {
                    player.connection.send(packet);
                }
            }
            for (Playback other : PLAYING.values()) {
                if (other.level != level || !near(centers, other.center, 2 * STOP_RANGE)) {
                    continue;
                }
                for (Loop loop : other.loops.values()) {
                    if (loop.sound.id().equals(soundId) && tick < loop.endTick) {
                        other.sendSound(loop.sound);
                        loop.endTick = tick + loop.sound.levelEventData();
                    }
                }
            }
        }
        CUTS.clear();
    }

    private static boolean near(java.util.List<Vec3> centers, Vec3 pos, double range) {
        for (Vec3 center : centers) {
            if (center.distanceToSqr(pos) < range * range) {
                return true;
            }
        }
        return false;
    }

    private boolean stillInJukebox() {
        if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof JukeboxBlockEntity jukebox)) {
            return false;
        }
        ItemStack stack = jukebox.getTheItem();
        return DiscItem.state(stack) == DiscItem.State.RECORDED && id.equals(DiscItem.id(stack));
    }

    /**
     * @return false once the playback is over
     */
    private boolean tick(int tick) {
        if (!stillInJukebox()) {
            stop();
            return false;
        }
        if (recording == null) {
            if (!loading.isDone()) {
                return true;
            }
            Recording loaded = loading.getNow(null);
            if (loaded == null) {
                return false;
            }
            begin(loaded, tick);
        }
        int elapsed = tick - startTick;
        while (next < recording.sounds.size() && recording.sounds.get(next).tick() <= elapsed) {
            play(recording.sounds.get(next++), tick);
        }
        for (java.util.Iterator<Loop> it = loops.values().iterator(); it.hasNext(); ) {
            Loop loop = it.next();
            if (tick >= loop.endTick) {
                if (loop.renewed) {
                    loop.renewed = false;
                    sendSound(loop.sound);
                    loop.endTick = tick + loop.sound.levelEventData();
                } else {
                    it.remove();
                }
            }
        }
        if (next < recording.sounds.size() || elapsed * 50 < recording.lengthMs()) {
            return true;
        }
        // The end of the disc cuts off loops still playing, like the end of the recording did
        stop();
        return false;
    }

    private void play(Recording.Sound sound, int tick) {
        double x = center.x + sound.dx(), y = center.y + sound.dy(), z = center.z + sound.dz();
        switch (sound.kind()) {
            // Like level.levelEvent: everyone within 64 blocks
            case Recording.KIND_LEVEL_EVENT -> send(level, x, y, z, 64,
                new ClientboundLevelEventPacket(sound.levelEvent(), BlockPos.containing(x, y, z), sound.levelEventData(), false));
            case Recording.KIND_LOOP -> {
                Loop loop = loops.get(sound.levelEvent());
                if (loop != null && tick < loop.endTick && loop.sound.id().equals(sound.id())) {
                    loop.sound = sound;
                    loop.renewed = true;
                } else {
                    loops.put(sound.levelEvent(), new Loop(sound, tick + sound.levelEventData()));
                    // A cut of this sound at the end of the tick starts it anyway
                    if (!CUTS.containsKey(new Cut(level, sound.id()))) {
                        sendSound(sound);
                    }
                }
            }
            case Recording.KIND_LOOP_STOP -> {
                Loop loop = loops.remove(sound.levelEvent());
                if (loop != null && tick < loop.endTick) {
                    cut(loop.sound.id(), tick);
                }
            }
            default -> sendSound(sound);
        }
    }

    private void sendSound(Recording.Sound sound) {
        double x = center.x + sound.dx(), y = center.y + sound.dy(), z = center.z + sound.dz();
        Identifier id = Identifier.tryParse(sound.id());
        if (id == null) {
            return;
        }
        Holder<SoundEvent> holder = BuiltInRegistries.SOUND_EVENT.get(id).<Holder<SoundEvent>>map(h -> h)
            .orElseGet(() -> Holder.direct(Float.isNaN(sound.fixedRange()) ? SoundEvent.createVariableRangeEvent(id)
                : SoundEvent.createFixedRangeEvent(id, sound.fixedRange())));
        // Like level.playSeededSound, sent only to players with budget left this tick
        send(level, x, y, z, holder.value().getRange(sound.volume()),
            new ClientboundSoundPacket(holder, SoundSource.RECORDS, x, y, z, sound.volume(), sound.pitch(), sound.seed()));
    }

    public static void tick(MinecraftServer server) {
        int tick = server.getTickCount();
        for (Map.Entry<Key, Playback> entry : new ArrayList<>(PLAYING.entrySet())) {
            if (!entry.getValue().tick(tick)) {
                PLAYING.remove(entry.getKey(), entry.getValue());
            }
        }
        processCuts(tick);
    }

    public static void stopAll() {
        PLAYING.values().forEach(Playback::stop);
        PLAYING.clear();
        CUTS.clear();
    }
}

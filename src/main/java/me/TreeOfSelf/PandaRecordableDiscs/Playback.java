package me.TreeOfSelf.PandaRecordableDiscs;

import me.TreeOfSelf.PandaRecordableDiscs.voice.VoiceBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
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

public class Playback {
    private record Key(ResourceKey<Level> dimension, BlockPos pos) {
    }

    private static final Map<Key, Playback> PLAYING = new HashMap<>();
    private static final double STOP_RANGE = Mic.JUKEBOX_RANGE;

    // A loop this playback started; playback restarts it itself whenever its sound file ends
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
        if (!recording.voice.isEmpty() && voicedNearby() < DiscConfig.config.maxVoicePlaybacksNearby) {
            voice = VoiceBridge.play(level, center, recording.voice);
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
        Recorder.captureDiscEnd(this);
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

    // Cuts asked for this tick: one stop and one restart per sound at the end of the tick
    private static final Map<Cut, java.util.List<Vec3>> CUTS = new HashMap<>();

    private void cut(String soundId, int tick) {
        CUTS.computeIfAbsent(new Cut(level, soundId), k -> new ArrayList<>()).add(center);
    }

    // The stop packet only picks a sound and category, so other discs' loops of that sound start again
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
                    // A song could only start over from its beginning, so it stays cut
                    if (loop.sound.kind() == Recording.KIND_LOOP && loop.sound.id().equals(soundId) && tick < loop.endTick) {
                        other.sendSound(loop.sound);
                        loop.endTick = tick + loop.sound.lengthTicks();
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
                    loop.endTick = tick + loop.sound.lengthTicks();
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
        Recorder.captureDisc(this, level, center, sound);
        switch (sound.kind()) {
            case Recording.KIND_LOOP, Recording.KIND_SONG -> {
                Loop loop = loops.get(sound.key());
                if (sound.kind() == Recording.KIND_LOOP && loop != null && tick < loop.endTick && loop.sound.id().equals(sound.id())) {
                    loop.sound = sound;
                    loop.renewed = true;
                } else {
                    loops.put(sound.key(), new Loop(sound, tick + sound.lengthTicks()));
                    // A cut of this loop at the end of the tick starts it anyway
                    if (sound.kind() == Recording.KIND_SONG || !CUTS.containsKey(new Cut(level, sound.id()))) {
                        sendSound(sound);
                    }
                }
            }
            case Recording.KIND_STOP -> {
                Loop loop = loops.remove(sound.key());
                if (loop != null && tick < loop.endTick) {
                    cut(loop.sound.id(), tick);
                }
            }
            default -> sendSound(sound);
        }
    }

    // Floodgate gives Bedrock players ids like this
    private static boolean isBedrock(ServerPlayer player) {
        return player.getUUID().getMostSignificantBits() == 0;
    }

    // Everything comes out of the jukebox, as loud as it was recorded and fading over a jukebox's range
    private void sendSound(Recording.Sound sound) {
        Identifier id = Identifier.tryParse(sound.id());
        if (id == null) {
            return;
        }
        Holder<SoundEvent> holder = BuiltInRegistries.SOUND_EVENT.get(id).<Holder<SoundEvent>>map(h -> h)
            .orElseGet(() -> Holder.direct(SoundEvent.createVariableRangeEvent(id)));
        int tick = level.getServer().getTickCount();
        for (ServerPlayer player : level.players()) {
            Vec3 ears = player.getEyePosition();
            double distance = ears.distanceTo(center);
            float heard = Mic.fade(sound.gain(), distance, Mic.JUKEBOX_RANGE);
            if (heard < Mic.SILENT || !budget(player, tick)) {
                continue;
            }
            Vec3 at = center;
            float volume;
            if (sound.kind() == Recording.KIND_SONG) {
                // Plays for minutes while players walk around, so it has to stay at the jukebox: a song recorded close by
                // carries like the real disc, a quieter one only 16 blocks
                volume = sound.gain() >= 0.75F ? 4 : sound.gain();
            } else {
                Mic.Placement placement = isBedrock(player) ? Mic.placeBedrock(sound.id(), heard, distance)
                    : Mic.place(sound.id(), heard, distance);
                volume = placement.volume();
                if (placement.distance() < distance) {
                    at = ears.add(center.subtract(ears).scale(placement.distance() / distance));
                }
            }
            player.connection.send(new ClientboundSoundPacket(holder, SoundSource.RECORDS, at.x, at.y, at.z, volume,
                Math.clamp(sound.pitch(), 0.5F, 2.0F), sound.seed()));
        }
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

package me.TreeOfSelf.PandaRecordableDiscs;

import me.TreeOfSelf.PandaRecordableDiscs.voice.VoiceBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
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

    private final ServerLevel level;
    private final BlockPos pos;
    private final Vec3 center;
    private final Recording recording;
    private final int startTick;
    private int next;
    private final VoiceBridge.Handle voice;

    private Playback(ServerLevel level, BlockPos pos, Recording recording) {
        this.level = level;
        this.pos = pos.immutable();
        this.center = Vec3.atCenterOf(pos);
        this.recording = recording;
        this.startTick = level.getServer().getTickCount();
        this.voice = recording.voices.isEmpty() ? null : VoiceBridge.play(level, center, recording.voices);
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
        Recording recording = id == null ? null : RecordingStore.get(id);
        if (recording == null) {
            return;
        }
        PLAYING.put(key, new Playback(level, jukebox.getBlockPos(), recording));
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
    }

    private boolean stillInJukebox() {
        if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof JukeboxBlockEntity jukebox)) {
            return false;
        }
        ItemStack stack = jukebox.getTheItem();
        return DiscItem.state(stack) == DiscItem.State.RECORDED && recording.id.equals(DiscItem.id(stack));
    }

    /**
     * @return false once the playback is over
     */
    private boolean tick(int tick) {
        if (!stillInJukebox()) {
            stop();
            return false;
        }
        int elapsed = tick - startTick;
        while (next < recording.sounds.size() && recording.sounds.get(next).tick() <= elapsed) {
            play(recording.sounds.get(next++));
        }
        return next < recording.sounds.size() || elapsed * 50 < recording.lengthMs();
    }

    private void play(Recording.Sound sound) {
        double x = center.x + sound.dx(), y = center.y + sound.dy(), z = center.z + sound.dz();
        if (sound.kind() == Recording.KIND_LEVEL_EVENT) {
            level.levelEvent(null, sound.levelEvent(), BlockPos.containing(x, y, z), sound.levelEventData());
            return;
        }
        Identifier id = Identifier.tryParse(sound.id());
        if (id == null) {
            return;
        }
        Holder<SoundEvent> holder = BuiltInRegistries.SOUND_EVENT.get(id).<Holder<SoundEvent>>map(h -> h)
            .orElseGet(() -> Holder.direct(Float.isNaN(sound.fixedRange()) ? SoundEvent.createVariableRangeEvent(id)
                : SoundEvent.createFixedRangeEvent(id, sound.fixedRange())));
        level.playSeededSound(null, x, y, z, holder, SoundSource.RECORDS, sound.volume(), sound.pitch(), sound.seed());
    }

    public static void tick(MinecraftServer server) {
        if (PLAYING.isEmpty()) {
            return;
        }
        int tick = server.getTickCount();
        for (Map.Entry<Key, Playback> entry : new ArrayList<>(PLAYING.entrySet())) {
            if (!entry.getValue().tick(tick)) {
                PLAYING.remove(entry.getKey(), entry.getValue());
            }
        }
    }

    public static void stopAll() {
        PLAYING.values().forEach(Playback::stop);
        PLAYING.clear();
    }
}

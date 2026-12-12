package me.TreeOfSelf.PandaRecordableDiscs;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.NewMinecartBehavior;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Looping sounds the client attaches to an entity (bees buzzing, minecarts rolling, the guardian beam), with the
 * volume and pitch formulas of the client's sound instances. The server can only send one-shot sounds, so a loop is
 * recorded as starts (each lasting one play of its sound file) and stops. On playback a stop cuts the sound off.
 * The guardian beam also restarts when its volume changes a lot, since a playing sound keeps its starting volume.
 */
public class LoopSounds {
    // Shortest variant of each loop's sound file, in seconds: restarting after the shortest never leaves a gap
    private static final float MINECART_SECONDS = 1.935F;
    private static final float BEE_SECONDS = 4.208F;
    private static final float BEE_ANGRY_SECONDS = 3.846F;
    private static final float GUARDIAN_SECONDS = 2.004F;
    // A loop restarts when its volume has changed by this factor, but not more often than every MIN_RESTART_TICKS
    private static final float VOLUME_STEP = 1.5F;
    private static final int MIN_RESTART_TICKS = 10;
    // A loop is only cut after being silent this long: bees hover and minecarts slow for a moment all the time, and a
    // cut stops every disc copy of that sound nearby
    private static final int QUIET_TICKS = 10;

    private static class State {
        ServerLevel level;
        int key;
        SoundEvent playing;
        float playingVolume;
        int startTick;
        int endTick;
        int lastSeen;
        int quietTicks;
        // Minecart: the client's pitch ramp. Guardian: ticks into the current attack and its target
        float ramp;
        int attackTicks;
        int attackTarget = -1;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static boolean restartAll;

    public static void restartAll() {
        restartAll = true;
    }

    public static void tick(MinecraftServer server, Iterable<Recorder.Session> sessions) {
        int tick = server.getTickCount();
        double range = DiscConfig.config.recordRange;
        for (Recorder.Session session : sessions) {
            ServerPlayer player = session.player();
            if (!(player.level() instanceof ServerLevel level)) {
                continue;
            }
            for (Entity entity : level.getEntities((Entity) null, new AABB(player.blockPosition()).inflate(range),
                e -> e instanceof Bee || e instanceof AbstractMinecart || e instanceof Guardian)) {
                State state = STATES.computeIfAbsent(entity.getUUID(), k -> new State());
                if (state.lastSeen != tick) {
                    state.lastSeen = tick;
                    state.level = level;
                    state.key = entity.getId();
                    update(level, entity, state, tick);
                }
            }
        }
        restartAll = false;
        // Out of every recorder's range, gone or dead: its loop ends here
        for (Iterator<State> it = STATES.values().iterator(); it.hasNext(); ) {
            State state = it.next();
            if (state.lastSeen != tick) {
                stop(state, tick);
                it.remove();
            }
        }
    }

    private static void stop(State state, int tick) {
        if (state.playing != null && tick < state.endTick) {
            Recorder.captureLoopStop(state.level, state.playing, state.key);
        }
        state.playing = null;
    }

    private static void update(ServerLevel level, Entity entity, State state, int tick) {
        SoundEvent sound = null;
        float volume = 0, pitch = 0, seconds = 0;
        if (entity instanceof Bee bee) {
            float speed = (float) bee.getDeltaMovement().horizontalDistance();
            float min = bee.isBaby() ? 1.1F : 0.7F, max = bee.isBaby() ? 1.5F : 1.1F;
            if (speed >= 0.01F) {
                sound = bee.isAngry() ? SoundEvents.BEE_LOOP_AGGRESSIVE : SoundEvents.BEE_LOOP;
                seconds = bee.isAngry() ? BEE_ANGRY_SECONDS : BEE_SECONDS;
                pitch = Mth.lerp(Mth.clamp(speed, min, max), min, max);
                volume = Mth.lerp(Mth.clamp(speed, 0.0F, 0.5F), 0.0F, 1.2F);
            }
        } else if (entity instanceof AbstractMinecart minecart) {
            float speed = (float) minecart.getDeltaMovement().horizontalDistance();
            boolean offRail = !minecart.isOnRails() && minecart.getBehavior() instanceof NewMinecartBehavior;
            if (speed >= 0.01F && level.tickRateManager().runsNormally() && !offRail) {
                state.ramp = Mth.clamp(state.ramp + 0.0025F, 0.0F, 1.0F);
                sound = SoundEvents.MINECART_RIDING;
                seconds = MINECART_SECONDS;
                pitch = state.ramp;
                volume = Mth.lerp(Mth.clamp(speed, 0.0F, 0.5F), 0.0F, 0.7F);
            } else {
                state.ramp = 0;
            }
        } else if (entity instanceof Guardian guardian) {
            LivingEntity target = guardian.getActiveAttackTarget();
            int targetId = guardian.hasActiveAttackTarget() && target != null ? target.getId() : -1;
            if (targetId != state.attackTarget) {
                // The client restarts its beam timer whenever the target changes
                state.attackTarget = targetId;
                state.attackTicks = 0;
            }
            if (targetId != -1) {
                if (state.attackTicks < guardian.getAttackDuration()) {
                    state.attackTicks++;
                }
                float scale = (float) state.attackTicks / guardian.getAttackDuration();
                sound = SoundEvents.GUARDIAN_ATTACK;
                seconds = GUARDIAN_SECONDS;
                volume = scale * scale;
                pitch = 0.7F + 0.5F * scale;
            }
        }
        if (entity.isSilent() || sound == null || volume < 0.01F) {
            if (++state.quietTicks >= QUIET_TICKS) {
                stop(state, tick);
            }
            return;
        }
        state.quietTicks = 0;
        // Only the guardian beam restarts to follow its volume (it swells as it charges): bees and minecarts pick up
        // their new volume when the loop restarts by itself
        boolean volumeChanged = entity instanceof Guardian && (volume > state.playingVolume * VOLUME_STEP || volume < state.playingVolume / VOLUME_STEP)
            && tick - state.startTick >= MIN_RESTART_TICKS;
        if (sound != state.playing || tick >= state.endTick || volumeChanged || restartAll) {
            stop(state, tick);
            // The client clamps pitch to 0.5-2, and a lower pitch plays the file slower
            int length = Math.max(1, (int) Math.floor(seconds * 20 / Mth.clamp(pitch, 0.5F, 2.0F)));
            state.playing = sound;
            state.playingVolume = volume;
            state.startTick = tick;
            state.endTick = tick + length;
            Recorder.captureLoop(level, entity.getX(), entity.getY(), entity.getZ(), sound, volume, pitch, state.key, length);
        }
    }
}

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
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Looping sounds the client attaches to an entity (bees buzzing, minecarts rolling, the guardian beam). The server
 * can only send one-shot sounds, so the loop is restarted every time its sound file would end, with the volume and
 * pitch the client would use at that moment (same formulas as the client's sound instances).
 */
public class LoopSounds {
    // Shortest variant of each loop's sound file, in seconds: restarting after the shortest never leaves a gap
    private static final float MINECART_SECONDS = 1.935F;
    private static final float BEE_SECONDS = 4.208F;
    private static final float BEE_ANGRY_SECONDS = 3.846F;
    private static final float GUARDIAN_SECONDS = 2.004F;
    // Entities not seen for this long are forgotten
    private static final int FORGET_TICKS = 100;

    private static class State {
        SoundEvent playing;
        int nextTick;
        int lastSeen;
        // Minecart: the client's pitch ramp. Guardian: ticks into the current attack and its target
        float ramp;
        int attackTicks;
        int attackTarget = -1;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();

    public static void tick(MinecraftServer server, Iterable<Recorder.Session> sessions) {
        int tick = server.getTickCount();
        Set<UUID> done = new HashSet<>();
        double range = DiscConfig.config.recordRange;
        for (Recorder.Session session : sessions) {
            ServerPlayer player = session.player();
            if (!(player.level() instanceof ServerLevel level)) {
                continue;
            }
            for (Entity entity : level.getEntities((Entity) null, new AABB(player.blockPosition()).inflate(range),
                e -> e instanceof Bee || e instanceof AbstractMinecart || e instanceof Guardian)) {
                if (done.add(entity.getUUID())) {
                    State state = STATES.computeIfAbsent(entity.getUUID(), k -> new State());
                    state.lastSeen = tick;
                    update(level, entity, state, tick);
                }
            }
        }
        for (Iterator<State> it = STATES.values().iterator(); it.hasNext(); ) {
            if (tick - it.next().lastSeen > FORGET_TICKS) {
                it.remove();
            }
        }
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
                // Use the beam's charge halfway through this stretch of sound, since each restart keeps one volume
                float half = GUARDIAN_SECONDS * 10 / 0.95F;
                float scale = Math.min(1.0F, (state.attackTicks + half) / guardian.getAttackDuration());
                sound = SoundEvents.GUARDIAN_ATTACK;
                seconds = GUARDIAN_SECONDS;
                volume = scale * scale;
                pitch = 0.7F + 0.5F * scale;
            }
        }
        boolean audible = !entity.isSilent() && sound != null && volume >= 0.01F;
        // The client's loop keeps running while it is quiet: only restart once it would have ended (or the sound
        // changed, like a bee getting angry), and while quiet keep checking every tick
        if (!audible) {
            return;
        }
        if (sound != state.playing || tick >= state.nextTick) {
            state.playing = sound;
            // The client clamps pitch to 0.5-2, and a lower pitch plays the file slower
            float clamped = Mth.clamp(pitch, 0.5F, 2.0F);
            state.nextTick = tick + Math.max(1, (int) Math.floor(seconds * 20 / clamped));
            Recorder.captureLocalSound(level, entity.getX(), entity.getY(), entity.getZ(), sound, volume, pitch,
                DiscConfig.config.recordRange, 0);
        }
    }
}

package me.TreeOfSelf.PandaRecordableDiscs.mixin;

import me.TreeOfSelf.PandaRecordableDiscs.ClientSounds;
import me.TreeOfSelf.PandaRecordableDiscs.LevelEventSounds;
import me.TreeOfSelf.PandaRecordableDiscs.Recorder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.core.particles.ExplosionParticleInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Every sound the server sends goes through one of these
@Mixin(ServerLevel.class)
public class ServerLevelMixin {
    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V", at = @At("HEAD"))
    private void pandaRecordableDiscs$sound(Entity except, double x, double y, double z, Holder<SoundEvent> sound, SoundSource source,
                                            float volume, float pitch, long seed, CallbackInfo ci) {
        Recorder.captureSound((ServerLevel) (Object) this, x, y, z, sound, volume, pitch, seed);
    }

    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V", at = @At("HEAD"))
    private void pandaRecordableDiscs$entitySound(Entity except, Entity sourceEntity, Holder<SoundEvent> sound, SoundSource source,
                                                  float volume, float pitch, long seed, CallbackInfo ci) {
        Recorder.captureSound((ServerLevel) (Object) this, sourceEntity.getX(), sourceEntity.getY(), sourceEntity.getZ(), sound, volume, pitch, seed);
    }

    @Inject(method = "levelEvent", at = @At("HEAD"))
    private void pandaRecordableDiscs$levelEvent(Entity source, int type, BlockPos pos, int data, CallbackInfo ci) {
        Recorder.captureLevelEvent((ServerLevel) (Object) this, type, pos, data);
    }

    @Inject(method = "globalLevelEvent", at = @At("HEAD"))
    private void pandaRecordableDiscs$globalLevelEvent(int type, BlockPos pos, int data, CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (level.getGameRules().get(GameRules.GLOBAL_SOUND_EVENTS)) {
            LevelEventSounds.captureGlobal(level, type);
        }
    }

    @Inject(method = "broadcastEntityEvent", at = @At("HEAD"))
    private void pandaRecordableDiscs$entityEvent(Entity entity, byte event, CallbackInfo ci) {
        ClientSounds.entityEvent((ServerLevel) (Object) this, entity, event);
    }

    // The explosion sound rides in the explode packet; the client plays it at volume 4 with a random lower pitch
    @Inject(method = "explode", at = @At("HEAD"))
    private void pandaRecordableDiscs$explode(Entity source, DamageSource damageSource, ExplosionDamageCalculator damageCalculator,
                                              double x, double y, double z, float r, boolean fire, Level.ExplosionInteraction interactionType,
                                              ParticleOptions smallExplosionParticles, ParticleOptions largeExplosionParticles,
                                              WeightedList<ExplosionParticleInfo> blockParticles, Holder<SoundEvent> explosionSound, CallbackInfo ci) {
        if (source != null && source.isSilent()) {
            return;
        }
        ServerLevel level = (ServerLevel) (Object) this;
        float pitch = (1.0F + (level.getRandom().nextFloat() - level.getRandom().nextFloat()) * 0.2F) * 0.7F;
        Recorder.captureSound(level, x, y, z, explosionSound, 4.0F, pitch, level.getRandom().nextLong());
    }
}

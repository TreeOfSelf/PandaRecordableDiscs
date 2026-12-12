package me.TreeOfSelf.PandaRecordableDiscs.mixin;

import me.TreeOfSelf.PandaRecordableDiscs.ClientSounds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * playLocalSound does nothing on the server. While ClientSounds runs client ambience code for a recorder, catch it.
 */
@Mixin(Level.class)
public class LevelMixin {
    @Inject(method = "playLocalSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V", at = @At("HEAD"))
    private void pandaRecordableDiscs$localSound(double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch,
                                                 boolean distanceDelay, CallbackInfo ci) {
        if (ClientSounds.listener != null && (Object) this instanceof ServerLevel level) {
            ClientSounds.localSound(level, x, y, z, sound, volume, pitch);
        }
    }
}

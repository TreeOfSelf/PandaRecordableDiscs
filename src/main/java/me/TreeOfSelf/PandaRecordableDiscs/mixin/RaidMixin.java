package me.TreeOfSelf.PandaRecordableDiscs.mixin;

import me.TreeOfSelf.PandaRecordableDiscs.Recorder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.raid.Raid;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Raid.class)
public class RaidMixin {
    @Shadow
    @Final
    private ServerBossEvent raidEvent;

    // The horn goes straight to each player instead of through the level
    @Inject(method = "playSound", at = @At("HEAD"))
    private void pandaRecordableDiscs$horn(ServerLevel level, BlockPos origin, CallbackInfo ci) {
        Recorder.captureRaidHorn(level, origin, raidEvent.getPlayers());
    }
}

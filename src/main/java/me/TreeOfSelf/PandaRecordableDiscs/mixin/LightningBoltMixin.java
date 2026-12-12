package me.TreeOfSelf.PandaRecordableDiscs.mixin;

import me.TreeOfSelf.PandaRecordableDiscs.ClientSounds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LightningBolt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LightningBolt.class)
public class LightningBoltMixin {
    @Shadow
    private int life;

    // The client plays thunder on the tick life is 2, the same tick the server sets fires
    @Inject(method = "tick", at = @At("HEAD"))
    private void pandaRecordableDiscs$thunder(CallbackInfo ci) {
        LightningBolt bolt = (LightningBolt) (Object) this;
        if (this.life == 2 && bolt.level() instanceof ServerLevel level) {
            ClientSounds.lightning(level, bolt);
        }
    }
}

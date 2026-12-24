package me.TreeOfSelf.PandaRecordableDiscs.mixin;

import me.TreeOfSelf.PandaRecordableDiscs.DiscItem;
import me.TreeOfSelf.PandaRecordableDiscs.Playback;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(JukeboxBlockEntity.class)
public class JukeboxBlockEntityMixin {
    @Inject(method = "setTheItem", at = @At("TAIL"))
    private void pandaRecordableDiscs$itemChanged(ItemStack itemStack, CallbackInfo ci) {
        Playback.onJukeboxItem((JukeboxBlockEntity) (Object) this);
    }

    // What hoppers, droppers and playlists (a chest on top) accept
    @Inject(method = "isMusicDisc", at = @At("HEAD"), cancellable = true)
    private static void pandaRecordableDiscs$isMusicDisc(ItemStack item, CallbackInfoReturnable<Boolean> cir) {
        if (DiscItem.is(item)) {
            DiscItem.settle(item);
            cir.setReturnValue(DiscItem.state(item) == DiscItem.State.RECORDED);
        }
    }
}

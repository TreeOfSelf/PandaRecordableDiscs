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

    // Hoppers and droppers only insert items with a vanilla song: let recorded discs in too
    @Inject(method = "canPlaceItem", at = @At("HEAD"), cancellable = true)
    private void pandaRecordableDiscs$canPlace(int slot, ItemStack itemStack, CallbackInfoReturnable<Boolean> cir) {
        if (DiscItem.state(itemStack) == DiscItem.State.RECORDED) {
            cir.setReturnValue(((JukeboxBlockEntity) (Object) this).getItem(slot).isEmpty());
        }
    }
}

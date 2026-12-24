package me.TreeOfSelf.PandaRecordableDiscs.mixin;

import me.TreeOfSelf.PandaRecordableDiscs.DiscItem;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.JukeboxSong;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

// Recorded discs have a song as long as the recording, so the jukebox counts as playing:
// redstone signal, comparator, hoppers waiting for the end, playlists, allays and note particles
@Mixin(JukeboxSong.class)
public class JukeboxSongMixin {
    @Inject(method = "fromStack", at = @At("HEAD"), cancellable = true)
    private static void pandaRecordableDiscs$song(ItemStack stack, CallbackInfoReturnable<Optional<Holder<JukeboxSong>>> cir) {
        if (DiscItem.state(stack) == DiscItem.State.RECORDED) {
            cir.setReturnValue(Optional.of(Holder.direct(DiscItem.song(stack))));
        }
    }
}

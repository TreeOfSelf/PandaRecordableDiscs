package me.TreeOfSelf.PandaRecordableDiscs.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.JukeboxSongPlayer;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.LevelEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(JukeboxSongPlayer.class)
public class JukeboxSongPlayerMixin {
    // Clients don't know a recorded disc's song: only tell them to stop the last one, Playback sends the sounds
    @WrapOperation(method = "play", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/LevelAccessor;levelEvent(Lnet/minecraft/world/entity/Entity;ILnet/minecraft/core/BlockPos;I)V"))
    private void pandaRecordableDiscs$play(LevelAccessor level, Entity source, int type, BlockPos pos, int songId, Operation<Void> original) {
        if (songId < 0) {
            original.call(level, source, LevelEvent.SOUND_STOP_JUKEBOX_SONG, pos, 0);
        } else {
            original.call(level, source, type, pos, songId);
        }
    }
}

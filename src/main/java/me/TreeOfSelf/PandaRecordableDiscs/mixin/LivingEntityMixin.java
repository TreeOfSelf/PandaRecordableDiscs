package me.TreeOfSelf.PandaRecordableDiscs.mixin;

import me.TreeOfSelf.PandaRecordableDiscs.ClientSounds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public class LivingEntityMixin {
    @Inject(method = "onEquippedItemBroken", at = @At("HEAD"))
    private void pandaRecordableDiscs$itemBroken(ItemStack brokenItem, EquipmentSlot inSlot, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level() instanceof ServerLevel level) {
            ClientSounds.itemBroken(level, self, brokenItem);
        }
    }

    // Same conditions as the take packet vanilla sends
    @Inject(method = "take", at = @At("HEAD"))
    private void pandaRecordableDiscs$pickup(Entity entity, int orgCount, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!entity.isRemoved() && self.level() instanceof ServerLevel level
            && (entity instanceof ItemEntity || entity instanceof AbstractArrow || entity instanceof ExperienceOrb)) {
            ClientSounds.pickup(level, entity);
        }
    }
}

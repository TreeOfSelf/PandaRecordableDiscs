package me.TreeOfSelf.PandaRecordableDiscs;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrushableBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

// The sound each level event makes on the client (LevelEventHandler), with its volume and pitch
public class LevelEventSounds {
    public static void capture(ServerLevel level, int type, BlockPos pos, int data) {
        RandomSource r = level.getRandom();
        switch (type) {
            case 1000 -> play(level, pos, SoundEvents.DISPENSER_DISPENSE, 1, 1);
            case 1001 -> play(level, pos, SoundEvents.DISPENSER_FAIL, 1, 1.2F);
            case 1002 -> play(level, pos, SoundEvents.DISPENSER_LAUNCH, 1, 1.2F);
            case 1004 -> play(level, pos, SoundEvents.FIREWORK_ROCKET_SHOOT, 1, 1.2F);
            case 1009 -> {
                if (data == 0) {
                    play(level, pos, SoundEvents.FIRE_EXTINGUISH, 0.5F, around(r, 2.6F, 0.8F));
                } else if (data == 1) {
                    play(level, pos, SoundEvents.GENERIC_EXTINGUISH_FIRE, 0.7F, around(r, 1.6F, 0.4F));
                }
            }
            case 1015 -> play(level, pos, SoundEvents.GHAST_WARN, 10, around(r, 1, 0.2F));
            case 1016 -> play(level, pos, SoundEvents.GHAST_SHOOT, 10, around(r, 1, 0.2F));
            case 1017 -> play(level, pos, SoundEvents.ENDER_DRAGON_SHOOT, 10, around(r, 1, 0.2F));
            case 1018 -> play(level, pos, SoundEvents.BLAZE_SHOOT, 2, around(r, 1, 0.2F));
            case 1019 -> play(level, pos, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, 2, around(r, 1, 0.2F));
            case 1020 -> play(level, pos, SoundEvents.ZOMBIE_ATTACK_IRON_DOOR, 2, around(r, 1, 0.2F));
            case 1021 -> play(level, pos, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, 2, around(r, 1, 0.2F));
            case 1022 -> play(level, pos, SoundEvents.WITHER_BREAK_BLOCK, 2, around(r, 1, 0.2F));
            case 1024 -> play(level, pos, SoundEvents.WITHER_SHOOT, 2, around(r, 1, 0.2F));
            case 1025 -> play(level, pos, SoundEvents.BAT_TAKEOFF, 0.05F, around(r, 1, 0.2F));
            case 1026 -> play(level, pos, SoundEvents.ZOMBIE_INFECT, 2, around(r, 1, 0.2F));
            case 1027 -> play(level, pos, SoundEvents.ZOMBIE_VILLAGER_CONVERTED, 2, around(r, 1, 0.2F));
            case 1029 -> play(level, pos, SoundEvents.ANVIL_DESTROY, 1, upTo(r));
            case 1030 -> play(level, pos, SoundEvents.ANVIL_USE, 1, upTo(r));
            case 1031 -> play(level, pos, SoundEvents.ANVIL_LAND, 0.3F, upTo(r));
            case 1033 -> play(level, pos, SoundEvents.CHORUS_FLOWER_GROW, 1, 1);
            case 1034 -> play(level, pos, SoundEvents.CHORUS_FLOWER_DEATH, 1, 1);
            case 1035 -> play(level, pos, SoundEvents.BREWING_STAND_BREW, 1, 1);
            case 1039 -> play(level, pos, SoundEvents.PHANTOM_BITE, 0.3F, upTo(r));
            case 1040 -> play(level, pos, SoundEvents.ZOMBIE_CONVERTED_TO_DROWNED, 2, around(r, 1, 0.2F));
            case 1041 -> play(level, pos, SoundEvents.HUSK_CONVERTED_TO_ZOMBIE, 2, around(r, 1, 0.2F));
            case 1042 -> play(level, pos, SoundEvents.GRINDSTONE_USE, 1, upTo(r));
            case 1043 -> play(level, pos, SoundEvents.BOOK_PAGE_TURN, 1, upTo(r));
            case 1044 -> play(level, pos, SoundEvents.SMITHING_TABLE_USE, 1, upTo(r));
            case 1045 -> play(level, pos, SoundEvents.POINTED_DRIPSTONE_LAND, 2, upTo(r));
            case 1046 -> play(level, pos, SoundEvents.POINTED_DRIPSTONE_DRIP_LAVA_INTO_CAULDRON, 2, upTo(r));
            case 1047 -> play(level, pos, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER_INTO_CAULDRON, 2, upTo(r));
            case 1048 -> play(level, pos, SoundEvents.SKELETON_CONVERTED_TO_STRAY, 2, around(r, 1, 0.2F));
            case 1049 -> play(level, pos, SoundEvents.CRAFTER_CRAFT, 1, 1);
            case 1050 -> play(level, pos, SoundEvents.CRAFTER_FAIL, 1, 1);
            case 1051 -> play(level, pos, SoundEvents.WIND_CHARGE_THROW, 0.5F, 0.4F / (r.nextFloat() * 0.4F + 0.8F));
            case 1052 -> play(level, pos, SoundEvents.SULFUR_SPIKE_LAND, 2, upTo(r));
            case 1053, 1054 -> play(level, pos, SoundEvents.SPLASH_POTION_BREAK, 1, upTo(r));
            case 1500 -> play(level, pos, data > 0 ? SoundEvents.COMPOSTER_FILL_SUCCESS : SoundEvents.COMPOSTER_FILL, 1, 1);
            case 1501 -> play(level, pos, SoundEvents.LAVA_EXTINGUISH, 0.5F, around(r, 2.6F, 0.8F));
            case 1502 -> play(level, pos, SoundEvents.REDSTONE_TORCH_BURNOUT, 0.5F, around(r, 2.6F, 0.8F));
            case 1503 -> play(level, pos, SoundEvents.END_PORTAL_FRAME_FILL, 1, 1);
            case 1505 -> play(level, pos, SoundEvents.BONE_MEAL_USE, 1, 1);
            case 2001 -> {
                BlockState state = Block.stateById(data);
                if (!state.isAir()) {
                    BlockSoundSet sound = state.getSounds(level);
                    sound.breakSound().ifPresent(broken -> play(level, pos, broken, (sound.volume() + 1) / 2, sound.pitch() * 0.8F));
                }
            }
            case 2006 -> {
                if (data == 1) {
                    play(level, pos, SoundEvents.DRAGON_FIREBALL_EXPLODE, 1, upTo(r));
                }
            }
            case 3000 -> play(level, pos, SoundEvents.END_GATEWAY_SPAWN, 10, around(r, 1, 0.2F) * 0.7F);
            case 3001 -> play(level, pos, SoundEvents.ENDER_DRAGON_GROWL, 64, 0.8F + r.nextFloat() * 0.3F);
            case 3006 -> {
                int count = data >> 6;
                if (count <= 0) {
                    play(level, pos, SoundEvents.SCULK_BLOCK_CHARGE, 1, 1);
                } else if (r.nextFloat() < 0.3F + count * 0.1F) {
                    play(level, pos, SoundEvents.SCULK_BLOCK_CHARGE, 0.15F + 0.02F * count * count * r.nextFloat(),
                        0.4F + 0.3F * count * r.nextFloat());
                }
            }
            case 3007 -> {
                if (!level.getBlockState(pos).getValueOrElse(BlockStateProperties.WATERLOGGED, false)) {
                    play(level, pos, SoundEvents.SCULK_SHRIEKER_SHRIEK, 2, 0.6F + r.nextFloat() * 0.4F);
                }
            }
            case 3008 -> {
                if (Block.stateById(data).getBlock() instanceof BrushableBlock block) {
                    play(level, pos, block.getBrushCompletedSound(), 1, 1);
                }
            }
            case 3012 -> play(level, pos, SoundEvents.TRIAL_SPAWNER_SPAWN_MOB, 1, around(r, 1, 0.2F));
            case 3013, 3019 -> play(level, pos, SoundEvents.TRIAL_SPAWNER_DETECT_PLAYER, 1, around(r, 1, 0.2F));
            case 3014 -> play(level, pos, SoundEvents.TRIAL_SPAWNER_EJECT_ITEM, 1, around(r, 1, 0.2F));
            case 3015 -> play(level, pos, SoundEvents.VAULT_ACTIVATE, 1, around(r, 1, 0.2F));
            case 3016 -> play(level, pos, SoundEvents.VAULT_DEACTIVATE, 1, around(r, 1, 0.2F));
            case 3018 -> play(level, pos, SoundEvents.COBWEB.placeSound().orElseThrow(), 1, around(r, 1, 0.2F));
            case 3020 -> play(level, pos, SoundEvents.TRIAL_SPAWNER_OMINOUS_ACTIVATE, data == 0 ? 0.3F : 1, around(r, 1, 0.2F));
            case 3021 -> play(level, pos, SoundEvents.TRIAL_SPAWNER_SPAWN_ITEM, 1, around(r, 1, 0.2F));
            default -> {
            }
        }
    }

    // Wither spawn, end portal opening, dragon death: every player hears them from 2 blocks away, wherever they are
    public static void captureGlobal(ServerLevel level, int type) {
        switch (type) {
            case 1023 -> Recorder.captureEverywhere(level, SoundEvents.WITHER_SPAWN, 1, 2);
            case 1028 -> Recorder.captureEverywhere(level, SoundEvents.ENDER_DRAGON_DEATH, 5, 2);
            case 1038 -> Recorder.captureEverywhere(level, SoundEvents.END_PORTAL_SPAWN, 1, 2);
            default -> {
            }
        }
    }

    private static float around(RandomSource random, float middle, float spread) {
        return middle + (random.nextFloat() - random.nextFloat()) * spread;
    }

    private static float upTo(RandomSource random) {
        return random.nextFloat() * 0.1F + 0.9F;
    }

    private static void play(ServerLevel level, BlockPos pos, Holder<SoundEvent> sound, float volume, float pitch) {
        play(level, pos, sound.value(), volume, pitch);
    }

    private static void play(ServerLevel level, BlockPos pos, SoundEvent sound, float volume, float pitch) {
        // Level events reach players within 64 blocks
        Recorder.captureSound(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
            volume, pitch, level.getRandom().nextLong(), 64, 0);
    }
}

package me.TreeOfSelf.PandaRecordableDiscs;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Sounds the server never sends: each client makes them itself. They are recreated here the way the vanilla client
 * does it, so a recording sounds like what a player standing at the recorder heard. Cave and biome ambience and music
 * are left out on purpose.
 */
public class ClientSounds {
    // Set while a recorder's surroundings are simulated: Level.playLocalSound (a no-op on the server) is captured for
    // that recorder only, since ambience belongs to one listener
    public static volatile Recorder.Session listener;

    // The client's default rain radius (Video Settings, Weather Radius)
    private static final int WEATHER_RADIUS = 10;

    public static void tick(Recorder.Session session, ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        listener = session;
        try {
            blockAmbience(level, player, session.ambienceRandom);
            rain(session, level, player);
        } finally {
            listener = null;
        }
        blazes(level, player, session.ambienceRandom);
    }

    // ClientLevel.animateTick: every tick, random blocks around the player get animateTick (furnaces, fire, campfires,
    // lava pops, flowing water, portals, candles, leaves, sand, ...), which plays local sounds
    private static void blockAmbience(ServerLevel level, ServerPlayer player, RandomSource random) {
        BlockPos center = player.blockPosition();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 667; i++) {
            animateTick(level, center, 16, random, pos);
            animateTick(level, center, 32, random, pos);
        }
    }

    private static void animateTick(ServerLevel level, BlockPos center, int r, RandomSource random, BlockPos.MutableBlockPos pos) {
        pos.set(center.getX() + random.nextInt(r) - random.nextInt(r), center.getY() + random.nextInt(r) - random.nextInt(r),
            center.getZ() + random.nextInt(r) - random.nextInt(r));
        // Never load chunks for this
        if (!level.isLoaded(pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        state.getBlock().animateTick(state, level, pos, random);
        FluidState fluid = state.getFluidState();
        if (!fluid.isEmpty()) {
            fluid.animateTick(level, pos, random);
        }
    }

    // ClientLevel.tickWeatherEffects: rain hitting the ground near the player, every few ticks
    private static void rain(Recorder.Session session, ServerLevel level, ServerPlayer player) {
        float rainLevel = level.getRainLevel(1.0F);
        if (rainLevel <= 0.0F) {
            return;
        }
        RandomSource random = RandomSource.create(level.getGameTime() * 312987231L);
        BlockPos camera = BlockPos.containing(player.getEyePosition());
        BlockPos rainPos = null;
        int diameter = 2 * WEATHER_RADIUS + 1;
        int particles = (int) (0.225F * diameter * diameter * rainLevel * rainLevel);
        for (int i = 0; i < particles; i++) {
            int x = random.nextInt(diameter) - WEATHER_RADIUS;
            int z = random.nextInt(diameter) - WEATHER_RADIUS;
            BlockPos column = camera.offset(x, 0, z);
            if (!level.isLoaded(column)) {
                continue;
            }
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, column);
            if (top.getY() > level.getMinY() && top.getY() <= camera.getY() + 10 && top.getY() >= camera.getY() - 10
                && level.getBiome(top).value().getPrecipitationAt(top, level.getSeaLevel()) == Biome.Precipitation.RAIN) {
                rainPos = top.below();
                // the client also rolls two doubles per particle for its position
                random.nextDouble();
                random.nextDouble();
            }
        }
        if (rainPos != null && random.nextInt(3) < session.rainSoundTime++) {
            session.rainSoundTime = 0;
            double x = rainPos.getX() + 0.5, y = rainPos.getY() + 0.5, z = rainPos.getZ() + 0.5;
            if (rainPos.getY() > camera.getY() + 1 && level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, camera).getY() > Mth.floor(camera.getY())) {
                Recorder.captureLocalSound(level, x, y, z, SoundEvents.WEATHER_RAIN_ABOVE, 0.1F, 0.5F, DiscConfig.config.recordRange, 0);
            } else {
                Recorder.captureLocalSound(level, x, y, z, SoundEvents.WEATHER_RAIN, 0.2F, 1.0F, DiscConfig.config.recordRange, 0);
            }
        }
    }

    // Blaze.aiStep on the client: the burning crackle
    private static void blazes(ServerLevel level, ServerPlayer player, RandomSource random) {
        double range = DiscConfig.config.recordRange;
        for (Blaze blaze : level.getEntitiesOfClass(Blaze.class, new AABB(player.blockPosition()).inflate(range))) {
            if (random.nextInt(24) == 0 && !blaze.isSilent()) {
                Recorder.captureLocalSound(level, blaze.getX() + 0.5, blaze.getY() + 0.5, blaze.getZ() + 0.5, SoundEvents.BLAZE_BURN,
                    1.0F + random.nextFloat(), random.nextFloat() * 0.7F + 0.3F, range, 0);
            }
        }
    }

    // LightningBolt.tick on the client, the tick it strikes
    public static void lightning(ServerLevel level, Entity bolt) {
        if (bolt.isSilent()) {
            return;
        }
        RandomSource random = level.getRandom();
        Recorder.captureLocalSound(level, bolt.getX(), bolt.getY(), bolt.getZ(), SoundEvents.LIGHTNING_BOLT_THUNDER, 10000.0F,
            0.8F + random.nextFloat() * 0.2F, Recorder.audibleRange(SoundEvents.LIGHTNING_BOLT_THUNDER, 10000.0F), 0);
        Recorder.captureLocalSound(level, bolt.getX(), bolt.getY(), bolt.getZ(), SoundEvents.LIGHTNING_BOLT_IMPACT, 2.0F,
            0.5F + random.nextFloat() * 0.2F, Recorder.audibleRange(SoundEvents.LIGHTNING_BOLT_IMPACT, 2.0F), 0);
    }

    // Entity events whose sound the client plays (ClientPacketListener / handleEntityEvent)
    public static void entityEvent(ServerLevel level, Entity entity, byte event) {
        RandomSource random = level.getRandom();
        double range = DiscConfig.config.recordRange;
        if (event == EntityEvent.PROTECTED_FROM_DEATH && entity instanceof LivingEntity) {
            Recorder.captureLocalSound(level, entity.getX(), entity.getY(), entity.getZ(), SoundEvents.TOTEM_USE, 1.0F, 1.0F, range, 0);
        } else if (event == EntityEvent.FIREWORKS_EXPLODE && entity instanceof FireworkRocketEntity rocket && !rocket.isSilent()) {
            firework(level, rocket, random);
        } else if (event == 4 && entity instanceof EvokerFangs && !entity.isSilent()) {
            Recorder.captureLocalSound(level, entity.getX(), entity.getY(), entity.getZ(), SoundEvents.EVOKER_FANGS_ATTACK, 1.0F,
                random.nextFloat() * 0.2F + 0.85F, range, 0);
        } else if (event == 16 && entity instanceof ZombieVillager && !entity.isSilent()) {
            Recorder.captureLocalSound(level, entity.getX(), entity.getEyeY(), entity.getZ(), SoundEvents.ZOMBIE_VILLAGER_CURE,
                1.0F + random.nextFloat(), random.nextFloat() * 0.7F + 0.3F, range, 0);
        } else if (event == 63 && entity instanceof Sniffer && !entity.isSilent()) {
            Recorder.captureLocalSound(level, entity.getX(), entity.getY(), entity.getZ(), SoundEvents.SNIFFER_DIGGING, 1.0F, 1.0F, range, 0);
        } else if (event == 32 && entity instanceof ArmorStand) {
            Recorder.captureLocalSound(level, entity.getX(), entity.getY(), entity.getZ(), SoundEvents.ARMOR_STAND_HIT, 0.3F, 1.0F, range, 0);
        }
    }

    // FireworkParticles.Starter: one blast when it bursts, a twinkle when the twinkling stars fade
    private static void firework(ServerLevel level, FireworkRocketEntity rocket, RandomSource random) {
        Fireworks fireworks = rocket.getItem().get(DataComponents.FIREWORKS);
        List<FireworkExplosion> explosions = fireworks == null ? List.of() : fireworks.explosions();
        if (explosions.isEmpty()) {
            return;
        }
        boolean large = explosions.size() >= 3 || explosions.stream().anyMatch(e -> e.shape() == FireworkExplosion.Shape.LARGE_BALL);
        boolean twinkle = explosions.stream().anyMatch(FireworkExplosion::hasTwinkle);
        double x = rocket.getX(), y = rocket.getY(), z = rocket.getZ();
        for (Recorder.Session session : Recorder.sessions()) {
            // The client picks the far version past 16 blocks from the listener
            boolean far = session.player().distanceToSqr(x, y, z) >= 256.0;
            SoundEvent blast = large ? (far ? SoundEvents.FIREWORK_ROCKET_LARGE_BLAST_FAR : SoundEvents.FIREWORK_ROCKET_LARGE_BLAST)
                : (far ? SoundEvents.FIREWORK_ROCKET_BLAST_FAR : SoundEvents.FIREWORK_ROCKET_BLAST);
            listener = session;
            try {
                Recorder.captureLocalSound(level, x, y, z, blast, 20.0F, 0.95F + random.nextFloat() * 0.1F, Recorder.audibleRange(blast, 20.0F), 0);
                if (twinkle) {
                    SoundEvent sound = far ? SoundEvents.FIREWORK_ROCKET_TWINKLE_FAR : SoundEvents.FIREWORK_ROCKET_TWINKLE;
                    int lifetime = explosions.size() * 2 - 1 + 15;
                    Recorder.captureLocalSound(level, x, y, z, sound, 20.0F, 0.9F + random.nextFloat() * 0.15F, Recorder.audibleRange(sound, 20.0F),
                        lifetime + 1);
                }
            } finally {
                listener = null;
            }
        }
    }

    // LivingEntity.breakItem on the client: a tool or armor piece breaking
    public static void itemBroken(ServerLevel level, LivingEntity owner, ItemStack broken) {
        Holder<SoundEvent> sound = broken.get(DataComponents.BREAK_SOUND);
        if (sound == null || owner.isSilent()) {
            return;
        }
        Recorder.captureSound(level, owner.getX(), owner.getY(), owner.getZ(), sound, 0.8F, 0.8F + level.getRandom().nextFloat() * 0.4F,
            level.getRandom().nextLong());
    }

    // ClientPacketListener.handleTakeItemEntity: the pickup pop
    public static void pickup(ServerLevel level, Entity taken) {
        if (taken.isSilent()) {
            return;
        }
        RandomSource random = level.getRandom();
        double range = DiscConfig.config.recordRange;
        if (taken instanceof ExperienceOrb) {
            Recorder.captureLocalSound(level, taken.getX(), taken.getY(), taken.getZ(), SoundEvents.EXPERIENCE_ORB_PICKUP, 0.1F,
                (random.nextFloat() - random.nextFloat()) * 0.35F + 0.9F, range, 0);
        } else {
            Recorder.captureLocalSound(level, taken.getX(), taken.getY(), taken.getZ(), SoundEvents.ITEM_PICKUP, 0.2F,
                (random.nextFloat() - random.nextFloat()) * 1.4F + 2.0F, range, 0);
        }
    }

    // Used by LevelMixin while a recorder's surroundings are simulated
    public static void localSound(ServerLevel level, double x, double y, double z, SoundEvent sound, float volume, float pitch) {
        Recorder.captureLocalSound(level, x, y, z, sound, volume, pitch, DiscConfig.config.recordRange, 0);
    }

}

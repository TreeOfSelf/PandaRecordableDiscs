package me.TreeOfSelf.PandaRecordableDiscs;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Running recordings. A recording follows the player who started it: every sound the server sends within range of
 * them is stored as an offset from where they were standing at that moment.
 */
public class Recorder {
    // Sounds per recording, so a lag machine can't fill memory
    private static final int MAX_SOUNDS = 200_000;
    // A disc not seen in its recorder's inventory for this long (dropped, put in a chest) ends the recording
    private static final int UNSEEN_TICKS = 10;

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static MinecraftServer server;

    public static class Session {
        public final UUID id;
        public final UUID playerId;
        final String playerName;
        final int startTick;
        final long startNanos;
        volatile ServerPlayer player;
        volatile int lastSeenTick;
        final List<Recording.Sound> sounds = new ArrayList<>();
        // Speaker UUID to frames, filled from the voice chat thread
        final Map<UUID, List<Recording.VoiceFrame>> voices = new LinkedHashMap<>();
        int voiceFrames;

        Session(UUID id, ServerPlayer player, int tick) {
            this.id = id;
            this.playerId = player.getUUID();
            this.playerName = player.getGameProfile().name();
            this.player = player;
            this.startTick = tick;
            this.lastSeenTick = tick;
            this.startNanos = System.nanoTime();
        }

        public void seen(int tick) {
            lastSeenTick = tick;
        }

        boolean inRange(ServerLevel level, double x, double y, double z) {
            ServerPlayer p = player;
            if (p.level() != level) {
                return false;
            }
            double range = DiscConfig.config.recordRange;
            return p.distanceToSqr(x, y, z) <= range * range;
        }
    }

    public static void start(MinecraftServer minecraftServer) {
        server = minecraftServer;
    }

    public static boolean isActive(UUID id) {
        return id != null && SESSIONS.containsKey(id);
    }

    public static Session get(UUID id) {
        return id == null ? null : SESSIONS.get(id);
    }

    public static Session sessionOf(ServerPlayer player) {
        for (Session session : SESSIONS.values()) {
            if (session.playerId.equals(player.getUUID())) {
                return session;
            }
        }
        return null;
    }

    public static void start(ServerPlayer player, ItemStack stack) {
        UUID id = UUID.randomUUID();
        Session session = new Session(id, player, player.level().getServer().getTickCount());
        DiscItem.setRecording(stack, id);
        SESSIONS.put(id, session);
        player.sendOverlayMessage(Component.literal("Recording started").withStyle(ChatFormatting.RED));
    }

    public static void stop(Session session) {
        if (SESSIONS.remove(session.id) == null) {
            return;
        }
        int lengthTicks = server.getTickCount() - session.startTick;
        List<List<Recording.VoiceFrame>> voices;
        synchronized (session) {
            voices = new ArrayList<>(session.voices.values());
        }
        Recording recording = new Recording(session.id, session.playerName, lengthTicks, session.sounds, voices);
        ServerPlayer player = session.player;
        boolean online = server.getPlayerList().getPlayer(session.playerId) == player && !player.isRemoved();
        ItemStack disc = online ? findDisc(player, session.id) : null;
        if (recording.isEmpty()) {
            if (disc != null) {
                DiscItem.setBlank(disc);
            } else if (online) {
                settleDropped(player, session.id);
            }
            if (online) {
                player.sendOverlayMessage(Component.literal("Nothing was recorded").withStyle(ChatFormatting.GRAY));
            }
            return;
        }
        RecordingStore.save(recording);
        PandaRecordableDiscs.LOGGER.info("{} recorded disc {}: {}, {} sounds, {} voice frames from {} speakers", session.playerName,
            session.id, DiscItem.formatLength(lengthTicks), session.sounds.size(), session.voiceFrames, voices.size());
        if (disc != null) {
            DiscItem.setRecorded(disc, session.id, session.playerName, lengthTicks);
        } else if (online) {
            settleDropped(player, session.id);
        }
        if (online) {
            player.sendOverlayMessage(Component.literal("Recording saved (" + DiscItem.formatLength(lengthTicks) + ")").withStyle(ChatFormatting.GREEN));
        }
    }

    private static ItemStack findDisc(ServerPlayer player, UUID id) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (DiscItem.state(stack) == DiscItem.State.RECORDING && id.equals(DiscItem.id(stack))) {
                return stack;
            }
        }
        ItemStack carried = player.containerMenu.getCarried();
        if (DiscItem.state(carried) == DiscItem.State.RECORDING && id.equals(DiscItem.id(carried))) {
            return carried;
        }
        return null;
    }

    // A disc just dropped (dropping it is what ended the recording): item entities need a new stack to update clients
    private static void settleDropped(ServerPlayer player, UUID id) {
        for (ItemEntity item : player.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(16))) {
            ItemStack stack = item.getItem();
            if (DiscItem.state(stack) == DiscItem.State.RECORDING && id.equals(DiscItem.id(stack))) {
                ItemStack settled = stack.copy();
                DiscItem.settle(settled);
                item.setItem(settled);
            }
        }
    }

    public static void stopAll() {
        for (Session session : new ArrayList<>(SESSIONS.values())) {
            stop(session);
        }
    }

    public static void tick(MinecraftServer server) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        int tick = server.getTickCount();
        int maxTicks = DiscConfig.config.maxRecordingSeconds * 20;
        for (Session session : new ArrayList<>(SESSIONS.values())) {
            ServerPlayer current = server.getPlayerList().getPlayer(session.playerId);
            if (current != null) {
                // Respawning or changing dimension replaces the player object
                session.player = current;
            }
            if (current == null || current.isRemoved() || tick - session.lastSeenTick > UNSEEN_TICKS || tick - session.startTick >= maxTicks) {
                stop(session);
                continue;
            }
            if ((tick - session.startTick) % 20 == 0) {
                current.sendOverlayMessage(Component.literal("Recording " + DiscItem.formatLength(tick - session.startTick)).withStyle(ChatFormatting.RED));
                if (DiscConfig.config.notifyNearby) {
                    double range = DiscConfig.config.recordRange;
                    Component notice = Component.literal(session.playerName + " is recording nearby").withStyle(ChatFormatting.RED);
                    for (ServerPlayer other : current.level().players()) {
                        if (other != current && other.distanceToSqr(current) <= range * range) {
                            other.sendOverlayMessage(notice);
                        }
                    }
                }
            }
        }
    }

    // Level events the client turns into sounds only (no particles). Jukebox songs, portal travel and the global
    // boss sounds are left out: they don't replay sensibly.
    private static boolean isSoundLevelEvent(int type) {
        return type >= 1000 && type <= 1054 && type != 1010 && type != 1011 && type != 1023 && type != 1028
            && type != 1032 && type != 1038;
    }

    public static void captureSound(ServerLevel level, double x, double y, double z, Holder<SoundEvent> sound, float volume,
                                    float pitch, long seed) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        SoundEvent event = sound.value();
        String id = sound.unwrapKey().map(key -> key.identifier().toString()).orElse(event.location().toString());
        float range = event.fixedRange().orElse(Float.NaN);
        for (Session session : SESSIONS.values()) {
            if (session.sounds.size() < MAX_SOUNDS && session.inRange(level, x, y, z)) {
                Vec3 at = session.player.position();
                session.sounds.add(new Recording.Sound(level.getServer().getTickCount() - session.startTick, Recording.KIND_SOUND, id, range,
                    (float) (x - at.x), (float) (y - at.y), (float) (z - at.z), volume, pitch, seed, 0, 0));
            }
        }
    }

    public static void captureLevelEvent(ServerLevel level, int type, BlockPos pos, int data) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        if (type == 2001) {
            // Block broken: keep its sound, as the client would play it, without the particles
            BlockState state = Block.stateById(data);
            if (!state.isAir()) {
                SoundType soundType = state.getSoundType();
                captureSound(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    BuiltInRegistries.SOUND_EVENT.wrapAsHolder(soundType.getBreakSound()), (soundType.getVolume() + 1.0F) / 2.0F,
                    soundType.getPitch() * 0.8F, level.getRandom().nextLong());
            }
            return;
        }
        if (!isSoundLevelEvent(type)) {
            return;
        }
        for (Session session : SESSIONS.values()) {
            if (session.sounds.size() < MAX_SOUNDS && session.inRange(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) {
                Vec3 at = session.player.position();
                session.sounds.add(new Recording.Sound(level.getServer().getTickCount() - session.startTick, Recording.KIND_LEVEL_EVENT, null,
                    Float.NaN, (float) (pos.getX() + 0.5 - at.x), (float) (pos.getY() + 0.5 - at.y), (float) (pos.getZ() + 0.5 - at.z),
                    0, 0, 0, type, data));
            }
        }
    }

    /**
     * Called from the voice chat thread for every microphone packet.
     */
    public static void captureVoice(ServerPlayer speaker, byte[] opus) {
        if (SESSIONS.isEmpty() || !DiscConfig.config.recordVoice) {
            return;
        }
        long now = System.nanoTime();
        int maxMs = DiscConfig.config.maxRecordingSeconds * 1000;
        for (Session session : SESSIONS.values()) {
            if (!(speaker.level() instanceof ServerLevel level) || !session.inRange(level, speaker.getX(), speaker.getY(), speaker.getZ())) {
                continue;
            }
            int ms = (int) ((now - session.startNanos) / 1_000_000L);
            if (ms > maxMs) {
                continue;
            }
            Vec3 at = session.player.position();
            Recording.VoiceFrame frame = new Recording.VoiceFrame(ms, (float) (speaker.getX() - at.x),
                (float) (speaker.getEyeY() - at.y), (float) (speaker.getZ() - at.z), opus.clone());
            synchronized (session) {
                session.voices.computeIfAbsent(speaker.getUUID(), k -> new ArrayList<>()).add(frame);
                session.voiceFrames++;
            }
        }
    }
}

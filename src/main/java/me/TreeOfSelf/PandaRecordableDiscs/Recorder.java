package me.TreeOfSelf.PandaRecordableDiscs;

import me.TreeOfSelf.PandaRecordableDiscs.voice.VoiceBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

// Running recordings: every sound is stored as loud as it was at the recording player
public class Recorder {
    // Sounds per recording, so a lag machine can't fill memory
    private static final int MAX_SOUNDS = 200_000;
    // Far more than anything normal, but a sound-spam machine can't be copied onto discs
    private static final int MAX_SOUNDS_PER_TICK = 100;
    // A disc not seen in its recorder's inventory for this long (dropped, put in a chest) ends the recording
    private static final int UNSEEN_TICKS = 10;

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static MinecraftServer server;

    // A vanilla song or a loop from a playing disc that this recording picked up
    private record Song(int key, String id, Level level, Vec3 pos) {
    }

    public static class Session {
        public final UUID id;
        public final UUID playerId;
        final String playerName;
        final int startTick;
        final long startNanos;
        volatile ServerPlayer player;
        volatile int lastSeenTick;
        final List<Recording.Sound> sounds = new ArrayList<>();
        int soundTick = -1;
        int soundsThisTick;
        // Songs and disc loops running now, by what plays them, to their key (negative: entity loops use entity ids)
        final Map<Object, Song> running = new HashMap<>();
        int nextKey = -1;
        // Speaker (or playing disc) to frames, filled from the voice chat threads
        final Map<UUID, List<VoiceBridge.Heard>> voices = new LinkedHashMap<>();
        int voiceFrames;
        long voiceBytes;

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

        // Room for one more sound this tick (and in the whole recording)
        boolean roomFor(int tick) {
            if (sounds.size() >= MAX_SOUNDS) {
                return false;
            }
            if (tick != soundTick) {
                soundTick = tick;
                soundsThisTick = 0;
            }
            return soundsThisTick++ < MAX_SOUNDS_PER_TICK;
        }

        // Blocks from the recorder's ears, infinite in another dimension
        double distance(Level level, double x, double y, double z) {
            ServerPlayer p = player;
            return p.level() == level ? Math.sqrt(p.getEyePosition().distanceToSqr(x, y, z)) : Double.POSITIVE_INFINITY;
        }

        void add(int delayTicks, byte kind, String id, float gain, float pitch, long seed, int key, int lengthTicks) {
            int tick = server.getTickCount();
            // Stops are always kept: without them a loop would play on
            if (kind == Recording.KIND_STOP ? sounds.size() < MAX_SOUNDS : gain >= Mic.SILENT && roomFor(tick)) {
                sounds.add(new Recording.Sound(tick - startTick + delayTicks, kind, id, gain, pitch, seed, key, lengthTicks));
            }
        }

        public ServerPlayer player() {
            return player;
        }

        // ClientSounds state: the client's rain sound timer
        public int rainSoundTime;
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
        // Loops already running would only be heard by this recording from their next restart
        LoopSounds.restartAll();
        player.sendOverlayMessage(Component.literal("Recording started").withStyle(ChatFormatting.RED));
    }

    public static void stop(Session session) {
        if (SESSIONS.remove(session.id) == null) {
            return;
        }
        int lengthTicks = server.getTickCount() - session.startTick;
        List<List<VoiceBridge.Heard>> voices = new ArrayList<>();
        synchronized (session) {
            session.voices.values().forEach(frames -> voices.add(new ArrayList<>(frames)));
        }
        // Delayed sounds (firework twinkles) were added out of order; drop any planned past the end
        List<Recording.Sound> sounds = new ArrayList<>(session.sounds);
        sounds.removeIf(sound -> sound.tick() > lengthTicks);
        sounds.sort(java.util.Comparator.comparingInt(Recording.Sound::tick));
        ServerPlayer player = session.player;
        boolean online = server.getPlayerList().getPlayer(session.playerId) == player && !player.isRemoved();
        ItemStack disc = online ? findDisc(player, session.id) : null;
        if (sounds.isEmpty() && voices.isEmpty()) {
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
        RecordingStore.save(session.id, new Recording.Header(session.playerName, lengthTicks),
            () -> new Recording(session.id, session.playerName, lengthTicks, sounds, VoiceBridge.mix(voices)));
        PandaRecordableDiscs.LOGGER.info("{} recorded disc {}: {}, {} sounds, {} voice frames from {} speakers", session.playerName,
            session.id, DiscItem.formatLength(lengthTicks), sounds.size(), session.voiceFrames, voices.size());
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
        LoopSounds.tick(server, SESSIONS.values());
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
            leaveSongs(session);
            ClientSounds.tick(session, current);
            if ((tick - session.startTick) % 20 == 0) {
                current.sendOverlayMessage(Component.literal("Recording " + DiscItem.formatLength(tick - session.startTick)).withStyle(ChatFormatting.RED));
                if (DiscConfig.config.notifyNearby) {
                    // Anyone whose voice could end up on the disc
                    double range = VoiceBridge.range();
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

    public static void captureSound(ServerLevel level, double x, double y, double z, Holder<SoundEvent> sound, float volume,
                                    float pitch, long seed) {
        // The server sends a sound no further than this
        captureSound(level, x, y, z, sound, volume, pitch, seed, sound.value().getRange(volume), 0);
    }

    public static void captureSound(ServerLevel level, double x, double y, double z, Holder<SoundEvent> sound, float volume,
                                    float pitch, long seed, double range, int delayTicks) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        String id = id(sound);
        Session only = ClientSounds.listener;
        for (Session session : SESSIONS.values()) {
            if (only != null && session != only) {
                continue;
            }
            double distance = session.distance(level, x, y, z);
            if (distance <= range) {
                session.add(delayTicks, Recording.KIND_SOUND, id, Mic.hear(id, volume, distance), pitch, seed, 0, 0);
            }
        }
    }

    // A sound every player hears at this distance, wherever they are
    public static void captureEverywhere(ServerLevel level, SoundEvent sound, float volume, double distance) {
        String id = sound.location().toString();
        for (Session session : SESSIONS.values()) {
            session.add(0, Recording.KIND_SOUND, id, Mic.hear(id, volume, distance), 1, level.getRandom().nextLong(), 0, 0);
        }
    }

    // Players within 64 blocks (sideways) or in the raid hear the horn 13 blocks away, in the raiders' direction
    public static void captureRaidHorn(ServerLevel level, BlockPos origin, Collection<ServerPlayer> inRaid) {
        String id = id(SoundEvents.RAID_HORN);
        Vec3 center = Vec3.atCenterOf(origin);
        for (Session session : SESSIONS.values()) {
            ServerPlayer player = session.player;
            if (player.level() == level && (player.position().subtract(center).horizontalDistance() <= 64 || inRaid.contains(player))) {
                session.add(0, Recording.KIND_SOUND, id, Mic.hear(id, 64, 13), 1, level.getRandom().nextLong(), 0, 0);
            }
        }
    }

    private static String id(Holder<SoundEvent> sound) {
        return sound.value().location().toString();
    }

    // A sound only clients make (see ClientSounds), from as far as they get told about it
    public static void captureLocalSound(ServerLevel level, double x, double y, double z, SoundEvent sound, float volume, float pitch,
                                         double range, int delayTicks) {
        captureSound(level, x, y, z, BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), volume, pitch, level.getRandom().nextLong(), range,
            delayTicks);
    }

    // A looping sound starting: key tells loops apart, lengthTicks is how long its file plays
    public static void captureLoop(ServerLevel level, double x, double y, double z, SoundEvent sound, float volume, float pitch, int key,
                                   int lengthTicks) {
        String id = sound.location().toString();
        for (Session session : SESSIONS.values()) {
            session.add(0, Recording.KIND_LOOP, id, Mic.hear(id, volume, session.distance(level, x, y, z)), pitch, level.getRandom().nextLong(),
                key, lengthTicks);
        }
    }

    // A loop cut off early; recordings that never heard it start ignore it
    public static void captureLoopStop(ServerLevel level, SoundEvent sound, int key) {
        for (Session session : SESSIONS.values()) {
            if (session.player.level() == level) {
                session.add(0, Recording.KIND_STOP, sound.location().toString(), 0, 0, 0, key, 0);
            }
        }
    }

    // A vanilla disc starting in a jukebox. Clients can only play a song from its start, so one already running can't be picked up
    private static void captureSong(ServerLevel level, BlockPos pos, int songId) {
        stopSong(level, pos);
        JukeboxSong song = level.registryAccess().lookupOrThrow(Registries.JUKEBOX_SONG).byId(songId);
        if (song == null) {
            return;
        }
        String id = id(song.soundEvent());
        Vec3 center = Vec3.atCenterOf(pos);
        for (Session session : SESSIONS.values()) {
            // Jukebox songs play at volume 4
            float gain = Mic.hear(id, 4, session.distance(level, center.x, center.y, center.z));
            start(session, new JukeboxKey(level, pos.immutable()), Recording.KIND_SONG, id, gain, 1, 0, song.lengthInTicks(), level, center);
        }
    }

    private record JukeboxKey(Level level, BlockPos pos) {
    }

    private static void stopSong(ServerLevel level, BlockPos pos) {
        for (Session session : SESSIONS.values()) {
            stop(session, new JukeboxKey(level, pos));
        }
    }

    private static void start(Session session, Object source, byte kind, String id, float gain, float pitch, long seed, int lengthTicks,
                              Level level, Vec3 pos) {
        if (gain < Mic.SILENT) {
            return;
        }
        Song song = session.running.get(source);
        if (song == null) {
            song = new Song(session.nextKey--, id, level, pos);
            session.running.put(source, song);
        }
        session.add(0, kind, id, gain, pitch, seed, song.key(), lengthTicks);
    }

    private static void stop(Session session, Object source) {
        Song song = session.running.remove(source);
        if (song != null) {
            session.add(0, Recording.KIND_STOP, song.id(), 0, 0, 0, song.key(), 0);
        }
    }

    // Walked out of a song's range: it ends there on the disc too
    private static void leaveSongs(Session session) {
        for (Map.Entry<Object, Song> entry : new ArrayList<>(session.running.entrySet())) {
            Song song = entry.getValue();
            if (session.distance(song.level(), song.pos().x, song.pos().y, song.pos().z) > Mic.JUKEBOX_RANGE) {
                stop(session, entry.getKey());
            }
        }
    }

    private record DiscKey(Playback playback, int key) {
    }

    // A recorded disc playing near a recorder, with the loudness each sound has on it
    public static void captureDisc(Playback playback, ServerLevel level, Vec3 center, Recording.Sound sound) {
        for (Session session : SESSIONS.values()) {
            float gain = Mic.fade(sound.gain(), session.distance(level, center.x, center.y, center.z), Mic.JUKEBOX_RANGE);
            switch (sound.kind()) {
                case Recording.KIND_SOUND -> session.add(0, sound.kind(), sound.id(), gain, sound.pitch(), sound.seed(), 0, 0);
                case Recording.KIND_STOP -> stop(session, new DiscKey(playback, sound.key()));
                default -> start(session, new DiscKey(playback, sound.key()), sound.kind(), sound.id(), gain, sound.pitch(), sound.seed(),
                    sound.lengthTicks(), level, center);
            }
        }
    }

    // That disc ended or was taken out
    public static void captureDiscEnd(Playback playback) {
        for (Session session : SESSIONS.values()) {
            for (Object source : new ArrayList<>(session.running.keySet())) {
                if (source instanceof DiscKey key && key.playback() == playback) {
                    stop(session, source);
                }
            }
        }
    }

    public static Iterable<Session> sessions() {
        return SESSIONS.values();
    }

    public static void captureLevelEvent(ServerLevel level, int type, BlockPos pos, int data) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        switch (type) {
            case 1010 -> captureSong(level, pos, data);
            case 1011 -> stopSong(level, pos);
            default -> LevelEventSounds.capture(level, type, pos, data);
        }
    }

    // Called from the voice chat threads: source is the speaker, or the jukebox playing a voiced disc
    public static void captureVoice(UUID source, Level level, Vec3 pos, double range, byte[] opus) {
        if (SESSIONS.isEmpty() || !DiscConfig.config.recordVoice) {
            return;
        }
        long now = System.nanoTime();
        for (Session session : SESSIONS.values()) {
            float gain = Mic.fade(1, session.distance(level, pos.x, pos.y, pos.z), range);
            int ms = (int) ((now - session.startNanos) / 1_000_000L);
            if (gain < Mic.SILENT || ms > DiscConfig.config.maxRecordingSeconds * 1000) {
                continue;
            }
            synchronized (session) {
                if (session.voiceBytes >= ((long) DiscConfig.config.maxVoiceMegabytes << 20)) {
                    continue;
                }
                session.voices.computeIfAbsent(source, k -> new ArrayList<>()).add(new VoiceBridge.Heard(ms, gain, opus));
                session.voiceFrames++;
                session.voiceBytes += Recording.FRAME_OVERHEAD + opus.length;
            }
        }
    }
}

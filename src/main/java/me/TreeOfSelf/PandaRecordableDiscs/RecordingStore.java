package me.TreeOfSelf.PandaRecordableDiscs;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// world/panda-recordable-discs/<id>.rec, gzip; copies of a disc share one file
public class RecordingStore {
    private static final long CACHE_BYTES = 256L << 20;
    private static Path dir;
    private static ExecutorService writer;
    // Most recently used recordings, including ones still being written
    private static final LinkedHashMap<UUID, Recording> CACHE = new LinkedHashMap<>(16, 0.75f, true);
    private static final Map<UUID, Long> SIZES = new java.util.HashMap<>();
    private static long cachedBytes;
    private static final Map<UUID, Recording> PENDING = new LinkedHashMap<>();

    // The newest recording always stays, however big
    private static synchronized void cache(Recording recording) {
        Long old = SIZES.put(recording.id, recording.estimatedBytes());
        cachedBytes += SIZES.get(recording.id) - (old == null ? 0 : old);
        CACHE.put(recording.id, recording);
        var it = CACHE.keySet().iterator();
        while (cachedBytes > CACHE_BYTES && CACHE.size() > 1) {
            UUID eldest = it.next();
            it.remove();
            cachedBytes -= SIZES.remove(eldest);
        }
    }

    public static void start(MinecraftServer server) {
        dir = server.getWorldPath(LevelResource.ROOT).resolve("panda-recordable-discs");
        writer = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "PandaRecordableDiscs writer");
            t.setDaemon(true);
            return t;
        });
    }

    public static void stop() {
        if (writer != null) {
            writer.shutdown();
            try {
                writer.awaitTermination(30, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }
    }

    private static Path file(UUID id) {
        return dir.resolve(id + ".rec");
    }

    public static synchronized void save(Recording recording) {
        cache(recording);
        PENDING.put(recording.id, recording);
        writer.execute(() -> {
            try {
                recording.write(file(recording.id));
            } catch (IOException e) {
                PandaRecordableDiscs.LOGGER.error("Could not save recording {}", recording.id, e);
            }
            synchronized (RecordingStore.class) {
                PENDING.remove(recording.id);
            }
        });
    }

    private static final Map<UUID, java.util.concurrent.CompletableFuture<Recording>> LOADING = new java.util.HashMap<>();

    // Read on the writer thread so hopper clocks can't stall the server; null if missing or unreadable
    public static synchronized java.util.concurrent.CompletableFuture<Recording> load(UUID id) {
        Recording cached = CACHE.get(id);
        if (cached == null) {
            cached = PENDING.get(id);
        }
        if (cached != null) {
            return java.util.concurrent.CompletableFuture.completedFuture(cached);
        }
        return LOADING.computeIfAbsent(id, key -> java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            Recording recording = get(key);
            synchronized (RecordingStore.class) {
                LOADING.remove(key);
            }
            return recording;
        }, writer));
    }

    private static Recording get(UUID id) {
        synchronized (RecordingStore.class) {
            Recording recording = CACHE.get(id);
            if (recording == null) {
                recording = PENDING.get(id);
            }
            if (recording != null) {
                return recording;
            }
        }
        Path file = file(id);
        if (!Files.exists(file)) {
            return null;
        }
        try {
            Recording recording = Recording.read(id, file);
            synchronized (RecordingStore.class) {
                cache(recording);
            }
            return recording;
        } catch (IOException e) {
            PandaRecordableDiscs.LOGGER.error("Could not read recording {}", id, e);
            return null;
        }
    }

    public static synchronized Recording.Header header(UUID id) {
        Recording recording = CACHE.get(id);
        if (recording == null) {
            recording = PENDING.get(id);
        }
        if (recording != null) {
            return new Recording.Header(recording.author, recording.lengthTicks);
        }
        Path file = file(id);
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return Recording.readHeader(file);
        } catch (IOException e) {
            return null;
        }
    }
}

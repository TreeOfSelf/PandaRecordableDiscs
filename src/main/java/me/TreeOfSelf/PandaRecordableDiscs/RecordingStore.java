package me.TreeOfSelf.PandaRecordableDiscs;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

// world/panda-recordable-discs/<id>.rec, gzip; copies of a disc share one file
public class RecordingStore {
    private static final long CACHE_BYTES = 256L << 20;
    private static Path dir;
    private static ExecutorService reader;
    private static ExecutorService writer;
    // Most recently used recordings
    private static final LinkedHashMap<UUID, Recording> CACHE = new LinkedHashMap<>(16, 0.75f, true);
    private static final Map<UUID, Long> SIZES = new java.util.HashMap<>();
    private static long cachedBytes;

    // Recordings whose voices are still being mixed or written
    private record Pending(Recording.Header header, CompletableFuture<Recording> recording) {
    }

    private static final Map<UUID, Pending> PENDING = new java.util.HashMap<>();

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
        reader = thread("reader");
        writer = thread("writer");
    }

    private static ExecutorService thread(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "PandaRecordableDiscs " + name);
            t.setDaemon(true);
            return t;
        });
    }

    public static void stop() {
        if (reader != null) {
            reader.shutdown();
        }
        if (writer != null) {
            writer.shutdown();
            try {
                writer.awaitTermination(60, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }
    }

    private static Path file(UUID id) {
        return dir.resolve(id + ".rec");
    }

    // Mixing the voices takes a moment, so finish runs off the server thread
    public static synchronized void save(UUID id, Recording.Header header, Supplier<Recording> finish) {
        CompletableFuture<Recording> future = new CompletableFuture<>();
        PENDING.put(id, new Pending(header, future));
        writer.execute(() -> {
            Recording recording = null;
            try {
                recording = finish.get();
                recording.write(file(id));
            } catch (IOException | RuntimeException | LinkageError e) {
                PandaRecordableDiscs.LOGGER.error("Could not save recording {}", id, e);
            }
            synchronized (RecordingStore.class) {
                if (recording != null) {
                    cache(recording);
                }
                PENDING.remove(id);
            }
            future.complete(recording);
        });
    }

    private static final Map<UUID, CompletableFuture<Recording>> LOADING = new java.util.HashMap<>();

    // Read off the server thread so hopper clocks can't stall the server; null if missing or unreadable
    public static synchronized CompletableFuture<Recording> load(UUID id) {
        Recording cached = CACHE.get(id);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        Pending pending = PENDING.get(id);
        if (pending != null) {
            return pending.recording();
        }
        return LOADING.computeIfAbsent(id, key -> CompletableFuture.supplyAsync(() -> {
            Recording recording = read(key);
            synchronized (RecordingStore.class) {
                if (recording != null) {
                    cache(recording);
                }
                LOADING.remove(key);
            }
            return recording;
        }, reader));
    }

    private static Recording read(UUID id) {
        Path file = file(id);
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return Recording.read(id, file);
        } catch (IOException | RuntimeException e) {
            PandaRecordableDiscs.LOGGER.error("Could not read recording {}", id, e);
            return null;
        }
    }

    public static synchronized Recording.Header header(UUID id) {
        Recording recording = CACHE.get(id);
        if (recording != null) {
            return new Recording.Header(recording.author, recording.lengthTicks);
        }
        Pending pending = PENDING.get(id);
        if (pending != null) {
            return pending.header();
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

package dev.techmines.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Atomic JSON persistence with a rolling .bak and quarantine of corrupted files. */
public final class JsonStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private JsonStorage() {}

    public static <T> T load(Path file, Class<T> type, Supplier<T> def, Consumer<String> log) {
        T v = read(file, type, log);
        if (v != null) return v;
        if (Files.exists(file)) {
            try {
                Path q = file.resolveSibling(file.getFileName() + ".corrupt-" + System.currentTimeMillis());
                Files.move(file, q, StandardCopyOption.REPLACE_EXISTING);
                log.accept("Corrupted file moved aside: " + q.getFileName());
            } catch (IOException e) { log.accept("Could not quarantine " + file + ": " + e.getMessage()); }
        }
        Path bak = bak(file);
        if (Files.exists(bak)) {
            v = read(bak, type, log);
            if (v != null) { log.accept("Recovered " + file.getFileName() + " from backup"); save(file, v, log); return v; }
        }
        return def.get();
    }

    public static void save(Path file, Object data, Consumer<String> log) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(data), StandardCharsets.UTF_8);
            if (Files.exists(file)) Files.copy(file, bak(file), StandardCopyOption.REPLACE_EXISTING);
            try { Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException e) {
            log.accept("Failed to save " + file.getFileName() + ": " + e.getMessage());
        }
    }

    private static Path bak(Path f) { return f.resolveSibling(f.getFileName() + ".bak"); }

    private static <T> T read(Path file, Class<T> type, Consumer<String> log) {
        if (!Files.exists(file)) return null;
        try {
            return GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), type);
        } catch (Exception e) {
            log.accept("Could not read " + file.getFileName() + ": " + e.getMessage());
            return null;
        }
    }
}

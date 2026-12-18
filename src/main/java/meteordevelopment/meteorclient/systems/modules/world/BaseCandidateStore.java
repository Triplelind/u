/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** Local, bounded observations scoped to a specific world and dimension. */
final class BaseCandidateStore {
    private static final int VERSION = 1, LIMIT = 256, MAX_BYTES = 131072;
    private static final Gson GSON = new Gson();
    private final Path file;

    BaseCandidateStore(Path directory, String world, String dimension) {
        if (world.isBlank() || dimension.isBlank()) throw new IllegalArgumentException("world and dimension required");
        try {
            byte[] key = (world.length() + ":" + world + dimension).getBytes(StandardCharsets.UTF_8);
            file = directory.resolve(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key)) + ".json");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    List<BaseCandidateHistory.Candidate> read() throws IOException {
        if (!Files.exists(file)) return List.of();
        byte[] bytes;
        try (var input = Files.newInputStream(file)) { bytes = input.readNBytes(MAX_BYTES + 1); }
        if (bytes.length > MAX_BYTES) throw new IOException("Clue cache exceeds size limit");
        try {
            JsonElement parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            JsonObject root = parsed.getAsJsonObject();
            if (integer(root, "version") != VERSION || !root.has("candidates")) throw new IllegalArgumentException("invalid cache version");
            JsonArray data = root.getAsJsonArray("candidates");
            if (data.size() > LIMIT) throw new IllegalArgumentException("too many clues");
            List<BaseCandidateHistory.Candidate> result = new ArrayList<>();
            Set<ChunkPos> seen = new HashSet<>();
            for (JsonElement item : data) {
                JsonObject entry = item.getAsJsonObject();
                int x = integer(entry, "x"), y = integer(entry, "y"), z = integer(entry, "z"), score = integer(entry, "score");
                if (score < 0 || !entry.get("evidence").isJsonPrimitive() || !entry.get("evidence").getAsJsonPrimitive().isString()
                    || !entry.get("preview").isJsonPrimitive() || !entry.get("preview").getAsJsonPrimitive().isBoolean()) {
                    throw new IllegalArgumentException("invalid clue");
                }
                var evidence = BaseCandidateHistory.Evidence.valueOf(entry.get("evidence").getAsString());
                ChunkPos chunk = new ChunkPos(x >> 4, z >> 4);
                if (!seen.add(chunk)) throw new IllegalArgumentException("duplicate chunk");
                result.add(new BaseCandidateHistory.Candidate(chunk, new BlockPos(x, y, z), evidence, score, entry.get("preview").getAsBoolean()));
            }
            return List.copyOf(result);
        } catch (RuntimeException e) {
            throw new IOException("Invalid clue cache", e);
        }
    }

    void write(List<BaseCandidateHistory.Candidate> entries) throws IOException {
        if (entries.size() > LIMIT) throw new IOException("Too many clues");
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        JsonArray data = new JsonArray();
        for (var candidate : entries) {
            JsonObject entry = new JsonObject();
            entry.addProperty("x", candidate.pos().getX()); entry.addProperty("y", candidate.pos().getY()); entry.addProperty("z", candidate.pos().getZ());
            entry.addProperty("score", candidate.score()); entry.addProperty("evidence", candidate.evidence().name()); entry.addProperty("preview", candidate.preview());
            data.add(entry);
        }
        root.add("candidates", data);
        String contents = GSON.toJson(root);
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "clues-", ".tmp");
        try {
            Files.writeString(temp, contents, StandardCharsets.UTF_8);
            try { Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }

    private static int integer(JsonObject object, String name) {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
            || !value.getAsString().matches("-?(0|[1-9][0-9]{0,9})")) throw new IllegalArgumentException("invalid integer");
        return Integer.parseInt(value.getAsString());
    }
}

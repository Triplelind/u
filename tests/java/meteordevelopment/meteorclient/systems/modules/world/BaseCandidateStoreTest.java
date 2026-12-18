/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

public final class BaseCandidateStoreTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("chunk-insights-cache-test-");
        try {
            var first = new BaseCandidateStore(dir, "server:example", "minecraft:overworld");
            var otherWorld = new BaseCandidateStore(dir, "server:other", "minecraft:overworld");
            var otherDimension = new BaseCandidateStore(dir, "server:example", "minecraft:the_nether");
            check(first.read().isEmpty(), "new world starts with no observations");
            var old = new BaseCandidateHistory.Candidate(new ChunkPos(-1, 1), new BlockPos(-3, -40, 20), BaseCandidateHistory.Evidence.BOUNDARY_FARM, 3, false);
            var preview = new BaseCandidateHistory.Candidate(new ChunkPos(2, -1), new BlockPos(35, 64, -1), BaseCandidateHistory.Evidence.STORAGE, 5, true);
            first.write(List.of(old, preview));
            check(first.read().equals(List.of(old, preview)), "positions, evidence, order and preview round trip");
            check(otherWorld.read().isEmpty() && otherDimension.read().isEmpty(), "worlds and dimensions cannot share a cache");
            var framedA = new BaseCandidateStore(dir, "a", "bc");
            var framedB = new BaseCandidateStore(dir, "ab", "c");
            framedA.write(List.of(old));
            check(framedB.read().isEmpty(), "world and dimension boundaries are unambiguous");
            first.write(List.of(preview));
            check(first.read().equals(List.of(preview)), "replacement removes old entries");
            first.write(List.of());
            check(first.read().isEmpty(), "clearing the cache stays cleared");
            first.write(List.of(preview));
            Path cache;
            try (var files = Files.list(dir)) {
                cache = files.filter(p -> {
                    try { return Files.readString(p).contains("STORAGE"); } catch (IOException e) { throw new RuntimeException(e); }
                }).findFirst().orElseThrow();
            }
            String broken = "{\"version\":1,\"candidates\":[{\"x\":1}]}";
            Files.writeString(cache, broken, StandardCharsets.UTF_8);
            try { first.read(); throw new AssertionError("invalid cache accepted"); } catch (IOException expected) { }
            check(Files.readString(cache).equals(broken), "failed reads never overwrite the original cache");
            Files.writeString(cache, "x".repeat(131073), StandardCharsets.UTF_8);
            try { first.read(); throw new AssertionError("oversized cache accepted"); } catch (IOException expected) { }
            try (var files = Files.list(dir)) { check(files.noneMatch(p -> p.toString().endsWith(".tmp")), "temporary writes are cleaned up"); }
        } finally {
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

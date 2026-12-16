/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems;

import net.minecraft.ReportedException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Keeps one previous readable NBT save, scoped to the same settings or profile directory. */
final class SettingsFile {
    record Load(CompoundTag tag, Path source) {}

    private SettingsFile() {}

    static Path previous(Path file) {
        return file.resolveSibling(file.getFileName() + ".previous");
    }

    static Load load(Path file) throws IOException {
        try {
            // A missing primary is intentional (for example, a user reset the file).
            return new Load(NbtIo.read(file), file);
        } catch (IOException | ReportedException primaryFailure) {
            Path previous = previous(file);
            try {
                CompoundTag tag = NbtIo.read(previous);
                if (tag != null) return new Load(tag, previous);
            } catch (IOException | ReportedException backupFailure) {
                primaryFailure.addSuppressed(backupFailure);
            }
            throw primaryFailure;
        }
    }

    static void save(Path file, CompoundTag tag) throws IOException {
        Path folder = file.getParent();
        Files.createDirectories(folder);
        Path pending = Files.createTempFile(folder, file.getFileName().toString(), ".tmp");
        try {
            NbtIo.write(tag, pending);
            if (!Files.notExists(file)) {
                if (Files.mismatch(file, pending) == -1) return;
                snapshot(file);
            }
            replace(pending, file);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static void snapshot(Path file) throws IOException {
        Path snapshot = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".damaged.nbt");
        boolean keepSnapshot = false;
        try {
            // Keep this file private and verify the exact bytes we are retaining.
            try (var in = Files.newInputStream(file); var out = Files.newOutputStream(snapshot)) {
                in.transferTo(out);
            }
            try {
                NbtIo.read(snapshot);
            } catch (IOException | ReportedException unreadable) {
                // Never rotate unreadable bytes into the previous slot. Keep them for manual recovery.
                keepSnapshot = true;
                return;
            }
            replace(snapshot, previous(file));
        } finally {
            if (!keepSnapshot) Files.deleteIfExists(snapshot);
        }
    }

    private static void replace(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException _) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}

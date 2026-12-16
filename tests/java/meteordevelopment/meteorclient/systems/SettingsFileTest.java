package meteordevelopment.meteorclient.systems;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class SettingsFileTest {
    public static void main(String[] args) throws IOException {
        Path dir = Files.createTempDirectory("project-u-settings-");
        try {
            Path file = dir.resolve("modules.nbt");
            Path previous = SettingsFile.previous(file);
            CompoundTag first = tag("legacy release");
            CompoundTag second = tag("new release");

            // Existing settings files must work without a format migration.
            NbtIo.write(first, file);
            check(SettingsFile.load(file).tag().equals(first), "load the old plain NBT format");
            check(!Files.exists(previous), "reading a healthy file must not create a backup");

            SettingsFile.save(file, second);
            SettingsFile.save(file, second);
            check(NbtIo.read(file).equals(second), "Minecraft still reads the primary file");
            check(NbtIo.read(previous).equals(first), "an identical save must not overwrite the previous version");

            byte[] truncated = {10, 0};
            Files.write(file, truncated);
            var recovered = SettingsFile.load(file);
            check(recovered.tag().equals(first) && recovered.source().equals(previous), "recover the preceding readable save");
            check(Files.size(file) == truncated.length, "loading must leave the damaged primary untouched");

            SettingsFile.save(file, recovered.tag());
            check(SettingsFile.load(file).source().equals(file), "saving recovered settings must repair the primary");
            check(NbtIo.read(previous).equals(first), "damaged bytes must not replace a healthy backup");
            try (var files = Files.list(dir)) {
                var archives = files.filter(p -> p.getFileName().toString().endsWith(".damaged.nbt")).toList();
                check(archives.size() == 1 && Files.mismatch(archives.getFirst(), file) != -1
                    && java.util.Arrays.equals(Files.readAllBytes(archives.getFirst()), truncated), "archive the original bytes");
            }

            Path profile = dir.resolve("profile").resolve(file.getFileName());
            SettingsFile.save(profile, second);
            check(!Files.exists(SettingsFile.previous(profile)), "backup is local to its profile");
            check(SettingsFile.load(profile).tag().equals(second), "profile save does not depend on global preferences");

            Files.delete(file);
            check(SettingsFile.load(file).tag() == null, "missing primary still permits a deliberate reset");
            Files.write(file, truncated);
            Files.write(previous, new byte[] {0});
            try {
                SettingsFile.load(file);
                throw new AssertionError("a damaged backup must not appear to recover settings");
            } catch (IOException expected) {
                check(expected.getSuppressed().length == 1 && Files.size(file) == truncated.length,
                    "preserve both inputs and report both failures");
            }
            try (var files = Files.walk(dir)) {
                check(files.noneMatch(p -> p.toString().endsWith(".tmp")), "no staged file should remain");
            }
        } finally {
            try (var files = Files.walk(dir)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static CompoundTag tag(String label) {
        var tag = new CompoundTag();
        tag.putString("label", label);
        return tag;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

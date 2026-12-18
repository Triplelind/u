/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Records only values changed by the preset and restores them in reverse order. */
final class RaidViewSession {
    private final List<Runnable> undo = new ArrayList<>();

    <T> void set(Supplier<T> read, Consumer<T> write, T target) {
        T before = read.get();
        if (Objects.equals(before, target)) return;
        // Add before writing so a setter that changes state and then throws can still be rolled back.
        undo.add(() -> { if (Objects.equals(read.get(), target)) write.accept(before); });
        write.accept(target);
    }

    void restore() {
        RuntimeException failure = null;
        for (int i = undo.size() - 1; i >= 0; i--) {
            try { undo.get(i).run(); }
            catch (RuntimeException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        undo.clear();
        if (failure != null) throw failure;
    }
}

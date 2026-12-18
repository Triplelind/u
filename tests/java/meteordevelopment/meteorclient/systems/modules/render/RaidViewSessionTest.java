/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public final class RaidViewSessionTest {
    public static void main(String[] args) {
        var camera = new AtomicReference<>(false);
        var wallHack = new AtomicReference<>(true);
        var view = new AtomicReference<>("storage");
        List<String> actions = new ArrayList<>();
        var session = new RaidViewSession();
        session.set(view::get, v -> { actions.add("view:" + v); view.set(v); }, "activity");
        session.set(wallHack::get, v -> { actions.add("wall:" + v); wallHack.set(v); }, false);
        session.set(camera::get, v -> { actions.add("camera:" + v); camera.set(v); }, true);
        check(view.get().equals("activity") && !wallHack.get() && camera.get(), "preset sets deterministic values");
        actions.clear();
        view.set("underground"); // User changed the setting while the preset was active.
        session.restore();
        check(!camera.get() && wallHack.get() && view.get().equals("underground"), "restores owned changes while preserving user edits");
        check(actions.equals(List.of("camera:false", "wall:true")), "restoration happens in reverse order");
        session.restore();
        check(actions.size() == 2, "restoration is idempotent");

        var broken = new AtomicReference<>(false);
        var retry = new RaidViewSession();
        try {
            retry.set(broken::get, value -> { broken.set(value); if (value) throw new IllegalStateException("failure"); }, true);
            throw new AssertionError("setter failure was swallowed");
        } catch (IllegalStateException expected) { retry.restore(); }
        check(!broken.get(), "a setter that mutates and throws can be rolled back");

        var unchanged = new AtomicReference<>(true);
        var noChange = new RaidViewSession();
        noChange.set(unchanged::get, value -> { throw new AssertionError("unchanged value written"); }, true);
        noChange.restore();
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.world.level.chunk.DataLayer;

import java.util.BitSet;
import java.util.List;

public final class UnloadedLightReportsTest {
    public static void main(String[] args) {
        byte[] light = new byte[2048];
        light[0] = (byte) 0xf3;
        light[17] = 0x10;
        byte[] dark = new byte[2048];
        BitSet dataMask = bits(1, 3);
        BitSet emptyMask = bits(0, 2, 3);
        var result = UnloadedLightReports.decode(dataMask, emptyMask, List.of(light, dark), -5, 5, 20);
        check(result.sectionsUsed() == 4, "all reported sections count toward the budget");
        check(result.sections().equals(List.of(
            new UnloadedLightReports.Section(-5, 0, 0),
            new UnloadedLightReports.Section(-4, 3, 15),
            new UnloadedLightReports.Section(-3, 0, 0),
            new UnloadedLightReports.Section(-2, 0, 0))), "mask order, negative Y, empty and data precedence");
        DataLayer vanilla = new DataLayer(light);
        int lit = 0, maximum = 0;
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int value = vanilla.get(x, y, z);
            if (value != 0) lit++;
            maximum = Math.max(maximum, value);
        }
        check(result.sections().get(1).litCells() == lit && result.sections().get(1).maximum() == maximum,
            "summary agrees with Minecraft's DataLayer decoding");
        var capped = UnloadedLightReports.decode(dataMask, emptyMask, List.of(light, dark), -5, 5, 2);
        check(capped.sectionsUsed() == 2 && capped.sections().size() == 2, "section budget stops further work");
        check(UnloadedLightReports.decode(dataMask, emptyMask, List.of(light, dark), -5, 5, 0).sections().isEmpty(),
            "zero budget does no work");
        var invalid = UnloadedLightReports.decode(bits(0, 1, 3), bits(), List.of(new byte[2], light), 7, 3, 10);
        check(invalid.sections().equals(List.of(new UnloadedLightReports.Section(8, 3, 15))),
            "invalid payload consumes its own array without shifting later data; out-of-range bit ignored");
        var missing = UnloadedLightReports.decode(bits(0, 1), bits(), List.of(light), 0, 3, 10);
        check(missing.sections().equals(List.of(new UnloadedLightReports.Section(0, 3, 15))),
            "truncated payload cannot create a false report");
        check(UnloadedLightReports.decode(bits(), bits(2), List.of(), -4, 2, 10).sections().isEmpty(),
            "ignore sections outside the light engine range");
    }

    private static BitSet bits(int... values) {
        BitSet bits = new BitSet();
        for (int value : values) bits.set(value);
        return bits;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

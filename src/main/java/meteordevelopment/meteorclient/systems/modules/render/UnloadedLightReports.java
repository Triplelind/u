/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Summarizes received block-light sections without inferring the light source. */
final class UnloadedLightReports {
    static final int BYTES_PER_SECTION = 2048;

    static Result decode(BitSet dataMask, BitSet emptyMask, List<byte[]> data, int minSection, int sectionCount, int budget) {
        List<Section> sections = new ArrayList<>();
        int used = 0;
        int dataIndex = 0;
        // Vanilla maps mask bit zero to the light engine's minimum section, including padding.
        for (int bit = 0; bit < sectionCount && used < budget; bit++) {
            boolean hasData = dataMask.get(bit);
            if (!hasData && !emptyMask.get(bit)) continue;
            used++;
            if (hasData) {
                // Array order follows set data bits. Vanilla gives data precedence over the empty mask.
                if (dataIndex >= data.size()) break;
                byte[] bytes = data.get(dataIndex++);
                if (bytes == null || bytes.length != BYTES_PER_SECTION) continue;
                int lit = 0, max = 0;
                for (byte value : bytes) {
                    int low = value & 15;
                    int high = (value & 255) >>> 4;
                    if (low != 0) lit++;
                    if (high != 0) lit++;
                    max = Math.max(max, Math.max(low, high));
                }
                sections.add(new Section(minSection + bit, lit, max));
            } else {
                sections.add(new Section(minSection + bit, 0, 0));
            }
        }
        return new Result(List.copyOf(sections), used);
    }

    record Section(int y, int litCells, int maximum) {}
    record Result(List<Section> sections, int sectionsUsed) {}
}

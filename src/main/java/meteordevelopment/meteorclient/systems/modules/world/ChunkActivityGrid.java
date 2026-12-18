/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

/** Converts scan state into display cells without interpreting missing data as empty terrain. */
final class ChunkActivityGrid {
    enum State { UNLOADED, SCANNING, PREVIEW, COMPLETE }
    record Cell(State state, int score, boolean storage) {}

    static Cell cell(boolean loaded, boolean current, boolean pending, boolean partial, int score, int storage) {
        if (!loaded) return new Cell(State.UNLOADED, 0, false);
        // Block entities from the current chunk can reveal storage before the terrain scan completes.
        if (current && partial && storage > 0) return new Cell(State.PREVIEW, 0, true);
        if (!current || pending || partial) return new Cell(State.SCANNING, 0, false);
        return new Cell(State.COMPLETE, Math.max(0, score), storage > 0);
    }

    static String text(Cell cell) {
        return switch (cell.state()) {
            case UNLOADED -> "?";
            case SCANNING -> ".";
            case PREVIEW -> "~";
            case COMPLETE -> cell.score() > 99 ? "+" : Integer.toString(cell.score());
        };
    }

    static int color(Cell cell, int threshold) {
        return switch (cell.state()) {
            case UNLOADED -> 0xFF272F39;
            case SCANNING -> 0xFF4A5869;
            case PREVIEW -> 0xFF296B78;
            case COMPLETE -> cell.score() == 0 ? 0xFF245361
                : cell.score() < Math.max(1, threshold) ? 0xFF417466 : 0xFF9A6334;
        };
    }
}

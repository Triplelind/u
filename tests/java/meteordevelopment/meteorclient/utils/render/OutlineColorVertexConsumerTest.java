/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

import com.mojang.blaze3d.vertex.VertexConsumer;

public final class OutlineColorVertexConsumerTest {
    public static void main(String[] args) {
        RecordingConsumer output = new RecordingConsumer();
        VertexConsumer first = new OutlineColorVertexConsumer(output, 0x80402010);
        first.addVertex(1, 2, 3).setColor(255, 255, 255, 255).setUv(0.25f, 0.75f);
        check(output.x == 1 && output.y == 2 && output.z == 3, "Vertex coordinates are preserved");
        check(output.color == 0x80402010, "RGBA input uses the captured outline color and alpha");
        check(output.u == 0.25f && output.v == 0.75f, "Texture coordinates are preserved");

        VertexConsumer second = new OutlineColorVertexConsumer(output, 0x20abcdef);
        second.setColor(0xffffffff);
        check(output.color == 0x20abcdef, "Packed color input uses the current entity's color");
        first.setColor(0);
        check(output.color == 0x80402010, "A later entity does not change an earlier captured color");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class RecordingConsumer implements VertexConsumer {
        float x, y, z, u, v;
        int color;

        @Override public VertexConsumer addVertex(float x, float y, float z) { this.x = x; this.y = y; this.z = z; return this; }
        @Override public VertexConsumer setColor(int red, int green, int blue, int alpha) { return setColor(alpha << 24 | red << 16 | green << 8 | blue); }
        @Override public VertexConsumer setColor(int color) { this.color = color; return this; }
        @Override public VertexConsumer setUv(float u, float v) { this.u = u; this.v = v; return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setUv3(float u, float v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
    }
}

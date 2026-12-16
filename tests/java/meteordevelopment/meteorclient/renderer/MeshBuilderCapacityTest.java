/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.renderer;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class MeshBuilderCapacityTest {
    public static void main(String[] args) throws Exception {
        MeshBuilder mesh = new MeshBuilder(MeteorVertexFormats.POS2, PrimitiveTopology.TRIANGLES);
        // One long text batch can exceed the original default allocation.
        mesh.ensureCapacity(4096, 6144);
        ByteBuffer vertices = buffer(mesh, "vertices");
        ByteBuffer indices = buffer(mesh, "indices");
        check(vertices.capacity() >= 4096 * 8 && indices.capacity() >= 6144 * 4, "first request was undersized");
        for (int i = 0; i < 1024; i++) {
            int a = mesh.vec2(i, 1).next(), b = mesh.vec2(i, 2).next();
            int c = mesh.vec2(i, 3).next(), d = mesh.vec2(i, 4).next();
            mesh.quad(a, b, c, d);
        }
        check(buffer(mesh, "vertices") == vertices && buffer(mesh, "indices") == indices, "writing allocated batch changed buffers");
        mesh.ensureCapacity(0, 0);
        check(buffer(mesh, "vertices") == vertices && buffer(mesh, "indices") == indices, "exactly full buffers grew");
        mesh.ensureCapacity(4, 6);
        ByteBuffer grownVertices = buffer(mesh, "vertices");
        ByteBuffer grownIndices = buffer(mesh, "indices");
        check(grownVertices != vertices && grownIndices != indices, "full buffers did not grow");
        check(grownVertices.order(ByteOrder.nativeOrder()).getFloat(1023 * 4 * 8) == 1023f, "vertex content lost during growth");
        check(grownIndices.order(ByteOrder.nativeOrder()).getInt((6144 - 1) * 4) == 4092, "index content lost during growth");
    }

    private static ByteBuffer buffer(MeshBuilder mesh, String name) throws Exception {
        Field field = MeshBuilder.class.getDeclaredField(name);
        field.setAccessible(true);
        return (ByteBuffer) field.get(mesh);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

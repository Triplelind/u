package meteordevelopment.meteorclient.utils.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import meteordevelopment.meteorclient.renderer.MeshBuilder;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class StorageMaskConsumerTest {
    public static void main(String[] args) throws Exception {
        System.setProperty("meteor.render.debug", "true");
        MeshBuilder mesh = new MeshBuilder(DefaultVertexFormat.POSITION_COLOR, PrimitiveTopology.TRIANGLES);
        MeshBuilderVertexConsumerProvider provider = new MeshBuilderVertexConsumerProvider(mesh);
        provider.setOffset(100, 0, 0);
        var first = provider.getBuffer(null);
        first.addVertex(1, 0, 0);
        first.addVertex(2, 0, 0);
        first.addVertex(3, 0, 0);
        check(mesh.getIndicesCount() == 0, "incomplete model has no geometry");

        provider.discardIncompleteQuad();
        provider.setOffset(200, 0, 0);
        var second = provider.getBuffer(null);
        for (int i = 0; i < 4; i++) second.addVertex(i, 0, 0);
        check(mesh.getIndicesCount() == 6, "next model emits one complete quad");
        Field field = MeshBuilder.class.getDeclaredField("vertices");
        field.setAccessible(true);
        ByteBuffer vertices = ((ByteBuffer) field.get(mesh)).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 4; i++) {
            check(vertices.getFloat(i * DefaultVertexFormat.POSITION_COLOR.getVertexSize()) == 200 + i,
                "quad contains only the next model's vertices");
        }
        provider.discardIncompleteQuad();
        check(mesh.getIndicesCount() == 6, "discarding an empty remainder preserves geometry");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}

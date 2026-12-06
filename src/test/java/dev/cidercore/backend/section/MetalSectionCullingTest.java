package dev.cidercore.backend.section;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.cidercore.api.section.SectionBuffer;
import dev.cidercore.api.section.SectionStats;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

class MetalSectionCullingTest {
    private static final int SIZE = 32;

    @Test
    void cullsSectionsBehindTheCamera() {
        MetalSectionDrawList list = new MetalSectionDrawList();
        list.clear();
        list.camera(state(lookingNorth()));
        SectionBuffer buffer = buffer();

        assertTrue(list.addCulled(buffer, 0, -16, 200, -300, SIZE, 1.0F, Float.MAX_VALUE), "in front");
        assertEquals(-1, list.addCulled(buffer, 0, -16, 200, 300, SIZE, 1.0F, Float.MAX_VALUE) ? 0 : -1, "behind");
        list.addCulled(buffer, 0, -16, 200, 400, SIZE, 1.0F, Float.MAX_VALUE);
        assertEquals(1, list.size);
        assertEquals(2, list.culled);
    }

    @Test
    void cullsBeyondTheDistanceBudget() {
        MetalSectionDrawList list = new MetalSectionDrawList();
        list.clear();
        list.camera(state(lookingNorth()));
        SectionBuffer buffer = buffer();
        assertTrue(list.addCulled(buffer, 0, -16, 200, -100, SIZE, 1.0F, 200.0F));
        assertEquals(-1, list.addCulled(buffer, 0, -16, 200, -900, SIZE, 1.0F, 200.0F) ? 0 : -1);
        assertEquals(1, list.size);
        assertEquals(1, list.culled);
    }

    @Test
    void picksTheLodLevelByDistance() {
        MetalSectionDrawList list = new MetalSectionDrawList();
        list.clear();
        list.camera(state(lookingNorth()));
        SectionBuffer near = buffer();
        SectionBuffer far = buffer();
        SectionBuffer[] levels = {near, far};
        float[] maxDistances = {100.0F, 1000.0F};

        assertEquals(0, list.addCulled(levels, 1, -16, 200, -50, SIZE, 1.0F, maxDistances));
        assertEquals(1, list.addCulled(levels, 1, -16, 200, -500, SIZE, 1.0F, maxDistances));
        assertEquals(1, list.addCulled(levels, 1, -16, 200, -1500, SIZE, 1.0F, maxDistances) < 0 ? 1 : -1, "beyond the last level");
        assertEquals(2, list.size);
        assertEquals(1, list.culled);
    }

    @Test
    void reportsCulledInStats() {
        MetalSectionDrawList list = new MetalSectionDrawList();
        list.clear();
        list.camera(state(lookingNorth()));
        list.addCulled(buffer(), 0, -16, 200, -50, SIZE, 1.0F, Float.MAX_VALUE);
        list.addCulled(buffer(), 0, -16, 200, 500, SIZE, 1.0F, Float.MAX_VALUE);
        list.stats(new SectionStats(list.size, list.culled, 1, list.size, 10L, 100L));
        assertEquals(1, list.stats().sections());
        assertEquals(1, list.stats().culled());
    }

    private static LevelRenderState state(Frustum frustum) {
        LevelRenderState state = new LevelRenderState();
        CameraRenderState camera = new CameraRenderState();
        camera.pos = new Vec3(0.0, 200.0, 0.0);
        camera.cullFrustum = frustum;
        state.cameraRenderState = camera;
        return state;
    }

    /** Camera at the origin looking towards -Z (MC's "north"), 70° vertical FOV. */
    private static Frustum lookingNorth() {
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70.0), 16.0F / 9.0F, 0.05F, 4096.0F);
        Matrix4f view = new Matrix4f().lookAt(0.0F, 0.0F, 0.0F, 0.0F, 0.0F, -1.0F, 0.0F, 1.0F, 0.0F);
        Frustum frustum = new Frustum(projection, view);
        frustum.prepare(0.0, 200.0, 0.0); // the cull frustum is offset to the camera position
        return frustum;
    }

    private static SectionBuffer buffer() {
        return new SectionBuffer() {
            @Override
            public int indexCount() {
                return 6;
            }

            @Override
            public int vertexStride() {
                return 28;
            }

            @Override
            public int vertexBytes() {
                return 112;
            }

            @Override
            public boolean isClosed() {
                return false;
            }
        };
    }
}

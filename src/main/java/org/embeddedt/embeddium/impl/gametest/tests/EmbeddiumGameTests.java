package org.embeddedt.embeddium.impl.gametest.tests;

import me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockOcclusionCache;
import me.jellysquid.mods.sodium.client.world.WorldSlice;
import me.jellysquid.mods.sodium.client.world.cloned.ClonedChunkSectionCache;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.embeddedt.embeddium.impl.gametest.content.TestRegistry;
import org.embeddedt.embeddium.impl.gametest.content.client.InstrumentingModelWrapper;
import org.embeddedt.embeddium.impl.gametest.util.TestUtils;

import me.jellysquid.mods.sodium.client.SodiumClientMod;
import me.jellysquid.mods.sodium.client.render.SodiumWorldRenderer;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.GpuOcclusionCuller;
import org.lwjgl.opengl.GL11C;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class EmbeddiumGameTests {
    private static void assertTrue(boolean condition, String failMessage) {
        if (!condition) {
            throw new GameTestAssertException(failMessage);
        }
    }

    private static void assertFalse(boolean condition, String failMessage) {
        if (condition) {
            throw new GameTestAssertException(failMessage);
        }
    }

    /**
     * Test that the hidesNeighborFace Forge extension is used correctly.
     */
    @GameTest
    public static void testBlockHidingNeighborFace(GameTestHelper helper) {
        BlockOcclusionCache cache = new BlockOcclusionCache();

        BlockPos selfPos = new BlockPos(2, 2, 2);
        BlockState selfState = TestRegistry.TEST_BLOCK.get().defaultBlockState();
        helper.setBlock(selfPos, selfState);
        helper.setBlock(selfPos.relative(Direction.EAST), Blocks.STONE);
        assertTrue(cache.shouldDrawSide(selfState, helper.getLevel(), helper.absolutePos(selfPos), Direction.EAST), "Did not show face of neighbor block as expected");
        helper.setBlock(selfPos.relative(Direction.EAST), selfState);
        assertFalse(cache.shouldDrawSide(selfState, helper.getLevel(), helper.absolutePos(selfPos), Direction.EAST), "Did not hide face of neighbor block as expected");
        helper.succeed();
    }

    /**
     * Test that blocks that mark themselves as isAir but still have a model or other logic are processed by the
     * renderer.
     */
    @GameTest
    public static void testFakeAirBlockRenders(GameTestHelper helper) {
        var fakeAirState = TestRegistry.NOT_AN_AIR_BLOCK.get().defaultBlockState();
        var airBlockModel = (InstrumentingModelWrapper<?>)Minecraft.getInstance().getModelManager().getBlockModelShaper().getBlockModel(fakeAirState);
        airBlockModel.resetCalledFlag();
        BlockPos selfPos = new BlockPos(2, 2, 2);
        // Place a non-air block in the same chunk section so that the section is not empty on the client
        helper.setBlock(selfPos.relative(Direction.DOWN), Blocks.OAK_PLANKS.defaultBlockState());
        // Place the fake air block
        helper.setBlock(selfPos, fakeAirState);
        TestUtils.clientBarrier();
        helper.succeedWhen(airBlockModel::hasBeenCalled);
    }

    /**
     * Two translucent quads that cut through each other are split before encoding, and the encoded vertex data and
     * the sort state match the split quads.
     */
    @GameTest
    public static void testTranslucentQuadSplitting(GameTestHelper helper) {
        var vertexType = me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats.COMPACT;
        var builder = new me.jellysquid.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder(vertexType, 1024, true);
        var material = me.jellysquid.mods.sodium.client.render.chunk.terrain.material.DefaultMaterials.TRANSLUCENT;
        try {
            builder.start(0);
            // a quad in the plane z = 8 and one in the plane x = 8, crossing at the center of the section
            builder.push(quad(4, 4, 8, 12, 4, 8, 12, 12, 8, 4, 12, 8), material);
            builder.push(quad(8, 4, 12, 8, 4, 4, 8, 12, 4, 8, 12, 12), material);
            var sortState = builder.getSortState();
            int vertices = builder.count();
            // the first quad is cut in two by the plane of the second; each half is then on one side of the second
            // quad, so the second quad stays whole
            assertTrue(vertices == 12, "Expected the first quad to be split in two, got " + vertices + " vertices");
            assertTrue(builder.slice().remaining() == vertices * vertexType.getVertexFormat().getStride(), "Encoded vertex data does not match the split quads");
            assertTrue(sortState != null && sortState.centers().length == 3 * 3, "Sort state does not describe the split quads");
            assertTrue(sortState.level() != org.embeddedt.embeddium.render.chunk.sorting.TranslucentQuadAnalyzer.Level.NONE, "Crossing quads were not sorted");
        } finally {
            builder.destroy();
        }
        helper.succeed();
    }

    private static me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder.Vertex[] quad(float... p) {
        var vertices = me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder.Vertex.uninitializedQuad();
        for (int i = 0; i < 4; i++) {
            vertices[i].x = p[i * 3];
            vertices[i].y = p[i * 3 + 1];
            vertices[i].z = p[i * 3 + 2];
            vertices[i].color = 0x80FFFFFF;
            vertices[i].u = 0.5f;
            vertices[i].v = 0.5f;
            vertices[i].light = 0x00F000F0;
        }
        return vertices;
    }

    /**
     * MC-227038 workaround: the big dripleaf must not hide the faces of its neighbors (e.g. the water around it).
     */
    @GameTest
    public static void testBigDripleafDoesNotOcclude(GameTestHelper helper) {
        assertFalse(Blocks.BIG_DRIPLEAF.defaultBlockState().canOcclude(), "Big dripleaf still occludes neighbor faces");
        helper.succeed();
    }

    /**
     * Rubidium-era mods (e.g. Connectedness) read biomes during meshing through WorldSlice#getBiomeAccess, looked up by
     * reflection. It must exist and agree with the client level.
     */
    @GameTest
    public static void testWorldSliceBiomeAccess(GameTestHelper helper) throws ReflectiveOperationException {
        var method = Class.forName("me.jellysquid.mods.sodium.client.world.WorldSlice").getMethod("getBiomeAccess");
        BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
        // A non-air block so the section is not empty once the client receives it
        helper.setBlock(new BlockPos(1, 0, 1), Blocks.STONE);
        // "" = passed, other text = failure; stays null until the client has the section
        var result = new AtomicReference<String>();
        var pending = new AtomicBoolean();
        helper.succeedWhen(() -> {
            String outcome = result.get();
            if (outcome == null) {
                if (pending.compareAndSet(false, true)) {
                    Minecraft.getInstance().execute(() -> {
                        try {
                            result.set(compareSliceBiome(method, pos));
                        } finally {
                            pending.set(false);
                        }
                    });
                }
                throw new GameTestAssertException("Waiting for the client to receive the test section");
            }
            assertTrue(outcome.isEmpty(), "WorldSlice biome access mismatch: " + outcome);
        });
    }

    private static String compareSliceBiome(java.lang.reflect.Method method, BlockPos pos) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return null;
        }
        var context = WorldSlice.prepare(level, SectionPos.of(pos), new ClonedChunkSectionCache(level));
        if (context == null) {
            return null; // section not on the client yet
        }
        var slice = new WorldSlice(level);
        slice.copyData(context);
        try {
            var access = (BiomeManager) method.invoke(slice);
            var expected = level.getBiome(pos);
            var actual = access.getBiome(pos);
            return expected.value() == actual.value() ? "" : "slice " + actual + " vs level " + expected;
        } catch (ReflectiveOperationException e) {
            return e.toString();
        }
    }

    /**
     * Turns on asynchronous occlusion culling (no renderer reload needed) and checks that the render lists are filled from
     * the cull thread without errors, then restores the option.
     */
    @GameTest(timeoutTicks = 600)
    public static void testAsyncOcclusionCulling(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 0, 1), Blocks.STONE);
        // 0 = not started, 1 = renderer reloaded with the option on, 2 = checked
        var stage = new AtomicInteger();
        var failure = new AtomicReference<String>();
        var pending = new AtomicBoolean();
        var originalValue = SodiumClientMod.options().performance.useAsyncOcclusionCulling;
        helper.succeedWhen(() -> {
            if (stage.get() < 2 && pending.compareAndSet(false, true)) {
                Minecraft.getInstance().execute(() -> {
                    try {
                        var renderer = SodiumWorldRenderer.instanceNullable();
                        if (renderer == null) {
                            return;
                        }
                        if (stage.get() == 0) {
                            SodiumClientMod.options().performance.useAsyncOcclusionCulling = true;
                            stage.set(1);
                            return;
                        }
                        int state = renderer.getAsyncOcclusionCullingState();
                        if (state == 0 || renderer.getVisibleChunkCount() == 0) {
                            return; // culler starts on the next frame, or nothing drawn from the cull thread yet
                        } else if (state != 1) {
                            failure.set("an async search failed, see log");
                        }
                        SodiumClientMod.options().performance.useAsyncOcclusionCulling = originalValue;
                        stage.set(2);
                    } finally {
                        pending.set(false);
                    }
                });
            }
            if (stage.get() < 2) {
                throw new GameTestAssertException("Waiting for chunks drawn with async occlusion culling");
            }
            assertTrue(failure.get() == null, String.valueOf(failure.get()));
        });
    }

    /**
     * Turns on GPU occlusion culling (no renderer reload needed) and waits until a test drawn on the GPU has been used
     * (read back, or in GPU-driven mode applied to draw commands without OpenGL errors), then restores the option. Passes without checking if the OpenGL context has no OpenGL 4.3.
     */
    @GameTest(timeoutTicks = 600)
    public static void testGpuOcclusionCulling(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 0, 1), Blocks.STONE);
        // 0 = not started, 1 = renderer reloaded with the option on, 2 = checked
        var stage = new AtomicInteger();
        var failure = new AtomicReference<String>();
        var pending = new AtomicBoolean();
        var originalValue = SodiumClientMod.options().performance.useGpuOcclusionCulling;
        helper.succeedWhen(() -> {
            if (stage.get() < 2 && pending.compareAndSet(false, true)) {
                Minecraft.getInstance().execute(() -> {
                    try {
                        var renderer = SodiumWorldRenderer.instanceNullable();
                        if (renderer == null) {
                            return;
                        }
                        if (stage.get() == 0) {
                            if (!GpuOcclusionCuller.isSupported()) {
                                stage.set(2);
                                return;
                            }
                            SodiumClientMod.options().performance.useGpuOcclusionCulling = true;
                            // forget older errors, so that only errors after this point fail the test
                            while (GL11C.glGetError() != GL11C.GL_NO_ERROR) { }
                            // automated tests run with flawless frames, which pause GPU occlusion culling
                            setFlawlessFrames(false);
                            stage.set(1);
                            return;
                        }
                        var culler = renderer.getGpuOcclusionCuller();
                        if (culler == null || culler.getLastTestedCount() == 0) {
                            return; // culler not created yet (next frame) or no result read back yet
                        }
                        if (GpuOcclusionCuller.isGpuDrivenSupported()) {
                            if (culler.getMode() != GpuOcclusionCuller.Mode.GPU_DRIVEN) {
                                failure.set("GPU-driven occlusion culling is supported but the culler reads results back");
                            } else {
                                var commands = culler.getDrawCommands();
                                if (commands == null || commands.getLastCheckedCount() == 0) {
                                    return; // no pass has drawn with the test yet
                                }
                                int glError = GL11C.glGetError();
                                if (glError != GL11C.GL_NO_ERROR) {
                                    failure.set("OpenGL error 0x" + Integer.toHexString(glError) + " after GPU-culled terrain draws");
                                }
                                SodiumClientMod.logger().info("GPU-driven occlusion test: {}", culler.getDebugString());
                            }
                        }
                        SodiumClientMod.options().performance.useGpuOcclusionCulling = originalValue;
                        setFlawlessFrames(true);
                        stage.set(2);
                    } finally {
                        pending.set(false);
                    }
                });
            }
            if (stage.get() < 2) {
                throw new GameTestAssertException("Waiting for a GPU occlusion test to be read back");
            }
            assertTrue(failure.get() == null, String.valueOf(failure.get()));
        });
    }

    private static void setFlawlessFrames(boolean active) {
        var controller = TestFlawlessFramesService.controller;
        if (controller != null) {
            controller.accept(active);
        }
    }
}

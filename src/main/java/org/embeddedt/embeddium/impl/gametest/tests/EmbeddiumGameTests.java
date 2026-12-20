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
     * Turns on asynchronous occlusion culling, reloads the renderer and checks that the render lists are filled from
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
                            Minecraft.getInstance().levelRenderer.allChanged();
                            stage.set(1);
                            return;
                        }
                        int state = renderer.getAsyncOcclusionCullingState();
                        if (state != 1) {
                            failure.set(state == 0 ? "renderer did not start the async culler" : "an async search failed, see log");
                        } else if (renderer.getVisibleChunkCount() == 0) {
                            return; // nothing drawn from the cull thread yet
                        }
                        SodiumClientMod.options().performance.useAsyncOcclusionCulling = originalValue;
                        Minecraft.getInstance().levelRenderer.allChanged();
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
     * Turns on GPU occlusion culling, reloads the renderer and waits until a test drawn on the GPU has been read back,
     * then restores the option. Passes without checking if the OpenGL context has no OpenGL 4.3.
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
                            // automated tests run with flawless frames, which pause GPU occlusion culling
                            setFlawlessFrames(false);
                            Minecraft.getInstance().levelRenderer.allChanged();
                            stage.set(1);
                            return;
                        }
                        var culler = renderer.getGpuOcclusionCuller();
                        if (culler == null) {
                            failure.set("renderer did not start the GPU occlusion culler, see log");
                        } else if (culler.getLastTestedCount() == 0) {
                            return; // no result read back yet
                        }
                        SodiumClientMod.options().performance.useGpuOcclusionCulling = originalValue;
                        setFlawlessFrames(true);
                        Minecraft.getInstance().levelRenderer.allChanged();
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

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

import java.util.concurrent.atomic.AtomicBoolean;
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
}

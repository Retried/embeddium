package org.embeddedt.embeddium.compat.flywheel;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.fml.loading.LoadingModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collection;
import java.util.List;

/**
 * Embeddium: hands block entities that Flywheel 0.6 (Create's renderer on 1.19.2) draws with instancing over to
 * Flywheel while a chunk section is built.
 *
 * <p>Flywheel 0.6 learns about such block entities only from the chunk rebuild: vanilla's through its own mixin, and
 * Rubidium's through a mixin into {@code me.jellysquid.mods.sodium.client.render.chunk.tasks.ChunkRenderRebuildTask},
 * a class Embeddium no longer has. Without this, those block entities were neither instanced nor drawn by their
 * renderer (which steps aside when instancing is on), so e.g. Create's curved train tracks, shafts and cogs were
 * invisible.</p>
 *
 * <p>Flywheel is not a compile dependency, its methods are looked up once. Supports the 0.6.9+ API
 * ({@code InstancedRenderDispatcher.tryAddBlockEntity}) and the older one of 0.6.8.</p>
 */
public final class FlywheelCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("Embeddium-FlywheelCompat");

    private static final boolean ENABLED;

    // 0.6.9+: boolean tryAddBlockEntity(BlockEntity), true if the block entity's renderer must be skipped
    private static final MethodHandle TRY_ADD;

    // 0.6.8 and older
    private static final MethodHandle CAN_USE_INSTANCING; // boolean Backend.canUseInstancing(Level)
    private static final MethodHandle CAN_INSTANCE; // boolean InstancedRenderRegistry.canInstance(BlockEntityType)
    private static final MethodHandle SHOULD_SKIP_RENDER; // boolean InstancedRenderRegistry.shouldSkipRender(BlockEntity)
    private static final MethodHandle GET_BLOCK_ENTITIES; // InstanceManager InstancedRenderDispatcher.getBlockEntities(LevelAccessor)
    private static final MethodHandle QUEUE_ADD_ALL; // void InstanceManager.queueAddAll(Collection)

    static {
        MethodHandle tryAdd = null, canUse = null, canInstance = null, skip = null, getBEs = null, queueAddAll = null;
        boolean enabled = false;

        if (LoadingModList.get().getModFileById("flywheel") != null) {
            try {
                var lookup = MethodHandles.publicLookup();
                Class<?> dispatcher = Class.forName("com.jozufozu.flywheel.backend.instancing.InstancedRenderDispatcher");

                try {
                    tryAdd = lookup.findStatic(dispatcher, "tryAddBlockEntity", MethodType.methodType(boolean.class, BlockEntity.class));
                    enabled = true;
                } catch (NoSuchMethodException e) {
                    Class<?> backend = Class.forName("com.jozufozu.flywheel.backend.Backend");
                    Class<?> registry = Class.forName("com.jozufozu.flywheel.backend.instancing.InstancedRenderRegistry");
                    Class<?> manager = Class.forName("com.jozufozu.flywheel.backend.instancing.InstanceManager");

                    canUse = lookup.findStatic(backend, "canUseInstancing", MethodType.methodType(boolean.class, Level.class));
                    canInstance = lookup.findStatic(registry, "canInstance", MethodType.methodType(boolean.class, BlockEntityType.class));
                    skip = lookup.findStatic(registry, "shouldSkipRender", MethodType.methodType(boolean.class, BlockEntity.class));
                    getBEs = lookup.findStatic(dispatcher, "getBlockEntities", MethodType.methodType(manager, LevelAccessor.class));
                    queueAddAll = lookup.findVirtual(manager, "queueAddAll", MethodType.methodType(void.class, Collection.class));
                    enabled = true;
                }
            } catch (Throwable t) {
                LOGGER.error("Flywheel is installed, but its block entity instancing API was not found. Instanced block entities may be invisible.", t);
                enabled = false;
            }
        }

        ENABLED = enabled;
        TRY_ADD = tryAdd;
        CAN_USE_INSTANCING = canUse;
        CAN_INSTANCE = canInstance;
        SHOULD_SKIP_RENDER = skip;
        GET_BLOCK_ENTITIES = getBEs;
        QUEUE_ADD_ALL = queueAddAll;

        if (ENABLED) {
            LOGGER.info("Flywheel block entity instancing hooked ({} API)", TRY_ADD != null ? "0.6.9+" : "0.6.8");
        }
    }

    private FlywheelCompat() {
    }

    /**
     * Called for each block entity with a renderer while a chunk section is built.
     *
     * @return True if Flywheel draws the block entity itself, so it must not be added to the section's block entities
     */
    public static boolean addAndFilterBlockEntity(BlockEntity blockEntity) {
        if (!ENABLED) {
            return false;
        }

        try {
            if (TRY_ADD != null) {
                return (boolean) TRY_ADD.invokeExact(blockEntity);
            }

            Level level = blockEntity.getLevel();

            if (level == null || !(boolean) CAN_USE_INSTANCING.invokeExact(level)) {
                return false;
            }

            if ((boolean) CAN_INSTANCE.invokeExact((BlockEntityType<?>) blockEntity.getType())) {
                Object manager = GET_BLOCK_ENTITIES.invoke((LevelAccessor) level);
                QUEUE_ADD_ALL.invoke(manager, (Collection<?>) List.of(blockEntity));
            }

            return (boolean) SHOULD_SKIP_RENDER.invokeExact(blockEntity);
        } catch (Throwable t) {
            LOGGER.error("Failed to pass block entity {} to Flywheel", blockEntity, t);
            return false;
        }
    }
}

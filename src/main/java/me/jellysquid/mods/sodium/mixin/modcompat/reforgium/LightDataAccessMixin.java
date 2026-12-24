package me.jellysquid.mods.sodium.mixin.modcompat.reforgium;

import me.jellysquid.mods.sodium.client.model.light.data.LightDataAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Adds the {@code long} accessors that {@link LightDataAccess} has in Rubidium and in the official Embeddium for 1.19.2.
 * Reforgium's non-terrain renderer (falling blocks, pistons, ...) calls them, and extends the class with its own cache
 * that overrides {@code long get(int, int, int)} and calls {@code long compute(int, int, int)}.
 * <p>
 * They differ from the current methods only in the return type. The JVM allows that but Java source does not, which is
 * why they are merged in by a mixin. The words are read with the {@code long} unpack methods in {@link LightDataAccess}.
 */
@Mixin(value = LightDataAccess.class, remap = false)
public abstract class LightDataAccessMixin {
    @Shadow(prefix = "shadow$")
    public abstract int shadow$get(int x, int y, int z);

    @Shadow(prefix = "shadow$")
    protected abstract int shadow$compute(int x, int y, int z);

    public long get(int x, int y, int z, Direction d1, Direction d2) {
        return this.get(x + d1.getStepX() + d2.getStepX(),
                y + d1.getStepY() + d2.getStepY(),
                z + d1.getStepZ() + d2.getStepZ());
    }

    public long get(int x, int y, int z, Direction dir) {
        return this.get(x + dir.getStepX(),
                y + dir.getStepY(),
                z + dir.getStepZ());
    }

    public long get(BlockPos pos, Direction dir) {
        return this.get(pos.getX(), pos.getY(), pos.getZ(), dir);
    }

    public long get(BlockPos pos) {
        return this.get(pos.getX(), pos.getY(), pos.getZ());
    }

    public long get(int x, int y, int z) {
        return LightDataAccess.toLegacyWord(this.shadow$get(x, y, z));
    }

    protected long compute(int x, int y, int z) {
        return LightDataAccess.toLegacyWord(this.shadow$compute(x, y, z));
    }
}

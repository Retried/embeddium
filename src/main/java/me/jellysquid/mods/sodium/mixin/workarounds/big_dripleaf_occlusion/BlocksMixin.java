package me.jellysquid.mods.sodium.mixin.workarounds.big_dripleaf_occlusion;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Works around MC-227038: the big dripleaf is registered as an occluding block although its leaf only covers part of
 * the block. Faces next to it (most visibly the sides and top of the water around a waterlogged dripleaf) are then
 * culled, which leaves holes in the water. Registering it without occlusion makes neighbors draw those faces again.
 * Occlusion only affects face culling here: the dripleaf does not use its shape for light occlusion.
 */
@Mixin(Blocks.class)
public class BlocksMixin {
    @ModifyArg(method = "<clinit>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/BigDripleafBlock;<init>(Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V"), index = 0)
    private static BlockBehaviour.Properties embeddium$disableBigDripleafOcclusion(BlockBehaviour.Properties properties) {
        return properties.noOcclusion();
    }
}

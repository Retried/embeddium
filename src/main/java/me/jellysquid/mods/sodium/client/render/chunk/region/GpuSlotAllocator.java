package me.jellysquid.mods.sodium.client.render.chunk.region;

import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * Embeddium: hands out small, reusable numbers to the loaded render regions, so the GPU-driven occlusion culler can
 * keep one entry per section in a buffer that never has to be rebuilt when regions load and unload. Only used on the
 * render thread.
 */
public final class GpuSlotAllocator {
    private static final IntArrayList FREE = new IntArrayList();
    private static int next;

    private GpuSlotAllocator() {
    }

    static int allocate() {
        if (!FREE.isEmpty()) {
            return FREE.popInt();
        }

        return next++;
    }

    static void free(int slot) {
        FREE.push(slot);
    }

    /**
     * @return One more than the highest slot ever handed out
     */
    public static int getSlotLimit() {
        return next;
    }
}

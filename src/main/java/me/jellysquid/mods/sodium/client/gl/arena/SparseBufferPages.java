package me.jellysquid.mods.sodium.client.gl.arena;

import me.jellysquid.mods.sodium.client.gl.buffer.GlBuffer;
import me.jellysquid.mods.sodium.client.gl.buffer.GlBufferStorageFlags;
import me.jellysquid.mods.sodium.client.gl.device.CommandList;
import me.jellysquid.mods.sodium.client.gl.device.RenderDevice;
import me.jellysquid.mods.sodium.client.gl.functions.BufferStorageFunctions;
import me.jellysquid.mods.sodium.client.gl.util.EnumBitField;
import org.lwjgl.opengl.ARBSparseBuffer;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GLCapabilities;

import java.util.BitSet;

/**
 * Tracks which pages of a sparse buffer (GL_ARB_sparse_buffer) are backed by physical memory.
 *
 * <p>Every page keeps a count of the used arena segments touching it. A page is committed as soon as the first
 * segment lands on it and released once no segment touches it anymore. Releasing is deferred to {@link #flush},
 * which the arena calls once per frame, so a section that is rebuilt (freed and allocated again within the same
 * upload) doesn't make the driver drop and re-commit the same pages.</p>
 *
 * <p>Idea from Nvidium's {@code PersistentSparseAddressableBuffer} (LGPL-3.0), own implementation.</p>
 */
public class SparseBufferPages {
    private static int pageSize = -1;

    private final int[] references;
    private final BitSet committed;
    private boolean releasePending;

    private long committedBytes;

    public SparseBufferPages(long bufferSize) {
        int pages = (int) ((bufferSize + getPageSize() - 1) / getPageSize());

        this.references = new int[pages];
        this.committed = new BitSet(pages);
    }

    /**
     * @return True if the current context supports sparse buffers. Requires GL_ARB_sparse_buffer and immutable
     * buffer storage.
     */
    public static boolean isSupported(RenderDevice device) {
        GLCapabilities caps = device.getCapabilities();

        return caps.GL_ARB_sparse_buffer &&
                device.getDeviceFunctions().getBufferStorageFunctions() != BufferStorageFunctions.NONE &&
                getPageSize() > 0;
    }

    /**
     * @return The commitment granularity of sparse buffers in bytes (usually 64 KiB)
     */
    public static int getPageSize() {
        if (pageSize < 0) {
            pageSize = RenderDevice.INSTANCE.getCapabilities().GL_ARB_sparse_buffer ?
                    GL11C.glGetInteger(ARBSparseBuffer.GL_SPARSE_BUFFER_PAGE_SIZE_ARB) : 0;
        }

        return pageSize;
    }

    /**
     * Rounds the given size up to a whole number of pages.
     */
    public static long alignToPages(long size) {
        long page = getPageSize();

        return ((size + page - 1) / page) * page;
    }

    public static GlBuffer createBuffer(CommandList commandList, long size) {
        return commandList.createImmutableBuffer(size, EnumBitField.of(GlBufferStorageFlags.SPARSE));
    }

    /**
     * Marks the byte range [start, end) as used, committing any pages which are not backed by memory yet.
     */
    public void acquire(CommandList commandList, GlBuffer buffer, long start, long end) {
        if (end <= start) {
            return;
        }

        int first = firstPage(start);
        int last = lastPage(end);

        int runStart = -1;

        for (int page = first; page <= last; page++) {
            boolean needsCommit = this.references[page]++ == 0 && !this.committed.get(page);

            if (needsCommit) {
                if (runStart < 0) {
                    runStart = page;
                }
            } else if (runStart >= 0) {
                this.setCommitment(commandList, buffer, runStart, page, true);
                runStart = -1;
            }
        }

        if (runStart >= 0) {
            this.setCommitment(commandList, buffer, runStart, last + 1, true);
        }
    }

    /**
     * Marks the byte range [start, end) as no longer used. Pages left without any user are released by the next
     * call to {@link #flush}.
     */
    public void release(long start, long end) {
        if (end <= start) {
            return;
        }

        int first = firstPage(start);
        int last = lastPage(end);

        for (int page = first; page <= last; page++) {
            if (--this.references[page] == 0) {
                this.releasePending = true;
            } else if (this.references[page] < 0) {
                throw new IllegalStateException("Sparse buffer page released more often than acquired");
            }
        }
    }

    /**
     * Releases the memory of all pages which no segment uses anymore.
     */
    public void flush(CommandList commandList, GlBuffer buffer) {
        if (!this.releasePending) {
            return;
        }

        this.releasePending = false;

        int page = this.committed.nextSetBit(0);

        while (page >= 0) {
            if (this.references[page] == 0) {
                int end = this.runEnd(page);

                this.setCommitment(commandList, buffer, page, end, false);

                page = this.committed.nextSetBit(end);
            } else {
                page = this.committed.nextSetBit(page + 1);
            }
        }
    }

    private int runEnd(int runStart) {
        int page = runStart;

        while (page < this.references.length && this.committed.get(page) && this.references[page] == 0) {
            page++;
        }

        return page;
    }

    private void setCommitment(CommandList commandList, GlBuffer buffer, int startPage, int endPage, boolean commit) {
        long page = getPageSize();

        commandList.commitBufferPages(buffer, startPage * page, (long) (endPage - startPage) * page, commit);

        if (commit) {
            this.committed.set(startPage, endPage);
            this.committedBytes += (endPage - startPage) * page;
        } else {
            this.committed.clear(startPage, endPage);
            this.committedBytes -= (endPage - startPage) * page;
        }
    }

    /**
     * @return The number of bytes currently backed by physical memory
     */
    public long getCommittedBytes() {
        return this.committedBytes;
    }

    private static int firstPage(long start) {
        return (int) (start / getPageSize());
    }

    private static int lastPage(long end) {
        return (int) ((end - 1) / getPageSize());
    }
}

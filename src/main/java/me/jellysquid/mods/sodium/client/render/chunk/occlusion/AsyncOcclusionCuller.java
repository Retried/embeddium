package me.jellysquid.mods.sodium.client.render.chunk.occlusion;

import it.unimi.dsi.fastutil.booleans.BooleanArrayList;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import me.jellysquid.mods.sodium.client.render.chunk.RenderSection;
import me.jellysquid.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.world.level.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Embeddium: runs the occlusion culling graph search ({@link OcclusionCuller}) on its own thread instead of the render
 * thread. The idea comes from Nvidium's {@code AsyncOcclusionTracker} (LGPL-3.0, by MCRcortex), but the code is
 * Embeddium's own, because Nvidium only uses its search to queue chunk rebuilds, while Embeddium also builds the list of
 * chunks to draw from it.
 *
 * <p>How it works: each time the camera moves, the render thread {@link #submit submits} a {@link Request}. The cull
 * thread runs the search and records every section it reached, in search order, with whether it passed the distance
 * and frustum test. The render thread {@link #poll polls} the newest finished {@link Result} on a later frame and
 * replays it into the render lists and rebuild queues (see {@code RenderSectionManager}), so everything that touches
 * render lists, regions and rebuild queues stays on the render thread. The cull thread only writes the per-search
 * scratch state of {@link RenderSection} (last visited frame, incoming directions, line-of-sight window), which the
 * render thread does not read while this culler is in use.
 *
 * <p>Because the result is drawn one or more frames after the camera position it was made for, the search uses a
 * frustum widened by {@link #FRUSTUM_WIDENING}, and the render thread tests each visible section again against the
 * current frustum while replaying. A very fast turn of the camera can still show a gap at the edge of the screen for a
 * frame.
 */
public final class AsyncOcclusionCuller {
    private static final Logger LOGGER = LogManager.getLogger("Embeddium");

    /**
     * How much the tangent of each half field of view is enlarged for the search. 1.3 opens a 70 degree vertical view
     * by about 9 degrees on each side, which covers ordinary camera turns between two frames.
     */
    public static final float FRUSTUM_WIDENING = 1.3f;

    public record Request(Viewport viewport, float searchDistance, boolean useOcclusionCulling) {
    }

    /**
     * The sections reached by one search, in search order. Owned by one thread at a time: the cull thread while it
     * fills it, then the render thread from {@link #poll()} until it passes it back with {@link #recycle(Result)}.
     */
    public static final class Result {
        private final ObjectArrayList<RenderSection> sections = new ObjectArrayList<>();
        private final BooleanArrayList visible = new BooleanArrayList();
        private long searchNanos;

        private void clear() {
            this.sections.clear();
            this.visible.clear();
            this.searchNanos = 0;
        }

        private void add(RenderSection section, boolean visible) {
            this.sections.add(section);
            this.visible.add(visible);
        }

        public int size() {
            return this.sections.size();
        }

        public RenderSection getSection(int index) {
            return this.sections.get(index);
        }

        public boolean isVisible(int index) {
            return this.visible.getBoolean(index);
        }

        /**
         * @return how long the graph search took on the cull thread, in nanoseconds
         */
        public long getSearchNanos() {
            return this.searchNanos;
        }
    }

    private final OcclusionCuller culler;
    private final Thread thread;

    private final Object lock = new Object();

    // guarded by lock
    private @Nullable Request pendingRequest;
    private boolean searching;
    private boolean running = true;

    private final AtomicReference<Result> finished = new AtomicReference<>();
    private final AtomicReference<Result> spare = new AtomicReference<>();

    // only used by the cull thread
    private int frame;
    private volatile boolean loggedError;

    /**
     * @param sections a view of the section map that is safe to read from another thread (lookups only happen when a
     *                 search starts)
     */
    public AsyncOcclusionCuller(Long2ReferenceMap<RenderSection> sections, Level world) {
        this.culler = new OcclusionCuller(sections, world);

        this.thread = new Thread(this::run, "Embeddium occlusion culling");
        this.thread.setDaemon(true);
        this.thread.setPriority(Math.min(Thread.MAX_PRIORITY, Thread.NORM_PRIORITY + 2));
        this.thread.start();
    }

    /**
     * Asks for a new search. Replaces an older request that the cull thread has not started yet.
     */
    public void submit(Request request) {
        synchronized (this.lock) {
            this.pendingRequest = request;
            this.lock.notifyAll();
        }
    }

    /**
     * @return the newest finished result that has not been taken yet, or null. The caller owns it and should pass it
     * back with {@link #recycle(Result)} once done with it.
     */
    public @Nullable Result poll() {
        return this.finished.getAndSet(null);
    }

    /**
     * Submits a request and waits until it is finished, for frames which must not lag behind the camera (for example
     * while a replay or a high resolution screenshot is rendered).
     */
    public @Nullable Result searchNow(Request request) {
        this.submit(request);
        this.awaitIdle();

        return this.poll();
    }

    /**
     * @return whether a search has failed with an exception since this culler was created
     */
    public boolean hasFailed() {
        return this.loggedError;
    }

    public void recycle(Result result) {
        result.clear();
        this.spare.set(result);
    }

    /**
     * @return whether a search is queued or running, or a finished result has not been taken yet
     */
    public boolean hasPendingWork() {
        synchronized (this.lock) {
            if (this.pendingRequest != null || this.searching) {
                return true;
            }
        }

        return this.finished.get() != null;
    }

    private void awaitIdle() {
        boolean interrupted = false;

        synchronized (this.lock) {
            while (this.running && (this.pendingRequest != null || this.searching)) {
                try {
                    this.lock.wait();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }

        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Stops the cull thread and waits for it, so no search touches the sections after the renderer is destroyed.
     */
    public void shutdown() {
        synchronized (this.lock) {
            this.running = false;
            this.pendingRequest = null;
            this.lock.notifyAll();
        }

        boolean interrupted = false;

        while (this.thread.isAlive()) {
            try {
                this.thread.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }

        if (interrupted) {
            Thread.currentThread().interrupt();
        }

        this.finished.set(null);
        this.spare.set(null);
    }

    private void run() {
        while (true) {
            Request request;

            synchronized (this.lock) {
                while (this.running && this.pendingRequest == null) {
                    try {
                        this.lock.wait();
                    } catch (InterruptedException ignored) {
                        // only shutdown() stops this thread
                    }
                }

                if (!this.running) {
                    this.lock.notifyAll();
                    return;
                }

                request = this.pendingRequest;
                this.pendingRequest = null;
                this.searching = true;
            }

            try {
                this.search(request);
            } finally {
                synchronized (this.lock) {
                    this.searching = false;
                    this.lock.notifyAll();
                }
            }
        }
    }

    private void search(Request request) {
        Result result = this.spare.getAndSet(null);

        if (result == null) {
            result = new Result();
        }

        final Result output = result;

        try {
            long start = System.nanoTime();

            this.frame++;
            this.culler.findVisible(output::add, request.viewport(), request.searchDistance(), request.useOcclusionCulling(), this.frame);

            output.searchNanos = System.nanoTime() - start;
        } catch (Throwable t) {
            // A section can be unloaded on the render thread while the search walks over it. That is handled in the
            // search itself, so anything here is unexpected: drop this result and keep the previous one on screen.
            if (!this.loggedError) {
                this.loggedError = true;
                LOGGER.error("Asynchronous occlusion culling failed, the result of this search was dropped (logged once)", t);
            }

            this.recycle(output);

            return;
        }

        Result previous = this.finished.getAndSet(output);

        if (previous != null) {
            // the render thread never took it, so it can be reused
            this.recycle(previous);
        }
    }
}

package me.jellysquid.mods.sodium.client.render.chunk.compile.executor;

import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;

public class ChunkJobCollector {
    private final Semaphore semaphore = new Semaphore(0);
    private final Consumer<ChunkJobResult<ChunkBuildOutput>> collector;
    private final List<ChunkJob> submitted = new ArrayList<>();

    private final int budget;

    public ChunkJobCollector(int budget, Consumer<ChunkJobResult<ChunkBuildOutput>> collector) {
        this.budget = budget;
        this.collector = collector;
    }

    public void onJobFinished(ChunkJobResult<ChunkBuildOutput> result) {
        this.semaphore.release(1);
        this.collector.accept(result);
    }

    public void awaitCompletion(ChunkBuilder builder) {
        if (this.submitted.size() == 0) {
            return;
        }

        for (var job : this.submitted) {
            if (job.isStarted() || job.isCancelled()) {
                continue;
            }

            builder.tryStealTask(job);
        }

        this.semaphore.acquireUninterruptibly(this.submitted.size());
    }

    /**
     * Waits for jobs that may have been submitted during an earlier frame. Unlike {@link #awaitCompletion(ChunkBuilder)},
     * this does not hang on jobs that were cancelled in the meantime (they never report a result).
     */
    public void awaitCompletionOrCancellation(ChunkBuilder builder) {
        for (var job : this.submitted) {
            if (!job.isStarted() && !job.isCancelled()) {
                builder.tryStealTask(job);
            }
        }

        for (var job : this.submitted) {
            while (!job.isDone()) {
                try {
                    this.semaphore.tryAcquire(1, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    public boolean isEmpty() {
        return this.submitted.isEmpty();
    }

    public void addSubmittedJob(ChunkJob job) {
        this.submitted.add(job);
    }

    public boolean canOffer() {
        return (this.budget - this.submitted.size()) > 0;
    }
}

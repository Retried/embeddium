package me.jellysquid.mods.sodium.client.render.chunk.compile.executor;

import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildContext;
import me.jellysquid.mods.sodium.client.util.task.CancellationToken;

public interface ChunkJob extends CancellationToken {
    void execute(ChunkBuildContext context);

    boolean isStarted();

    /**
     * @return true if the job builds the mesh of a section, false if it only sorts an existing one
     */
    boolean isMeshing();

    /**
     * @return true once the job will not run (any more): it finished, failed, or was cancelled
     */
    boolean isDone();
}

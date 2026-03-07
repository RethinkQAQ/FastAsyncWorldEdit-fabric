package com.fastasyncworldedit.fabric;

import com.fastasyncworldedit.core.queue.implementation.QueueHandler;

public class FabricQueueHandler extends QueueHandler {

    private static volatile boolean asyncOverride = false;

    public static boolean isAsyncOverride() {
        return asyncOverride;
    }

    @Override
    public void startUnsafe(final boolean parallel) {
        if (parallel) {
            asyncOverride = true;
        }
    }

    @Override
    public void endUnsafe(final boolean parallel) {
        if (parallel) {
            asyncOverride = false;
        }
    }

}

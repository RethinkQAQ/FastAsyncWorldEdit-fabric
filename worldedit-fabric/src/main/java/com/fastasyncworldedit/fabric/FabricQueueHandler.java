package com.fastasyncworldedit.fabric;

import com.fastasyncworldedit.core.queue.implementation.QueueHandler;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.apache.logging.log4j.Logger;

public class FabricQueueHandler extends QueueHandler {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private static volatile boolean asyncOverride = false;

    public FabricQueueHandler() {
        ServerTickEvents.START_SERVER_TICK.register(server -> this.run());
    }

    public static boolean isAsyncOverride() {
        return asyncOverride;
    }

    @Override
    public void run() {
        try {
            java.lang.reflect.Field f = com.fastasyncworldedit.core.queue.implementation.QueueHandler.class
                    .getDeclaredField("syncTasks");
            f.setAccessible(true);
            java.util.concurrent.ConcurrentLinkedQueue<Runnable> syncTasks =
                    (java.util.concurrent.ConcurrentLinkedQueue<Runnable>) f.get(this);

            if (!syncTasks.isEmpty()) {
                LOGGER.info("Draining {} syncTasks", syncTasks.size());
                Runnable task;
                while ((task = syncTasks.poll()) != null) {
                    try {
                        task.run();
                    } catch (Throwable e) {
                        LOGGER.error("Error running sync task", e);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.error("Failed to drain syncTasks", e);
        }
        // 也调用父类处理 syncWhenFree
        super.run();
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

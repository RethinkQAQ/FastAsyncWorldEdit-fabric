/*
 * WorldEdit, a Minecraft world manipulation toolkit
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldEdit team and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.fastasyncworldedit.fabric;

import com.fastasyncworldedit.core.queue.implementation.QueueHandler;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.apache.logging.log4j.Logger;

import java.util.Queue;
import java.util.concurrent.FutureTask;

public class FabricQueueHandler extends QueueHandler {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private static volatile boolean asyncOverride = false;

    public FabricQueueHandler() {
        ServerTickEvents.START_SERVER_TICK.register(server -> this.run());
    }

    public static boolean isAsyncOverride() {
        return asyncOverride;
    }

/*    @Override
    public void run() {
        try {
            long start = System.currentTimeMillis();
            long allocate = 50; // 每tick最多50ms

            java.lang.reflect.Method operateMethod = QueueHandler.class.getDeclaredMethod(
                    "operate", Queue.class, long.class, long.class
            );
            operateMethod.setAccessible(true);

            java.lang.reflect.Field syncTasksField = QueueHandler.class.getDeclaredField("syncTasks");
            syncTasksField.setAccessible(true);
            java.lang.reflect.Field syncWhenFreeField = QueueHandler.class.getDeclaredField("syncWhenFree");
            syncWhenFreeField.setAccessible(true);

            Queue<FutureTask> syncTasks = (Queue<FutureTask>) syncTasksField.get(this);
            Queue<FutureTask> syncWhenFree = (Queue<FutureTask>) syncWhenFreeField.get(this);

            operateMethod.invoke(this, syncTasks, start, allocate);
            if (System.currentTimeMillis() - start < allocate) {
                operateMethod.invoke(this, syncWhenFree, start, allocate);
            }
        } catch (Exception e) {
            LOGGER.error("Failed to run QueueHandler", e);
        }
    }*/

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

    public void shutdown() {
        asyncOverride = false;
        shutdownExecutors();
    }

}

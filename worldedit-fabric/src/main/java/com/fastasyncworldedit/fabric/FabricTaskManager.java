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

import com.fastasyncworldedit.core.util.TaskManager;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class FabricTaskManager extends TaskManager {
    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private final MinecraftServer server;
    private final ExecutorService asyncExecutor = Executors.newCachedThreadPool();
    private final Map<Integer, ScheduledTask> tasks = new ConcurrentHashMap<>();
    private AtomicInteger taskIdCounter = new AtomicInteger(0);

    public FabricTaskManager(final MinecraftServer server) {
        this.server = server;
        ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);
    }

    private void onServerTick(MinecraftServer server) {
        long currentTick = server.getTickCount();
        for (final Map.Entry<Integer, ScheduledTask> entry : tasks.entrySet()) {
            ScheduledTask task = entry.getValue();
            if (task.shouldRun(currentTick)) {
                task.run();
                if (!task.isRepeating()) {
                    tasks.remove(entry.getKey());
                }
            }
        }
    }

    @Override
    public int repeat(@NotNull final Runnable runnable, final int interval) {
        int id = taskIdCounter.incrementAndGet();
        long startTick = server.getTickCount() + interval;
        tasks.put(id, new ScheduledTask(runnable, startTick, interval, false));
        return id;
    }

    @Override
    public int repeatAsync(@NotNull final Runnable runnable, final int interval) {
        int id = taskIdCounter.incrementAndGet();
        long startTick = server.getTickCount() + interval;
        tasks.put(id, new ScheduledTask(() -> asyncExecutor.submit(runnable), startTick, interval, false));
        return id;
    }

    @Override
    public void async(@NotNull final Runnable runnable) {
        asyncExecutor.submit(runnable);
    }

    @Override
    public void task(@NotNull final Runnable runnable) {
        server.execute(runnable);
    }

    @Override
    public void later(@NotNull final Runnable runnable, final int delay) {
        int id = taskIdCounter.incrementAndGet();
        long runAtTick = server.getTickCount() + delay;
        tasks.put(id, new ScheduledTask(runnable, runAtTick, -1, false));
    }

    @Override
    public void laterAsync(@NotNull final Runnable runnable, final int delay) {
        int id = taskIdCounter.incrementAndGet();
        long runAtTick = server.getTickCount() + delay;
        tasks.put(id, new ScheduledTask(() -> asyncExecutor.submit(runnable), runAtTick, -1, false));
    }

    @Override
    public void cancel(final int task) {
        if (task != -1) {
            tasks.remove(task);
        }
    }

    public void shutdown() {
        tasks.clear();
        asyncExecutor.shutdown();
    }

    private static class ScheduledTask {
        private final Runnable runnable;
        private long nextRunTick;
        private final int interval;
        private final boolean repeating;

        public ScheduledTask(Runnable runnable, long nextRunTick, int interval, boolean repeating) {
            this.runnable = runnable;
            this.nextRunTick = nextRunTick;
            this.interval = interval;
            this.repeating = interval > 0; // > 0 means repeating
        }

        public boolean shouldRun(long currentTick) {
            return currentTick >= nextRunTick;
        }

        public void run() {
            runnable.run();
            if (repeating) {
                nextRunTick += interval; // next run tick
            }
        }

        public boolean isRepeating() {
            return repeating;
        }
    }

}

package com.fastasyncworldedit.fabric;

import com.fastasyncworldedit.core.FAWEPlatformAdapterImpl;
import com.fastasyncworldedit.core.Fawe;
import com.fastasyncworldedit.core.IFawe;
import com.fastasyncworldedit.core.queue.implementation.QueueHandler;
import com.fastasyncworldedit.core.queue.implementation.preloader.Preloader;
import com.fastasyncworldedit.core.regions.FaweMaskManager;
import com.fastasyncworldedit.core.util.TaskManager;
import com.sk89q.worldedit.fabric.FabricServerHolder;
import com.sk89q.worldedit.fabric.FabricWorldEdit;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public class FabricFawe implements IFawe {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private final File configDir;

    public FabricFawe(ModContainer modContainer) {
        this.configDir = FabricLoader.getInstance().getConfigDir().toFile();

        try {
            Fawe.set(this);
            Fawe.setupInjector();

            //TODO: FabricPlatformAdapter && register
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public File getDirectory() {
        return configDir;
    }

    @Override
    public TaskManager getTaskManager() {
        return new FabricTaskManager(FabricServerHolder.getServer());
    }

    @Override
    public Collection<FaweMaskManager> getMaskManagers() {
        return List.of();
    }

    @Override
    public String getPlatform() {
        return "Fabric";
    }

    @Override
    public UUID getUUID(final String name) {
        return FabricServerHolder.getServer().getProfileCache().get(name).orElse(null).getId();
    }

    @Override
    public String getName(final UUID uuid) {
        return FabricServerHolder.getServer().getProfileCache().get(uuid).orElse(null).getName();
    }

    @Override
    public QueueHandler getQueueHandler() {
        return new FabricQueueHandler();
    }

    @Override
    public Preloader getPreloader(final boolean initialise) {
        return null;
    }

    @Override
    public FAWEPlatformAdapterImpl getPlatformAdapter() {
        return null;
    }
}

package com.fastasyncworldedit.fabric;

import com.fastasyncworldedit.core.FAWEPlatformAdapterImpl;
import com.fastasyncworldedit.core.Fawe;
import com.fastasyncworldedit.core.IFawe;
import com.fastasyncworldedit.core.queue.implementation.QueueHandler;
import com.fastasyncworldedit.core.queue.implementation.preloader.Preloader;
import com.fastasyncworldedit.core.regions.FaweMaskManager;
import com.fastasyncworldedit.core.util.TaskManager;
import com.fastasyncworldedit.fabric.adapter.FabricFaweAdapter;
import com.mojang.authlib.GameProfile;
import com.sk89q.worldedit.fabric.FabricServerHolder;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.block.Block;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class FabricFawe implements IFawe {

    private final MinecraftServer server;
    private final FabricTaskManager taskManager;
    private FabricQueueHandler queueHandler;

    private final File configDir;

    public FabricFawe(MinecraftServer server) {
        this.server = server;
        this.taskManager = new FabricTaskManager(server);
        this.configDir = FabricLoader.getInstance().getConfigDir().resolve("fastasyncworldedit").toFile();
        try {
            Fawe.set(this);
            Fawe.setupInjector();
            this.queueHandler = new FabricQueueHandler();
            for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
                for (net.minecraft.world.level.block.state.properties.Property<?> prop :
                        block.defaultBlockState().getProperties()) {
                    com.sk89q.worldedit.fabric.internal.FabricTransmogrifier
                            .transmogToWorldEditProperty(prop);
                }
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public File getDirectory() {
        return configDir;
    }

    @Override
    public TaskManager getTaskManager() {
        return taskManager;
    }

    @Override
    public Collection<FaweMaskManager> getMaskManagers() {
        return Collections.emptyList();
    }

    @Override
    public String getPlatform() {
        return "Fabric";
    }

    @Override
    public UUID getUUID(final String name) {
        PlayerList playerList = server.getPlayerList();;
        ServerPlayer player = playerList.getPlayerByName(name);
        if (player != null) {
            return player.getUUID();
        }
        return server.getProfileCache()
                .get(name)
                .map(GameProfile::getId)
                .orElse(null);
    }

    @Override
    public String getName(final UUID uuid) {
        PlayerList playerList = server.getPlayerList();
        ServerPlayer player = playerList.getPlayer(uuid);
        if (player != null) {
            return player.getName().getString();
        }
        return server.getProfileCache()
                .get(uuid)
                .map(GameProfile::getName)
                .orElse(null);
    }

    @Override
    public QueueHandler getQueueHandler() {
        return queueHandler;
    }

    @Override
    public Preloader getPreloader(final boolean initialise) {
        return null;
    }

    @Override
    public FAWEPlatformAdapterImpl getPlatformAdapter() {
        return FabricFaweAdapter.getInstance();
    }
}

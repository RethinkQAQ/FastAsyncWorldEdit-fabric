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

import com.fastasyncworldedit.core.FAWEPlatformAdapterImpl;
import com.fastasyncworldedit.core.Fawe;
import com.fastasyncworldedit.core.IFawe;
import com.fastasyncworldedit.core.queue.implementation.QueueHandler;
import com.fastasyncworldedit.core.queue.implementation.preloader.Preloader;
import com.fastasyncworldedit.core.regions.FaweMaskManager;
import com.fastasyncworldedit.core.util.TaskManager;
import com.fastasyncworldedit.fabric.adapter.FabricFaweAdapter;
import com.mojang.authlib.GameProfile;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.block.Block;

import java.io.File;
import java.util.Collection;
import java.util.Collections;
import java.util.UUID;

public class FabricFawe implements IFawe {

    private final MinecraftServer server;
    private final FabricTaskManager taskManager;
    private final FabricQueueHandler queueHandler;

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

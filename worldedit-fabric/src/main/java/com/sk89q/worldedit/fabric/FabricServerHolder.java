package com.sk89q.worldedit.fabric;

import net.minecraft.server.MinecraftServer;

public class FabricServerHolder {

    private static MinecraftServer server;

    public static void setServer(MinecraftServer server) {
        FabricServerHolder.server = server;
    }

    public static MinecraftServer getServer() {
        return server;
    }

}

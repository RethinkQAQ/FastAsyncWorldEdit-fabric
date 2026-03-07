package com.sk89q.worldedit.fabric.mixin;

import com.sk89q.worldedit.fabric.FabricWorldEdit;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public class MixinServerGamePacketListenerImpl {

    @Shadow
    public ServerPlayer player;

    @Unique
    private int ignoreSwingPacket;

    @Inject(method = "handleAnimate", at = @At("HEAD"))
    private void onAnimate(ServerboundSwingPacket packet, CallbackInfo ci) {
        if (!this.player.gameMode.isDestroyingBlock) {
            if (this.ignoreSwingPacket > 0) {
                this.ignoreSwingPacket--;
            } else if (FabricWorldEdit.inst != null) {
                FabricWorldEdit.inst.onLeftClickAir(this.player, packet.getHand());
            }
        }
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"))
    private void onAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        switch (packet.getAction()) {
            case DROP_ITEM, DROP_ALL_ITEMS, START_DESTROY_BLOCK -> this.ignoreSwingPacket++;
            default -> {}
        }
    }

}

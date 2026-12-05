package com.example.worldslastpos.event;

import com.example.worldslastpos.logic.LastPosManager;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;

public final class LastPosEventHandlers {
    private LastPosEventHandlers() {}

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.getPlayer();
            LastPosManager.recordImmediate(player);
            LastPosManager.clearPending(player.getUUID());
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            LastPosManager.scheduleLoginRestore(player);
        });
    }
}

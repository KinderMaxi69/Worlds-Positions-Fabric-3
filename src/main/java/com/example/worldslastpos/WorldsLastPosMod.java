package com.example.worldslastpos;

import com.example.worldslastpos.command.LastPosCommand;
import com.example.worldslastpos.config.LastPosConfig;
import com.example.worldslastpos.event.LastPosEventHandlers;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class WorldsLastPosMod implements ModInitializer {
    public static final String MOD_ID = "worldslastpos";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        LastPosConfig.load();
        LastPosEventHandlers.register();

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            LastPosCommand.register(dispatcher)
        );

        LOGGER.info("[WorldsLastPos] Initialized v1.0.4 (enabled={}, scope={}, ignorePortals={})",
            LastPosConfig.get().enabled,
            LastPosConfig.get().scopeMode,
            LastPosConfig.get().ignorePortalTransitions
        );
    }
}

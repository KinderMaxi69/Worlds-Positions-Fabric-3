package com.example.worldslastpos.config;

import com.example.worldslastpos.WorldsLastPosMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

public class LastPosConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance()
        .getConfigDir()
        .resolve("worldslastpos.json");

    private static LastPosConfig instance = new LastPosConfig();

    public enum ScopeMode {
        ALL,
        CREATIVE_SURVIVAL
    }

    public boolean enabled = true;
    public ScopeMode scopeMode = ScopeMode.ALL;
    public boolean restoreOnLogin = true;
    public boolean notifyOnSafetyFallback = true;
    public boolean clearDimensionPosOnDeath = true;
    public boolean ignorePortalTransitions = true;
    public boolean debugLogging = false;

    public static LastPosConfig get() {
        return instance;
    }

    public static void load() {
        if (Files.exists(CONFIG_PATH)) {
            try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
                LastPosConfig loaded = GSON.fromJson(reader, LastPosConfig.class);
                if (loaded != null) {
                    if (loaded.scopeMode == null) {
                        loaded.scopeMode = ScopeMode.ALL;
                    }
                    instance = loaded;
                }
            } catch (IOException e) {
                WorldsLastPosMod.LOGGER.error("Failed to read config; using defaults", e);
            }
        }
        save();
    }

    public static void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
                GSON.toJson(instance, writer);
            }
        } catch (IOException e) {
            WorldsLastPosMod.LOGGER.error("Failed to write config file", e);
        }
    }
}

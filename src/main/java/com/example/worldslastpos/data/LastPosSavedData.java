package com.example.worldslastpos.data;

import com.example.worldslastpos.WorldsLastPosMod;
import com.mojang.serialization.Codec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class LastPosSavedData extends SavedData {
    private static final Identifier DATA_ID =
        Identifier.fromNamespaceAndPath(WorldsLastPosMod.MOD_ID, "locations");

    private static final Codec<Map<ResourceKey<Level>, SavedLocation>> WORLD_MAP_CODEC =
        Codec.unboundedMap(ResourceKey.codec(Registries.DIMENSION), SavedLocation.CODEC);

    private static final Codec<Map<UUID, Map<ResourceKey<Level>, SavedLocation>>> ROOT_CODEC =
        Codec.unboundedMap(UUIDUtil.STRING_CODEC, WORLD_MAP_CODEC);

    public static final Codec<LastPosSavedData> CODEC = ROOT_CODEC.xmap(
        LastPosSavedData::new,
        data -> data.locations
    );

    public static final SavedDataType<LastPosSavedData> TYPE = new SavedDataType<>(
        DATA_ID,
        LastPosSavedData::new,
        CODEC,
        null
    );

    private final Map<UUID, Map<ResourceKey<Level>, SavedLocation>> locations;

    public LastPosSavedData() {
        this.locations = new HashMap<>();
    }

    private LastPosSavedData(Map<UUID, Map<ResourceKey<Level>, SavedLocation>> loaded) {
        this.locations = new HashMap<>();
        loaded.forEach((uuid, worldMap) ->
            this.locations.put(uuid, new HashMap<>(worldMap))
        );
    }

    public static LastPosSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public void setLocation(UUID playerUuid, ResourceKey<Level> dimension, SavedLocation location) {
        locations.computeIfAbsent(playerUuid, id -> new HashMap<>()).put(dimension, location);
        setDirty();
    }

    public Optional<SavedLocation> getLocation(UUID playerUuid, ResourceKey<Level> dimension) {
        Map<ResourceKey<Level>, SavedLocation> playerWorlds = locations.get(playerUuid);
        if (playerWorlds == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(playerWorlds.get(dimension));
    }

    public Map<ResourceKey<Level>, SavedLocation> getAllLocations(UUID playerUuid) {
        Map<ResourceKey<Level>, SavedLocation> playerWorlds = locations.get(playerUuid);
        if (playerWorlds == null) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(playerWorlds);
    }

    public boolean clearLocation(UUID playerUuid, ResourceKey<Level> dimension) {
        Map<ResourceKey<Level>, SavedLocation> playerWorlds = locations.get(playerUuid);
        if (playerWorlds != null && playerWorlds.remove(dimension) != null) {
            if (playerWorlds.isEmpty()) {
                locations.remove(playerUuid);
            }
            setDirty();
            return true;
        }
        return false;
    }

    public boolean clearAllLocations(UUID playerUuid) {
        if (locations.remove(playerUuid) != null) {
            setDirty();
            return true;
        }
        return false;
    }
}

package com.example.worldslastpos.logic;

import com.example.worldslastpos.WorldsLastPosMod;
import com.example.worldslastpos.config.LastPosConfig;
import com.example.worldslastpos.data.LastPosSavedData;
import com.example.worldslastpos.data.SavedLocation;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class LastPosManager {
    private static final Set<UUID> RESTORING_PLAYERS = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> DEAD_PLAYERS = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, PendingDeparture> PENDING_DEPARTURES = new ConcurrentHashMap<>();
    private static final Map<UUID, DelayedRestore> DELAYED_RESTORES = new ConcurrentHashMap<>();
    private static final Map<UUID, PlayerSnapshot> LAST_TICK_STATE = new ConcurrentHashMap<>();
    private static final Map<UUID, ResourceKey<Level>> PORTAL_TRANSITION_TARGETS = new ConcurrentHashMap<>();

    private LastPosManager() {}

    public record PendingDeparture(
        ResourceKey<Level> originDimension,
        SavedLocation location,
        GameType originGameMode
    ) {}

    public record PlayerSnapshot(
        ResourceKey<Level> dimension,
        SavedLocation location,
        GameType gameMode
    ) {}

    public static final class DelayedRestore {
        final ResourceKey<Level> targetDimension;
        int ticksRemaining;

        DelayedRestore(ResourceKey<Level> targetDimension, int ticksRemaining) {
            this.targetDimension = targetDimension;
            this.ticksRemaining = ticksRemaining;
        }
    }

    public static boolean isRestoring(UUID uuid) {
        return RESTORING_PLAYERS.contains(uuid);
    }

    public static boolean isDeadOrRespawning(ServerPlayer player) {
        return player.isDeadOrDying()
            || player.getHealth() <= 0.0F
            || DEAD_PLAYERS.contains(player.getUUID());
    }

    /**
     * Called when a player dies (e.g., in the Nether or End).
     * Clears any saved position in the dimension where they died and marks them as
     * respawning so returning to the Overworld does not save the death spot or override spawn.
     */
    public static void onPlayerDeath(ServerPlayer player) {
        UUID uuid = player.getUUID();
        DEAD_PLAYERS.add(uuid);
        PENDING_DEPARTURES.remove(uuid);
        DELAYED_RESTORES.remove(uuid);
        RESTORING_PLAYERS.remove(uuid);
        LAST_TICK_STATE.remove(uuid);
        PORTAL_TRANSITION_TARGETS.remove(uuid);

        LastPosConfig config = LastPosConfig.get();
        if (!config.enabled || !config.clearDimensionPosOnDeath) {
            return;
        }

        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }

        ResourceKey<Level> deathDim = player.level().dimension();
        boolean cleared = LastPosSavedData.get(server).clearLocation(uuid, deathDim);
        logDebug("Player {} died in {}; cleared saved pos (existed={})",
            player.getScoreboardName(), deathDim.identifier(), cleared);
    }

    /**
     * Immediately saves the player's current world + coordinates (used on disconnect & /lastpos save).
     * Never saves if the player is dead or on the death screen.
     */
    public static void recordImmediate(ServerPlayer player) {
        LastPosConfig config = LastPosConfig.get();
        if (!config.enabled || isDeadOrRespawning(player)) {
            return;
        }

        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }

        ResourceKey<Level> dimension = player.level().dimension();
        SavedLocation loc = captureCurrent(player);
        LastPosSavedData.get(server).setLocation(player.getUUID(), dimension, loc);
        logDebug("Saved immediate pos for {} in {} -> ({}, {}, {})",
            player.getScoreboardName(), dimension.identifier(), loc.x(), loc.y(), loc.z());
    }

    /**
     * Captures the player's departure coordinates right before leaving their current world
     * via non-portal transitions (e.g., /worlds tp, /wm tp, /trigger, or command teleports).
     */
    public static void onCrossWorldDeparture(ServerPlayer player, ServerLevel targetLevel) {
        LastPosConfig config = LastPosConfig.get();
        if (!config.enabled || isRestoring(player.getUUID()) || isDeadOrRespawning(player)) {
            return;
        }

        ServerLevel currentLevel = (ServerLevel) player.level();
        if (targetLevel == null || currentLevel.dimension().equals(targetLevel.dimension())) {
            return;
        }

        if (PORTAL_TRANSITION_TARGETS.containsKey(player.getUUID())) {
            return;
        }

        stageDepartureFromValues(
            player,
            currentLevel.dimension(),
            captureCurrent(player),
            player.gameMode.getGameModeForPlayer(),
            targetLevel.dimension()
        );
    }

    private static void stageDepartureFromValues(
        ServerPlayer player,
        ResourceKey<Level> originDim,
        SavedLocation originLoc,
        GameType originMode,
        ResourceKey<Level> targetDim
    ) {
        LastPosConfig config = LastPosConfig.get();
        if (!config.enabled || isDeadOrRespawning(player)) {
            return;
        }

        if (config.scopeMode == LastPosConfig.ScopeMode.ALL) {
            MinecraftServer server = player.level().getServer();
            if (server != null) {
                LastPosSavedData.get(server).setLocation(player.getUUID(), originDim, originLoc);
                logDebug("Saved departure pos for {} in {} -> ({}, {}, {})",
                    player.getScoreboardName(), originDim.identifier(), originLoc.x(), originLoc.y(), originLoc.z());
            }
        } else {
            PENDING_DEPARTURES.put(
                player.getUUID(),
                new PendingDeparture(originDim, originLoc, originMode)
            );
            logDebug("Staged Creative/Survival departure for {} from {}",
                player.getScoreboardName(), originDim.identifier());
        }

        DELAYED_RESTORES.put(player.getUUID(), new DelayedRestore(targetDim, 2));
    }

    /**
     * Intercepts vanilla portal transitions (Nether portals, End portals, End gateways).
     * When ignorePortalTransitions is enabled (default), lets the portal place the player
     * at the exact linked exit portal instead of pulling them back to old saved coordinates.
     */
    public static TeleportTransition interceptTeleportTransition(
        ServerPlayer player,
        TeleportTransition original
    ) {
        LastPosConfig config = LastPosConfig.get();
        if (!config.enabled || isRestoring(player.getUUID()) || isDeadOrRespawning(player)) {
            return original;
        }

        ServerLevel currentLevel = (ServerLevel) player.level();
        ServerLevel targetLevel = original.newLevel();

        if (targetLevel == null || currentLevel.dimension().equals(targetLevel.dimension())) {
            return original;
        }

        if (config.ignorePortalTransitions) {
            UUID uuid = player.getUUID();
            PORTAL_TRANSITION_TARGETS.put(uuid, targetLevel.dimension());
            DELAYED_RESTORES.remove(uuid);
            PENDING_DEPARTURES.remove(uuid);
            logDebug("Allowing portal transition for {}: {} -> {} (skipping saved-pos override)",
                player.getScoreboardName(), currentLevel.dimension().identifier(), targetLevel.dimension().identifier());
            return original;
        }

        onCrossWorldDeparture(player, targetLevel);

        MinecraftServer server = targetLevel.getServer();
        Optional<SavedLocation> savedOpt = LastPosSavedData.get(server)
            .getLocation(player.getUUID(), targetLevel.dimension());

        if (savedOpt.isEmpty()) {
            return original;
        }

        SafeLocationValidator.ValidationResult validation =
            SafeLocationValidator.validate(targetLevel, savedOpt.get(), player);
        SavedLocation safe = validation.location();

        return new TeleportTransition(
            targetLevel,
            safe.toVec3(),
            Vec3.ZERO,
            safe.yaw(),
            safe.pitch(),
            original.relatives(),
            original.postTeleportTransition()
        );
    }

    public static void scheduleLoginRestore(ServerPlayer player) {
        LastPosConfig config = LastPosConfig.get();
        if (!config.enabled || !config.restoreOnLogin || isDeadOrRespawning(player)) {
            return;
        }

        ServerLevel level = (ServerLevel) player.level();
        DELAYED_RESTORES.put(player.getUUID(), new DelayedRestore(level.dimension(), 2));
    }

    public static void onPlayerTick(ServerPlayer player) {
        if (player.hasDisconnected()) {
            return;
        }

        UUID uuid = player.getUUID();
        ServerLevel currentLevel = (ServerLevel) player.level();
        ResourceKey<Level> currentDim = currentLevel.dimension();

        // Guard: if the player is dead or dying, ensure their death location is wiped
        // and skip all cross-dimension departure tracking until they have respawned.
        if (player.isDeadOrDying() || player.getHealth() <= 0.0F) {
            if (!DEAD_PLAYERS.contains(uuid)) {
                onPlayerDeath(player);
            }
            return;
        }

        // First alive tick after respawning from death: reset tracking baseline cleanly
        // at their respawn location (e.g., Overworld spawn/bed) without restoring old coords.
        if (DEAD_PLAYERS.remove(uuid)) {
            PENDING_DEPARTURES.remove(uuid);
            DELAYED_RESTORES.remove(uuid);
            PORTAL_TRANSITION_TARGETS.remove(uuid);
            LAST_TICK_STATE.put(
                uuid,
                new PlayerSnapshot(currentDim, captureCurrent(player), player.gameMode.getGameModeForPlayer())
            );
            logDebug("Player {} respawned alive in {}; reset position tracking baseline",
                player.getScoreboardName(), currentDim.identifier());
            return;
        }

        // Portal completion check: if the player just arrived via a Nether/End portal,
        // keep them at the exit portal and update their saved location for this dimension
        // so stale old-home coordinates are replaced by their new exit portal location.
        ResourceKey<Level> portalTarget = PORTAL_TRANSITION_TARGETS.get(uuid);
        if (portalTarget != null && portalTarget.equals(currentDim)) {
            PORTAL_TRANSITION_TARGETS.remove(uuid);
            DELAYED_RESTORES.remove(uuid);
            PENDING_DEPARTURES.remove(uuid);

            SavedLocation arrivalLoc = captureCurrent(player);
            LAST_TICK_STATE.put(
                uuid,
                new PlayerSnapshot(currentDim, arrivalLoc, player.gameMode.getGameModeForPlayer())
            );

            LastPosConfig config = LastPosConfig.get();
            MinecraftServer server = currentLevel.getServer();
            if (config.enabled && server != null) {
                LastPosSavedData data = LastPosSavedData.get(server);
                if (config.scopeMode == LastPosConfig.ScopeMode.ALL
                    || data.getLocation(uuid, currentDim).isPresent()) {
                    data.setLocation(uuid, currentDim, arrivalLoc);
                    logDebug("Updated saved pos after portal arrival for {} in {} -> ({}, {}, {})",
                        player.getScoreboardName(), currentDim.identifier(),
                        arrivalLoc.x(), arrivalLoc.y(), arrivalLoc.z());
                }
            }
            return;
        }

        // Fallback detector: if Worlds: Multiverse switched the player's world using a custom
        // method that bypassed teleportTo/teleport, detect the dimension change from last tick.
        PlayerSnapshot prev = LAST_TICK_STATE.get(uuid);
        if (prev != null && !prev.dimension().equals(currentDim) && !isRestoring(uuid)) {
            if (!DELAYED_RESTORES.containsKey(uuid)) {
                logDebug("Detected dimension change on tick for {}: {} -> {}",
                    player.getScoreboardName(), prev.dimension().identifier(), currentDim.identifier());
                stageDepartureFromValues(
                    player,
                    prev.dimension(),
                    prev.location(),
                    prev.gameMode(),
                    currentDim
                );
            }
        }

        // Process pending post-Multiverse restoration countdown
        DelayedRestore pending = DELAYED_RESTORES.get(uuid);
        if (pending != null) {
            if (pending.ticksRemaining > 0) {
                pending.ticksRemaining--;
            } else {
                DELAYED_RESTORES.remove(uuid);
                finalizeTransitionAndRestore(player, currentLevel);
            }
        }

        // Record current snapshot at end of tick (when alive and not mid-transition)
        if (!DELAYED_RESTORES.containsKey(uuid) && !isRestoring(uuid)) {
            LAST_TICK_STATE.put(
                uuid,
                new PlayerSnapshot(currentDim, captureCurrent(player), player.gameMode.getGameModeForPlayer())
            );
        }
    }

    private static void finalizeTransitionAndRestore(ServerPlayer player, ServerLevel currentLevel) {
        if (isDeadOrRespawning(player)) {
            return;
        }

        UUID uuid = player.getUUID();
        MinecraftServer server = currentLevel.getServer();

        // 1. Finalize any staged CREATIVE_SURVIVAL departure now that Multiverse applied the new gamemode
        PendingDeparture staged = PENDING_DEPARTURES.remove(uuid);
        if (staged != null && LastPosConfig.get().enabled) {
            GameType destMode = player.gameMode.getGameModeForPlayer();
            if (isCreativeSurvivalPair(staged.originGameMode(), destMode)) {
                LastPosSavedData.get(server).setLocation(
                    uuid,
                    staged.originDimension(),
                    staged.location()
                );
                logDebug("Committed Creative/Survival departure for {} in {}",
                    player.getScoreboardName(), staged.originDimension().identifier());
            } else {
                logDebug("Skipped Creative/Survival save for {} ({} -> {})",
                    player.getScoreboardName(), staged.originGameMode(), destMode);
            }
        }

        // 2. Restore saved coordinates in the destination / login world if available
        if (!LastPosConfig.get().enabled) {
            return;
        }

        Optional<SavedLocation> savedOpt = LastPosSavedData.get(server)
            .getLocation(uuid, currentLevel.dimension());

        if (savedOpt.isEmpty()) {
            logDebug("No saved pos for {} in {}; leaving at default spawn",
                player.getScoreboardName(), currentLevel.dimension().identifier());
            return;
        }

        SafeLocationValidator.ValidationResult validation =
            SafeLocationValidator.validate(currentLevel, savedOpt.get(), player);
        SavedLocation safe = validation.location();

        // Skip if already within 0.25 blocks of the saved spot
        if (player.position().distanceToSqr(safe.toVec3()) < 0.0625) {
            notifyIfAdjusted(player, validation);
            return;
        }

        logDebug("Restoring {} in {} -> ({}, {}, {})",
            player.getScoreboardName(), currentLevel.dimension().identifier(), safe.x(), safe.y(), safe.z());

        RESTORING_PLAYERS.add(uuid);
        try {
            player.teleportTo(
                currentLevel,
                safe.x(),
                safe.y(),
                safe.z(),
                Set.of(),
                safe.yaw(),
                safe.pitch(),
                false
            );
            notifyIfAdjusted(player, validation);
        } finally {
            RESTORING_PLAYERS.remove(uuid);
        }
    }

    public static void clearPending(UUID uuid) {
        PENDING_DEPARTURES.remove(uuid);
        RESTORING_PLAYERS.remove(uuid);
        DELAYED_RESTORES.remove(uuid);
        LAST_TICK_STATE.remove(uuid);
        DEAD_PLAYERS.remove(uuid);
        PORTAL_TRANSITION_TARGETS.remove(uuid);
    }

    private static SavedLocation captureCurrent(ServerPlayer player) {
        return new SavedLocation(
            player.getX(),
            player.getY(),
            player.getZ(),
            player.getYRot(),
            player.getXRot(),
            System.currentTimeMillis()
        );
    }

    private static boolean isCreativeSurvivalPair(GameType a, GameType b) {
        return (a == GameType.CREATIVE && b == GameType.SURVIVAL)
            || (a == GameType.SURVIVAL && b == GameType.CREATIVE);
    }

    private static void notifyIfAdjusted(
        ServerPlayer player,
        SafeLocationValidator.ValidationResult result
    ) {
        if (!LastPosConfig.get().notifyOnSafetyFallback || !result.adjusted()) {
            return;
        }

        if (result.fellBackToSpawn()) {
            player.sendSystemMessage(
                Component.literal("[WorldsLastPos] Your previous spot was unsafe or over the void; placed you at world spawn.")
                    .withStyle(ChatFormatting.YELLOW)
            );
        } else {
            player.sendSystemMessage(
                Component.literal("[WorldsLastPos] Your previous spot was obstructed; adjusted you to the nearest safe height.")
                    .withStyle(ChatFormatting.GRAY)
            );
        }
    }

    private static void logDebug(String msg, Object... args) {
        if (LastPosConfig.get().debugLogging) {
            WorldsLastPosMod.LOGGER.info("[WorldsLastPos][Debug] " + msg, args);
        }
    }
}

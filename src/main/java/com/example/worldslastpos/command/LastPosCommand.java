package com.example.worldslastpos.command;

import com.example.worldslastpos.config.LastPosConfig;
import com.example.worldslastpos.data.LastPosSavedData;
import com.example.worldslastpos.data.SavedLocation;
import com.example.worldslastpos.logic.LastPosManager;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.Level;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;

public final class LastPosCommand {
    private LastPosCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("lastpos")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("toggle")
                    .executes(LastPosCommand::executeToggle)
                )
                .then(Commands.literal("debug")
                    .executes(LastPosCommand::executeDebug)
                )
                .then(Commands.literal("save")
                    .executes(LastPosCommand::executeSaveSelf)
                )
                .then(Commands.literal("scope")
                    .then(Commands.argument("mode", StringArgumentType.word())
                        .suggests((ctx, builder) ->
                            SharedSuggestionProvider.suggest(new String[]{"all", "creative_survival"}, builder)
                        )
                        .executes(LastPosCommand::executeScope)
                    )
                )
                .then(Commands.literal("clear")
                    .then(Commands.argument("player", GameProfileArgument.gameProfile())
                        .executes(ctx -> executeClearAll(ctx, GameProfileArgument.getGameProfiles(ctx, "player")))
                        .then(Commands.argument("world", DimensionArgument.dimension())
                            .executes(ctx -> executeClearWorld(
                                ctx,
                                GameProfileArgument.getGameProfiles(ctx, "player"),
                                DimensionArgument.getDimension(ctx, "world")
                            ))
                        )
                    )
                )
                .then(Commands.literal("info")
                    .then(Commands.argument("player", GameProfileArgument.gameProfile())
                        .executes(ctx -> executeInfo(ctx, GameProfileArgument.getGameProfiles(ctx, "player")))
                    )
                )
        );
    }

    private static int executeToggle(CommandContext<CommandSourceStack> ctx) {
        LastPosConfig config = LastPosConfig.get();
        config.enabled = !config.enabled;
        LastPosConfig.save();

        Component stateText = config.enabled
            ? Component.literal("ENABLED").withStyle(ChatFormatting.GREEN)
            : Component.literal("DISABLED").withStyle(ChatFormatting.RED);

        ctx.getSource().sendSuccess(
            () -> Component.literal("[WorldsLastPos] Position tracking & restoration is now ").append(stateText),
            true
        );
        return 1;
    }

    private static int executeDebug(CommandContext<CommandSourceStack> ctx) {
        LastPosConfig config = LastPosConfig.get();
        config.debugLogging = !config.debugLogging;
        LastPosConfig.save();

        Component stateText = config.debugLogging
            ? Component.literal("ON").withStyle(ChatFormatting.GREEN)
            : Component.literal("OFF").withStyle(ChatFormatting.RED);

        ctx.getSource().sendSuccess(
            () -> Component.literal("[WorldsLastPos] Console debug logging is now ").append(stateText),
            true
        );
        return 1;
    }

    private static int executeSaveSelf(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        LastPosManager.recordImmediate(player);
        ctx.getSource().sendSuccess(
            () -> Component.literal("[WorldsLastPos] Saved your current position in " + player.level().dimension().identifier() + ".")
                .withStyle(ChatFormatting.GREEN),
            false
        );
        return 1;
    }

    private static int executeScope(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgumentType.getString(ctx, "mode").toLowerCase(Locale.ROOT);
        LastPosConfig config = LastPosConfig.get();

        switch (raw) {
            case "all" -> config.scopeMode = LastPosConfig.ScopeMode.ALL;
            case "creative_survival" -> config.scopeMode = LastPosConfig.ScopeMode.CREATIVE_SURVIVAL;
            default -> {
                ctx.getSource().sendFailure(
                    Component.literal("Invalid scope. Use 'all' or 'creative_survival'.")
                );
                return 0;
            }
        }

        LastPosConfig.save();
        ctx.getSource().sendSuccess(
            () -> Component.literal("[WorldsLastPos] Scope mode set to: " + config.scopeMode.name())
                .withStyle(ChatFormatting.AQUA),
            true
        );
        return 1;
    }

    private static int executeClearAll(
        CommandContext<CommandSourceStack> ctx,
        Collection<NameAndId> profiles
    ) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        LastPosSavedData data = LastPosSavedData.get(server);
        int clearedCount = 0;

        for (NameAndId profile : profiles) {
            if (data.clearAllLocations(profile.id())) {
                clearedCount++;
            }
            String name = profile.name();
            ctx.getSource().sendSuccess(
                () -> Component.literal("[WorldsLastPos] Cleared all saved world positions for " + name + "."),
                true
            );
        }
        return clearedCount;
    }

    private static int executeClearWorld(
        CommandContext<CommandSourceStack> ctx,
        Collection<NameAndId> profiles,
        ServerLevel targetWorld
    ) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        LastPosSavedData data = LastPosSavedData.get(server);
        ResourceKey<Level> dimKey = targetWorld.dimension();
        String dimId = dimKey.identifier().toString();
        int clearedCount = 0;

        for (NameAndId profile : profiles) {
            boolean removed = data.clearLocation(profile.id(), dimKey);
            if (removed) {
                clearedCount++;
            }
            String name = profile.name();
            ctx.getSource().sendSuccess(
                () -> Component.literal(
                    removed
                        ? "[WorldsLastPos] Cleared saved position in " + dimId + " for " + name + "."
                        : "[WorldsLastPos] No saved position found in " + dimId + " for " + name + "."
                ),
                true
            );
        }
        return clearedCount;
    }

    private static int executeInfo(
        CommandContext<CommandSourceStack> ctx,
        Collection<NameAndId> profiles
    ) {
        MinecraftServer server = ctx.getSource().getServer();
        LastPosSavedData data = LastPosSavedData.get(server);

        for (NameAndId profile : profiles) {
            Map<ResourceKey<Level>, SavedLocation> map = data.getAllLocations(profile.id());
            if (map.isEmpty()) {
                ctx.getSource().sendSuccess(
                    () -> Component.literal("[WorldsLastPos] No saved locations for " + profile.name() + "."),
                    false
                );
                continue;
            }

            ctx.getSource().sendSuccess(
                () -> Component.literal("[WorldsLastPos] Saved locations for " + profile.name() + ":")
                    .withStyle(ChatFormatting.GOLD),
                false
            );
            map.forEach((dim, loc) -> ctx.getSource().sendSuccess(
                () -> Component.literal(String.format(
                    Locale.ROOT,
                    " - %s: (%.2f, %.2f, %.2f) [yaw=%.1f, pitch=%.1f]",
                    dim.identifier(), loc.x(), loc.y(), loc.z(), loc.yaw(), loc.pitch()
                )),
                false
            ));
        }
        return 1;
    }
}

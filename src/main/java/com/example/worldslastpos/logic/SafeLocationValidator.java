package com.example.worldslastpos.logic;

import com.example.worldslastpos.data.SavedLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class SafeLocationValidator {
    private static final int MAX_VERTICAL_SCAN = 24;
    private static final int HORIZONTAL_SEARCH_RADIUS = 2;

    private SafeLocationValidator() {}

    public record ValidationResult(SavedLocation location, boolean adjusted, boolean fellBackToSpawn) {}

    public static ValidationResult validate(ServerLevel level, SavedLocation saved, ServerPlayer player) {
        boolean canFly = player.getAbilities().mayfly || player.isCreative();
        int minY = level.getMinY();
        int maxY = level.getMaxY() - 2;

        BlockPos targetFeet = BlockPos.containing(saved.x(), saved.y(), saved.z());

        if (targetFeet.getY() >= minY && targetFeet.getY() <= maxY) {
            if (isSpacePassable(level, targetFeet)) {
                if (canFly || hasSupportWithin(level, targetFeet, 3)) {
                    return new ValidationResult(saved, false, false);
                }
            }
        }

        int startY = Math.max(minY + 1, targetFeet.getY());
        int endY = Math.min(maxY, startY + MAX_VERTICAL_SCAN);

        for (int y = startY; y <= endY; y++) {
            BlockPos candidate = new BlockPos(targetFeet.getX(), y, targetFeet.getZ());
            if (isSafeStandingSpot(level, candidate, canFly)) {
                SavedLocation adjusted = saved.withCoordinates(
                    candidate.getX() + 0.5,
                    candidate.getY(),
                    candidate.getZ() + 0.5
                );
                return new ValidationResult(adjusted, true, false);
            }
        }

        for (int dx = -HORIZONTAL_SEARCH_RADIUS; dx <= HORIZONTAL_SEARCH_RADIUS; dx++) {
            for (int dz = -HORIZONTAL_SEARCH_RADIUS; dz <= HORIZONTAL_SEARCH_RADIUS; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int y = startY; y <= endY; y++) {
                    BlockPos candidate = new BlockPos(targetFeet.getX() + dx, y, targetFeet.getZ() + dz);
                    if (isSafeStandingSpot(level, candidate, canFly)) {
                        SavedLocation adjusted = saved.withCoordinates(
                            candidate.getX() + 0.5,
                            candidate.getY(),
                            candidate.getZ() + 0.5
                        );
                        return new ValidationResult(adjusted, true, false);
                    }
                }
            }
        }

        BlockPos spawnPos = level.getRespawnData().pos();
        Vec3 safeSpawn = Vec3.atBottomCenterOf(spawnPos);
        SavedLocation fallback = new SavedLocation(
            safeSpawn.x,
            safeSpawn.y,
            safeSpawn.z,
            saved.yaw(),
            saved.pitch(),
            saved.timestamp()
        );
        return new ValidationResult(fallback, true, true);
    }

    private static boolean isSafeStandingSpot(ServerLevel level, BlockPos feetPos, boolean canFly) {
        if (!isSpacePassable(level, feetPos)) {
            return false;
        }
        if (canFly) {
            return true;
        }
        BlockState below = level.getBlockState(feetPos.below());
        return !below.getCollisionShape(level, feetPos.below()).isEmpty()
            && !below.getFluidState().is(FluidTags.LAVA);
    }

    private static boolean isSpacePassable(ServerLevel level, BlockPos feetPos) {
        BlockPos headPos = feetPos.above();
        BlockState feetState = level.getBlockState(feetPos);
        BlockState headState = level.getBlockState(headPos);

        boolean feetBlocked = !feetState.getCollisionShape(level, feetPos).isEmpty()
            || feetState.getFluidState().is(FluidTags.LAVA);
        boolean headBlocked = !headState.getCollisionShape(level, headPos).isEmpty()
            || headState.getFluidState().is(FluidTags.LAVA);

        return !feetBlocked && !headBlocked;
    }

    private static boolean hasSupportWithin(ServerLevel level, BlockPos feetPos, int maxDrop) {
        for (int i = 1; i <= maxDrop; i++) {
            BlockPos belowPos = feetPos.below(i);
            if (belowPos.getY() < level.getMinY()) {
                return false;
            }
            BlockState below = level.getBlockState(belowPos);
            if (below.getFluidState().is(FluidTags.LAVA)) {
                return false;
            }
            if (!below.getCollisionShape(level, belowPos).isEmpty()) {
                return true;
            }
        }
        return false;
    }
}

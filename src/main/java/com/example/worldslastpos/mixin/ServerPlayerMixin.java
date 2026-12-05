package com.example.worldslastpos.mixin;

import com.example.worldslastpos.logic.LastPosManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {

    @Inject(
        method = "die(Lnet/minecraft/world/damagesource/DamageSource;)V",
        at = @At("HEAD")
    )
    private void worldslastpos$onPlayerDie(DamageSource cause, CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        LastPosManager.onPlayerDeath(self);
    }

    @ModifyVariable(
        method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;",
        at = @At("HEAD"),
        argsOnly = true
    )
    private TeleportTransition worldslastpos$overrideCrossWorldSpawn(TeleportTransition transition) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        return LastPosManager.interceptTeleportTransition(self, transition);
    }

    @Inject(
        method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FFZ)Z",
        at = @At("HEAD")
    )
    private void worldslastpos$beforeCrossWorldTeleportTo(
        ServerLevel targetLevel,
        double x,
        double y,
        double z,
        Set<Relative> relatives,
        float yaw,
        float pitch,
        boolean resetCamera,
        CallbackInfoReturnable<Boolean> cir
    ) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        LastPosManager.onCrossWorldDeparture(self, targetLevel);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void worldslastpos$onPlayerTick(CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        LastPosManager.onPlayerTick(self);
    }
}

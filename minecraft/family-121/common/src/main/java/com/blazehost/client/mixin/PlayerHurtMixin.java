package com.blazehost.client.mixin;

import com.blazehost.client.BlazeHostRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
public class PlayerHurtMixin {
    @Inject(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private void blazehost$cancelDamage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        cancel(cir);
    }

    @Inject(
            method = "hurtServer(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private void blazehost$cancelDamageServer(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        cancel(cir);
    }

    @Inject(
            method = "hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private void blazehost$cancelDamageServerLevel(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        cancel(cir);
    }

    private static void cancel(CallbackInfoReturnable<Boolean> cir) {
        if (BlazeHostRuntime.get() != null && !BlazeHostRuntime.get().bridge().isPlayerDamageAllowed()) {
            cir.setReturnValue(false);
        }
    }
}

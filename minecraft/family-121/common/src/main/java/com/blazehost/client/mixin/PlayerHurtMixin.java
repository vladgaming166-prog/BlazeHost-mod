package com.blazehost.client.mixin;

import com.blazehost.client.BlazeHostRuntime;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
public class PlayerHurtMixin {
    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void blazehost$cancelDamage(CallbackInfoReturnable<Boolean> cir) {
        if (BlazeHostRuntime.get() != null && !BlazeHostRuntime.get().bridge().isPlayerDamageAllowed()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void blazehost$cancelDamageSource(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (BlazeHostRuntime.get() != null && !BlazeHostRuntime.get().bridge().isPlayerDamageAllowed()) {
            cir.setReturnValue(false);
        }
    }
}

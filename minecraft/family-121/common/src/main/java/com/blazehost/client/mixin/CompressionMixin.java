package com.blazehost.client.mixin;

import com.blazehost.core.BlazeHostClient;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftServer.class)
public class CompressionMixin {
    @Inject(method = "getCompressionThreshold", at = @At("HEAD"), cancellable = true)
    private void blazehost$disableCompression(CallbackInfoReturnable<Integer> cir) {
        BlazeHostClient client = BlazeHostClient.get();
        if (client != null && client.isHosting()) {
            cir.setReturnValue(-1);
        }
    }
}

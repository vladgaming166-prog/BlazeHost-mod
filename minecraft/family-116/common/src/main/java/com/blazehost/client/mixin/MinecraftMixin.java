package com.blazehost.client.mixin;

import com.blazehost.client.BlazeHostRuntime;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void blazehost$tick(CallbackInfo ci) {
        if (BlazeHostRuntime.get() != null) {
            BlazeHostRuntime.get().clientTick((Minecraft) (Object) this);
        }
    }
}

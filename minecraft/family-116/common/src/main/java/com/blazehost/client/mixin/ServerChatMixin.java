package com.blazehost.client.mixin;

import com.blazehost.client.BlazeHostRuntime;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public class ServerChatMixin {
    @Inject(method = "broadcastChatMessage", at = @At("HEAD"), cancellable = true)
    private void blazehost$disableChat(CallbackInfo ci) {
        if (BlazeHostRuntime.get() != null && !BlazeHostRuntime.get().bridge().isChatAllowed()) {
            ci.cancel();
        }
    }

    @Inject(method = "tryHandleChat", at = @At("HEAD"), cancellable = true)
    private void blazehost$disableTryChat(String message, Runnable onFailure, CallbackInfo ci) {
        if (BlazeHostRuntime.get() != null && !BlazeHostRuntime.get().bridge().isChatAllowed()) {
            ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
            self.player.sendSystemMessage(Component.literal("Chat is disabled on this BlazeHost world."));
            ci.cancel();
        }
    }
}

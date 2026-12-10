package com.blazehost.client.mixin;

import com.blazehost.client.BlazeHostRuntime;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public class ServerChatMixin {
    @Inject(method = "handleChat", at = @At("HEAD"), cancellable = true, require = 1)
    private void blazehost$disableChat(ServerboundChatPacket packet, CallbackInfo ci) {
        if (BlazeHostRuntime.get() != null && !BlazeHostRuntime.get().bridge().isChatAllowed()) {
            ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
            self.player.sendSystemMessage(Component.literal("Chat is disabled on this BlazeHost world."));
            ci.cancel();
        }
    }
}

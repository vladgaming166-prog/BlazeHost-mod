package com.blazehost.client.mixin;

import com.blazehost.client.BlazeHostRuntime;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.time.Instant;
import java.util.Optional;

@Mixin(ServerGamePacketListenerImpl.class)
public class ServerChatMixin {
    @Inject(
            method = "handleChat(Lnet/minecraft/network/protocol/game/ServerboundChatPacket;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void blazehost$disableChat(ServerboundChatPacket packet, CallbackInfo ci) {
        if (chatBlocked()) {
            notifyChatDisabled();
            ci.cancel();
        }
    }

    @Inject(
            method = "handleChatCommand(Lnet/minecraft/network/protocol/game/ServerboundChatCommandPacket;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void blazehost$disableCommands(ServerboundChatCommandPacket packet, CallbackInfo ci) {
        if (chatBlocked()) {
            notifyChatDisabled();
            ci.cancel();
        }
    }

    @Inject(
            method = "tryHandleChat(Ljava/lang/String;Ljava/time/Instant;Lnet/minecraft/network/chat/LastSeenMessages$Update;)Ljava/util/Optional;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void blazehost$disableTryChat(
            String message,
            Instant timestamp,
            LastSeenMessages.Update lastSeen,
            CallbackInfoReturnable<Optional<LastSeenMessages>> cir
    ) {
        if (chatBlocked()) {
            notifyChatDisabled();
            cir.setReturnValue(Optional.empty());
        }
    }

    @Inject(
            method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void blazehost$disableBroadcast(PlayerChatMessage message, CallbackInfo ci) {
        if (chatBlocked()) {
            ci.cancel();
        }
    }

    private static boolean chatBlocked() {
        return BlazeHostRuntime.get() != null && !BlazeHostRuntime.get().bridge().isChatAllowed();
    }

    private void notifyChatDisabled() {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        self.player.sendSystemMessage(Component.literal("Chat is disabled on this BlazeHost world."));
    }
}

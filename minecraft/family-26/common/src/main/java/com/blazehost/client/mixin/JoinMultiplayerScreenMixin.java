package com.blazehost.client.mixin;

import com.blazehost.client.BlazeHostRuntime;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(JoinMultiplayerScreen.class)
public abstract class JoinMultiplayerScreenMixin extends Screen {
    protected JoinMultiplayerScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("RETURN"))
    private void blazehost$addButton(CallbackInfo ci) {
        this.addRenderableWidget(Button.builder(Component.literal("BlazeHost"), button -> {
            if (this.minecraft != null) {
                BlazeHostRuntime.get().openMenu(this.minecraft);
            }
        }).bounds(this.width / 2 + 158, this.height - 52, 100, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Online Friends"), button -> {
            if (this.minecraft != null) {
                this.minecraft.gui.setScreen(new com.blazehost.client.gui.BlazeHostOnlineFriendsScreen(this));
            }
        }).bounds(this.width / 2 + 158, this.height - 28, 100, 20).build());
    }
}

package com.blazehost.client.mixin;

import com.blazehost.client.BlazeHostRuntime;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
    protected PauseScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("RETURN"))
    private void blazehost$addButton(CallbackInfo ci) {
        this.addRenderableWidget(Button.builder(Component.literal("BlazeHost"), button -> {
            if (this.minecraft != null) {
                BlazeHostRuntime.get().openMenu(this.minecraft);
            }
        }).bounds(this.width - 110, 8, 100, 20).build());
    }
}

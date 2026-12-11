package com.blazehost.fabric;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.client.platform.VanillaMcBridge;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;

public class BlazeHostFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        BlazeHostRuntime runtime = new BlazeHostRuntime(new VanillaMcBridge());
        runtime.initialize(FabricLoader.getInstance().getGameDir());
        if (runtime.openMenuKey() != null) {
            KeyBindingHelper.registerKeyBinding(runtime.openMenuKey());
        }
    }
}

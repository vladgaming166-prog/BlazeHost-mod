package com.blazehost.forge;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.client.platform.VanillaMcBridge;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod("blazehost")
public class BlazeHostForge {
    public BlazeHostForge() {
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist != Dist.CLIENT) {
            return;
        }
        BlazeHostRuntime runtime = new BlazeHostRuntime(new VanillaMcBridge());
        runtime.initialize(FMLPaths.GAMEDIR.get());
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener((RegisterKeyMappingsEvent event) -> {
            if (runtime.openMenuKey() != null) {
                event.register(runtime.openMenuKey());
            }
        });
    }
}

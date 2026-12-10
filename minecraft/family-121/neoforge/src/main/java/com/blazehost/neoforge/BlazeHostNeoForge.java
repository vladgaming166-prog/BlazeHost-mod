package com.blazehost.neoforge;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.client.platform.VanillaMcBridge;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

@Mod(value = "blazehost", dist = Dist.CLIENT)
public class BlazeHostNeoForge {
    public BlazeHostNeoForge(IEventBus modBus) {
        BlazeHostRuntime runtime = new BlazeHostRuntime(new VanillaMcBridge());
        runtime.initialize(FMLPaths.GAMEDIR.get());
        modBus.addListener((RegisterKeyMappingsEvent event) -> {
            if (runtime.openMenuKey() != null) {
                event.register(runtime.openMenuKey());
            }
        });
    }
}

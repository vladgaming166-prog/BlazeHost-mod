package com.blazehost.neoforge;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.client.platform.VanillaMcBridge;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientTickEvent;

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
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            if (runtime.openMenuKey() != null) {
                // tick mixin also handles this; key mapping registration is the important part
            }
        });
    }
}

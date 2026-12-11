package com.blazehost.forge;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.client.platform.VanillaMcBridge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod("blazehost")
public class BlazeHostForge {
    public BlazeHostForge() {
        BlazeHostRuntime runtime = new BlazeHostRuntime(new VanillaMcBridge());
        runtime.initialize(FMLPaths.GAMEDIR.get());
    }
}

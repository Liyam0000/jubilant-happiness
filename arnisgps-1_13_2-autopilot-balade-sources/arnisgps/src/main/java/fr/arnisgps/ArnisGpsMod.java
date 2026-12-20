package fr.arnisgps;

import fr.arnisgps.item.ModItems;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod(ArnisGpsMod.MODID)
public class ArnisGpsMod {
    public static final String MODID = "arnisgps";

    public ArnisGpsMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModItems.register(modBus); // objets (radio portable) : serveur ET client
        // Tout le reste (GPS, radio, pilote auto...) est 100 % client : rien à faire sur un serveur dédié.
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        fr.arnisgps.client.ClientBootstrap.init(modBus);
    }
}

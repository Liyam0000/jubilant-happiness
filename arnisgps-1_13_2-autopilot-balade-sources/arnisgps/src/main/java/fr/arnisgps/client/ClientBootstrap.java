package fr.arnisgps.client;

import fr.arnisgps.pad.GamepadConfig;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/** Démarrage côté client uniquement (séparé de ArnisGpsMod pour ne jamais charger de classes client sur un serveur). */
public final class ClientBootstrap {
    private ClientBootstrap() {}

    public static void init(IEventBus modBus) {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, GpsConfig.SPEC);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, GamepadConfig.SPEC, "arnisgps-gamepad.toml");
        // Mods > ArnisGPS > Configurer : écran de thèmes et de réglages
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) -> new ConfigScreen(parent)));
        ArnisGpsClient.init(modBus);
    }
}

package fr.arnisgps.client;

import fr.arnisgps.item.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/** Partie client de la radio portable (jamais chargée sur un serveur dédié). */
public final class RadioItemClient {
    private RadioItemClient() {}

    /** Clic droit avec la radio en main : allume / éteint la radio du mod. */
    public static void toggleHeld() {
        Radio.toggle(Minecraft.getInstance());
    }

    /** Le joueur tient la radio portable (main principale ou seconde main). */
    public static boolean holdingRadio(Player p) {
        return p.getMainHandItem().is(ModItems.RADIO.get()) || p.getOffhandItem().is(ModItems.RADIO.get());
    }
}

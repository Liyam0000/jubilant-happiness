package fr.arnisgps.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import fr.arnisgps.ArnisGpsMod;
import fr.arnisgps.geo.GeoMapper;
import fr.arnisgps.geo.GeoMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Lieux iconiques des villes, lus dans le « metadata.json » (clé "landmarks") :
 * <ul>
 *   <li>quand le joueur passe à moins de {@code radius} mètres d'un lieu, une notification « X découvert » s'affiche
 *       (une seule fois par monde, mémorisé dans config/arnisgps/discovered.json) ;</li>
 *   <li>le pilote automatique sans destination s'en sert (et d'un point au hasard) pour se balader dans la zone
 *       « roam » du metadata.json (par défaut : Lyon et ses alentours).</li>
 * </ul>
 * Ordre de recherche du metadata : dossier du monde solo, config/arnisgps/, version embarquée dans le mod.
 */
public final class Landmarks {
    public static final Landmarks INSTANCE = new Landmarks();
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final double DEFAULT_RADIUS_M = 120.0;

    public record Landmark(String name, String city, double lat, double lon, double radius) {}

    private List<Landmark> list = List.of();
    /** Zone de balade : Lyon + alentours (centre en lat/lon, rayon en km). */
    private double roamLat = 45.7640, roamLon = 4.8357, roamKm = 25.0;
    private boolean loaded;
    private final Set<String> found = new HashSet<>();
    private String foundWorld;
    private final Random rnd = new Random();

    private Landmarks() {}

    /** Connexion / déconnexion : tout est relu au prochain besoin. */
    public void reset() {
        loaded = false;
        list = List.of();
        found.clear();
        foundWorld = null;
    }

    public List<Landmark> all() { return list; }

    // ------------------------------------------------------------------ chargement

    private static List<JsonObject> sources(Minecraft mc) {
        List<JsonObject> out = new ArrayList<>();
        List<Path> files = new ArrayList<>();
        try {
            if (mc.getSingleplayerServer() != null) {
                files.add(mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).resolve("metadata.json"));
            }
        } catch (Throwable ignored) {
            // pas de dossier de monde : on passe au suivant
        }
        files.add(FMLPaths.CONFIGDIR.get().resolve("arnisgps").resolve("metadata.json"));
        for (Path p : files) {
            if (!Files.isRegularFile(p)) continue;
            try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                out.add(JsonParser.parseReader(r).getAsJsonObject());
            } catch (Exception e) {
                LOGGER.warn("[{}] metadata illisible pour les lieux ({}): {}", ArnisGpsMod.MODID, p, e.toString());
            }
        }
        try (InputStream in = Landmarks.class.getResourceAsStream("/arnisgps_default_metadata.json")) {
            if (in != null) out.add(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (Exception e) {
            LOGGER.warn("[{}] metadata embarqué illisible pour les lieux: {}", ArnisGpsMod.MODID, e.toString());
        }
        return out;
    }

    private void ensureLoaded(Minecraft mc) {
        if (loaded) return;
        loaded = true;
        List<Landmark> lm = null;
        boolean roamSet = false;
        for (JsonObject o : sources(mc)) {
            if (lm == null && o.has("landmarks") && o.get("landmarks").isJsonArray()) {
                lm = parseLandmarks(o.getAsJsonArray("landmarks"));
            }
            if (!roamSet && o.has("roam") && o.get("roam").isJsonObject()) {
                try {
                    JsonObject r = o.getAsJsonObject("roam");
                    roamLat = r.get("lat").getAsDouble();
                    roamLon = r.get("lon").getAsDouble();
                    roamKm = Math.max(1.0, r.get("radiusKm").getAsDouble());
                    roamSet = true;
                } catch (Exception e) {
                    LOGGER.warn("[{}] zone « roam » invalide: {}", ArnisGpsMod.MODID, e.toString());
                }
            }
            if (lm != null && roamSet) break;
        }
        list = lm != null ? List.copyOf(lm) : List.of();
        LOGGER.info("[{}] {} lieux iconiques chargés, zone de balade {} km autour de {}, {}", ArnisGpsMod.MODID,
                list.size(), roamKm, roamLat, roamLon);
    }

    private static List<Landmark> parseLandmarks(JsonArray arr) {
        List<Landmark> out = new ArrayList<>();
        for (JsonElement el : arr) {
            try {
                JsonObject o = el.getAsJsonObject();
                out.add(new Landmark(o.get("name").getAsString(),
                        o.has("city") ? o.get("city").getAsString() : "",
                        o.get("lat").getAsDouble(), o.get("lon").getAsDouble(),
                        o.has("radius") ? Math.max(10.0, o.get("radius").getAsDouble()) : DEFAULT_RADIUS_M));
            } catch (Exception e) {
                LOGGER.warn("[{}] lieu ignoré (champs name/lat/lon attendus): {}", ArnisGpsMod.MODID, e.toString());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ lieux découverts

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("arnisgps").resolve("discovered.json");
    }

    private void ensureFound(String world) {
        if (world.equals(foundWorld)) return;
        foundWorld = world;
        found.clear();
        Path p = file();
        if (!Files.isRegularFile(p)) return;
        try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
            if (root.has("worlds") && root.getAsJsonObject("worlds").has(world)) {
                for (JsonElement el : root.getAsJsonObject("worlds").getAsJsonArray(world)) found.add(el.getAsString());
            }
        } catch (Exception e) {
            LOGGER.warn("[{}] discovered.json illisible: {}", ArnisGpsMod.MODID, e.toString());
        }
    }

    private void save() {
        try {
            Path p = file();
            JsonObject root = new JsonObject();
            if (Files.isRegularFile(p)) {
                try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                    root = JsonParser.parseReader(r).getAsJsonObject();
                } catch (Exception ignored) {
                    root = new JsonObject();
                }
            }
            JsonObject worlds = root.has("worlds") ? root.getAsJsonObject("worlds") : new JsonObject();
            JsonArray names = new JsonArray();
            for (String n : found) names.add(n);
            worlds.add(foundWorld, names);
            root.add("worlds", worlds);
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("[{}] sauvegarde des lieux découverts impossible: {}", ArnisGpsMod.MODID, e.toString());
        }
    }

    /** Appelé toutes les 10 ticks : détecte les lieux iconiques à proximité. */
    public void tick(Minecraft mc, GeoMapper m) {
        if (mc.player == null) return;
        ensureLoaded(mc);
        if (list.isEmpty()) return;
        ensureFound(ArnisGpsClient.worldKey());
        double pLat = m.lat(mc.player.getZ()), pLon = m.lon(mc.player.getX());
        for (Landmark l : list) {
            if (found.contains(l.name())) continue;
            if (GeoMath.haversine(pLat, pLon, l.lat(), l.lon()) <= l.radius()) {
                found.add(l.name());
                save();
                announce(mc, l);
            }
        }
    }

    private void announce(Minecraft mc, Landmark l) {
        if (!GpsConfig.LANDMARK_TOASTS.get()) return;
        int total = 0, done = 0;
        for (Landmark o : list) {
            if (!o.city().equals(l.city())) continue;
            total++;
            if (found.contains(o.name())) done++;
        }
        Component title = Component.translatable("toast.arnisgps.discovered", l.name());
        Component sub = l.city().isEmpty() ? null : Component.literal(l.city() + " · " + done + "/" + total);
        SystemToast.add(mc.getToasts(), SystemToast.SystemToastIds.PERIODIC_NOTIFICATION, title, sub);
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F, 1.0F));
    }

    // ------------------------------------------------------------------ balade (pilote auto sans destination)

    private static boolean usable(GeoMapper m, double lat, double lon) {
        return m.inBounds(m.x(lon), m.z(lat));
    }

    /**
     * Prochaine destination de balade {lat, lon}, toujours dans la zone « roam » (Lyon et alentours) et dans la map :
     * un lieu iconique (de préférence pas encore découvert) ou un point au hasard. null si rien de valide.
     */
    public double[] pickWanderTarget(Minecraft mc, GeoMapper m, double pLat, double pLon) {
        ensureLoaded(mc);
        ensureFound(ArnisGpsClient.worldKey());
        double radiusM = roamKm * 1000.0;
        List<Landmark> fresh = new ArrayList<>(), seen = new ArrayList<>();
        for (Landmark l : list) {
            if (!usable(m, l.lat(), l.lon())) continue;
            if (GeoMath.haversine(roamLat, roamLon, l.lat(), l.lon()) > radiusM) continue;
            if (GeoMath.haversine(pLat, pLon, l.lat(), l.lon()) < 300.0) continue;
            (found.contains(l.name()) ? seen : fresh).add(l);
        }
        if ((!fresh.isEmpty() || !seen.isEmpty()) && rnd.nextDouble() < 0.55) {
            List<Landmark> pool = (!fresh.isEmpty() && (seen.isEmpty() || rnd.nextDouble() < 0.75)) ? fresh : seen;
            Landmark l = pool.get(rnd.nextInt(pool.size()));
            return new double[] {l.lat(), l.lon()};
        }
        for (int i = 0; i < 40; i++) {
            double r = radiusM * Math.sqrt(rnd.nextDouble()), th = rnd.nextDouble() * 2.0 * Math.PI;
            double lat = roamLat + r * Math.cos(th) / 111_320.0;
            double lon = roamLon + r * Math.sin(th) / (111_320.0 * Math.cos(Math.toRadians(roamLat)));
            if (!usable(m, lat, lon)) continue;
            if (GeoMath.haversine(pLat, pLon, lat, lon) < 600.0) continue;
            return new double[] {lat, lon};
        }
        List<Landmark> any = new ArrayList<>(fresh);
        any.addAll(seen);
        if (any.isEmpty()) return null;
        Landmark l = any.get(rnd.nextInt(any.size()));
        return new double[] {l.lat(), l.lon()};
    }
}

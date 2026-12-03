package dev.warband;

import com.google.gson.reflect.TypeToken;
import dev.warband.bot.BotPlayer;
import dev.warband.data.BotData;
import dev.warband.data.Store;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

/** Persistent spawn points that keep a number of bots alive. */
public class Spawners {
    public static class Spawner {
        public String id;
        public String dimension;
        public double x, y, z;
        public float yaw;
        public String kit;
        public String difficulty;
        public String team;
        public String behavior = "aggressive";
        public int count = 1;
        public int respawnSeconds = 15;
        /** Only spawn while a real player is this close (0 = always). */
        public double activationRange = 64;
        public boolean enabled = false;
        transient int cooldown;
        transient int serial;
    }

    private Map<String, Spawner> spawners = new LinkedHashMap<>();

    public void load() {
        spawners = Store.read(Store.spawnerFile(), new TypeToken<LinkedHashMap<String, Spawner>>() {
        }.getType(), new LinkedHashMap<>());
    }

    public void save() {
        Store.write(Store.spawnerFile(), spawners);
    }

    public Map<String, Spawner> all() {
        return spawners;
    }

    private static String prefix(Spawner s) {
        String p = s.id.replaceAll("[^A-Za-z0-9_]", "_");
        return p.length() > 11 ? p.substring(0, 11) : p;
    }

    /** Runs once a second. */
    public void tick() {
        for (Spawner s : spawners.values()) {
            if (!s.enabled) continue;
            if (s.cooldown > 0) {
                s.cooldown--;
                continue;
            }
            int alive = 0;
            for (BotPlayer b : Warband.bots().all()) if (s.id.equals(b.data.spawner)) alive++;
            if (alive >= s.count || !playerNear(s)) continue;
            // Names are reused to keep the tab list and logs tidy.
            for (int n = 1; n <= s.count; n++) {
                String name = prefix(s) + "_" + n;
                if (!Warband.bots().isNameFree(name)) continue;
                BotData d = BotData.create(name, s.dimension, s.x, s.y, s.z, s.yaw);
                if (s.kit != null) d.kit = s.kit;
                if (s.difficulty != null) d.difficulty = s.difficulty;
                d.team = s.team;
                d.behavior = s.behavior;
                d.spawner = s.id;
                d.respawn = false;
                Warband.bots().spawn(d, new Vec3(s.x, s.y, s.z), s.yaw);
            }
            s.cooldown = Math.max(1, s.respawnSeconds);
        }
    }

    private boolean playerNear(Spawner s) {
        if (s.activationRange <= 0) return true;
        for (var p : Warband.bots().level(s.dimension).players()) {
            if (!(p instanceof BotPlayer) && p.distanceToSqr(s.x, s.y, s.z) < s.activationRange * s.activationRange) return true;
        }
        return false;
    }
}

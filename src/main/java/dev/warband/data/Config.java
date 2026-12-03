package dev.warband.data;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Every public field here is a setting: editable in config.json, /wb config and the GUI. */
public class Config {
    // Performance
    public int maxBots = 100;
    public int spawnsPerTick = 2;
    public int thinkInterval = 5;
    public double aiBudgetMs = 5.0;
    public double sleepRange = 128;
    public boolean pathfinding = true;
    public int pathNodesPerTick = 600;
    // General
    public boolean restoreBotsOnRestart = true;
    public boolean joinLeaveMessages = false;
    public String defaultDifficulty = "medium";
    public String defaultKit = "sword";
    public String defaultBehavior = "defensive";
    public boolean defaultRespawn = false;
    public boolean defaultDropItems = false;
    public int respawnDelayTicks = 60;
    // Combat
    public double aggroRange = 24;
    public double leashRange = 48;
    public boolean targetPlayers = true;
    public boolean targetBots = true;
    public boolean targetMobs = false;
    public boolean useShield = true;
    public boolean useBow = true;
    public boolean useGapples = true;
    public boolean usePotions = true;
    public boolean useTotems = true;
    public boolean usePearls = false;
    public boolean useCobwebs = false;
    public int cobwebLifetimeTicks = 200;
    public boolean infiniteArrows = true;
    // Marching and horns
    public boolean hornsEnabled = true;
    public boolean hornOpsCommandAll = false;
    public boolean hornTeamMembersCommand = false;
    public double hornRange = 96;
    public double formationSpacing = 2.0;
    public int formationWidth = 4;
    public String formation = "column";
    public boolean marchDefends = true;
    public double marchTeleportDistance = 48;
    public String hornPonder = "march";
    public String hornSing = "halt";
    public String hornSeek = "follow";
    public String hornFeel = "guard";
    public String hornAdmire = "formation";
    public String hornCall = "charge";
    public String hornYearn = "retreat";
    public String hornDream = "disband";

    public Map<String, Difficulty> difficulties = Difficulty.defaults();

    public Difficulty difficulty(String name) {
        Difficulty d = name == null ? null : difficulties.get(name);
        if (d == null) d = difficulties.get(defaultDifficulty);
        return d != null ? d : new Difficulty();
    }

    public void sanitize() {
        if (difficulties == null || difficulties.isEmpty()) difficulties = Difficulty.defaults();
        thinkInterval = Math.max(1, thinkInterval);
        spawnsPerTick = Math.max(1, spawnsPerTick);
        formationWidth = Math.max(1, formationWidth);
        formationSpacing = Math.max(1.0, formationSpacing);
    }

    public static List<Field> fields(Class<?> type) {
        List<Field> out = new ArrayList<>();
        for (Field f : type.getFields()) {
            Class<?> t = f.getType();
            if (Modifier.isStatic(f.getModifiers())) continue;
            if (t == boolean.class || t == int.class || t == double.class || t == String.class) out.add(f);
        }
        return out;
    }

    public static Map<String, String> describe(Object o) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Field f : fields(o.getClass())) out.put(f.getName(), String.valueOf(read(o, f.getName())));
        return out;
    }

    public static Object read(Object o, String key) {
        try {
            return o.getClass().getField(key).get(o);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** Returns null on success, otherwise a readable error. */
    public static String write(Object o, String key, String value) {
        for (Field f : fields(o.getClass())) {
            if (!f.getName().equalsIgnoreCase(key)) continue;
            try {
                Class<?> t = f.getType();
                if (t == boolean.class) {
                    if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) return "Use true or false";
                    f.setBoolean(o, Boolean.parseBoolean(value));
                } else if (t == int.class) {
                    f.setInt(o, Integer.parseInt(value));
                } else if (t == double.class) {
                    double d = Double.parseDouble(value);
                    if (!Double.isFinite(d)) return "Not a finite number";
                    f.setDouble(o, d);
                } else {
                    f.set(o, value);
                }
                return null;
            } catch (NumberFormatException e) {
                return "Not a number: " + value;
            } catch (IllegalAccessException e) {
                return e.getMessage();
            }
        }
        return "Unknown setting: " + key;
    }
}

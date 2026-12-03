package dev.warband.data;

import java.util.LinkedHashMap;
import java.util.Map;

public class Difficulty {
    public int reactionTicks = 5;
    public double aimSpeed = 25;
    public double aimError = 4;
    public double attackCharge = 0.92;
    public double reach = 3.0;
    public double missChance = 0.12;
    public double critChance = 0.35;
    public double sprintResetChance = 0.5;
    public double strafeChance = 0.5;
    public double shieldChance = 0.4;
    public double healAt = 10;

    private static Difficulty of(int reaction, double speed, double error, double charge, double reach, double miss,
                                 double crit, double wtap, double strafe, double shield, double heal) {
        Difficulty d = new Difficulty();
        d.reactionTicks = reaction;
        d.aimSpeed = speed;
        d.aimError = error;
        d.attackCharge = charge;
        d.reach = reach;
        d.missChance = miss;
        d.critChance = crit;
        d.sprintResetChance = wtap;
        d.strafeChance = strafe;
        d.shieldChance = shield;
        d.healAt = heal;
        return d;
    }

    public static Map<String, Difficulty> defaults() {
        Map<String, Difficulty> m = new LinkedHashMap<>();
        m.put("easy", of(10, 12, 10, 0.75, 2.7, 0.30, 0.05, 0.1, 0.15, 0.1, 6));
        m.put("medium", of(5, 25, 4, 0.92, 3.0, 0.12, 0.35, 0.5, 0.5, 0.4, 10));
        m.put("hard", of(3, 40, 2, 0.95, 3.0, 0.05, 0.65, 0.8, 0.8, 0.65, 12));
        m.put("expert", of(2, 60, 1, 0.98, 3.0, 0.02, 0.85, 0.95, 0.9, 0.8, 13));
        m.put("perfect", of(0, 180, 0, 1.0, 3.0, 0.0, 1.0, 1.0, 1.0, 1.0, 14));
        return m;
    }
}

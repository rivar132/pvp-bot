package dev.warband.data;

import dev.warband.Warband;

/** Persistent per-bot state. */
public class BotData {
    public String name;
    public String skin;
    public String team;
    public String kit;
    public String owner;
    public String difficulty;
    /** passive, defensive or aggressive */
    public String behavior;
    public String spawner;
    public boolean invulnerable;
    public boolean respawn;
    public boolean dropItems;
    public String dimension;
    public double x, y, z;
    public float yaw;
    public String homeDimension;
    public double homeX, homeY, homeZ;

    public static BotData create(String name, String dimension, double x, double y, double z, float yaw) {
        Config c = Warband.config();
        BotData d = new BotData();
        d.name = name;
        d.kit = c.defaultKit;
        d.difficulty = c.defaultDifficulty;
        d.behavior = c.defaultBehavior;
        d.respawn = c.defaultRespawn;
        d.dropItems = c.defaultDropItems;
        d.dimension = dimension;
        d.homeDimension = dimension;
        d.x = d.homeX = x;
        d.y = d.homeY = y;
        d.z = d.homeZ = z;
        d.yaw = yaw;
        return d;
    }
}

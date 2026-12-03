package dev.warband.data;

import dev.warband.bot.BotPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.LinkedHashMap;
import java.util.Map;

public class Teams {
    private Map<String, Team> teams = new LinkedHashMap<>();

    public void load() {
        teams = Store.loadTeams();
    }

    public void save() {
        Store.saveTeams(teams);
    }

    public Map<String, Team> all() {
        return teams;
    }

    public Team get(String name) {
        return name == null ? null : teams.get(name);
    }

    public Team create(String name, String leader) {
        Team t = new Team();
        t.name = name;
        t.leader = leader;
        teams.put(name, t);
        save();
        return t;
    }

    /** The team an entity belongs to: bots by their data, players by membership. */
    public Team of(Entity e) {
        if (e instanceof BotPlayer b) return get(b.data.team);
        if (e instanceof Player p) {
            String name = p.getGameProfile().name();
            for (Team t : teams.values()) if (t.hasMember(name)) return t;
        }
        return null;
    }

    public boolean allied(Entity a, Entity b) {
        Team t = of(a);
        if (t != null && t == of(b)) return true;
        if (a instanceof BotPlayer bot && b instanceof Player p && !(b instanceof BotPlayer)) {
            return p.getGameProfile().name().equalsIgnoreCase(bot.data.owner);
        }
        return false;
    }

    public boolean hostile(Entity a, Entity b) {
        Team ta = of(a);
        Team tb = of(b);
        if (ta != null && ta == tb) return false;
        if (ta != null && (ta.hostileToAll || (tb != null && ta.enemies.contains(tb.name)))) return true;
        return tb != null && ta != null && tb.enemies.contains(ta.name);
    }

    /** False when damage should be cancelled because of team friendly-fire rules. */
    public boolean allowsDamage(Entity victim, Entity attacker) {
        if (victim == attacker || (!(victim instanceof BotPlayer) && !(attacker instanceof BotPlayer))) return true;
        Team t = of(victim);
        return t == null || t != of(attacker) || t.friendlyFire;
    }
}

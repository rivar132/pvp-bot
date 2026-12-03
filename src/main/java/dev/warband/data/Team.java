package dev.warband.data;

import java.util.LinkedHashSet;
import java.util.Set;

public class Team {
    public String name;
    /** Player name allowed to command this team with goat horns. */
    public String leader;
    public boolean friendlyFire = false;
    /** Attack every player and bot that is not on this team (aggressive bots only). */
    public boolean hostileToAll = false;
    public Set<String> members = new LinkedHashSet<>();
    public Set<String> enemies = new LinkedHashSet<>();

    public boolean hasMember(String player) {
        for (String m : members) if (m.equalsIgnoreCase(player)) return true;
        return player.equalsIgnoreCase(leader);
    }
}

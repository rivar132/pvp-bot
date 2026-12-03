package dev.warband;

import dev.warband.ai.Brain;
import dev.warband.bot.BotPlayer;
import dev.warband.data.Config;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Formation marching, either behind a leader or towards a destination. */
public class March {
    public static final List<String> FORMATIONS = List.of("column", "line", "square", "wedge", "circle");

    private static final class Group {
        final String key;
        final List<BotPlayer> members;
        UUID leader;
        Vec3 anchor;
        Vec3 destination;
        float heading;
        double speed = 0.18;
        String formation;
        ServerLevel level;

        Group(String key, List<BotPlayer> members) {
            this.key = key;
            this.members = members;
        }
    }

    private record Slot(Group group, int index) {
    }

    private final Map<String, Group> groups = new HashMap<>();
    private final Map<BotPlayer, Slot> slots = new HashMap<>();

    public void clear() {
        groups.clear();
        slots.clear();
    }

    public void follow(String key, List<BotPlayer> bots, ServerPlayer leader) {
        Group g = create(key, bots);
        if (g == null) return;
        g.leader = leader.getUUID();
        g.level = (ServerLevel) leader.level();
        g.anchor = leader.position();
        g.heading = leader.getYRot();
    }

    public void to(String key, List<BotPlayer> bots, Vec3 destination) {
        Group g = create(key, bots);
        if (g == null) return;
        BotPlayer front = g.members.get(0);
        g.level = (ServerLevel) front.level();
        g.anchor = front.position();
        g.destination = destination;
        g.heading = yawTo(g.anchor, destination);
    }

    private Group create(String key, List<BotPlayer> bots) {
        release(bots);
        stop(key);
        if (bots.isEmpty()) return null;
        Group g = new Group(key, new ArrayList<>(bots));
        g.formation = Warband.config().formation;
        groups.put(key, g);
        for (int i = 0; i < g.members.size(); i++) {
            BotPlayer b = g.members.get(i);
            slots.put(b, new Slot(g, i));
            b.brain.march();
        }
        return g;
    }

    private void release(List<BotPlayer> bots) {
        for (BotPlayer b : bots) {
            Slot s = slots.remove(b);
            if (s != null) s.group.members.remove(b);
        }
    }

    public void stop(String key) {
        Group g = groups.remove(key);
        if (g == null) return;
        for (BotPlayer b : g.members) {
            slots.remove(b);
            b.brain.idle();
        }
    }

    /** Removes bots from any march without changing their orders. */
    public void leave(List<BotPlayer> bots) {
        release(bots);
    }

    public String cycleFormation() {
        Config c = Warband.config();
        String next = FORMATIONS.get((FORMATIONS.indexOf(c.formation) + 1) % FORMATIONS.size());
        c.formation = next;
        for (Group g : groups.values()) g.formation = next;
        return next;
    }

    private static float yawTo(Vec3 from, Vec3 to) {
        return (float) Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x)) - 90F;
    }

    public void tick() {
        Iterator<Group> it = groups.values().iterator();
        while (it.hasNext()) {
            Group g = it.next();
            for (int i = g.members.size() - 1; i >= 0; i--) {
                BotPlayer b = g.members.get(i);
                if (b.isRemoved() || b.brain.order() != Brain.Order.MARCH) {
                    g.members.remove(i);
                    slots.remove(b);
                }
            }
            if (g.members.isEmpty()) {
                it.remove();
                continue;
            }
            // Close ranks after losses.
            for (int i = 0; i < g.members.size(); i++) {
                Slot s = slots.get(g.members.get(i));
                if (s == null || s.index != i) slots.put(g.members.get(i), new Slot(g, i));
            }
            if (g.leader != null) {
                ServerPlayer leader = Warband.bots().server().getPlayerList().getPlayer(g.leader);
                if (leader == null || leader.level() != g.level) continue;
                Vec3 now = leader.position();
                // Face the direction of travel, so looking around does not swing the formation.
                if (now.distanceToSqr(g.anchor) > 0.01) {
                    g.heading = yawTo(g.anchor, now);
                    g.speed = Math.sqrt(now.distanceToSqr(g.anchor));
                    g.anchor = now;
                }
            } else if (g.destination != null) {
                Vec3 diff = g.destination.subtract(g.anchor);
                double len = diff.length();
                if (len > g.speed) {
                    // Wait for stragglers instead of running away from them.
                    BotPlayer front = g.members.get(0);
                    if (front.position().distanceToSqr(g.anchor) < 36) {
                        g.anchor = g.anchor.add(diff.scale(g.speed / len));
                        g.heading = yawTo(g.anchor, g.destination);
                    }
                } else {
                    g.anchor = g.destination;
                }
            }
        }
    }

    /** Moves one bot toward its place in the formation. */
    public void drive(Brain brain) {
        Slot s = slots.get(brain.bot());
        if (s == null) {
            brain.idle();
            return;
        }
        Group g = s.group;
        if (brain.bot().level() != g.level) return;
        double[] o = offset(g.formation, s.index, g.members.size(), g.leader != null);
        double yaw = Math.toRadians(g.heading);
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double x = g.anchor.x - fz * o[0] - fx * o[1];
        double z = g.anchor.z + fx * o[0] - fz * o[1];
        // Keep the bot's own height so formations work on slopes.
        double y = Math.abs(brain.bot().getY() - g.anchor.y) < 8 ? brain.bot().getY() : g.anchor.y;
        brain.walk(new Vec3(x, y, z), g.speed, g.heading);
    }

    /** {sideways, behind} offset in blocks. */
    private static double[] offset(String formation, int i, int count, boolean hasLeader) {
        Config c = Warband.config();
        double s = c.formationSpacing;
        int width = switch (formation) {
            case "line" -> Math.max(1, count);
            case "square" -> (int) Math.ceil(Math.sqrt(count));
            default -> Math.min(c.formationWidth, Math.max(1, count));
        };
        double lead = hasLeader ? s : 0;
        if (formation.equals("wedge")) {
            int rank = (i + 1) / 2;
            double side = i == 0 ? 0 : (i % 2 == 1 ? -rank : rank);
            return new double[]{side * s, lead + rank * s};
        }
        if (formation.equals("circle")) {
            double radius = Math.max(s, count * s / (2 * Math.PI));
            double angle = 2 * Math.PI * i / Math.max(1, count);
            return new double[]{Math.sin(angle) * radius, Math.cos(angle) * radius};
        }
        int row = i / width;
        int column = i % width;
        return new double[]{(column - (width - 1) / 2.0) * s, lead + row * s};
    }
}

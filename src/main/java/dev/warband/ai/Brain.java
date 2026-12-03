package dev.warband.ai;

import dev.warband.Warband;
import dev.warband.bot.BotPlayer;
import dev.warband.data.Config;
import dev.warband.data.Team;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Decides what a bot is doing. Expensive decisions are staggered across ticks. */
public class Brain {
    public enum Order {IDLE, GUARD, FOLLOW, MARCH, PATROL}

    private static long spentNanos;
    private static double lastTickMs;
    private static double averageMs;

    private final BotPlayer bot;
    private final Movement movement;
    private final Combat combat;

    private LivingEntity target;
    private boolean forcedTarget;
    private Order order = Order.IDLE;
    private Vec3 anchor;
    private UUID followId;
    private final List<Vec3> patrol = new ArrayList<>();
    private int patrolIndex;
    private int lastHurtSeen;

    public Brain(BotPlayer bot) {
        this.bot = bot;
        this.movement = new Movement(bot);
        this.combat = new Combat(bot, movement);
    }

    /** Called once per server tick, before bots are ticked again. */
    public static void endOfTick() {
        lastTickMs = spentNanos / 1_000_000.0;
        averageMs = averageMs * 0.98 + lastTickMs * 0.02;
        spentNanos = 0;
        PathFinder.resetBudget(Warband.config().pathNodesPerTick);
    }

    public static double averageMs() {
        return averageMs;
    }

    public static double lastTickMs() {
        return lastTickMs;
    }

    public LivingEntity target() {
        return target;
    }

    public Order order() {
        return order;
    }

    public void attack(LivingEntity who) {
        if (who == bot) return;
        if (who == null) {
            clearTarget();
            return;
        }
        target = who;
        forcedTarget = true;
    }

    public void idle() {
        order = Order.IDLE;
        clearTarget();
        movement.stop();
    }

    public void guard(Vec3 at) {
        order = Order.GUARD;
        anchor = at;
    }

    public void follow(Entity leader) {
        order = Order.FOLLOW;
        followId = leader.getUUID();
        clearTarget();
    }

    public void march() {
        order = Order.MARCH;
        clearTarget();
    }

    public void patrol(List<Vec3> points) {
        patrol.clear();
        patrol.addAll(points);
        patrolIndex = 0;
        order = patrol.isEmpty() ? Order.IDLE : Order.PATROL;
    }

    /** Walk home and stay there, ignoring fights on the way. */
    public void retreat() {
        clearTarget();
        order = Order.GUARD;
        anchor = new Vec3(bot.data.homeX, bot.data.homeY, bot.data.homeZ);
    }

    private void clearTarget() {
        target = null;
        forcedTarget = false;
        combat.reset();
    }

    public void tick() {
        long start = System.nanoTime();
        try {
            run();
        } finally {
            spentNanos += System.nanoTime() - start;
        }
    }

    private void run() {
        Config c = Warband.config();
        // Over budget: skip new decisions this tick, but keep executing the current ones.
        boolean mayThink = spentNanos < c.aiBudgetMs * 1_000_000.0;
        retaliate();
        if (mayThink && (bot.tickCount + bot.getId()) % c.thinkInterval == 0) think(c);
        combat.upkeep();
        if (target != null && !valid(target, c)) clearTarget();
        if (target != null) {
            combat.fight(target);
            return;
        }
        if (combat.busy()) {
            movement.stop();
            return;
        }
        switch (order) {
            case IDLE -> movement.stop();
            case GUARD -> {
                if (anchor != null) movement.moveTo(anchor, 1.0, bot.position().distanceToSqr(anchor) > 36, true);
            }
            case FOLLOW -> {
                Entity leader = ((ServerLevel) bot.level()).getEntity(followId);
                if (leader == null) {
                    movement.stop();
                    teleportToLeaderAcrossDimensions();
                } else if (c.marchTeleportDistance > 0 && bot.distanceToSqr(leader) > c.marchTeleportDistance * c.marchTeleportDistance) {
                    bot.teleportTo(leader.getX(), leader.getY(), leader.getZ());
                } else {
                    movement.moveTo(leader.position(), 3.0, bot.distanceToSqr(leader) > 36, true);
                }
            }
            case MARCH -> Warband.marches().drive(this);
            case PATROL -> {
                if (movement.moveTo(patrol.get(patrolIndex), 1.5, false, true)) {
                    patrolIndex = (patrolIndex + 1) % patrol.size();
                }
            }
        }
    }

    private void teleportToLeaderAcrossDimensions() {
        if (bot.tickCount % 40 != 0) return;
        ServerPlayer leader = bot.level().getServer().getPlayerList().getPlayer(followId);
        if (leader != null && leader.level() != bot.level()) {
            bot.teleportTo(leader.level(), leader.getX(), leader.getY(), leader.getZ(), java.util.Set.of(),
                    leader.getYRot(), 0F, true);
        }
    }

    /** Used by the march controller. */
    public void walk(Vec3 slot, double speed, float heading) {
        double distSqr = bot.position().distanceToSqr(slot);
        Config c = Warband.config();
        if (c.marchTeleportDistance > 0 && distSqr > c.marchTeleportDistance * c.marchTeleportDistance) {
            bot.teleportTo(slot.x, slot.y, slot.z);
            return;
        }
        if (movement.moveTo(slot, 0.35, distSqr > 9 || speed > 0.22, distSqr > 1.0)) {
            bot.setYRot(heading);
            bot.setYHeadRot(heading);
            bot.setXRot(0F);
        } else if (distSqr < 1.0) {
            bot.setYRot(heading);
            bot.setYHeadRot(heading);
            movement.input(slot.x - bot.getX(), slot.z - bot.getZ(), (float) Math.min(1.0, Math.sqrt(distSqr)));
        }
    }

    public BotPlayer bot() {
        return bot;
    }

    private void retaliate() {
        LivingEntity attacker = bot.getLastHurtByMob();
        if (attacker == null || bot.getLastHurtByMobTimestamp() == lastHurtSeen) return;
        lastHurtSeen = bot.getLastHurtByMobTimestamp();
        if ("passive".equals(bot.data.behavior) || attacker == bot || forcedTarget) return;
        if (order == Order.MARCH && !Warband.config().marchDefends) return;
        if (!Warband.teams().allied(bot, attacker)) target = attacker;
    }

    private boolean valid(LivingEntity e, Config c) {
        if (!e.isAlive() || e.isRemoved() || e.level() != bot.level()) return false;
        if (e instanceof ServerPlayer p && (p.isCreative() || p.isSpectator())) return false;
        double leash = forcedTarget ? c.leashRange * 2 : c.leashRange;
        if (bot.distanceToSqr(e) > leash * leash) return false;
        return order != Order.GUARD || forcedTarget || anchor == null || anchor.distanceToSqr(e.position()) <= leash * leash;
    }

    private void think(Config c) {
        if (forcedTarget || !"aggressive".equals(bot.data.behavior)) return;
        if (order == Order.MARCH) return;
        double range = c.aggroRange * c.aggroRange;
        LivingEntity best = null;
        double bestDistance = range;
        Team team = Warband.teams().get(bot.data.team);
        // Bots are players too, so this one list covers both without any entity scan.
        for (ServerPlayer p : ((ServerLevel) bot.level()).players()) {
            if (p == bot) continue;
            double dist = bot.distanceToSqr(p);
            if (dist >= bestDistance || !p.isAlive() || p.isCreative() || p.isSpectator()) continue;
            if (!wants(team, p, c)) continue;
            if (!bot.hasLineOfSight(p)) continue;
            best = p;
            bestDistance = dist;
        }
        if (c.targetMobs && best == null && (bot.tickCount + bot.getId()) % (c.thinkInterval * 4) == 0) {
            for (LivingEntity mob : bot.level().getEntitiesOfClass(LivingEntity.class,
                    bot.getBoundingBox().inflate(c.aggroRange, 6, c.aggroRange), e -> e instanceof Enemy && e.isAlive())) {
                double dist = bot.distanceToSqr(mob);
                if (dist < bestDistance && bot.hasLineOfSight(mob)) {
                    best = mob;
                    bestDistance = dist;
                }
            }
        }
        if (best != null) target = best;
    }

    private boolean wants(Team team, ServerPlayer other, Config c) {
        if (Warband.teams().allied(bot, other)) return false;
        boolean isBot = other instanceof BotPlayer;
        // A team with enemies (or hostile to all) picks only along those lines.
        if (team != null && (team.hostileToAll || !team.enemies.isEmpty())) return Warband.teams().hostile(bot, other);
        if (!isBot) return c.targetPlayers && !other.getGameProfile().name().equalsIgnoreCase(bot.data.owner);
        return c.targetBots;
    }
}

package dev.warband;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.warband.bot.BotPlayer;
import dev.warband.data.Config;
import dev.warband.data.Team;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Goat horns as battlefield orders. */
public final class Horns {
    private Horns() {
    }

    private static String instrument(ServerPlayer player, ItemStack stack) {
        var ops = player.level().getServer().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        JsonElement json = ItemStack.CODEC.encodeStart(ops, stack).result().orElse(null);
        if (json == null) return "";
        JsonObject root = json.getAsJsonObject();
        if (!root.has("components")) return "ponder";
        JsonElement value = root.getAsJsonObject("components").get("minecraft:instrument");
        String text = value == null ? "" : value.toString();
        for (String id : List.of("ponder", "sing", "seek", "feel", "admire", "call", "yearn", "dream")) {
            if (text.contains(id + "_goat_horn")) return id;
        }
        return "ponder";
    }

    private static String orderFor(String instrument, Config c) {
        return switch (instrument) {
            case "ponder" -> c.hornPonder;
            case "sing" -> c.hornSing;
            case "seek" -> c.hornSeek;
            case "feel" -> c.hornFeel;
            case "admire" -> c.hornAdmire;
            case "call" -> c.hornCall;
            case "yearn" -> c.hornYearn;
            case "dream" -> c.hornDream;
            default -> "";
        };
    }

    private static List<BotPlayer> listeners(ServerPlayer player) {
        Config c = Warband.config();
        String name = player.getGameProfile().name();
        boolean op = c.hornOpsCommandAll && player.level().getServer().getPlayerList().isOp(player.nameAndId());
        List<BotPlayer> out = new ArrayList<>();
        for (BotPlayer bot : Warband.bots().all()) {
            if (bot.level() != player.level() || bot.distanceToSqr(player) > c.hornRange * c.hornRange) continue;
            Team team = Warband.teams().get(bot.data.team);
            boolean obeys = op || name.equalsIgnoreCase(bot.data.owner)
                    || (team != null && name.equalsIgnoreCase(team.leader))
                    || (team != null && c.hornTeamMembersCommand && team.hasMember(name));
            if (obeys) out.add(bot);
        }
        return out;
    }

    public static void blow(ServerPlayer player, ItemStack stack) {
        Config c = Warband.config();
        if (!c.hornsEnabled || player.getCooldowns().isOnCooldown(stack)) return;
        List<BotPlayer> bots = listeners(player);
        if (bots.isEmpty()) return;
        String order = orderFor(instrument(player, stack), c);
        if (order.equals("formation")) {
            order = "formation: " + Warband.marches().cycleFormation();
        } else if (!give(order, player, bots)) {
            return;
        }
        player.sendSystemMessage(Component.literal("[Horn] " + order + " (" + bots.size() + " bots)")
                .withStyle(ChatFormatting.GOLD));
    }

    public static boolean give(String order, ServerPlayer player, List<BotPlayer> bots) {
        String key = "horn:" + player.getGameProfile().name();
        March marches = Warband.marches();
        if (order.equals("march")) {
            marches.follow(key, bots, player);
            return true;
        }
        marches.leave(bots);
        switch (order) {
            case "halt" -> bots.forEach(b -> b.brain.idle());
            case "follow" -> bots.forEach(b -> b.brain.follow(player));
            case "guard" -> bots.forEach(b -> b.brain.guard(b.position()));
            case "retreat" -> bots.forEach(b -> b.brain.retreat());
            case "disband" -> {
                marches.stop(key);
                bots.forEach(b -> b.brain.idle());
            }
            case "charge" -> charge(player, bots);
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Everyone picks the nearest enemy: team enemies first, otherwise whoever the leader is looking at. */
    private static void charge(ServerPlayer leader, List<BotPlayer> bots) {
        Vec3 look = leader.getLookAngle();
        List<LivingEntity> candidates = new ArrayList<>();
        LivingEntity pointed = null;
        double bestDot = 0.96;
        for (ServerPlayer p : Warband.bots().server().getPlayerList().getPlayers()) {
            if (p == leader || p.level() != leader.level() || p.isCreative() || p.isSpectator()
                    || bots.contains(p) || Warband.teams().allied(leader, p) || p.distanceToSqr(leader) > 4096) continue;
            if (bots.stream().anyMatch(b -> Warband.teams().hostile(b, p))) candidates.add(p);
            double dot = p.position().subtract(leader.position()).normalize().dot(look);
            if (dot > bestDot) {
                bestDot = dot;
                pointed = p;
            }
        }
        if (pointed != null) candidates = List.of(pointed);
        for (BotPlayer bot : bots) {
            LivingEntity nearest = null;
            for (LivingEntity e : candidates) {
                if (nearest == null || bot.distanceToSqr(e) < bot.distanceToSqr(nearest)) nearest = e;
            }
            bot.brain.idle();
            if (nearest != null) bot.brain.attack(nearest);
        }
    }
}

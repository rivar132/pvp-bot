package dev.warband.bot;

import com.mojang.authlib.GameProfile;
import dev.warband.Warband;
import dev.warband.data.BotData;
import dev.warband.data.Store;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Owns every bot. Spawns and removals are queued so bursts never stall a tick. */
public class BotManager {
    private record Removal(BotPlayer bot, boolean died) {
    }

    private record Pending(BotData data, Vec3 pos, float yaw, int dueTick) {
    }

    private final Map<String, BotPlayer> bots = new LinkedHashMap<>();
    private final ArrayDeque<Pending> spawnQueue = new ArrayDeque<>();
    private final List<Removal> removals = new ArrayList<>();
    private MinecraftServer server;

    public void start(MinecraftServer server) {
        this.server = server;
        bots.clear();
        spawnQueue.clear();
        removals.clear();
        if (!Warband.config().restoreBotsOnRestart) return;
        for (BotData d : Store.loadBots()) spawnLater(d, new Vec3(d.x, d.y, d.z), d.yaw, 40);
    }

    public void stop() {
        save();
        for (BotPlayer bot : new ArrayList<>(bots.values())) disconnect(bot);
        bots.clear();
        spawnQueue.clear();
        removals.clear();
    }

    public void save() {
        List<BotData> list = new ArrayList<>();
        for (BotPlayer b : bots.values()) {
            if (b.data.spawner != null) continue;
            b.data.x = b.getX();
            b.data.y = b.getY();
            b.data.z = b.getZ();
            b.data.yaw = b.getYRot();
            b.data.dimension = b.level().dimension().identifier().toString();
            list.add(b.data);
        }
        for (Pending p : spawnQueue) if (p.data.spawner == null) list.add(p.data);
        Store.saveBots(list);
    }

    public Collection<BotPlayer> all() {
        return bots.values();
    }

    public BotPlayer get(String name) {
        return bots.get(name.toLowerCase(Locale.ROOT));
    }

    /** Selector: a bot name, "all", or "team.NAME". */
    public List<BotPlayer> select(String selector) {
        List<BotPlayer> out = new ArrayList<>();
        if (selector.equalsIgnoreCase("all")) {
            out.addAll(bots.values());
        } else if (selector.toLowerCase(Locale.ROOT).startsWith("team.")) {
            String team = selector.substring(5);
            for (BotPlayer b : bots.values()) if (team.equalsIgnoreCase(b.data.team)) out.add(b);
        } else {
            BotPlayer b = get(selector);
            if (b != null) out.add(b);
        }
        return out;
    }

    public boolean isNameFree(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (bots.containsKey(key) || server.getPlayerList().getPlayerByName(name) != null) return false;
        for (Pending p : spawnQueue) if (p.data.name.equalsIgnoreCase(name)) return false;
        return true;
    }

    /** Queues a spawn. Returns false if the name is invalid, taken, or the bot cap is reached. */
    public boolean spawn(BotData data, Vec3 pos, float yaw) {
        return spawnLater(data, pos, yaw, 0);
    }

    public boolean spawnLater(BotData data, Vec3 pos, float yaw, int delay) {
        if (data.name == null || !data.name.matches("[A-Za-z0-9_]{1,16}")) return false;
        if (!isNameFree(data.name)) return false;
        if (bots.size() + spawnQueue.size() >= Warband.config().maxBots) return false;
        spawnQueue.add(new Pending(data, pos, yaw, server.getTickCount() + delay));
        return true;
    }

    public void queueRemoval(BotPlayer bot, boolean died) {
        if (bot.removalQueued) return;
        bot.removalQueued = true;
        removals.add(new Removal(bot, died));
    }

    public int removeSelected(String selector) {
        List<BotPlayer> targets = select(selector);
        for (BotPlayer b : targets) queueRemoval(b, false);
        int pending = spawnQueue.size();
        spawnQueue.removeIf(p -> selector.equalsIgnoreCase("all") || p.data.name.equalsIgnoreCase(selector)
                || ("team." + p.data.team).equalsIgnoreCase(selector));
        return targets.size() + pending - spawnQueue.size();
    }

    public void tick() {
        if (!removals.isEmpty()) {
            List<Removal> batch = new ArrayList<>(removals);
            removals.clear();
            for (Removal r : batch) finishRemoval(r);
        }
        int budget = Warband.config().spawnsPerTick;
        int checked = spawnQueue.size();
        while (budget > 0 && checked-- > 0) {
            Pending p = spawnQueue.poll();
            if (p.dueTick > server.getTickCount()) {
                spawnQueue.add(p);
                continue;
            }
            budget--;
            try {
                create(p);
            } catch (Exception e) {
                Warband.LOG.error("Could not spawn bot {}", p.data.name, e);
            }
        }
    }

    private void finishRemoval(Removal r) {
        BotPlayer bot = r.bot;
        BotData d = bot.data;
        bots.remove(d.name.toLowerCase(Locale.ROOT), bot);
        disconnect(bot);
        if (r.died && d.respawn && d.spawner == null) {
            spawnLater(d, new Vec3(d.homeX, d.homeY, d.homeZ), d.yaw, Warband.config().respawnDelayTicks);
            d.dimension = d.homeDimension;
        }
    }

    private void disconnect(BotPlayer bot) {
        bot.removalQueued = true;
        bot.stopRiding();
        bot.connection.onDisconnect(new DisconnectionDetails(Component.literal("Bot removed")));
    }

    private void create(Pending p) {
        BotData d = p.data;
        if (server.getPlayerList().getPlayerByName(d.name) != null) return;
        GameProfile offline = new GameProfile(UUIDUtil.createOfflinePlayerUUID("warband:" + d.name), d.name);
        if (d.skin == null || d.skin.isEmpty()) {
            place(offline, p);
            return;
        }
        // Skin lookups talk to Mojang, so they run off-thread and the bot appears when done.
        ResolvableProfile.createUnresolved(d.skin).resolveProfile(server.services().profileResolver())
                .whenCompleteAsync((resolved, error) -> {
                    GameProfile profile = offline;
                    if (error == null && resolved != null) {
                        profile = new GameProfile(offline.id(), offline.name(), resolved.properties());
                    }
                    if (isNameFree(d.name)) place(profile, p);
                }, server);
    }

    private void place(GameProfile profile, Pending p) {
        BotData d = p.data;
        ServerLevel level = level(d.dimension);
        BotPlayer bot = new BotPlayer(server, level, profile, d, p.pos, p.yaw);
        server.getPlayerList().placeNewPlayer(new BotConnection(), bot,
                new CommonListenerCookie(profile, 0, bot.clientInformation(), false));
        bot.teleportTo(level, p.pos.x, p.pos.y, p.pos.z, java.util.Set.of(), p.yaw, 0F, true);
        bot.setHealth(bot.getMaxHealth());
        bot.markPresent();
        bot.getAttribute(Attributes.STEP_HEIGHT).setBaseValue(0.6);
        bot.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        bot.showSkinLayers();
        bots.put(d.name.toLowerCase(Locale.ROOT), bot);
        if (d.kit != null) Warband.kits().apply(bot, d.kit);
    }

    public ServerLevel level(String dimension) {
        if (dimension != null) {
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimension)));
            if (level != null) return level;
        }
        return server.getLevel(Level.OVERWORLD);
    }

    public MinecraftServer server() {
        return server;
    }
}

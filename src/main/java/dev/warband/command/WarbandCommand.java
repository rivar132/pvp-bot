package dev.warband.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.warband.Horns;
import dev.warband.March;
import dev.warband.Spawners;
import dev.warband.Warband;
import dev.warband.ai.Brain;
import dev.warband.bot.BotPlayer;
import dev.warband.data.BotData;
import dev.warband.data.Config;
import dev.warband.data.Difficulty;
import dev.warband.data.Store;
import dev.warband.data.Team;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** All /warband (alias /wb) commands. Requires gamemaster (op level 2). */
public final class WarbandCommand {
    private static final Map<String, List<Vec3>> ROUTES = new HashMap<>();

    private WarbandCommand() {
    }

    static boolean isAdmin(ServerPlayer p) {
        return p.level().getServer().getPlayerList().isOp(p.nameAndId())
                || Commands.LEVEL_GAMEMASTERS.check(p.createCommandSourceStack().permissions());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(build("warband"));
        dispatcher.register(build("wb"));
    }

    private interface Run {
        int run(CommandContext<CommandSourceStack> c) throws CommandSyntaxException;
    }

    private static CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(Component.literal(message)).create();
    }

    private static int ok(CommandContext<CommandSourceStack> c, String message) {
        c.getSource().sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private static String str(CommandContext<CommandSourceStack> c, String name) {
        return StringArgumentType.getString(c, name);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> word(String name, Supplier<Iterable<String>> options) {
        return argument(name, StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(options.get(), b));
    }

    private static Iterable<String> selectors() {
        List<String> out = new ArrayList<>();
        out.add("all");
        for (String team : Warband.teams().all().keySet()) out.add("team." + team);
        for (BotPlayer b : Warband.bots().all()) out.add(b.botName());
        return out;
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> bots() {
        return word("bots", WarbandCommand::selectors);
    }

    private static List<BotPlayer> selected(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        List<BotPlayer> list = Warband.bots().select(str(c, "bots"));
        if (list.isEmpty()) throw error("No bots match '" + str(c, "bots") + "'");
        return list;
    }

    private static int each(CommandContext<CommandSourceStack> c, String done, Consumer<BotPlayer> action) throws CommandSyntaxException {
        List<BotPlayer> list = selected(c);
        list.forEach(action);
        return ok(c, done + " (" + list.size() + " bots)");
    }

    /** Orders that replace marching. */
    private static int order(CommandContext<CommandSourceStack> c, String done, Consumer<BotPlayer> action) throws CommandSyntaxException {
        Warband.marches().leave(selected(c));
        return each(c, done, action);
    }

    private static Team team(CommandContext<CommandSourceStack> c, String arg) throws CommandSyntaxException {
        Team t = Warband.teams().get(str(c, arg));
        if (t == null) throw error("No team called " + str(c, arg));
        return t;
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> teamArg(String name) {
        return word(name, () -> Warband.teams().all().keySet());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> kitArg() {
        return word("kit", () -> Warband.kits().names());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> difficultyArg() {
        return word("difficulty", () -> Warband.config().difficulties.keySet());
    }

    private static LiteralArgumentBuilder<CommandSourceStack> build(String root) {
        LiteralArgumentBuilder<CommandSourceStack> cmd = literal(root).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));

        // Spawning
        cmd.then(literal("spawn")
                .then(argument("name", StringArgumentType.word()).executes(c -> spawn(c, 1, null, null))
                        .then(kitArg().executes(c -> spawn(c, 1, str(c, "kit"), null))
                                .then(difficultyArg().executes(c -> spawn(c, 1, str(c, "kit"), str(c, "difficulty")))))));
        cmd.then(literal("mass")
                .then(argument("prefix", StringArgumentType.word())
                        .then(argument("count", IntegerArgumentType.integer(1, 500))
                                .executes(c -> mass(c, null, null))
                                .then(kitArg().executes(c -> mass(c, str(c, "kit"), null))
                                        .then(difficultyArg().executes(c -> mass(c, str(c, "kit"), str(c, "difficulty"))))))));
        cmd.then(literal("remove").then(bots().executes(c -> {
            int n = Warband.bots().removeSelected(str(c, "bots"));
            return ok(c, "Removed " + n + " bots");
        })));
        cmd.then(literal("list").executes(c -> {
            StringBuilder sb = new StringBuilder("Bots: " + Warband.bots().all().size());
            for (BotPlayer b : Warband.bots().all()) {
                sb.append("\n ").append(b.botName()).append(" [").append(b.data.difficulty).append(", ")
                        .append(b.data.behavior).append(", ").append(b.brain.order().name().toLowerCase(java.util.Locale.ROOT));
                if (b.data.team != null) sb.append(", team ").append(b.data.team);
                if (b.isDormant()) sb.append(", sleeping");
                sb.append("] ").append(b.blockPosition().toShortString());
            }
            return ok(c, sb.toString());
        }));

        // Orders
        cmd.then(literal("attack").then(bots().then(argument("target", EntityArgument.entity()).executes(c -> {
            Entity e = EntityArgument.getEntity(c, "target");
            if (!(e instanceof LivingEntity living)) throw error("Target must be alive");
            return order(c, "Attacking " + e.getName().getString(), b -> b.brain.attack(living));
        }))));
        cmd.then(literal("stop").then(bots().executes(c -> order(c, "Stopped", b -> b.brain.idle()))));
        cmd.then(literal("follow").then(bots().then(argument("player", EntityArgument.player()).executes(c -> {
            ServerPlayer leader = EntityArgument.getPlayer(c, "player");
            return order(c, "Following", b -> {
                if (b != leader) b.brain.follow(leader);
            });
        }))));
        cmd.then(literal("guard").then(bots().executes(c -> order(c, "Guarding", b -> b.brain.guard(b.position())))
                .then(argument("pos", Vec3Argument.vec3()).executes(c -> {
                    Vec3 pos = Vec3Argument.getVec3(c, "pos");
                    return order(c, "Guarding", b -> b.brain.guard(pos));
                }))));
        cmd.then(literal("retreat").then(bots().executes(c -> order(c, "Retreating", b -> b.brain.retreat()))));
        cmd.then(literal("tp").then(bots().then(argument("pos", Vec3Argument.vec3()).executes(c -> {
            Vec3 p = Vec3Argument.getVec3(c, "pos");
            return each(c, "Teleported", b -> b.teleportTo(c.getSource().getLevel(), p.x, p.y, p.z, java.util.Set.of(),
                    b.getYRot(), 0F, true));
        }))));
        cmd.then(literal("say").then(bots().then(argument("message", StringArgumentType.greedyString()).executes(c -> {
            for (BotPlayer b : selected(c)) {
                c.getSource().getServer().getPlayerList().broadcastSystemMessage(
                        Component.literal("<" + b.botName() + "> " + str(c, "message")), false);
            }
            return 1;
        }))));

        // Marching
        cmd.then(literal("march")
                .then(literal("follow").then(bots().then(argument("player", EntityArgument.player()).executes(c -> {
                    ServerPlayer leader = EntityArgument.getPlayer(c, "player");
                    List<BotPlayer> list = selected(c);
                    list.remove(leader);
                    Warband.marches().follow(str(c, "bots"), list, leader);
                    return ok(c, "Marching behind " + leader.getName().getString());
                }))))
                .then(literal("to").then(bots().then(argument("pos", Vec3Argument.vec3()).executes(c -> {
                    Warband.marches().to(str(c, "bots"), selected(c), Vec3Argument.getVec3(c, "pos"));
                    return ok(c, "Marching");
                }))))
                .then(literal("stop").then(bots().executes(c -> order(c, "Halted", b -> b.brain.idle()))))
                .then(literal("formation").then(word("shape", () -> March.FORMATIONS).executes(c -> {
                    if (!March.FORMATIONS.contains(str(c, "shape"))) throw error("Formations: " + March.FORMATIONS);
                    while (!Warband.marches().cycleFormation().equals(str(c, "shape"))) {
                        // cycle until the requested shape is active
                    }
                    Store.saveConfig(Warband.config());
                    return ok(c, "Formation set to " + str(c, "shape"));
                }))));
        cmd.then(literal("horn").then(word("order", () -> List.of("march", "halt", "follow", "guard", "charge", "retreat", "disband"))
                .then(bots().executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    if (!Horns.give(str(c, "order"), p, selected(c))) throw error("Unknown order");
                    return ok(c, "Order given");
                }))));

        // Patrol routes
        cmd.then(literal("patrol")
                .then(literal("addpoint").then(word("route", ROUTES::keySet).executes(c -> {
                    List<Vec3> route = ROUTES.computeIfAbsent(str(c, "route"), k -> new ArrayList<>());
                    route.add(c.getSource().getPosition());
                    return ok(c, "Route " + str(c, "route") + " now has " + route.size() + " points");
                })))
                .then(literal("clear").then(word("route", ROUTES::keySet).executes(c -> {
                    ROUTES.remove(str(c, "route"));
                    return ok(c, "Route cleared");
                })))
                .then(literal("start").then(bots().then(word("route", ROUTES::keySet).executes(c -> {
                    List<Vec3> route = ROUTES.get(str(c, "route"));
                    if (route == null) throw error("No such route");
                    return order(c, "Patrolling", b -> b.brain.patrol(route));
                })))));

        cmd.then(botSettings());
        cmd.then(kits());
        cmd.then(teams());
        cmd.then(spawners());
        cmd.then(config());
        cmd.then(difficulties());

        // Scripts
        cmd.then(literal("script")
                .then(literal("run").then(word("name", () -> Warband.scripts().names()).executes(c -> {
                    if (!Warband.scripts().run(str(c, "name"), c.getSource().getLevel(), c.getSource().getPosition())) {
                        throw error("Could not read that script");
                    }
                    return ok(c, "Script started");
                })))
                .then(literal("stop").then(word("name", () -> Warband.scripts().names()).executes(c -> {
                    if (!Warband.scripts().stop(str(c, "name"))) throw error("That script is not running");
                    return ok(c, "Script stopped");
                })))
                .then(literal("list").executes(c -> ok(c, "Scripts: " + Warband.scripts().names()))));

        cmd.then(literal("gui").executes(c -> {
            SettingsMenu.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        cmd.then(literal("perf").executes(c -> {
            long sleeping = Warband.bots().all().stream().filter(BotPlayer::isDormant).count();
            return ok(c, String.format("Bots %d (%d sleeping). AI time: %.2f ms average, %.2f ms last tick. Server tick: %.1f ms of 50.",
                    Warband.bots().all().size(), sleeping, Brain.averageMs(), Brain.lastTickMs(),
                    c.getSource().getServer().getAverageTickTimeNanos() / 1_000_000.0));
        }));
        return cmd;
    }

    private static BotData data(CommandContext<CommandSourceStack> c, String name, Vec3 pos, String kit, String difficulty)
            throws CommandSyntaxException {
        if (kit != null && !Warband.kits().exists(kit)) throw error("No kit called " + kit);
        if (difficulty != null && !Warband.config().difficulties.containsKey(difficulty)) throw error("No difficulty called " + difficulty);
        CommandSourceStack s = c.getSource();
        BotData d = BotData.create(name, s.getLevel().dimension().identifier().toString(), pos.x, pos.y, pos.z, s.getRotation().y);
        if (kit != null) d.kit = kit;
        if (difficulty != null) d.difficulty = difficulty;
        if (s.getEntity() instanceof ServerPlayer p && !(p instanceof BotPlayer)) d.owner = p.getGameProfile().name();
        return d;
    }

    private static int spawn(CommandContext<CommandSourceStack> c, int count, String kit, String difficulty) throws CommandSyntaxException {
        String name = str(c, "name");
        Vec3 pos = c.getSource().getPosition();
        BotData d = data(c, name, pos, kit, difficulty);
        if (!Warband.bots().spawn(d, pos, d.yaw)) {
            throw error("Cannot spawn: names are 1-16 letters/digits/_ and unused, and maxBots is " + Warband.config().maxBots);
        }
        return ok(c, "Spawning " + name);
    }

    private static int mass(CommandContext<CommandSourceStack> c, String kit, String difficulty) throws CommandSyntaxException {
        String prefix = str(c, "prefix");
        int count = IntegerArgumentType.getInteger(c, "count");
        Vec3 origin = c.getSource().getPosition();
        int width = (int) Math.ceil(Math.sqrt(count));
        int made = 0;
        for (int n = 1; made < count && n <= count + Warband.config().maxBots; n++) {
            Vec3 pos = origin.add((made % width) * 1.5, 0, (made / width) * 1.5);
            if (!Warband.bots().isNameFree(prefix + n)) continue;
            BotData d = data(c, prefix + n, pos, kit, difficulty);
            if (!Warband.bots().spawn(d, pos, d.yaw)) break;
            made++;
        }
        if (made == 0) throw error("Nothing spawned: check the prefix length and maxBots");
        return ok(c, "Spawning " + made + " bots");
    }

    private static LiteralArgumentBuilder<CommandSourceStack> botSettings() {
        List<String> keys = List.of("difficulty", "behavior", "invulnerable", "respawn", "dropItems", "kit", "owner", "skin");
        return literal("bot")
                .then(literal("set").then(bots().then(word("key", () -> keys)
                        .then(argument("value", StringArgumentType.word()).executes(c -> {
                            String key = str(c, "key");
                            String value = str(c, "value");
                            if (!keys.contains(key)) throw error("Keys: " + keys);
                            if (key.equals("behavior") && !List.of("passive", "defensive", "aggressive").contains(value)) {
                                throw error("Use passive, defensive or aggressive");
                            }
                            if (key.equals("difficulty") && !Warband.config().difficulties.containsKey(value)) {
                                throw error("No such difficulty");
                            }
                            for (BotPlayer b : selected(c)) {
                                String problem = Config.write(b.data, key, value);
                                if (problem != null) throw error(problem);
                            }
                            Warband.bots().save();
                            return ok(c, key + " = " + value + (key.equals("skin") ? " (applies on next spawn)" : ""));
                        })))))
                .then(literal("home").then(bots().executes(c -> each(c, "Home set", b -> {
                    Vec3 p = c.getSource().getPosition();
                    b.data.homeX = p.x;
                    b.data.homeY = p.y;
                    b.data.homeZ = p.z;
                    b.data.homeDimension = c.getSource().getLevel().dimension().identifier().toString();
                }))))
                .then(literal("info").then(bots().executes(c -> {
                    for (BotPlayer b : selected(c)) ok(c, b.botName() + " " + Config.describe(b.data));
                    return 1;
                })));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> kits() {
        return literal("kit")
                .then(literal("save").then(argument("name", StringArgumentType.word()).executes(c -> {
                    String name = str(c, "name");
                    if (!name.matches("[A-Za-z0-9_\\-]+")) throw error("Use letters, digits, _ or -");
                    Warband.kits().saveFrom(c.getSource().getPlayerOrException(), name);
                    return ok(c, "Saved your inventory as kit " + name);
                })))
                .then(literal("give").then(bots().then(kitArg().executes(c -> {
                    String kit = str(c, "kit");
                    if (!Warband.kits().exists(kit)) throw error("No kit called " + kit);
                    return each(c, "Gave kit " + kit, b -> {
                        b.data.kit = kit;
                        Warband.kits().apply(b, kit);
                    });
                }))))
                .then(literal("apply").then(argument("player", EntityArgument.player()).then(kitArg().executes(c -> {
                    if (!Warband.kits().apply(EntityArgument.getPlayer(c, "player"), str(c, "kit"))) throw error("No such kit");
                    return ok(c, "Kit applied (previous inventory replaced)");
                }))))
                .then(literal("delete").then(kitArg().executes(c -> {
                    if (!Warband.kits().delete(str(c, "kit"))) throw error("No such kit");
                    return ok(c, "Deleted");
                })))
                .then(literal("list").executes(c -> ok(c, "Kits: " + Warband.kits().names())));
    }

    private static int saveTeams(CommandContext<CommandSourceStack> c, String message) {
        Warband.teams().save();
        return ok(c, message);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> teams() {
        return literal("team")
                .then(literal("create").then(argument("name", StringArgumentType.word()).executes(c -> {
                    String name = str(c, "name");
                    if (Warband.teams().get(name) != null) return ok(c, "Team " + name + " already exists");
                    String leader = c.getSource().getEntity() instanceof ServerPlayer p ? p.getGameProfile().name() : null;
                    Warband.teams().create(name, leader);
                    return ok(c, "Created team " + name);
                })))
                .then(literal("delete").then(teamArg("team").executes(c -> {
                    Team t = team(c, "team");
                    Warband.teams().all().remove(t.name);
                    for (BotPlayer b : Warband.bots().all()) if (t.name.equals(b.data.team)) b.data.team = null;
                    for (Team other : Warband.teams().all().values()) other.enemies.remove(t.name);
                    return saveTeams(c, "Deleted");
                })))
                .then(literal("add").then(teamArg("team").then(word("member", WarbandCommand::selectors).executes(c -> {
                    Team t = team(c, "team");
                    String who = str(c, "member");
                    List<BotPlayer> list = Warband.bots().select(who);
                    if (list.isEmpty()) t.members.add(who);
                    else list.forEach(b -> b.data.team = t.name);
                    Warband.bots().save();
                    return saveTeams(c, "Added " + who + " to " + t.name);
                }))))
                .then(literal("remove").then(teamArg("team").then(word("member", WarbandCommand::selectors).executes(c -> {
                    Team t = team(c, "team");
                    String who = str(c, "member");
                    t.members.removeIf(m -> m.equalsIgnoreCase(who));
                    for (BotPlayer b : Warband.bots().select(who)) if (t.name.equals(b.data.team)) b.data.team = null;
                    Warband.bots().save();
                    return saveTeams(c, "Removed " + who);
                }))))
                .then(literal("leader").then(teamArg("team").then(argument("player", EntityArgument.player()).executes(c -> {
                    team(c, "team").leader = EntityArgument.getPlayer(c, "player").getGameProfile().name();
                    return saveTeams(c, "Leader set");
                }))))
                .then(literal("war").then(teamArg("team").then(teamArg("other").executes(c -> {
                    Team a = team(c, "team");
                    Team b = team(c, "other");
                    a.enemies.add(b.name);
                    b.enemies.add(a.name);
                    return saveTeams(c, a.name + " and " + b.name + " are at war");
                }))))
                .then(literal("peace").then(teamArg("team").then(teamArg("other").executes(c -> {
                    Team a = team(c, "team");
                    Team b = team(c, "other");
                    a.enemies.remove(b.name);
                    b.enemies.remove(a.name);
                    for (BotPlayer bot : Warband.bots().all()) {
                        if (a.name.equals(bot.data.team) || b.name.equals(bot.data.team)) bot.brain.attack(null);
                    }
                    return saveTeams(c, "Peace");
                }))))
                .then(literal("set").then(teamArg("team").then(word("key", () -> List.of("friendlyFire", "hostileToAll"))
                        .then(word("value", () -> List.of("true", "false")).executes(c -> {
                            String problem = Config.write(team(c, "team"), str(c, "key"), str(c, "value"));
                            if (problem != null) throw error(problem);
                            return saveTeams(c, "Updated");
                        })))))
                .then(literal("list").executes(c -> {
                    StringBuilder sb = new StringBuilder("Teams:");
                    for (Team t : Warband.teams().all().values()) {
                        sb.append("\n ").append(t.name).append(" leader=").append(t.leader).append(" players=").append(t.members)
                                .append(" bots=").append(Warband.bots().select("team." + t.name).size())
                                .append(" enemies=").append(t.enemies);
                    }
                    return ok(c, sb.toString());
                }));
    }

    private static Spawners.Spawner spawner(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Spawners.Spawner s = Warband.spawners().all().get(str(c, "id"));
        if (s == null) throw error("No spawner called " + str(c, "id"));
        return s;
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> spawnerArg() {
        return word("id", () -> Warband.spawners().all().keySet());
    }

    private static int toggle(CommandContext<CommandSourceStack> c, boolean on) throws CommandSyntaxException {
        Spawners.Spawner s = spawner(c);
        s.enabled = on;
        if (!on) {
            for (BotPlayer b : Warband.bots().all()) if (s.id.equals(b.data.spawner)) Warband.bots().queueRemoval(b, false);
        }
        Warband.spawners().save();
        return ok(c, "Spawner " + s.id + (on ? " started" : " stopped"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> spawners() {
        List<String> keys = List.of("kit", "difficulty", "team", "behavior", "count", "respawnSeconds", "activationRange");
        return literal("spawner")
                .then(literal("create").then(argument("id", StringArgumentType.word()).executes(c -> {
                    Spawners.Spawner s = new Spawners.Spawner();
                    s.id = str(c, "id");
                    Vec3 p = c.getSource().getPosition();
                    s.x = p.x;
                    s.y = p.y;
                    s.z = p.z;
                    s.yaw = c.getSource().getRotation().y;
                    s.dimension = c.getSource().getLevel().dimension().identifier().toString();
                    Warband.spawners().all().put(s.id, s);
                    Warband.spawners().save();
                    return ok(c, "Created spawner " + s.id + " here. Configure with /wb spawner set, then /wb spawner start " + s.id);
                })))
                .then(literal("set").then(spawnerArg().then(word("key", () -> keys)
                        .then(argument("value", StringArgumentType.word()).executes(c -> {
                            if (!keys.contains(str(c, "key"))) throw error("Keys: " + keys);
                            String problem = Config.write(spawner(c), str(c, "key"), str(c, "value"));
                            if (problem != null) throw error(problem);
                            Warband.spawners().save();
                            return ok(c, "Updated");
                        })))))
                .then(literal("start").then(spawnerArg().executes(c -> toggle(c, true))))
                .then(literal("stop").then(spawnerArg().executes(c -> toggle(c, false))))
                .then(literal("delete").then(spawnerArg().executes(c -> {
                    toggle(c, false);
                    Warband.spawners().all().remove(str(c, "id"));
                    Warband.spawners().save();
                    return ok(c, "Deleted");
                })))
                .then(literal("list").executes(c -> {
                    StringBuilder sb = new StringBuilder("Spawners:");
                    for (Spawners.Spawner s : Warband.spawners().all().values()) {
                        sb.append("\n ").append(s.id).append(' ').append(Config.describe(s));
                    }
                    return ok(c, sb.toString());
                }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> config() {
        Supplier<Iterable<String>> keys = () -> Config.describe(Warband.config()).keySet();
        return literal("config")
                .then(literal("list").executes(c -> {
                    StringBuilder sb = new StringBuilder("Settings:");
                    Config.describe(Warband.config()).forEach((k, v) -> sb.append("\n ").append(k).append(" = ").append(v));
                    return ok(c, sb.toString());
                }))
                .then(literal("get").then(word("key", keys).executes(c ->
                        ok(c, str(c, "key") + " = " + Config.read(Warband.config(), str(c, "key"))))))
                .then(literal("set").then(word("key", keys).then(argument("value", StringArgumentType.word()).executes(c -> {
                    String problem = Config.write(Warband.config(), str(c, "key"), str(c, "value"));
                    if (problem != null) throw error(problem);
                    Warband.config().sanitize();
                    Store.saveConfig(Warband.config());
                    return ok(c, str(c, "key") + " = " + str(c, "value"));
                }))))
                .then(literal("reload").executes(c -> {
                    Warband.reloadConfig();
                    return ok(c, "Reloaded config.json");
                }))
                .then(literal("reset").executes(c -> {
                    Warband.resetConfig();
                    return ok(c, "Settings reset to defaults");
                }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> difficulties() {
        return literal("difficulty")
                .then(literal("list").executes(c -> ok(c, "Difficulties: " + Warband.config().difficulties.keySet())))
                .then(literal("show").then(difficultyArg().executes(c ->
                        ok(c, Config.describe(Warband.config().difficulty(str(c, "difficulty"))).toString()))))
                .then(literal("create").then(argument("name", StringArgumentType.word()).executes(c -> {
                    Warband.config().difficulties.put(str(c, "name"), new Difficulty());
                    Store.saveConfig(Warband.config());
                    return ok(c, "Created difficulty " + str(c, "name"));
                })))
                .then(literal("set").then(difficultyArg()
                        .then(word("key", () -> Config.describe(new Difficulty()).keySet())
                                .then(argument("value", StringArgumentType.word()).executes(c -> {
                                    Difficulty d = Warband.config().difficulties.get(str(c, "difficulty"));
                                    if (d == null) throw error("No such difficulty");
                                    String problem = Config.write(d, str(c, "key"), str(c, "value"));
                                    if (problem != null) throw error(problem);
                                    Store.saveConfig(Warband.config());
                                    return ok(c, "Updated");
                                })))));
    }
}

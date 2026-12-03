package dev.warband;

import dev.warband.ai.Brain;
import dev.warband.bot.BotManager;
import dev.warband.bot.BotPlayer;
import dev.warband.command.WarbandCommand;
import dev.warband.data.Config;
import dev.warband.data.Kits;
import dev.warband.data.Store;
import dev.warband.data.Teams;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Warband implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("warband");

    private static Config config = new Config();
    private static final BotManager BOTS = new BotManager();
    private static final Teams TEAMS = new Teams();
    private static final Kits KITS = new Kits();
    private static final March MARCHES = new March();
    private static final Spawners SPAWNERS = new Spawners();
    private static final Scripts SCRIPTS = new Scripts();
    private static final Webs WEBS = new Webs();

    public static Config config() {
        return config;
    }

    public static BotManager bots() {
        return BOTS;
    }

    public static Teams teams() {
        return TEAMS;
    }

    public static Kits kits() {
        return KITS;
    }

    public static March marches() {
        return MARCHES;
    }

    public static Spawners spawners() {
        return SPAWNERS;
    }

    public static Scripts scripts() {
        return SCRIPTS;
    }

    public static Webs webs() {
        return WEBS;
    }

    public static void reloadConfig() {
        config = Store.loadConfig();
    }

    public static void resetConfig() {
        config = new Config();
        Store.saveConfig(config);
    }

    @Override
    public void onInitialize() {
        reloadConfig();
        KITS.createDefaults();
        SCRIPTS.createExample();

        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> WarbandCommand.register(dispatcher));

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            Store.openWorld(server);
            TEAMS.load();
            SPAWNERS.load();
            MARCHES.clear();
            SCRIPTS.clear();
            BOTS.start(server);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            WEBS.removeAll();
            TEAMS.save();
            SPAWNERS.save();
            MARCHES.clear();
            SCRIPTS.clear();
            BOTS.stop();
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Brain.endOfTick();
            BOTS.tick();
            MARCHES.tick();
            SCRIPTS.tick(server);
            int now = server.getTickCount();
            WEBS.tick(now);
            if (now % 20 == 0) SPAWNERS.tick();
            if (now % 6000 == 0) BOTS.save();
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof BotPlayer bot && bot.data.invulnerable) return false;
            return source.getEntity() == null || TEAMS.allowsDamage(entity, source.getEntity());
        });

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (player instanceof ServerPlayer sp && !(sp instanceof BotPlayer)) {
                ItemStack stack = sp.getItemInHand(hand);
                if (stack.is(Items.GOAT_HORN)) Horns.blow(sp, stack);
            }
            return InteractionResult.PASS;
        });
    }
}

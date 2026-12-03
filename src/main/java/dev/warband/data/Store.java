package dev.warband.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.warband.Warband;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON files. Settings, kits and scripts are in config/warband; per-world state is in world/warband. */
public final class Store {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path worldDir;

    private Store() {
    }

    public static Path configDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("warband");
    }

    public static void openWorld(MinecraftServer server) {
        worldDir = server.getWorldPath(LevelResource.ROOT).resolve("warband");
    }

    public static <T> T read(Path file, Type type, T fallback) {
        if (!Files.exists(file)) return fallback;
        try {
            T value = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), type);
            return value != null ? value : fallback;
        } catch (Exception e) {
            Warband.LOG.error("Could not read {}; keeping a .broken copy and using defaults", file, e);
            try {
                Files.copy(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                Warband.LOG.warn("Could not back up {}", file);
            }
            return fallback;
        }
    }

    public static void write(Path file, Object value) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(value), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Warband.LOG.error("Could not write {}", file, e);
        }
    }

    public static Config loadConfig() {
        Config c = read(configDir().resolve("config.json"), Config.class, new Config());
        c.sanitize();
        saveConfig(c);
        return c;
    }

    public static void saveConfig(Config c) {
        write(configDir().resolve("config.json"), c);
    }

    public static List<BotData> loadBots() {
        return read(worldDir.resolve("bots.json"), new TypeToken<List<BotData>>() {
        }.getType(), new ArrayList<>());
    }

    public static void saveBots(List<BotData> bots) {
        if (worldDir != null) write(worldDir.resolve("bots.json"), bots);
    }

    public static Map<String, Team> loadTeams() {
        return read(worldDir.resolve("teams.json"), new TypeToken<LinkedHashMap<String, Team>>() {
        }.getType(), new LinkedHashMap<>());
    }

    public static void saveTeams(Map<String, Team> teams) {
        if (worldDir != null) write(worldDir.resolve("teams.json"), teams);
    }

    public static Path spawnerFile() {
        return worldDir.resolve("spawners.json");
    }
}

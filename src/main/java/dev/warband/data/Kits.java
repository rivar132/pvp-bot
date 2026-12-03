package dev.warband.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.warband.Warband;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * One JSON file per kit in config/warband/kits. Keys are inventory slots 0-35 or head/chest/legs/feet/offhand;
 * values use the vanilla item stack format, so enchantments and all other components are kept.
 */
public class Kits {
    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.OFFHAND};

    private static Path dir() {
        return Store.configDir().resolve("kits");
    }

    private static Path file(String name) {
        return dir().resolve(name.replaceAll("[^A-Za-z0-9_\\-]", "") + ".json");
    }

    public List<String> names() {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir())) return out;
        try (Stream<Path> files = Files.list(dir())) {
            files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".json"))
                    .forEach(n -> out.add(n.substring(0, n.length() - 5)));
        } catch (IOException e) {
            Warband.LOG.warn("Could not list kits", e);
        }
        out.sort(String::compareTo);
        return out;
    }

    public boolean exists(String name) {
        return Files.exists(file(name));
    }

    public boolean delete(String name) {
        try {
            return Files.deleteIfExists(file(name));
        } catch (IOException e) {
            return false;
        }
    }

    public void saveFrom(ServerPlayer player, String name) {
        RegistryOps<JsonElement> ops = player.level().getServer().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        JsonObject kit = new JsonObject();
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.isEmpty()) continue;
            String key = Integer.toString(i);
            ItemStack.CODEC.encodeStart(ops, s).result().ifPresent(j -> kit.add(key, j));
        }
        for (EquipmentSlot slot : WORN) {
            ItemStack s = player.getItemBySlot(slot);
            if (s.isEmpty()) continue;
            ItemStack.CODEC.encodeStart(ops, s).result().ifPresent(j -> kit.add(slot.getName(), j));
        }
        Store.write(file(name), kit);
    }

    public boolean apply(ServerPlayer player, String name) {
        JsonObject kit = Store.read(file(name), JsonObject.class, null);
        if (kit == null) return false;
        RegistryOps<JsonElement> ops = player.level().getServer().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        player.stopUsingItem();
        player.getInventory().clearContent();
        for (EquipmentSlot slot : WORN) player.setItemSlot(slot, ItemStack.EMPTY);
        for (String key : kit.keySet()) {
            ItemStack stack = ItemStack.CODEC.parse(ops, kit.get(key))
                    .resultOrPartial(err -> Warband.LOG.warn("Kit {} slot {}: {}", name, key, err))
                    .orElse(ItemStack.EMPTY);
            if (stack.isEmpty()) continue;
            if (key.matches("\\d+")) {
                int i = Integer.parseInt(key);
                if (i < 36) player.getInventory().setItem(i, stack);
            } else {
                for (EquipmentSlot slot : WORN) if (slot.getName().equals(key)) player.setItemSlot(slot, stack);
            }
        }
        player.getInventory().setSelectedSlot(0);
        return true;
    }

    private static String item(String id, int count, String components) {
        return "{\"id\":\"minecraft:" + id + "\",\"count\":" + count
                + (components == null ? "" : ",\"components\":{" + components + "}") + "}";
    }

    private static String ench(String body) {
        return "\"minecraft:enchantments\":{" + body + "}";
    }

    private static void armor(JsonObject kit, String material, String enchants) {
        String[][] parts = {{"head", "helmet"}, {"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}};
        for (String[] p : parts) put(kit, p[0], item(material + "_" + p[1], 1, enchants));
    }

    private static void put(JsonObject kit, String slot, String json) {
        kit.add(slot, JsonParser.parseString(json));
    }

    private void writeDefault(String name, JsonObject kit) {
        if (!exists(name)) Store.write(file(name), kit);
    }

    public void createDefaults() {
        if (Files.isDirectory(dir())) return;
        JsonObject sword = new JsonObject();
        armor(sword, "iron", null);
        put(sword, "0", item("iron_sword", 1, null));
        put(sword, "1", item("cooked_beef", 16, null));
        writeDefault("sword", sword);

        JsonObject axe = new JsonObject();
        armor(axe, "diamond", null);
        put(axe, "0", item("diamond_sword", 1, null));
        put(axe, "1", item("diamond_axe", 1, null));
        put(axe, "2", item("bow", 1, null));
        put(axe, "3", item("golden_apple", 8, null));
        put(axe, "9", item("arrow", 64, null));
        put(axe, "offhand", item("shield", 1, null));
        writeDefault("axe", axe);

        JsonObject archer = new JsonObject();
        armor(archer, "chainmail", null);
        put(archer, "0", item("stone_sword", 1, null));
        put(archer, "1", item("bow", 1, ench("\"minecraft:power\":2")));
        put(archer, "2", item("cooked_beef", 16, null));
        put(archer, "9", item("arrow", 64, null));
        writeDefault("archer", archer);

        JsonObject crossbow = new JsonObject();
        armor(crossbow, "iron", null);
        put(crossbow, "0", item("iron_sword", 1, null));
        put(crossbow, "1", item("crossbow", 1, null));
        put(crossbow, "9", item("arrow", 64, null));
        writeDefault("crossbow", crossbow);

        String prot = ench("\"minecraft:protection\":4,\"minecraft:unbreaking\":3");
        JsonObject nethpot = new JsonObject();
        armor(nethpot, "netherite", prot);
        put(nethpot, "0", item("netherite_sword", 1, ench("\"minecraft:sharpness\":5")));
        put(nethpot, "1", item("golden_apple", 32, null));
        for (int i = 2; i < 8; i++) {
            put(nethpot, Integer.toString(i), item("splash_potion", 1,
                    "\"minecraft:potion_contents\":{\"potion\":\"minecraft:strong_healing\"}"));
        }
        for (int i = 9; i < 12; i++) {
            put(nethpot, Integer.toString(i), item("potion", 1,
                    "\"minecraft:potion_contents\":{\"potion\":\"minecraft:strong_strength\"}"));
            put(nethpot, Integer.toString(i + 3), item("potion", 1,
                    "\"minecraft:potion_contents\":{\"potion\":\"minecraft:strong_swiftness\"}"));
        }
        put(nethpot, "offhand", item("totem_of_undying", 1, null));
        writeDefault("nethpot", nethpot);

        JsonObject soldier = new JsonObject();
        armor(soldier, "iron", null);
        put(soldier, "0", item("iron_sword", 1, null));
        put(soldier, "offhand", item("shield", 1, null));
        writeDefault("soldier", soldier);
    }
}

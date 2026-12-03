package dev.warband.ai;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

import java.util.function.Predicate;

/** Inventory helpers. Slots 0-8 are the hotbar. */
final class Inv {
    private Inv() {
    }

    static int find(ServerPlayer p, Predicate<ItemStack> test) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && test.test(s)) return i;
        }
        return -1;
    }

    /** Puts a matching item in the main hand. */
    static boolean hold(ServerPlayer p, Predicate<ItemStack> test) {
        Inventory inv = p.getInventory();
        if (!p.getMainHandItem().isEmpty() && test.test(p.getMainHandItem())) return true;
        int slot = find(p, test);
        if (slot < 0) return false;
        if (p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND) p.stopUsingItem();
        if (slot < 9) {
            inv.setSelectedSlot(slot);
        } else {
            int selected = inv.getSelectedSlot();
            ItemStack wanted = inv.getItem(slot);
            inv.setItem(slot, inv.getItem(selected));
            inv.setItem(selected, wanted);
        }
        return true;
    }

    static void keepTotem(ServerPlayer p) {
        if (p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return;
        int slot = find(p, s -> s.is(Items.TOTEM_OF_UNDYING));
        if (slot < 0) return;
        if (p.isUsingItem()) p.stopUsingItem();
        ItemStack totem = p.getInventory().getItem(slot);
        p.getInventory().setItem(slot, p.getOffhandItem());
        p.setItemSlot(EquipmentSlot.OFFHAND, totem);
    }

    /** True if the stack is a potion carrying the effect, e.g. "minecraft:instant_health". */
    static boolean hasEffect(ItemStack s, String effectId) {
        PotionContents contents = s.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return false;
        for (var effect : contents.getAllEffects()) {
            if (effect.getEffect().getRegisteredName().equals(effectId)) return true;
        }
        return false;
    }
}

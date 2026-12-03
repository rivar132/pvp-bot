package dev.warband.mixin;

import dev.warband.bot.BotPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Lets player attacks knock bots back (technique from Carpet mod, MIT, gnembon). */
@Mixin(Player.class)
public abstract class PlayerMixin {
    @Redirect(method = "causeExtraKnockback", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/entity/Entity;hurtMarked:Z", ordinal = 0))
    private boolean warband$knockback(Entity target) {
        return target.hurtMarked && !(target instanceof BotPlayer);
    }
}

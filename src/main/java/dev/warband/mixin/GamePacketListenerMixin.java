package dev.warband.mixin;

import dev.warband.Warband;
import dev.warband.bot.BotPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class GamePacketListenerMixin {
    @Shadow
    public ServerPlayer player;

    @Redirect(method = "removePlayerFromWorld", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private void warband$leaveMessage(PlayerList list, Component message, boolean overlay) {
        if (this.player instanceof BotPlayer && !Warband.config().joinLeaveMessages) return;
        list.broadcastSystemMessage(message, overlay);
    }
}

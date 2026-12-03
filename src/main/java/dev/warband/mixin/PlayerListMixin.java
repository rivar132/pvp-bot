package dev.warband.mixin;

import dev.warband.Warband;
import dev.warband.bot.BotNetHandler;
import dev.warband.bot.BotPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Shadow
    @Final
    private MinecraftServer server;

    @Inject(method = "placeNewPlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;level()Lnet/minecraft/server/level/ServerLevel;"))
    private void warband$startPosition(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo ci) {
        if (player instanceof BotPlayer bot) bot.applySpawnPosition();
    }

    @Redirect(method = "placeNewPlayer", at = @At(value = "NEW",
            target = "(Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/network/Connection;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/network/CommonListenerCookie;)Lnet/minecraft/server/network/ServerGamePacketListenerImpl;"))
    private ServerGamePacketListenerImpl warband$netHandler(MinecraftServer srv, Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
        if (player instanceof BotPlayer) return new BotNetHandler(this.server, connection, player, cookie);
        return new ServerGamePacketListenerImpl(this.server, connection, player, cookie);
    }

    @Redirect(method = "placeNewPlayer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private void warband$joinMessage(PlayerList list, Component message, boolean overlay,
                                     Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
        if (player instanceof BotPlayer && !Warband.config().joinLeaveMessages) return;
        list.broadcastSystemMessage(message, overlay);
    }

    /** Bots are never written to playerdata/stats/advancements: no disk work for them. */
    @Inject(method = "save", at = @At("HEAD"), cancellable = true)
    private void warband$noSave(ServerPlayer player, CallbackInfo ci) {
        if (player instanceof BotPlayer) ci.cancel();
    }
}

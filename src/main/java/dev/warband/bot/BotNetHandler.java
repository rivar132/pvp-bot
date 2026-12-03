package dev.warband.bot;

import dev.warband.Warband;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;

import java.util.Set;

/** Drops every outgoing packet, so bots cost no network encoding. */
public class BotNetHandler extends ServerGamePacketListenerImpl {
    public BotNetHandler(MinecraftServer server, Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
        super(server, connection, player, cookie);
    }

    @Override
    public void send(Packet<?> packet) {
    }

    @Override
    public void disconnect(Component reason) {
        if (player instanceof BotPlayer bot) Warband.bots().queueRemoval(bot, false);
    }

    @Override
    public void teleport(PositionMoveRotation to, Set<Relative> relatives) {
        super.teleport(to, relatives);
        if (player.level().getPlayerByUUID(player.getUUID()) != null) {
            resetPosition();
            player.level().getChunkSource().move(player);
        }
    }
}

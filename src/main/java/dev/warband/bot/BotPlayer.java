package dev.warband.bot;

import com.mojang.authlib.GameProfile;
import dev.warband.Warband;
import dev.warband.ai.Brain;
import dev.warband.data.BotData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/** Server-side player driven by a {@link Brain}. Based on the approach used by Carpet mod (MIT, gnembon). */
public class BotPlayer extends ServerPlayer {
    public final BotData data;
    public final Brain brain;
    private Vec3 spawnPos;
    private float spawnYaw;
    private boolean dormant;
    private boolean errorLogged;
    boolean removalQueued;

    BotPlayer(MinecraftServer server, ServerLevel level, GameProfile profile, BotData data, Vec3 pos, float yaw) {
        super(server, level, profile, ClientInformation.createDefault());
        this.data = data;
        this.spawnPos = pos;
        this.spawnYaw = yaw;
        this.brain = new Brain(this);
    }

    public String botName() {
        return data.name;
    }

    public void applySpawnPosition() {
        if (spawnPos != null) snapTo(spawnPos.x, spawnPos.y, spawnPos.z, spawnYaw, 0F);
    }

    void markPresent() {
        unsetRemoved();
    }

    void showSkinLayers() {
        entityData.set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7f);
    }

    @Override
    public void tick() {
        MinecraftServer server = level().getServer();
        if (removalQueued || !server.tickRateManager().runsNormally()) return;
        int age = server.getTickCount() + getId();
        if (age % 20 == 0) dormant = shouldSleep();
        if (age % 10 == 0) {
            connection.resetPosition();
            level().getChunkSource().move(this);
        }
        // Dormant bots skip both AI and physics: the cheapest possible state.
        if (dormant && hurtTime == 0 && onGround()) return;
        try {
            brain.tick();
            super.tick();
            doTick();
        } catch (Exception e) {
            if (!errorLogged) {
                errorLogged = true;
                Warband.LOG.error("Error while ticking bot {}", data.name, e);
            }
        }
    }

    private boolean shouldSleep() {
        double range = Warband.config().sleepRange;
        if (range <= 0) return false;
        for (ServerPlayer p : level().players()) {
            if (!(p instanceof BotPlayer) && p.distanceToSqr(this) < range * range) return false;
        }
        return true;
    }

    public boolean isDormant() {
        return dormant;
    }

    @Override
    public void onEquipItem(EquipmentSlot slot, net.minecraft.world.item.ItemStack previous, net.minecraft.world.item.ItemStack stack) {
        if (!isUsingItem()) super.onEquipItem(slot, previous, stack);
    }

    @Override
    public void die(DamageSource cause) {
        if (!data.dropItems) {
            getInventory().clearContent();
            for (EquipmentSlot slot : EquipmentSlot.values()) setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
        }
        stopRiding();
        super.die(cause);
        setHealth(20F);
        Warband.bots().queueRemoval(this, true);
    }

    @Override
    public String getIpAddress() {
        return "127.0.0.1";
    }

    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {
        doCheckFallDamage(0.0, y, 0.0, onGround);
    }

    @Override
    public ServerPlayer teleport(TeleportTransition transition) {
        super.teleport(transition);
        if (wonGame) {
            connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        }
        if (connection.player.isChangingDimension()) connection.player.hasChangedDimension();
        return connection.player;
    }
}

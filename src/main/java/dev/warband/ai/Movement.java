package dev.warband.ai;

import dev.warband.Warband;
import dev.warband.bot.BotPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Turns "go there" into player inputs. Cheap straight-line steering, with A* only after getting stuck. */
final class Movement {
    private final BotPlayer bot;
    private List<BlockPos> path;
    private int pathIndex;
    private int pathAge;
    private int stuckTicks;
    private int jumpCooldown;
    private Vec3 lastPos;

    Movement(BotPlayer bot) {
        this.bot = bot;
    }

    void stop() {
        bot.zza = 0;
        bot.xxa = 0;
        bot.setSprinting(false);
        bot.setJumping(false);
        stuckTicks = 0;
    }

    /** Sets forward/strafe so the bot moves along a world direction while looking wherever it likes. */
    void input(double dirX, double dirZ, float speed) {
        double len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (len < 1.0E-4) {
            bot.zza = 0;
            bot.xxa = 0;
            return;
        }
        double yaw = Math.toRadians(bot.getYRot());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        double x = dirX / len;
        double z = dirZ / len;
        float slow = bot.isUsingItem() ? 0.2F : bot.isShiftKeyDown() ? 0.3F : 1F;
        bot.zza = (float) (-x * sin + z * cos) * speed * slow;
        bot.xxa = (float) (x * cos + z * sin) * speed * slow;
    }

    /** Walks to a point. Returns true when within the given horizontal distance. */
    boolean moveTo(Vec3 goal, double arrive, boolean sprint, boolean face) {
        double dx = goal.x - bot.getX();
        double dz = goal.z - bot.getZ();
        if (dx * dx + dz * dz <= arrive * arrive && Math.abs(goal.y - bot.getY()) < 3) {
            stop();
            path = null;
            return true;
        }
        Vec3 step = nextStep(goal);
        double sx = step.x - bot.getX();
        double sz = step.z - bot.getZ();
        if (face) {
            float yaw = (float) Math.toDegrees(Math.atan2(sz, sx)) - 90F;
            float turned = Mth.approachDegrees(bot.getYRot(), yaw, 30F);
            bot.setYRot(turned);
            bot.setYHeadRot(turned);
            bot.setXRot(Mth.approachDegrees(bot.getXRot(), 0F, 10F));
        }
        if (path == null && danger(sx, sz)) {
            stop();
            requestPath(goal);
            return false;
        }
        input(sx, sz, 1F);
        bot.setSprinting(sprint && !bot.isUsingItem() && bot.zza > 0.8F);
        autoJump(step);
        checkStuck(goal);
        return false;
    }

    private Vec3 nextStep(Vec3 goal) {
        if (path != null) {
            if (--pathAge <= 0 || pathIndex >= path.size()) {
                path = null;
            } else {
                BlockPos p = path.get(pathIndex);
                double dx = p.getX() + 0.5 - bot.getX();
                double dz = p.getZ() + 0.5 - bot.getZ();
                if (dx * dx + dz * dz < 0.4) pathIndex++;
                return new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            }
        }
        return goal;
    }

    private void requestPath(Vec3 goal) {
        if (!Warband.config().pathfinding) return;
        List<BlockPos> found = PathFinder.find((ServerLevel) bot.level(), bot.blockPosition(), BlockPos.containing(goal));
        if (!found.isEmpty()) {
            path = found;
            pathIndex = 0;
            pathAge = 100;
        }
    }

    /** Lava or a drop of more than three blocks directly ahead. */
    boolean danger(double dirX, double dirZ) {
        if (!bot.onGround()) return false;
        double len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (len < 1.0E-4) return false;
        ServerLevel level = (ServerLevel) bot.level();
        BlockPos ahead = BlockPos.containing(bot.getX() + dirX / len, bot.getY(), bot.getZ() + dirZ / len);
        for (int down = 0; down <= 4; down++) {
            BlockPos p = ahead.below(down);
            BlockState s = level.getBlockState(p);
            if (s.getFluidState().is(FluidTags.LAVA)) return true;
            if (s.getFluidState().is(FluidTags.WATER) || !s.getCollisionShape(level, p).isEmpty()) return false;
        }
        return true;
    }

    private void autoJump(Vec3 step) {
        if (jumpCooldown > 0) jumpCooldown--;
        if (bot.isInWater()) {
            bot.setJumping(step.y >= bot.getY() - 0.5);
            return;
        }
        bot.setJumping(false);
        if (bot.horizontalCollision && bot.onGround() && jumpCooldown == 0) {
            bot.jumpFromGround();
            jumpCooldown = 10;
        }
    }

    private void checkStuck(Vec3 goal) {
        Vec3 now = bot.position();
        if (lastPos != null && now.distanceToSqr(lastPos) < 0.003) stuckTicks++;
        else stuckTicks = Math.max(0, stuckTicks - 1);
        lastPos = now;
        if (stuckTicks > 10) {
            stuckTicks = 0;
            requestPath(goal);
        }
    }
}

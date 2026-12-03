package dev.warband.ai;

import dev.warband.Warband;
import dev.warband.bot.BotPlayer;
import dev.warband.data.Config;
import dev.warband.data.Difficulty;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Fighting behaviour against one target. */
final class Combat {
    private enum Action {NONE, EAT, DRINK, BOW, CROSSBOW, SHIELD}

    private final BotPlayer bot;
    private final Movement movement;
    private final Vec3[] history = new Vec3[16];
    private int historyIndex;
    private LivingEntity tracked;

    private Action action = Action.NONE;
    private int actionTicks;
    private int strafeDir = 1;
    private int strafeTicks;
    private boolean strafing;
    private int sprintResetTicks;
    private boolean wantCrit;
    private int healCooldown;
    private int pearlCooldown;
    private int webCooldown;
    private int shieldCooldown;
    private boolean sees = true;

    Combat(BotPlayer bot, Movement movement) {
        this.bot = bot;
        this.movement = movement;
    }

    void reset() {
        if (bot.isUsingItem()) bot.stopUsingItem();
        action = Action.NONE;
        tracked = null;
        wantCrit = false;
    }

    boolean busy() {
        return action == Action.EAT || action == Action.DRINK;
    }

    private RandomSource random() {
        return bot.getRandom();
    }

    private void use(InteractionHand hand) {
        bot.gameMode.useItem(bot, (ServerLevel) bot.level(), bot.getItemInHand(hand), hand);
    }

    private void release() {
        if (bot.isUsingItem()) bot.releaseUsingItem();
        action = Action.NONE;
    }

    /** Upkeep that also applies outside fights: totems, finishing food, healing up. */
    void upkeep() {
        Config c = Warband.config();
        if (healCooldown > 0) healCooldown--;
        if (pearlCooldown > 0) pearlCooldown--;
        if (webCooldown > 0) webCooldown--;
        if (shieldCooldown > 0) shieldCooldown--;
        if (c.useTotems) Inv.keepTotem(bot);
        if (busy()) {
            actionTicks++;
            if (!bot.isUsingItem() || actionTicks > 40) {
                bot.stopUsingItem();
                action = Action.NONE;
            }
        }
        if (tracked == null && action == Action.NONE && (bot.tickCount % 20) == 0
                && (bot.getHealth() < bot.getMaxHealth() - 2 || bot.getFoodData().getFoodLevel() < 15)) {
            startEating(false);
        }
    }

    private boolean startEating(boolean allowGapple) {
        boolean gapple = allowGapple && Warband.config().useGapples && Inv.hold(bot,
                s -> s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE));
        if (!gapple) {
            if (bot.getFoodData().getFoodLevel() >= 20) return false;
            if (!Inv.hold(bot, s -> s.has(DataComponents.FOOD) && !s.is(Items.GOLDEN_APPLE)
                    && !s.is(Items.ENCHANTED_GOLDEN_APPLE))) return false;
        }
        use(InteractionHand.MAIN_HAND);
        action = Action.EAT;
        actionTicks = 0;
        return true;
    }

    private boolean heal(Difficulty d, double distance) {
        Config c = Warband.config();
        if (healCooldown > 0 || bot.getHealth() > d.healAt) return false;
        // Drop the shield or bow first, otherwise the healing item cannot be used.
        if (bot.isUsingItem()) {
            bot.stopUsingItem();
            action = Action.NONE;
        }
        if (c.usePotions && Inv.hold(bot, s -> s.is(Items.SPLASH_POTION) && Inv.hasEffect(s, "minecraft:instant_health"))) {
            bot.setXRot(90F);
            use(InteractionHand.MAIN_HAND);
            healCooldown = 15;
            return true;
        }
        if (bot.getAbsorptionAmount() <= 0 && (distance > 3 || bot.getHealth() < d.healAt * 0.7)) {
            if (startEating(true)) {
                healCooldown = 60;
                return true;
            }
        }
        return false;
    }

    private boolean drinkBuff() {
        if (!Warband.config().usePotions) return false;
        boolean needStrength = !bot.hasEffect(MobEffects.STRENGTH);
        boolean needSpeed = !bot.hasEffect(MobEffects.SPEED);
        if (!needStrength && !needSpeed) return false;
        if (!Inv.hold(bot, s -> s.is(Items.POTION)
                && ((needStrength && Inv.hasEffect(s, "minecraft:strength"))
                || (needSpeed && Inv.hasEffect(s, "minecraft:speed"))))) return false;
        use(InteractionHand.MAIN_HAND);
        action = Action.DRINK;
        actionTicks = 0;
        return true;
    }

    /** Yaw and pitch from the eyes to a point, applied with a turn-speed limit. */
    private double aim(Vec3 point, Difficulty d, double pitchOffset) {
        Vec3 eye = bot.getEyePosition();
        double dx = point.x - eye.x;
        double dy = point.y - eye.y;
        double dz = point.z - eye.z;
        double flat = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90F;
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, flat)) - pitchOffset);
        float speed = (float) d.aimSpeed;
        float newYaw = Mth.approachDegrees(bot.getYRot(), yaw, speed);
        float newPitch = Mth.clamp(Mth.approachDegrees(bot.getXRot(), pitch, speed), -90F, 90F);
        bot.setYRot(newYaw);
        bot.setYHeadRot(newYaw);
        bot.setXRot(newPitch);
        return Math.abs(Mth.wrapDegrees(yaw - newYaw));
    }

    /** Where the bot believes the target is, delayed by its reaction time. */
    private Vec3 perceived(LivingEntity target, Difficulty d) {
        if (tracked != target) {
            tracked = target;
            for (int i = 0; i < history.length; i++) history[i] = target.position();
        }
        historyIndex = (historyIndex + 1) % history.length;
        history[historyIndex] = target.position();
        int delay = Mth.clamp(d.reactionTicks, 0, history.length - 1);
        Vec3 old = history[(historyIndex - delay + history.length) % history.length];
        double error = d.aimError * 0.03;
        return old.add((random().nextDouble() - 0.5) * error, target.getBbHeight() * 0.7, (random().nextDouble() - 0.5) * error);
    }

    private double reachDistance(LivingEntity target) {
        Vec3 eye = bot.getEyePosition();
        AABB box = target.getBoundingBox();
        double x = Mth.clamp(eye.x, box.minX, box.maxX);
        double y = Mth.clamp(eye.y, box.minY, box.maxY);
        double z = Mth.clamp(eye.z, box.minZ, box.maxZ);
        return eye.distanceTo(new Vec3(x, y, z));
    }

    void fight(LivingEntity target) {
        Config c = Warband.config();
        Difficulty d = c.difficulty(bot.data.difficulty);
        Vec3 seen = perceived(target, d);
        double dx = target.getX() - bot.getX();
        double dz = target.getZ() - bot.getZ();
        double distance = reachDistance(target);
        if ((bot.tickCount + bot.getId()) % 5 == 0) sees = bot.hasLineOfSight(target);

        if (busy()) {
            // Back away while eating or drinking.
            aim(seen, d, 0);
            if (distance < 8 && !movement.danger(-dx, -dz)) {
                movement.input(-dx, -dz, 1F);
                bot.setJumping(bot.horizontalCollision || bot.isInWater());
            } else {
                movement.stop();
            }
            return;
        }

        if (heal(d, distance)) return;
        if (distance > 8 && action == Action.NONE && drinkBuff()) return;

        boolean hasArrows = c.infiniteArrows || Inv.find(bot, s -> s.is(ItemTags.ARROWS)) >= 0;
        boolean ranged = c.useBow && hasArrows && sees && (distance > 9 || action == Action.BOW && distance > 5);
        if (ranged && shoot(target, d, distance)) return;
        if (action == Action.BOW || action == Action.CROSSBOW) {
            bot.stopUsingItem();
            action = Action.NONE;
        }

        if (c.usePearls && pearlCooldown == 0 && distance > 18 && sees && Inv.hold(bot, s -> s.is(Items.ENDER_PEARL))) {
            aim(seen, d, Math.min(30, distance * 0.6));
            use(InteractionHand.MAIN_HAND);
            pearlCooldown = 200;
            return;
        }

        double offAngle = aim(seen, d, 0);
        equipMelee(target);

        if (!sees || distance > d.reach + 1.0) {
            if (action == Action.SHIELD) release();
            movement.moveTo(target.position(), 1.5, true, !sees);
            return;
        }

        if (c.useCobwebs && webCooldown == 0 && distance < 4 && target.onGround()) placeWeb(target);

        footwork(d, dx, dz, distance);
        shield(target, d, distance);
        strike(target, d, distance, offAngle);
    }

    private void equipMelee(LivingEntity target) {
        if (target.isBlocking() && Inv.hold(bot, s -> s.is(ItemTags.AXES))) return;
        if (bot.fallDistance > 1.5 && Inv.hold(bot, s -> s.is(Items.MACE))) return;
        if (Inv.hold(bot, s -> s.is(ItemTags.SWORDS))) return;
        if (Inv.hold(bot, s -> s.is(ItemTags.AXES))) return;
        Inv.hold(bot, s -> s.is(Items.MACE) || s.is(Items.TRIDENT));
    }

    private void footwork(Difficulty d, double dx, double dz, double distance) {
        if (--strafeTicks <= 0) {
            strafeTicks = 8 + random().nextInt(18);
            strafing = random().nextDouble() < d.strafeChance;
            if (random().nextBoolean()) strafeDir = -strafeDir;
        }
        double len = Math.max(1.0E-4, Math.sqrt(dx * dx + dz * dz));
        double fx = dx / len;
        double fz = dz / len;
        double forward = distance > 2.4 ? 1 : distance < 1.4 ? -0.6 : 0.15;
        double side = strafing && distance < d.reach + 0.7 ? strafeDir : 0;
        double mx = fx * forward - fz * side;
        double mz = fz * forward + fx * side;
        if (movement.danger(mx, mz)) {
            strafeDir = -strafeDir;
            movement.stop();
        } else {
            movement.input(mx, mz, 1F);
        }
        if (sprintResetTicks > 0) {
            sprintResetTicks--;
            bot.zza *= 0.2F;
            bot.setSprinting(false);
        } else {
            bot.setSprinting(!wantCrit && !bot.isUsingItem() && bot.zza > 0.5F);
        }
        bot.setJumping(bot.isInWater());
        if (bot.horizontalCollision && bot.onGround()) bot.jumpFromGround();
    }

    private void shield(LivingEntity target, Difficulty d, double distance) {
        if (action == Action.SHIELD) {
            if (--actionTicks <= 0 || !bot.isUsingItem()) {
                release();
                shieldCooldown = 10;
            }
            return;
        }
        if (!Warband.config().useShield || shieldCooldown > 0 || !bot.getOffhandItem().is(Items.SHIELD)) return;
        if (bot.getCooldowns().isOnCooldown(bot.getOffhandItem())) return;
        boolean threatened = target.isUsingItem() || (distance < 4 && bot.getAttackStrengthScale(0.5F) < 0.5F);
        if (!threatened) return;
        shieldCooldown = 15;
        if (random().nextDouble() < d.shieldChance) {
            use(InteractionHand.OFF_HAND);
            action = Action.SHIELD;
            actionTicks = 10 + random().nextInt(15);
        }
    }

    private void strike(LivingEntity target, Difficulty d, double distance, double offAngle) {
        float charge = bot.getAttackStrengthScale(0.5F);
        if (charge > 0.4F && charge < 0.75F && !wantCrit && bot.onGround() && distance < d.reach
                && random().nextDouble() < d.critChance * 0.25) {
            bot.setSprinting(false);
            bot.jumpFromGround();
            wantCrit = true;
        }
        if (charge < d.attackCharge || distance > d.reach || offAngle > 40) return;
        if (wantCrit) {
            if (!bot.onGround() && bot.fallDistance <= 0) return;
            wantCrit = false;
            bot.setSprinting(false);
        }
        if (action == Action.SHIELD) release();
        bot.swing(InteractionHand.MAIN_HAND);
        if (random().nextDouble() < d.missChance) {
            bot.resetAttackStrengthTicker();
            return;
        }
        bot.attack(target);
        if (random().nextDouble() < d.sprintResetChance) sprintResetTicks = 3;
    }

    private boolean shoot(LivingEntity target, Difficulty d, double distance) {
        boolean crossbow = Inv.find(bot, s -> s.is(Items.BOW)) < 0 && !bot.getMainHandItem().is(Items.BOW);
        if (crossbow) {
            if (!Inv.hold(bot, s -> s.is(Items.CROSSBOW))) return false;
        } else if (!Inv.hold(bot, s -> s.is(Items.BOW))) {
            return false;
        }
        if (Warband.config().infiniteArrows && Inv.find(bot, s -> s.is(ItemTags.ARROWS)) < 0) {
            int free = freeSlot();
            if (free >= 0) bot.getInventory().setItem(free, new ItemStack(Items.ARROW, 16));
        }
        // Aim above the target to compensate for arrow drop.
        double speed = crossbow ? 3.15 : 3.0;
        double time = distance / speed;
        double drop = 0.025 * time * time * 1.1;
        Vec3 lead = target.position().add(target.getDeltaMovement().multiply(time, 0, time))
                .add(0, target.getBbHeight() * 0.6 + drop, 0);
        double offAngle = aim(lead, d, 0);
        if (distance < 20) movement.stop();
        else movement.moveTo(target.position(), 18, false, false);

        ItemStack held = bot.getMainHandItem();
        if (crossbow) {
            if (CrossbowItem.isCharged(held)) {
                if (offAngle < 8) use(InteractionHand.MAIN_HAND);
                action = Action.NONE;
            } else if (action != Action.CROSSBOW) {
                use(InteractionHand.MAIN_HAND);
                action = Action.CROSSBOW;
                actionTicks = 0;
            } else if (++actionTicks >= 27) {
                release();
            }
        } else if (action != Action.BOW) {
            if (bot.isUsingItem()) bot.stopUsingItem();
            use(InteractionHand.MAIN_HAND);
            action = Action.BOW;
            actionTicks = 0;
        } else if (++actionTicks >= 22 && offAngle < 8) {
            release();
        } else if (!bot.isUsingItem()) {
            action = Action.NONE;
        }
        return true;
    }

    private int freeSlot() {
        for (int i = 35; i >= 0; i--) if (bot.getInventory().getItem(i).isEmpty()) return i;
        return -1;
    }

    private void placeWeb(LivingEntity target) {
        ServerLevel level = (ServerLevel) bot.level();
        BlockPos pos = target.blockPosition();
        BlockPos floor = pos.below();
        if (!level.getBlockState(pos).isAir() || level.getBlockState(floor).isAir()) return;
        if (!Inv.hold(bot, s -> s.is(Items.COBWEB))) return;
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false);
        bot.gameMode.useItemOn(bot, level, bot.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        bot.swing(InteractionHand.MAIN_HAND);
        if (level.getBlockState(pos).is(Blocks.COBWEB)) Warband.webs().track(level, pos.immutable());
        webCooldown = 160;
    }
}

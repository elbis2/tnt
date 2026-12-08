package com.example.autoshield;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.TntEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;

public class AutoShieldClient implements ClientModInitializer {
    private static final int FUSE_TRIGGER = 7;
    private static final int CHAIN_FUSE_KEEP = 26;
    private static final double TNT_RANGE = 8.0;
    private static final int SHIELD_SLOT = 2;     // 3. hotbar slotu (0'dan başlar)
    private static final int RELEASE_DELAY = 2;

    private boolean shieldActive = false;
    private int previousSlot = -1;
    private int holdTicks = 0;
    private int lastTargetId = -1;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;

        TntEntity bestTarget = null;
        int lowestFuse = Integer.MAX_VALUE;
        double closestDistSq = Double.MAX_VALUE;
        boolean followUpTntExists = false;

        Box box = mc.player.getBoundingBox().expand(TNT_RANGE);
        for (Entity e : mc.world.getOtherEntities(mc.player, box)) {
            if (e instanceof TntEntity tnt && tnt.getFuse() > 0) {
                double distSq = mc.player.squaredDistanceTo(tnt);
                if (tnt.getFuse() <= FUSE_TRIGGER) {
                    if (tnt.getFuse() < lowestFuse || (tnt.getFuse() == lowestFuse && distSq < closestDistSq)) {
                        lowestFuse = tnt.getFuse();
                        closestDistSq = distSq;
                        bestTarget = tnt;
                    }
                } else if (tnt.getFuse() <= CHAIN_FUSE_KEEP) {
                    followUpTntExists = true;
                }
            }
        }

        boolean hasShield = mc.player.getInventory().getStack(SHIELD_SLOT).isOf(Items.SHIELD);

        if (bestTarget != null && hasShield) {
            boolean targetChanged = bestTarget.getId() != lastTargetId;
            lastTargetId = bestTarget.getId();

            if (!shieldActive) {
                previousSlot = mc.player.getInventory().getSelectedSlot();
                shieldActive = true;
            }

            holdTicks = followUpTntExists ? 6 : RELEASE_DELAY;
            mc.player.getInventory().setSelectedSlot(SHIELD_SLOT);
            mc.options.useKey.setPressed(true);

            // Hedef değiştiyse veya kalkan patlama/sarsıntı sonrası düştüyse kullanımı yeniden başlat
            if (mc.interactionManager != null && (targetChanged || !mc.player.isUsingItem())) {
                mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
            }

            lookToward(mc, bestTarget.getX(), bestTarget.getY() + 0.45, bestTarget.getZ());
            return;
        }

        lastTargetId = -1;

        if (shieldActive) {
            if (followUpTntExists && hasShield) {
                mc.player.getInventory().setSelectedSlot(SHIELD_SLOT);
                mc.options.useKey.setPressed(true);
                if (mc.interactionManager != null && !mc.player.isUsingItem()) {
                    mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
                }
                return;
            }

            if (--holdTicks <= 0) {
                mc.options.useKey.setPressed(false);
                if (mc.interactionManager != null && mc.player.isUsingItem()) {
                    mc.interactionManager.stopUsingItem(mc.player);
                }
                if (previousSlot >= 0) {
                    mc.player.getInventory().setSelectedSlot(previousSlot);
                    previousSlot = -1;
                }
                sendCurrentLookPacket(mc);
                shieldActive = false;
            }
        }
    }

    private void lookToward(MinecraftClient mc, double tx, double ty, double tz) {
        double dx = tx - mc.player.getX();
        double dy = ty - mc.player.getEyeY();
        double dz = tz - mc.player.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float targetPitch = (float) MathHelper.clamp(-Math.toDegrees(Math.atan2(dy, horiz)), -90.0, 90.0);

        mc.player.setYaw(targetYaw);
        mc.player.setPitch(targetPitch);
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                targetYaw, targetPitch, mc.player.isOnGround(), mc.player.horizontalCollision));
    }

    private void sendCurrentLookPacket(MinecraftClient mc) {
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                mc.player.getYaw(), mc.player.getPitch(),
                mc.player.isOnGround(), mc.player.horizontalCollision));
    }
}

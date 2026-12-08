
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

    private static final int FUSE_TRIGGER = 10;
    private static final int CHAIN_FUSE_KEEP = 40;

    private static final int SHIELD_SLOT = 2;
    private static final double TNT_RANGE = 10.0;

    private static final int RELEASE_GRACE_TICKS = 6;
    private static final int RETRY_USE_TICKS = 2;

    private boolean shieldActive = false;

    private int previousSlot = -1;
    private int chainGraceTicks = 0;
    private int retryCooldown = 0;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient mc) {

        if (mc.player == null || mc.world == null
                || mc.getNetworkHandler() == null) {
            return;
        }

        if (retryCooldown > 0) {
            retryCooldown--;
        }

        TntEntity bestTarget = null;

        int lowestFuse = Integer.MAX_VALUE;
        double closestDistSq = Double.MAX_VALUE;

        boolean chainTntExists = false;

        Box box = mc.player.getBoundingBox().expand(TNT_RANGE);

        for (Entity entity : mc.world.getOtherEntities(mc.player, box)) {

            if (!(entity instanceof TntEntity tnt)) {
                continue;
            }

            int fuse = tnt.getFuse();

            if (fuse <= 0 || fuse > CHAIN_FUSE_KEEP) {
                continue;
            }

            double distanceSq =
                    mc.player.squaredDistanceTo(tnt);

            chainTntExists = true;

            if (fuse <= FUSE_TRIGGER) {

                if (fuse < lowestFuse
                        || (fuse == lowestFuse
                        && distanceSq < closestDistSq)) {

                    lowestFuse = fuse;
                    closestDistSq = distanceSq;
                    bestTarget = tnt;
                }
            }
        }

        boolean hasShield = mc.player
                .getInventory()
                .getStack(SHIELD_SLOT)
                .isOf(Items.SHIELD);

        // TNT zinciri bulunduğunda bekleme süresini yenile.
        if (chainTntExists) {
            chainGraceTicks = RELEASE_GRACE_TICKS;
        } else if (chainGraceTicks > 0) {
            chainGraceTicks--;
        }

        boolean shouldHoldShield =
                chainTntExists || chainGraceTicks > 0;

        // Kalkan yoksa güvenli şekilde sistemi kapat.
        if (!hasShield) {
            releaseShield(mc);
            return;
        }

        // Yaklaşan TNT veya zincir takibi varsa kalkanı koru.
        if (shouldHoldShield) {

            if (!shieldActive) {
                previousSlot =
                        mc.player.getInventory().getSelectedSlot();

                shieldActive = true;
            }

            mc.player.getInventory()
                    .setSelectedSlot(SHIELD_SLOT);

            mc.options.useKey.setPressed(true);

            // Kalkan kullanımı kesildiyse yeniden başlatmayı dene.
            if (!mc.player.isUsingItem()
                    && retryCooldown <= 0
                    && mc.interactionManager != null) {

                mc.interactionManager.interactItem(
                        mc.player,
                        Hand.MAIN_HAND
                );

                retryCooldown = RETRY_USE_TICKS;
            }

            // Yalnızca patlamaya yaklaşan TNT'ye yönel.
            if (bestTarget != null) {

                lookToward(
                        mc,
                        bestTarget.getX(),
                        bestTarget.getY() + 0.45,
                        bestTarget.getZ()
                );
            }

            return;
        }

        // TNT zinciri sona erdi.
        if (shieldActive) {
            releaseShield(mc);
        }
    }

    private void releaseShield(MinecraftClient mc) {

        mc.options.useKey.setPressed(false);

        if (mc.interactionManager != null
                && mc.player.isUsingItem()) {

            mc.interactionManager.stopUsingItem(mc.player);
        }

        if (previousSlot >= 0) {

            mc.player.getInventory()
                    .setSelectedSlot(previousSlot);

            previousSlot = -1;
        }

        shieldActive = false;
        chainGraceTicks = 0;
        retryCooldown = 0;
    }

    private void lookToward(
            MinecraftClient mc,
            double tx,
            double ty,
            double tz
    ) {

        double dx = tx - mc.player.getX();
        double dy = ty - mc.player.getEyeY();
        double dz = tz - mc.player.getZ();

        double horizontal =
                Math.sqrt(dx * dx + dz * dz);

        float yaw = (float) (
                Math.toDegrees(Math.atan2(dz, dx)) - 90.0
        );

        float pitch = (float) MathHelper.clamp(
                -Math.toDegrees(
                        Math.atan2(dy, horizontal)
                ),
                -90.0,
                90.0
        );

        mc.player.setYaw(yaw);
        mc.player.setPitch(pitch);

        mc.getNetworkHandler().sendPacket(
                new PlayerMoveC2SPacket.LookAndOnGround(
                        yaw,
                        pitch,
                        mc.player.isOnGround(),
                        mc.player.horizontalCollision
                )
        );
    }
}

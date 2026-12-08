package com.example.autoshield;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.TntEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.math.Box;

public class AutoShieldClient implements ClientModInitializer {
    private static final int FUSE_TRIGGER = 7;   // 6-8 arası dene
    private static final double RANGE = 6.5;     // Çoklu TNT için menzili biraz geniş tutmak faydalı
    private static final int SHIELD_SLOT = 2;    // 3. slot (0'dan başlar)
    private static final int RELEASE_DELAY = 4;  // Tehlike bitince kalkanı bırakma gecikmesi (tick)

    private boolean active = false;
    private int previousSlot = -1;
    private int holdTicks = 0;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;

        TntEntity bestTarget = null;
        int lowestFuse = Integer.MAX_VALUE;
        double closestDistSq = Double.MAX_VALUE;

        Box box = mc.player.getBoundingBox().expand(RANGE);
        for (Entity e : mc.world.getOtherEntities(mc.player, box)) {
            if (e instanceof TntEntity tnt && tnt.getFuse() > 0 && tnt.getFuse() <= FUSE_TRIGGER) {
                double distSq = mc.player.squaredDistanceTo(tnt);
                // Önce fitili en az olan TNT'yi seç; fitiller eşitse en yakın olana yönel
                if (tnt.getFuse() < lowestFuse || (tnt.getFuse() == lowestFuse && distSq < closestDistSq)) {
                    lowestFuse = tnt.getFuse();
                    closestDistSq = distSq;
                    bestTarget = tnt;
                }
            }
        }

        boolean hasShield = mc.player.getInventory().getStack(SHIELD_SLOT).isOf(Items.SHIELD);

        if (bestTarget != null && hasShield) {
            if (!active) {
                previousSlot = mc.player.getInventory().getSelectedSlot();
                active = true;
            }

            holdTicks = RELEASE_DELAY;
            mc.player.getInventory().setSelectedSlot(SHIELD_SLOT);
            mc.options.useKey.setPressed(true);

            double dx = bestTarget.getX() - mc.player.getX();
            double dy = (bestTarget.getY() + 0.5) - mc.player.getEyeY();
            double dz = bestTarget.getZ() - mc.player.getZ();
            double horiz = Math.sqrt(dx * dx + dz * dz);
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            float pitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));

            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                    yaw, pitch, mc.player.isOnGround(), mc.player.horizontalCollision));
        } else if (active) {
            if (--holdTicks <= 0) {
                mc.options.useKey.setPressed(false);
                if (previousSlot >= 0) {
                    mc.player.getInventory().setSelectedSlot(previousSlot);
                    previousSlot = -1;
                }
                mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                        mc.player.getYaw(), mc.player.getPitch(),
                        mc.player.isOnGround(), mc.player.horizontalCollision));
                active = false;
            }
        }
    }
}

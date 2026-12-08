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
    private static final double RANGE = 6.0;
    private static final int SHIELD_SLOT = 2;    // 3. slot

    private boolean active = false;
    private int previousSlot = -1;
    private int holdTicks = 0;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;

        TntEntity target = null;
        int lowestFuse = Integer.MAX_VALUE;
        Box box = mc.player.getBoundingBox().expand(RANGE);
        for (Entity e : mc.world.getOtherEntities(mc.player, box)) {
            if (e instanceof TntEntity tnt && tnt.getFuse() > 0 && tnt.getFuse() <= FUSE_TRIGGER) {
                if (tnt.getFuse() < lowestFuse) {
                    lowestFuse = tnt.getFuse();
                    target = tnt;
                }
            }
        }

        boolean hasShield = mc.player.getInventory().getStack(SHIELD_SLOT).isOf(Items.SHIELD);

        if (target != null && hasShield) {
            if (!active) {
                previousSlot = mc.player.getInventory().getSelectedSlot();
                active = true;
            }
            mc.player.getInventory().setSelectedSlot(SHIELD_SLOT);
            mc.options.useKey.setPressed(true);
            holdTicks = 3;

            double dx = target.getX() - mc.player.getX();
            double dy = (target.getY() + 0.5) - mc.player.getEyeY();
            double dz = target.getZ() - mc.player.getZ();
            double horiz = Math.sqrt(dx * dx + dz * dz);
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            float pitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                    yaw, pitch, mc.player.isOnGround(), mc.player.horizontalCollision));
        } else if (active) {
            if (--holdTicks <= 0) {
                mc.options.useKey.setPressed(false);
                if (previousSlot >= 0) mc.player.getInventory().setSelectedSlot(previousSlot);
                mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                        mc.player.getYaw(), mc.player.getPitch(),
                        mc.player.isOnGround(), mc.player.horizontalCollision));
                active = false;
            }
        }
    }
}

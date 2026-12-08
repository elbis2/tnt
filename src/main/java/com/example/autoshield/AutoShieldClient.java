
package com.example.autoshield;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.TntEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;

public class AutoShieldClient implements ClientModInitializer {

    private static final int FUSE_TRIGGER = 7;
    private static final double TNT_RANGE = 8.0;
    private static final int SHIELD_SLOT = 2;
    private static final int RELEASE_DELAY = 2;
    private static final int RETRY_DELAY = 2;

    private boolean shieldActive = false;

    private int previousSlot = -1;
    private int holdTicks = 0;
    private int retryTicks = 0;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient mc) {

        if (mc.player == null || mc.world == null
                || mc.getNetworkHandler() == null) {
            return;
        }

        if (retryTicks > 0) {
            retryTicks--;
        }

        // Yakındaki bütün TNT'leri tara.
        boolean dangerousTnt = false;

        Box box = mc.player.getBoundingBox().expand(TNT_RANGE);

        for (Entity entity : mc.world.getOtherEntities(mc.player, box)) {

            if (entity instanceof TntEntity tnt) {

                int fuse = tnt.getFuse();

                if (fuse > 0 && fuse <= FUSE_TRIGGER) {
                    dangerousTnt = true;
                    break;
                }
            }
        }

        boolean hasShield = mc.player
                .getInventory()
                .getStack(SHIELD_SLOT)
                .isOf(Items.SHIELD);

        // Tehlikeli TNT bulundu.
        if (dangerousTnt && hasShield) {

            if (!shieldActive) {

                previousSlot =
                        mc.player.getInventory().getSelectedSlot();

                shieldActive = true;
            }

            // Eski koddaki gibi kısa tutma süresi.
            holdTicks = RELEASE_DELAY;

            mc.player.getInventory()
                    .setSelectedSlot(SHIELD_SLOT);

            mc.options.useKey.setPressed(true);

            // Kalkan kullanımı kesilmişse yeniden dene.
            if (!mc.player.isUsingItem()
                    && retryTicks <= 0
                    && mc.interactionManager != null) {

                mc.interactionManager.interactItem(
                        mc.player,
                        Hand.MAIN_HAND
                );

                retryTicks = RETRY_DELAY;
            }

            return;
        }

        // TNT artık tehlike eşiğinde değil.
        if (shieldActive) {

            holdTicks--;

            if (holdTicks <= 0) {
                releaseShield(mc);
            }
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
        holdTicks = 0;
        retryTicks = 0;
    }
}

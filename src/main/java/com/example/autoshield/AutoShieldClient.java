package com.example.autoshield;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.TntEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Arm;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Random;

public class AutoShieldClient implements ClientModInitializer {
    // --- TNT Kalkan Ayarları ---
    // Kalkan ~5 tick'te aktif olur. 6 değeri son ana yakın ama patlamadan önce açmayı hedefler.
    private static final int FUSE_TRIGGER = 6;
    private static final double TNT_RANGE = 7.0;
    private static final int SHIELD_SLOT = 2;      // 3. slot (0'dan başlar)
    private static final int RELEASE_DELAY = 3;    // Ardarda TNT'lerde kalkanı tutma tamponu (tick)

    // --- Kılıç Kaçış (AutoDodge) Ayarları ---
    private static final boolean DODGE_ENABLED = true;
    private static final double DODGE_RANGE = 4.2;
    private static final int DODGE_TICKS = 3;      // Kısa ve belli etmeyen adım süresi
    private static final int DODGE_COOLDOWN = 9;   // Sürekli titremeyi önleyen bekleme süresi
    private static final double MIN_FACING_DOT = 0.65; // Rakibin size bakma eşiği (-1..1)

    private final Random random = new Random();

    // Kalkan durumu
    private boolean shieldActive = false;
    private int previousSlot = -1;
    private int holdTicks = 0;

    // Kaçış durumu
    private int dodgeTicksLeft = 0;
    private int dodgeCooldownLeft = 0;
    private boolean strafeRight = true;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;

        if (dodgeCooldownLeft > 0) dodgeCooldownLeft--;

        // 1. Öncelik: En erken patlayacak (veya en yakın) tehlikeli TNT'yi bul
        TntEntity bestTnt = findBestTnt(mc);
        boolean hasShield = mc.player.getInventory().getStack(SHIELD_SLOT).isOf(Items.SHIELD);

        if (bestTnt != null && hasShield) {
            // TNT aktifken kaçış hareketini temizle ki kalkan duruşu bozulmasın
            stopDodgeKeys(mc);
            dodgeTicksLeft = 0;

            if (!shieldActive) {
                previousSlot = mc.player.getInventory().getSelectedSlot();
                shieldActive = true;
            }

            holdTicks = RELEASE_DELAY;
            mc.player.getInventory().setSelectedSlot(SHIELD_SLOT);
            mc.options.useKey.setPressed(true);

            // Sunucuya TNT yönüne bakış paketini gönder
            sendLookPacketToward(mc, bestTnt.getX(), bestTnt.getY() + 0.45, bestTnt.getZ());
            return;
        }

        // Kalkan aktifse ve TNT kalmadıysa veya uzaklaştıysa tampon süre sonunda bırak
        if (shieldActive) {
            if (--holdTicks <= 0) {
                mc.options.useKey.setPressed(false);
                if (previousSlot >= 0) {
                    mc.player.getInventory().setSelectedSlot(previousSlot);
                    previousSlot = -1;
                }
                sendCurrentLookPacket(mc);
                shieldActive = false;
            }
            return;
        }

        // 2. İkincil: Kalkan aktif değilken rakip saldırılarından daha doğal şekilde kaç
        if (DODGE_ENABLED) {
            handleAutoDodge(mc);
        } else {
            stopDodgeKeys(mc);
        }
    }

    private TntEntity findBestTnt(MinecraftClient mc) {
        TntEntity bestTarget = null;
        int lowestFuse = Integer.MAX_VALUE;
        double closestDistSq = Double.MAX_VALUE;

        Box box = mc.player.getBoundingBox().expand(TNT_RANGE);
        for (Entity e : mc.world.getOtherEntities(mc.player, box)) {
            if (e instanceof TntEntity tnt && tnt.getFuse() > 0 && tnt.getFuse() <= FUSE_TRIGGER) {
                double distSq = mc.player.squaredDistanceTo(tnt);
                if (tnt.getFuse() < lowestFuse || (tnt.getFuse() == lowestFuse && distSq < closestDistSq)) {
                    lowestFuse = tnt.getFuse();
                    closestDistSq = distSq;
                    bestTarget = tnt;
                }
            }
        }
        return bestTarget;
    }

    private void handleAutoDodge(MinecraftClient mc) {
        if (dodgeTicksLeft > 0) {
            applyDodgeKeys(mc);
            dodgeTicksLeft--;
            if (dodgeTicksLeft == 0) {
                stopDodgeKeys(mc);
            }
            return;
        }

        stopDodgeKeys(mc);
        if (dodgeCooldownLeft > 0) return;

        if (isThreateningSwingNearby(mc)) {
            // Her seferinde sağ/sol yönü değiştirerek tahmin edilebilirliği azalt
            strafeRight = !strafeRight;
            // Bazen sadece geri, bazen hafif yan + geri adım at
            if (random.nextInt(4) == 0) {
                strafeRight = random.nextBoolean();
            }
            dodgeTicksLeft = DODGE_TICKS;
            dodgeCooldownLeft = DODGE_COOLDOWN + random.nextInt(3);
            applyDodgeKeys(mc);
        }
    }

    private boolean isThreateningSwingNearby(MinecraftClient mc) {
        Box box = mc.player.getBoundingBox().expand(DODGE_RANGE);
        for (Entity e : mc.world.getOtherEntities(mc.player, box)) {
            if (e instanceof PlayerEntity attacker && attacker != mc.player && attacker.isAlive()) {
                // Rakip saldırı animasyonu (el savurma) yapıyor mu?
                if (attacker.handSwinging && attacker.handSwingTicks <= 4) {
                    Vec3d toPlayer = mc.player.getEyePos().subtract(attacker.getEyePos());
                    if (toPlayer.lengthSquared() < 0.001) continue;
                    Vec3d dirToPlayer = toPlayer.normalize();
                    Vec3d attackerLook = attacker.getRotationVec(1.0f).normalize();

                    double dot = attackerLook.dotProduct(dirToPlayer);
                    if (dot >= MIN_FACING_DOT) {
                        // Elinde boş el dışında bir eşya tutuyorsa saldırı ihtimali daha yüksek
                        if (!attacker.getMainHandStack().isEmpty() || attacker.getActiveHand() != null) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private void applyDodgeKeys(MinecraftClient mc) {
        mc.options.backKey.setPressed(true);
        if (strafeRight) {
            mc.options.rightKey.setPressed(true);
            mc.options.leftKey.setPressed(false);
        } else {
            mc.options.leftKey.setPressed(true);
            mc.options.rightKey.setPressed(false);
        }
    }

    private void stopDodgeKeys(MinecraftClient mc) {
        mc.options.backKey.setPressed(false);
        mc.options.leftKey.setPressed(false);
        mc.options.rightKey.setPressed(false);
    }

    private void sendLookPacketToward(MinecraftClient mc, double tx, double ty, double tz) {
        double dx = tx - mc.player.getX();
        double dy = ty - mc.player.getEyeY();
        double dz = tz - mc.player.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float targetPitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));

        // Mevcut açıya doğru kısmi yumuşatma (aşırı ani dönüşü azaltır)
        float yawDiff = MathHelper.wrapDegrees(targetYaw - mc.player.getYaw());
        float smoothYaw = mc.player.getYaw() + yawDiff * 0.75f;
        float smoothPitch = MathHelper.clamp(targetPitch, -90.0f, 90.0f);

        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                smoothYaw, smoothPitch, mc.player.isOnGround(), mc.player.horizontalCollision));
    }

    private void sendCurrentLookPacket(MinecraftClient mc) {
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                mc.player.getYaw(), mc.player.getPitch(),
                mc.player.isOnGround(), mc.player.horizontalCollision));
    }
}

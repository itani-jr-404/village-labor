package com.villagelabor.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Fullscreen black fade overlay for the Traveller teleport animation.
 * Two-phase: fade TO black (pre-teleport, driven by ANIMATE packet),
 * then fade FROM black (post-teleport, driven by FADE_IN packet).
 * Implemented as a game-event subscriber so the player can move freely during the fade.
 */
@EventBusSubscriber(modid = VillageLabor.MODID, value = Dist.CLIENT)
public class TravellerFadeOverlay {

    private static float alpha = 0f;
    // true = fading toward 1.0 (going to black, pre-teleport)
    // false = fading toward 0.0 (coming from black, post-teleport)
    private static boolean fadingToBlack = false;
    private static final float FADE_STEP = 1f / 20f; // 20 ticks = 1 second per direction
    private static int stuckFadeTicks = 0;
    private static final int STUCK_FADE_TIMEOUT = 100; // 5 s — clears black screen if FADE_IN packet is lost

    /** ANIMATE packet: start fading to black before the teleport executes server-side (~1 s later). */
    static void startFadeOut() {
        alpha = 0f;
        fadingToBlack = true;
    }

    /** FADE_IN packet: teleport just happened — snap to full black and fade back to transparent. */
    static void startFadeIn() {
        alpha = 1.0f;
        fadingToBlack = false;
        Minecraft mc = Minecraft.getInstance();
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ENDERMAN_TELEPORT, 1.0f, 0.75f));
        spawnParticles(mc, 30);
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!event.getEntity().level().isClientSide()) return;

        if (fadingToBlack) {
            if (alpha < 1f) {
                alpha = Math.min(1f, alpha + FADE_STEP);
                stuckFadeTicks = 0;
            } else {
                // Fully black — waiting for FADE_IN; time out after 5 s so screen doesn't stay black forever
                if (++stuckFadeTicks >= STUCK_FADE_TIMEOUT) {
                    alpha = 0f;
                    fadingToBlack = false;
                    stuckFadeTicks = 0;
                }
            }
        } else {
            stuckFadeTicks = 0;
            // Post-teleport: decrement toward 0.0; spawn portal particles while fading
            if (alpha > 0f) {
                alpha = Math.max(0f, alpha - FADE_STEP);
                spawnParticles(Minecraft.getInstance(), 5);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (alpha <= 0f) return;
        int a = Math.min(255, (int)(alpha * 255));
        Minecraft mc = Minecraft.getInstance();
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        event.getGuiGraphics().fill(0, 0, w, h, (a << 24));
    }

    private static void spawnParticles(Minecraft mc, int count) {
        if (mc.level == null || mc.player == null) return;
        for (int i = 0; i < count; i++) {
            double dx = (mc.player.getRandom().nextDouble() - 0.5) * 3.0;
            double dy = mc.player.getRandom().nextDouble() * 2.5;
            double dz = (mc.player.getRandom().nextDouble() - 0.5) * 3.0;
            mc.level.addParticle(ParticleTypes.PORTAL,
                    mc.player.getX() + dx,
                    mc.player.getY() + dy,
                    mc.player.getZ() + dz,
                    -dx * 0.4, -dy * 0.2, -dz * 0.4);
        }
    }
}

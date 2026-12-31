package com.tetogotchi.client;

import com.tetogotchi.TetogotchiConfig;
import com.tetogotchi.WinterCalendar;
import com.tetogotchi.client.render.BreathPose;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.registry.TetoSound;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.time.LocalDateTime;

public final class WinterEffects {
    private WinterEffects() {}
    private static final WinterCalendar.Countdown CLOCK = new WinterCalendar.Countdown();
    private static volatile boolean snowy;
    private static volatile boolean festiveCap;
    private static LocalDateTime second;
    private static final java.util.List<net.minecraft.client.particle.Particle> breathCloud = new java.util.ArrayList<>(3);
    private static int breathOwner = -1, resumeBreath;

    public static void register() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(HolidayTree::draw);
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(RinkDecor::draw);
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(SkateTracks::draw);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null || client.player == null || client.world.getRegistryKey() != World.OVERWORLD) {
                snowy = false;
                festiveCap = false;
                second = null;
                clearBreath();
                breathOwner = -1;
                resumeBreath = 0;
                return;
            }
            var now = WinterCalendar.now().withNano(0);
            if (!now.equals(second)) {
                second = now;
                calendar(client, now);
            }
            if (client.isPaused()) return;
            if (client.world.getEntityById(ClientTetoState.companionEntityId()) instanceof TetoEntity pet) {
                breath(pet);
                if (pet.visualAction()==com.tetogotchi.entity.TetoAction.BURN_FLINCH && pet.actionTotalTicks()-pet.actionTicks()<6)
                    sparks(client,pet);
            } else clearBreath();
        });
    }

    public static boolean snowy() { return snowy; }
    public static boolean festiveCap() { return festiveCap; }

    static void calendar(MinecraftClient client, LocalDateTime now) {
        var config = TetogotchiConfig.get();
        boolean snow = client.isInSingleplayer() && config.winterSnow && WinterCalendar.snowy(now.toLocalDate());
        festiveCap = snow && WinterCalendar.winterCap(now.toLocalDate());
        if (snow != snowy) {
            snowy = snow;
            client.worldRenderer.reload();
        }
        if (!config.newYearFireworks || com.tetogotchi.client.screen.DepartureScreen.departed()) return;
        int left = CLOCK.sample(now);
        if (left < 0) return;
        TetoSound word = TetoSound.countdown(left,client.getLanguageManager().getLanguage());
        client.getSoundManager().play(PositionedSoundInstance.ui(word.event.value(), 1, word.gain));
        client.inGameHud.setOverlayMessage((left > 0 ? Text.literal(Integer.toString(left))
                : Text.translatable("subtitles.tetogotchi.new_year")).formatted(Formatting.GOLD), false);
    }

    private static void sparks(MinecraftClient client, TetoEntity pet) {
        if (pet.isInvisible() || !pet.isAlive() || client.options.getParticles().getValue()==net.minecraft.particle.ParticlesMode.MINIMAL) return;
        var at = BreathPose.spark(pet);
        if (at==null || client.gameRenderer.getCamera().getCameraPos().squaredDistanceTo(at)>32*32) return;
        for (int i=0;i<4;i++) {
            double a = pet.age*2.4+i*1.57;
            var spark = client.particleManager.addParticle(i==0 ? ParticleTypes.SMALL_FLAME : ParticleTypes.ELECTRIC_SPARK,
                    at.x,at.y,at.z,0,0,0);
            if (spark==null) continue;
            spark.setVelocity(.062*Math.cos(a),.035+i*.014,.062*Math.sin(a));
            spark.setMaxAge(4+i);
            if (spark instanceof net.minecraft.client.particle.BillboardParticle s) s.setColor(1,.54F+.11F*i,.15F);
        }
    }

    private static void clearBreath() {
        for (var particle : breathCloud) particle.markDead();
        breathCloud.clear();
    }

    private static void breath(TetoEntity pet) {
        if (pet.getId()!=breathOwner) {
            clearBreath();
            breathOwner=pet.getId();
            resumeBreath=0;
        }
        if (pet.visualAction().isKissing()) {
            clearBreath();
            resumeBreath=pet.age+12;
            return;
        }
        if (pet.age<resumeBreath) return;
        breathCloud.removeIf(p -> !p.isAlive());
        int phase = BreathPose.phase(pet.age, pet.getId(), pet.coatLent());
        if ((phase != 0 && phase != 3 && phase != 6) || !pet.isAlive() || pet.isSleeping() || pet.isInvisible()
                || pet.isSubmergedInWater() || pet.isOnFire()) return;
        var world = pet.getEntityWorld();
        var pos = BlockPos.ofFloored(pet.getEyePos());
        if ((!snowy && !world.getBiome(pos).value().isCold(pos, world.getSeaLevel())) || !world.isSkyVisible(pos)) return;
        var sample = BreathPose.latest(pet);
        if (sample == null) return;
        var client = MinecraftClient.getInstance();
        var particles = client.options.getParticles().getValue();
        if (particles == net.minecraft.particle.ParticlesMode.MINIMAL
                || phase != 0 && particles == net.minecraft.particle.ParticlesMode.DECREASED
                || client.gameRenderer.getCamera().getCameraPos().squaredDistanceTo(sample.mouth()) > 32 * 32) return;
        var forward = sample.forward();
        var mouth = sample.mouth().add(forward.multiply(.047));
        // Small puffs at the lips; the leading one drifts higher and lasts a little longer.
        var puff = client.particleManager.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, mouth.x, mouth.y, mouth.z, 0, 0, 0);
        if (puff == null) return;
        breathCloud.add(puff);
        puff.scale(.26F-phase*.018F);
        puff.setMaxAge(18-phase);
        double curl = .005*Math.sin(pet.age*.24);
        puff.setVelocity(.023*forward.x+curl*forward.z,.014+.012*forward.y-.0006*phase,.023*forward.z-curl*forward.x);
        if (puff instanceof net.minecraft.client.particle.BillboardParticle sprite) sprite.setColor(.91F,.965F,1F);
    }
}

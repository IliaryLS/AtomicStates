import arc.Core;
import arc.audio.Sound;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mindustry.entities.abilities.ForceFieldAbility;
import mindustry.gen.Sounds;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.payloads.PayloadMassDriver;
import static mindustry.Vars.*;

/** Exercise the desktop DP audio loader with muted output, before and after editor export. */
public class SoundEditorCheck extends P1EditorRoundTrip {
    public static void main(String[] args) {
        ids = new String[]{
            "starweave", "canticle", "annealing", "wake", "warp-gate", "mantle-drill",
            "phase-quench-smelter", "paradox-reactor", "skim", "cutstream", "stirling-generator", "lycoris",
            "peregrine", "peregrine-missile-requiem", "peregrine-missile-photolysis",
            "peregrine-missile-counterpoint", "peregrine-missile-fractal", "peregrine-missile-fractal-core"
        };
        launch(args, SoundEditorCheck::new, true);
    }

    @Override public void update() {
        // Disabling the audio backend also disables registration of DP sounds in v160.8.
        if (Core.audio != null && Core.audio.initialized()) {
            if (Core.audio.musicBus != null) Core.audio.musicBus.setVolume(0);
            if (Core.audio.soundBus != null) Core.audio.soundBus.setVolume(0);
        }
        super.update();
    }

    static void check(String key, Sound sound, boolean loop) {
        String name = "dp-" + key;
        if (sound == null || sound != Core.assets.get(name, Sound.class) || sound.file == null ||
                !name.equals(state.data.getAudioName(sound.file))) throw new AssertionError("Wrong binding " + name);
        if (!sound.valid() && sound.isLazy()) {
            var loaded = new CountDownLatch(1);
            sound.checkLazyLoad(loaded::countDown);
            try {
                if (!loaded.await(8, TimeUnit.SECONDS)) throw new AssertionError("Audio timeout " + name);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
        if (!sound.valid() || !(sound.getLength() > 0)) throw new AssertionError("Cannot decode " + name);
        int voice = sound.play(1f, 1f, 0f, loop, false, Core.audio.soundBus);
        if (!Core.audio.isPlaying(voice)) throw new AssertionError("No active voice for " + name);
        Core.audio.stop(sound);
        System.out.println("SOUND " + name + " " + sound.getLength() + " loop=" + loop);
    }

    static Turret turret(String id) {
        return (Turret)content.block("dp-" + id);
    }

    @Override void verify(String stage) {
        if (!Core.audio.initialized()) throw new AssertionError("Audio backend unavailable");
        super.verify(stage);
        var gate = (PayloadMassDriver)content.block("dp-warp-gate");
        var reactor = content.block("dp-paradox-reactor");
        var skim = content.unit("dp-skim").weapons.first();
        var shield = (ForceFieldAbility)content.unit("dp-lycoris").abilities.first();
        check("as-starweave", turret("starweave").shootSound, false);
        check("as-canticle", turret("canticle").shootSound, false);
        check("as-annealing", turret("annealing").loopSound, true);
        check("sonar", content.unit("dp-wake").weapons.first().shootSound, false);
        check("as-gate-out", gate.shootSound, false);
        check("as-gate-in", gate.receiveSound, false);
        check("as-mantle-drill", content.block("dp-mantle-drill").ambientSound, true);
        check("as-quench", content.block("dp-phase-quench-smelter").ambientSound, true);
        check("as-reactor", reactor.ambientSound, true);
        check("as-collapse", reactor.destroyBullet.despawnSound, false);
        check("as-skim-release", skim.shootSound, false);
        check("as-cutstream", turret("cutstream").loopSound, true);
        check("as-stirling", content.block("dp-stirling-generator").ambientSound, true);
        check("as-lycoris-break", shield.breakSound, false);

        var peregrine = (ItemTurret)turret("peregrine");
        var jet = peregrine.ammoTypes.get(content.item("dp-einsteinium")).shootSound;
        check("as-peregrine-eject", jet, false);
        if (peregrine.ammoTypes.get(content.item("dp-crystal-thorium")).shootSound != jet)
            throw new AssertionError("Requiem ejection sound");
        if (peregrine.ammoTypes.get(content.item("dp-doralia")).shootSound != jet)
            throw new AssertionError("Fractal ejection sound");
        for (String id : new String[]{"requiem", "photolysis", "fractal"}) {
            var missile = content.unit("dp-peregrine-missile-" + id);
            var engine = missile.weapons.peek();
            if (missile.loopSound != Sounds.none || engine.activeSound != Sounds.loopMissileTrail ||
                    engine.activeSoundVolume != 0.6f || !engine.alwaysShooting || !engine.linearWarmup ||
                    engine.minWarmup <= 0 || Math.abs(engine.shootWarmupSpeed * missile.lifetime - 1f) > 0.00001f ||
                    engine.shoot.shots != 0 || engine.shootSound != Sounds.none)
                throw new AssertionError("Engine must wait for ignition on " + id);
        }
        var titanium = content.unit("dp-peregrine-missile-counterpoint");
        if (peregrine.shootSound != Sounds.shootScathe ||
                peregrine.ammoTypes.get(mindustry.content.Items.titanium).shootSound != Sounds.none ||
                titanium.loopSound != Sounds.loopMissileTrail || titanium.loopSoundVolume != 0.05f)
            throw new AssertionError("Counterpoint hot launch changed");

        if (skim.chargeSound != Sounds.chargeLancer) throw new AssertionError("Skim charge changed");
        for (String id : new String[]{"annealing", "cutstream"}) {
            if (turret(id).shootSound != Sounds.none) throw new AssertionError("Per-shot sound over loop " + id);
        }
        for (String id : new String[]{"starweave", "canticle"}) {
            for (var bullet : ((ItemTurret)turret(id)).ammoTypes.values()) {
                if (bullet.shootSound != Sounds.none) throw new AssertionError("Ammo overrides " + id);
            }
        }
    }
}

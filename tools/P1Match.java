import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.graphics.PixmapIO;
import arc.math.Mathf;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import java.util.Arrays;
import java.util.Locale;
import mindustry.ClientLauncher;
import mindustry.content.*;
import mindustry.game.EventType.GameOverEvent;
import mindustry.game.Team;
import mindustry.game.SpawnGroup;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.blocks.power.NuclearReactor;
import static mindustry.Vars.*;

public class P1Match extends ClientLauncher {
    static String pack;
    static Fi output;
    static final Team home = Team.sharded;
    static final int N = 10800;
    final double[] samples = new double[N];
    final Seq<Building> transmutators = new Seq<>(), exchangers = new Seq<>(), defenses = new Seq<>();
    Team winner;
    int frame = -1;
    int peakEnemies, activeA, activeB;
    long last, started;
    double elapsed;
    public static void main(String[] args) {
        if (args.length != 2) throw new IllegalArgumentException("Expected assets.zip outputDirectory");
        pack = args[0];
        output = new Fi(args[1]);
        output.mkdirs();
        System.setProperty("mindustry.data.dir", output.child("data").absolutePath());
        var config = new SdlConfig();
        config.width = 1280;
        config.height = 720;
        config.initialVisible = false;
        config.disableAudio = true;
        config.vSyncEnabled = false;
        new SdlApplication(new P1Match(), config);
    }

    Building place(int x, int y, mindustry.world.Block block) {
        var tile = world.tile(x, y);
        tile.setBlock(block, home, 0);
        return tile.build;
    }

    void startMatch() {
        Core.settings.put("fpscap", 0);
        Core.settings.put("bloom", false);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("minzoomingamemultiplier", 3f);
        Core.settings.put("effects", true);
        Core.settings.put("showfps", false);
        Core.settings.put("autosave", false);
        logic.reset();
        P1Gameplay.loadPack(pack);
        Mathf.rand.setSeed(140016);
        state.map = new mindustry.maps.Map(StringMap.of("name", "P1 survival"));
        var rules = state.rules;
        rules.waves = rules.waveTimer = rules.airUseSpawns = rules.canGameOver = true;
        rules.initialWaveSpacing = 600;
        rules.waveSpacing = 1800;
        rules.winWave = 8;
        rules.waitEnemies = false;
        rules.spawns.clear();
        var group = new SpawnGroup(UnitTypes.flare);
        group.unitAmount = 10;
        group.unitScaling = 1000;
        rules.spawns.add(group);

        world.beginMapLoad();
        world.tile(151, 100).setOverlay(Blocks.spawn);
        place(102, 105, Blocks.coreNucleus);
        for (int i = 0; i < 5; i++) defenses.add(place(110, 98+4*i, Blocks.scatter));
        for (int i = 0; i < 100; i++) {
            int x = 58 + i%10*4, y = 105 + i/10*4;
            transmutators.add(place(x, y, content.block("dp-atomic-transmutator")));
            place(x+2, y, Blocks.powerSource);
            y += 42;
            exchangers.add(place(x, y, content.block("dp-heat-exchanger")));
            place(x-2, y, Blocks.electricHeater);
            place(x-2, y+2, Blocks.powerSource);
        }
        var reactor = (NuclearReactor)content.block("dp-spc-thorium-reactor");
        for (int i = 0; i < 4; i++) {
            var b = (NuclearReactor.NuclearReactorBuild)place(165+6*i, 166, reactor);
            b.items.set(reactor.fuelItem, 10);
            b.heat = .95f;
            b.productionEfficiency = 1;
        }
        world.endMapLoad();
        Events.on(GameOverEvent.class, e -> winner = e.winner);
        Time.setDeltaProvider(() -> 1);
        logic.play();
        renderer.minZoomInGame = 0.5f;
        renderer.setScale(1);
        renderer.camerascale = 1;
        System.out.println("SETUP " + state.isPlaying() + " cores=" + home.cores().size + " spawns=" + spawner.getSpawns().size);
    }

    void feed() {
        var item = content.item("dp-crystal-thorium");
        for (var a : transmutators) {
            a.items.clear();
            a.items.set(item, 6);
            a.items.set(Items.lead, 4);
            a.liquids.clear();
        }
        for (var b : exchangers) {
            b.liquids.clear();
            b.liquids.set(Liquids.water, 5);
        }
        for (var turret : defenses) {
            if (turret.acceptItem(turret, Items.lead)) turret.handleItem(turret, Items.lead);
        }
    }

    void shot() {
        var pix = ScreenUtils.getFrameBufferPixmap(0, 0, Core.graphics.getWidth(), Core.graphics.getHeight(), true);
        PixmapIO.writePng(output.child("frame-" + frame + ".png"), pix);
        pix.dispose();
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            if (frame < 0) {
                startMatch();
                frame = 0;
            }
            long now = System.nanoTime();
            if (frame == 0) started = now;
            if (frame == 360) world.build(165, 166).kill();
            if (frame == 380) {
                var type = content.unit("dp-meridian-missile-oblivion").weapons.first().bullet;
                for (int i = 0; i < 4; i++) type.create(null, home, 1470+i*12, 1110, 0);
            }
            renderer.camerascale = renderer.targetscale = 1f;
            Core.camera.position.set(960, 1096);
            elapsed += Time.delta;
            if (frame > 360 && frame <= 360 + N) samples[frame-361] = (now - last) / 1e6;
            last = now;
            feed();
            if (frame < 360) {
                for(int i=0; i<4; i++) {
                    var b = (NuclearReactor.NuclearReactorBuild)world.build(165+6*i,166);
                    b.heat = 0.6f;
                }
            }
            super.update();
            if (winner == null && !state.isPlaying()) throw new AssertionError("match paused");
            if (frame >= 360 && frame < 360+N) {
                P1Gameplay.check(Math.abs(Core.camera.width - 1280f) < 0.01f, "camera zoom");
            }
            if (frame == 365) {
                for (int i = 0; i < 4; i++) P1Gameplay.check(world.build(165 + 6*i, 166) == null, "reactor chain");
            }
            if (frame == 365 || frame == 550 || frame == 1600 || frame == 7300) shot();
            peakEnemies = Math.max(peakEnemies, state.enemies);
            if (frame % 600 == 0 || frame == 30 || frame == 365) {
                activeA = transmutators.count(b -> b.efficiency > 0);
                activeB = exchangers.count(b -> b.efficiency > 0);
                System.out.println("FRAME " + frame + " sim=" + elapsed + " waveTime=" + state.wavetime + " wave=" + state.wave
                    + " playing=" + state.isPlaying() + " enemies=" + state.enemies + " units=" + Groups.unit.size()
                    + " plants=" + activeA + "/" + activeB + " bullets=" + Groups.bullet.size()
                    + " pos=" + Core.camera.position + " width=" + Core.camera.width);
            }
            if (winner != null || frame > 14400) {
                double seconds = (System.nanoTime() - started) / 1e9;
                var csv = new StringBuilder("frame,ms\n");
                for (int i = 0; i < N; i++) csv.append(i + 360).append(',').append(samples[i]).append('\n');
                output.child("samples.csv").writeString(csv.toString(), false);
                System.out.printf(Locale.ROOT, "MATCH seconds=%.3f fps=%.1f wave=%d%n", seconds, (frame+1)/seconds, state.wave);
                shot();
                Arrays.sort(samples);
                var avg = Arrays.stream(samples).average().orElseThrow();
                System.out.printf(Locale.ROOT, "END winner=%s frames=%d sim=%.1f peak=%d mean=%.4f p95=%.4f fps=%.1f%n",
                    winner, frame, elapsed, peakEnemies, avg, samples[10259], 1000/avg);
                System.exit(winner == home && frame >= N+360 && peakEnemies > 0 && activeA == 100 && activeB == 100 ? 0 : 2);
            }
            frame++;
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}

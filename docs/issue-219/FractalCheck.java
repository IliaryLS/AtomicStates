import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.math.Mathf;
import arc.struct.Seq;
import arc.util.Time;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.*;
import mindustry.ctype.ContentType;
import mindustry.entities.bullet.BulletType;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Bullet;
import mindustry.gen.Entityc;
import mindustry.gen.Groups;
import mindustry.mod.data.ContentAsset;
import mindustry.mod.data.DataAsset;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import static mindustry.Vars.*;

/** Standalone DP flight recorder. The test removes one projectile directly, without a point-defense weapon. */
public class FractalCheck extends Logic {
    private static final int[] FIRST = {1, 7, 29, 43, 51};
    private static final int[] LAST = {7, 29, 43, 51, 81};
    private static final int[] CUT_AT = {-1, 3, 19, 38};
    private static final int[][] COUNTS = {
        {1, 3, 9, 27, 27}, {1, 0, 0, 0, 0}, {1, 3, 6, 18, 18}, {1, 3, 9, 24, 24}
    };

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("FractalCheck <growth-proof.json> <output.tsv>");
        Path input = Path.of(args[0]), output = Path.of(args[1]);
        if (Files.exists(output) && Files.isSameFile(input, output)) throw new IllegalArgumentException("Output equals input");
        String json = Files.readString(input);
        Path settings = Files.createTempDirectory("fractal-check-");
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.absolute(settings.toString()));
                loadLocales = false;
                headless = true;
                loadSettings();
                mindustry.Vars.init();
                check(Version.build == 160 && Version.revision == 8, "Expected v160.8, got " + Version.buildString());
                UI.loadColors();
                mindustry.ui.Fonts.loadContentIconsHeadless();
                content.createBaseContent();
                content.createModContent();
                content.init();
                mods.loadModPatches();
                var test = new FractalCheck();
                logic = test;
                netServer = new NetServer();
                try (var out = new PrintWriter(Files.newBufferedWriter(output))) {
                    test.run(json, out);
                    check(!out.checkError(), "Cannot write " + output);
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    private void run(String json, PrintWriter out) {
        var fixture = new ContentAsset("growth-proof.json", ContentType.block, json);
        state.data.load(Seq.<DataAsset>with(fixture));
        check(!fixture.errored && fixture.warnings.isEmpty(), "Fixture diagnostics " + fixture.warnings);
        var turret = (ItemTurret)content.block("dp-growth-proof");
        check(turret != null, "Missing test block");
        out.println("kind\tcut\ttick\tstage\tid\tx\ty");
        for (String kind : new String[]{"old", "compact", "spiral", "reverse"}) {
            var ammo = turret.ammoTypes.get(switch (kind) {
                case "old" -> Items.copper;
                case "compact" -> Items.lead;
                case "spiral" -> Items.titanium;
                case "reverse" -> Items.silicon;
                default -> throw new AssertionError(kind);
            });
            var stages = new ArrayList<BulletType>();
            for (var b = ammo; b != null; b = b.intervalBullet) {
                check(stages.size() < FIRST.length, kind + " extra stage");
                stages.add(b);
            }
            check(stages.size() == FIRST.length, kind + " missing stage");
            for (int cut = 0; cut < CUT_AT.length; cut++) simulate(kind, cut, stages, out);
        }
    }

    private void simulate(String kind, int cut, ArrayList<BulletType> stages, PrintWriter out) {
        Time.clear();
        Groups.clear();
        Mathf.rand.setSeed(42L);
        state.teams = new Teams();
        world.beginMapLoad();
        world.resize(160, 160).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        state.rules.canGameOver = false;
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1f;
        float center = 80f * tilesize;
        stages.get(0).create((Entityc)null, Team.crux, center, center, 0f);
        String scenario = kind + " cut=" + cut;
        for (int tick = 1; tick <= 110; tick++) {
            Time.update();
            state.teams.updateTeamStats();
            updateEntities();
            state.teams.updateTeamStats();
            var counts = new int[stages.size()];
            Bullet victim = null;
            for (Bullet b : Groups.bullet) {
                int stage = stages.indexOf(b.type);
                check(stage >= 0, scenario + " unexpected projectile");
                counts[stage]++;
                out.printf(Locale.ROOT, "%s\t%d\t%d\t%d\t%d\t%.4f\t%.4f%n", kind, cut, tick, stage, b.id,
                    (b.x - center) / tilesize, (b.y - center) / tilesize);
                if (tick == CUT_AT[cut] && stage == cut - 1 && victim == null) victim = b;
            }
            // A parent and its children coexist on the split tick. Removal occurs after recording.
            for (int stage = 0; stage < counts.length; stage++) {
                int expected = tick >= FIRST[stage] && tick <= LAST[stage] ? COUNTS[cut][stage] : 0;
                if (stage == cut - 1 && tick > CUT_AT[cut] && expected > 0) expected--;
                if (counts[stage] != expected) throw new AssertionError(scenario + " tick=" + tick +
                    " stage=" + stage + " expected=" + expected + " actual=" + counts[stage]);
            }
            if (tick == CUT_AT[cut]) {
                check(victim != null, scenario + " missing removal target");
                victim.remove();
            }
        }
        check(Groups.bullet.size() == 0, scenario + " projectiles left");
        System.out.println(scenario + " OK " + Arrays.toString(COUNTS[cut]));
    }
}

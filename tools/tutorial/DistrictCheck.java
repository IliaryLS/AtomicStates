import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.core.*;
import mindustry.game.Gamemode;
import mindustry.io.MapIO;
import java.nio.file.Files;
import java.nio.file.Path;
import static mindustry.Vars.*;

/** With --build, construct one lab in memory on the old map. Otherwise
 *  test the embedded lab as delivered. Each invocation gets a fresh cache. */
public class DistrictCheck extends District implements ApplicationListener {
    private final String[] args;
    private final Fi home;

    DistrictCheck(String[] args) throws Exception {
        this.args = args;
        home = new Fi(Files.createTempDirectory(Path.of("dist"), "district-check-").toAbsolutePath().toFile());
    }

    public static void main(String[] args) throws Exception {
        var app = new DistrictCheck(args);
        System.setProperty("mindustry.data.dir", app.home.absolutePath());
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(app, error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    public void init() {
        try {
            Core.settings.setDataDirectory(home);
            headless = true;
            loadLocales = false;
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            mods.loadModPatches();
            logic = new Logic();
            netServer = new NetServer();
            logic.reset();
            var map = MapIO.createMap(new Fi(args[0]), true);
            var rules = map.applyRules(Gamemode.sandbox);
            world.loadMap(map, rules);
            state.rules = rules;
            check(!world.isInvalidMap() && state.data.getMissingAssets().isEmpty(), "invalid tutorial");
            check(!rules.waves && !rules.infiniteResources && !rules.canGameOver, "unexpected rules");
            Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){ return 1f/60f; }};
            Time.setDeltaProvider(() -> 1f);
            Time.delta = 1;
            var task = Class.forName(args[1]).asSubclass(District.class);
            if (task == TutorialLogisticsUpgrade.class) {
                TutorialLogisticsUpgrade.export(Path.of(args[0]), Path.of(args[2]));
                System.exit(0);
                return;
            }
            if (args.length == 3 && args[2].equals("--build")) task.getDeclaredMethod("build").invoke(null);
            logic.play();
            // Isolated lab fixtures start after the two shared milestones. FlightCheck
            // and TutorialStationCheck exercise the progression with the actual map limits.
            if (task != FlightCheck.class && world.build(219,171) instanceof
                mindustry.world.blocks.logic.LogicBlock.LogicBuild signs && signs.code.contains("as-tide-docked")) {
                rules.objectiveFlags.add("as-tide-docked");
                rules.objectiveFlags.add("as-tide-powered");
                ticks(12);
                check(!state.rules.limitMapArea && world.build(294,201).allowUpdate(), "lab still closed");
            }
            task.getDeclaredMethod("verify").invoke(null);
            check(!state.gameOver && !state.rules.canGameOver, "game over");
            System.out.println("PASS " + args[1]);
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

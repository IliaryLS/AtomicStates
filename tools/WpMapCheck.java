import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.entities.abilities.ForceFieldAbility;
import mindustry.entities.abilities.RegenAbility;
import mindustry.entities.abilities.RepairFieldAbility;
import mindustry.entities.abilities.UnitSpawnAbility;
import mindustry.entities.abilities.ShieldRegenFieldAbility;
import mindustry.entities.abilities.StatusFieldAbility;
import mindustry.entities.abilities.SuppressionFieldAbility;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.io.*;
import mindustry.logic.LAssembler;
import mindustry.logic.LExecutor;
import mindustry.logic.MessageType;
import mindustry.type.weapons.RepairBeamWeapon;
import mindustry.world.Edges;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.storage.StorageBlock;
import mindustry.world.blocks.storage.StorageBlock.StorageBuild;
import mindustry.world.blocks.units.Reconstructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import static mindustry.Vars.*;

/**
 * JDK 17, Mindustry headless v160.8. Run once per map, from the repository root.
 * java -Dfile.encoding=UTF-8 -cp server-release.jar tools/WpMapCheck.java MAP [--quick|--full|--corners|--blocked|--sealed|--mcv|--mcv-mobile|--mcv-stock|--mcv-deploy|--scathe|--miners|--entangle]
 * --corners checks the current Radiation Sickness layout. Keep old maps usable in other modes.
 * No mode = inventory only. --mcv tests the embedded MCV on a copy in memory.
 * --scathe checks the embedded interceptor independently of other map scripts.
 * --miners [scripts] compares the two miner-related programs on P, C or A
 * and runs the actual map without replacing any code or adding test devices.
 * --entangle [scripts] checks both per-team programs and their links on P, C
 * or A. Only these processors run. Both storage types are also tested on
 * a temporary Core Shard after the run. All edits are in memory.
 * Other simulation modes are for the 360x360 Radiation Sickness map.
 * The optional third argument is a directory of source scripts for a strict comparison.
 */
public class WpMapCheck implements ApplicationListener {
    private static final String IMPACT = "as-radiation-impact-v1";
    private static final String FLAG = "as-radiation-outbreak-v1";
    private static final Set<String> SUITE = Set.of("mcv-core", "mcv-display", "scathe-antimissile",
        "doralia-ecology", "doralia-mining",
        "radiation-sickness", "entangle-logistics-1", "entangle-logistics-2",
        "entangle-logistics-3", "entangle-logistics-5",
        "entangle-operator-1", "entangle-operator-2", "entangle-operator-3", "entangle-operator-5");
    private static final Set<String> ENTANGLE = Set.of("entangle-logistics", "entangle-operator");
    private static final List<String> PEREGRINE_MISSILES = List.of("dp-peregrine-missile-requiem", "dp-peregrine-missile-photolysis", "dp-peregrine-missile-fractal");
    private static final Map<String, String> MINER_PROGRESS = Map.of(
        "doralia-ecology", "as.base", "doralia-mining", "last.sample");
    private static final int[] PLAYERS = {1, 2, 3, 5};
    private static final Pattern DP = Pattern.compile("@(?:status-)?dp-[a-zA-Z0-9-]+");
    private final Map<String, LogicBuild> processors = new TreeMap<>();
    private static String[] argv;

    public static void main(String[] args) {
        if (args.length < 1 || args.length > 3) throw new IllegalArgumentException("MAP [mode [sourceDir]]");
        argv = args;
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new WpMapCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    public void init() {
        try {
            Core.settings.setDataDirectory(Core.files.local("dist/wp-check-" + System.nanoTime()));
            loadLocales = false;
            headless = true;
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
            var map = MapIO.createMap(new Fi(Path.of(argv[0]).toAbsolutePath().toFile()), true);
            var rules = map.rules();
            world.loadMap(map, rules);
            state.rules = rules;
            System.out.printf("map=%s size=%dx%d pvp=%s canGameOver=%s%n",
                argv[0], world.width(), world.height(), rules.pvp, rules.canGameOver);
            if (argv.length > 1 && argv[1].equals("--scathe")) {
                checkScathe();
            } else if (argv.length > 1 && argv[1].equals("--mcv-deploy")) {
                require(argv.length == 2, "--mcv-deploy runs the embedded script, omit sourceDir");
                checkNearDeployment();
            } else if (argv.length > 1 && argv[1].equals("--mcv-stock")) {
                require(argv.length == 2, "--mcv-stock runs the embedded script, omit sourceDir");
                checkSharedStock();
            } else if (argv.length > 1 && Set.of("--mcv", "--mcv-mobile").contains(argv[1])) {
                require(argv.length == 2, "--mcv runs the embedded script, omit sourceDir");
                if ("原子物态打机械推进".equals(map.plainName())) {
                    // Check the shipped setting before any in-memory override can mask a regression.
                    require(world.build(25, 8) instanceof LogicBuild mcv && mcv.enabled
                        && "mcv-core".equals(identify(mcv.code))
                        && mcv.code.lines().map(String::strip).filter(s -> s.startsWith("set keep.last "))
                            .toList().equals(List.of("set keep.last 0")),
                        "Mechanical Advance requires keep.last 0 at (25,8)");
                    require(world.build(27, 10) instanceof LogicBuild hud && hud.enabled && hud.links.isEmpty()
                        && "mcv-display".equals(identify(hud.code)) && hud.code.contains("set keep.last 0"),
                        "Mechanical Advance requires an unlinked display with keep.last 0 at (27,10)");
                    require(world.tile(27, 8).block() == Blocks.air && world.tile(29, 8).block() == Blocks.air,
                        "Mechanical Advance requires clear cache and exterior tiles");
                    for (int y = 8; y <= 10; y++) require(world.tile(28, y).block() == Blocks.daciteWall,
                        "Mechanical Advance east wall missing at (28," + y + ")");
                    require(world.tile(27, 11).block() == Blocks.daciteWall, "Mechanical Advance north wall missing");
                    System.out.println("PASS Mechanical Advance embedded keep.last 0, display inside perimeter");
                } else if (argv[1].equals("--mcv-mobile")) {
                    for (var b : Groups.build) if (b instanceof LogicBuild l &&
                        ("mcv-core".equals(identify(l.code)) || "mcv-display".equals(identify(l.code)))) {
                        require(l.code.contains("set keep.last 1"), "missing last-core setting");
                        l.updateCode(l.code.replace("set keep.last 1", "set keep.last 0"), false, null);
                    }
                }
                checkLastCore();
            } else if (argv.length > 1 && argv[1].equals("--entangle")) {
                int[] owners = switch (map.plainName()) {
                    case "辐射病 - 原子物态4队（测试）PvP" -> PLAYERS;
                    case "AS-原子物态 DP测试——蓝图实验室1.58" -> new int[]{1,4,5,6,7,8,9,10,11,12,13,14};
                    case "原子物态打机械推进", "失环  Lost Ring", "失环  Lost Ring 试排",
                         "失环  Lost Ring 厂间共享试排", "失环  Lost Ring 带式试排" -> new int[]{1};
                    default -> throw new IllegalArgumentException("unknown entanglement layout " + map.plainName());
                };
                inventory(owners);
                advanceEntangle(owners);
                checkMergedPorts();
            } else {
                inventory(null);
                if (argv.length > 1 && argv[1].equals("--corners")) {
                    checkCorners();
                } else if (argv.length > 1 && argv[1].equals("--miners")) {
                    logic.play();
                    Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){ return 1f/60f; }};
                    advanceMiners();
                } else if (argv.length > 1) exercise(argv[1]);
            }
            System.exit(0);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String identify(String code) {
        if (code.contains("@dp-aleph") && code.contains("set base 2470000")) return "mcv-display";
        if (code.contains("@dp-aleph") && code.contains("cell1")) return "mcv-core";
        if (code.contains("@dp-entangle-anchor") && code.contains("@dp-entangle-vault")) return "entangle-logistics";
        if (code.contains("@dp-operator-synthesizer") && code.contains("op rand salt ")) return "entangle-operator";
        if (code.contains("@titanium") && (code.contains("@scathe-missile") ||
                PEREGRINE_MISSILES.stream().anyMatch(id -> code.contains("@" + id)))) return "scathe-antimissile";
        // Mining also references doralia.team and the activated crystal.
        if (code.contains("@status-dp-lilium-dwell") && code.contains("@dp-ore-doralia-trace")) return "doralia-mining";
        if (code.contains("@dp-bulbil") && code.contains("@dp-entangle-operator")) return "plantago-logistics";
        if (code.contains("set doralia.team ") && code.contains("@dp-activated-doralia")) return "doralia-ecology";
        if (code.contains("outbreakSec") && code.contains("@dp-activated-doralia")) return "radiation-sickness";
        return null;
    }

    private static String normalize(String code) {
        return LAssembler.write(LAssembler.read(code, true)).strip();
    }

    private static String hash(String code) throws Exception {
        var bytes = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(bytes).substring(0, 16);
    }

    private void inventory(int[] entangleOwners) throws Exception {
        int total = 0;
        boolean minersOnly = argv.length > 1 && argv[1].equals("--miners");
        var missing = new TreeSet<String>();
        var teamPrograms = new HashMap<String, String>();
        var src = Path.of(argv.length > 2 ? argv[2] : "scripts");
        for (var b : Groups.build) {
            if (!(b instanceof LogicBuild l) || !b.block.privileged) continue;
            total++;
            String name = identify(l.code);
            if (entangleOwners != null && "mcv-core".equals(name)) {
                // The MCV script reserves this tile even when no building occupies it.
                var pad = world.tile(l.tileX()+2, l.tileY());
                require(pad != null && pad.block() == Blocks.air, "MCV staging tile obstructed at " + pad);
            }
            if (entangleOwners != null && (name == null || !ENTANGLE.contains(name))) continue;
            if ("plantago-logistics".equals(name)) {
                require(argv.length == 1, "obsolete drone processor at " + b.tileX() + "," + b.tileY());
                System.out.println("Obsolete drone processor at " + b.tileX() + "," + b.tileY());
                continue;
            }
            if (name == null || (minersOnly && !MINER_PROGRESS.containsKey(name))) continue;
            var source = Files.readString(src.resolve(name + "-wp.mlog"));
            var raw = normalize(l.code);
            if (name.equals("mcv-core") && raw.contains("set manage.gameover 1"))
                System.out.println("  MCV manages last-core protection");
            var ref = normalize(source);
            // The interceptor deliberately tests these symbols for null on legacy maps.
            boolean legacyInterceptor = name.equals("scathe-antimissile") && content.block("dp-peregrine") == null
                && PEREGRINE_MISSILES.stream().allMatch(id -> content.unit(id) == null)
                && raw.contains("set launcher @scathe") && raw.contains("strictEqual @dp-peregrine null");
            var tokens = DP.matcher(raw.replaceAll("\"[^\"]*\"", ""));
            while (tokens.find()) {
                if (legacyInterceptor && (tokens.group().equals("@dp-peregrine") ||
                        PEREGRINE_MISSILES.contains(tokens.group().substring(1)))) continue;
                var value = logicVars.get(tokens.group(), true);
                if (value == null || value.obj() == null) missing.add(tokens.group());
            }
            System.out.printf("%s (%d,%d) team=%d enabled=%s instructions=%d code=%s source=%s %s%n",
                name, b.tileX(), b.tileY(), b.team.id, b.enabled, l.executor.instructions.length,
                hash(raw), hash(ref), raw.equals(ref) ? "MATCH" : "DIFF");
            for (var link : l.links) {
                var t = world.tile(link.x, link.y);
                System.out.printf("  %s=(%d,%d) %s%n", link.name, link.x, link.y, t == null ? "OUTSIDE" : t.block());
            }
            if (name.equals("entangle-operator"))
                raw.lines().filter(s -> s.startsWith("set logScale ") || s.startsWith("set blockReward ")
                    || s.startsWith("sensor synEff ")).distinct().forEach(s -> System.out.println("  " + s));
            if (entangleOwners != null || minersOnly || argv.length > 2)
                require(raw.equals(ref), "script mismatch " + name);
            if (ENTANGLE.contains(name)) {
                var first = teamPrograms.putIfAbsent(name, raw);
                if (argv.length > 1) require(first == null || first.equals(raw), "per-team programs differ for " + name);
                name += "-" + b.team.id;
            }
            if (processors.put(name, l) != null && argv.length > 1)
                throw new IllegalStateException("duplicate processor " + name);
        }
        var absent = new TreeSet<>(minersOnly ? MINER_PROGRESS.keySet() : SUITE);
        if (entangleOwners != null) {
            absent.clear();
            for (int id : entangleOwners) for (String name : ENTANGLE) absent.add(name + "-" + id);
        }
        absent.removeAll(processors.keySet());
        System.out.printf("privileged=%d missingScripts=%s missingDP=%s%n", total, absent, missing);
        if (argv.length > 1) {
            require(missing.isEmpty(), "unresolved DP references " + missing);
            require(absent.isEmpty(), "missing processors " + absent);
            require(!state.rules.disableWorldProcessors, "map disables world processors");
            if (entangleOwners != null) {
                require(processors.size() == entangleOwners.length * 2, "unexpected entanglement owner");
                return;
            }
            if (!minersOnly) require(total == SUITE.size(), "unexpected processor count " + total);
            for (String suffix : List.of("plantago", "centaurea", "lilium", "nelumbo", "lycoris", "bulbil")) {
                String id = "dp-" + suffix;
                var type = content.unit(id);
                var token = logicVars.get("@" + id, true);
                require(type != null && token != null && token.obj() == type, "unresolved miner " + id);
                require(type.abilities.contains(a -> a instanceof RegenAbility f && f.amount > 0) == !suffix.equals("lycoris"),
                    "unexpected passive repair profile " + id);
            }
            // A mixed map can resolve all units but lose an upgrade to a later CP.
            var factories = List.of(content.block("dp-spcific-reconstructor"), Blocks.additiveReconstructor,
                Blocks.multiplicativeReconstructor, Blocks.exponentialReconstructor, Blocks.tetrativeReconstructor);
            var line = List.of("mono", "dp-plantago", "dp-centaurea", "dp-lilium", "dp-nelumbo", "dp-lycoris");
            var reference = List.of(UnitTypes.mono, UnitTypes.poly, UnitTypes.mega, UnitTypes.quad, UnitTypes.oct);
            int[] armor = {0, 0, 1, 3, 5};
            for (int i = 0; i < factories.size(); i++) {
                var machine = (Reconstructor)factories.get(i);
                var in = content.unit(line.get(i));
                var out = content.unit(line.get(i + 1));
                require(machine.upgrades.count(row -> row[0] == in) == 1 &&
                    machine.upgrades.contains(row -> row[0] == in && row[1] == out), "bad miner upgrade " + in);
                float health = out.name.equals("dp-lycoris") ? 32000 : 2 * reference.get(i).health;
                require(out.health == health && out.armor == armor[i],
                    "wrong health or armor " + out);
                if (i < 3) {
                    boolean centaurea = out == content.unit("dp-centaurea");
                    require(out.mineHardnessScaling == !centaurea && out.mineRange == (centaurea ? 160 : 70),
                        "wrong mining profile " + out);
                }
            }
            require(content.unit("dp-plantago").mineTier == 2, "outdated Plantago");
            var nelumbo = content.unit("dp-nelumbo");
            var lycoris = content.unit("dp-lycoris");
            var bulbil = content.unit("dp-bulbil");
            var overdrive = content.statusEffect("dp-nelumbo-overdrive");
            require(overdrive != null && overdrive.damage == -1.5f && overdrive.speedMultiplier == 1.2f &&
                overdrive.reloadMultiplier == 1.75f && overdrive.buildSpeedMultiplier == 1.75f &&
                nelumbo.abilities.contains(a -> a instanceof StatusFieldAbility f && f.effect == overdrive &&
                    f.range == 112 && f.reload == 90 && f.duration == 105 && overdrive.effectChance == 0.02f) &&
                !nelumbo.abilities.contains(a -> a instanceof RepairFieldAbility) &&
                !lycoris.abilities.contains(a -> a instanceof RepairFieldAbility || a instanceof ShieldRegenFieldAbility) &&
                lycoris.abilities.contains(a -> a instanceof ForceFieldAbility f && f.max == 14000 &&
                    f.radius == 80 && f.regen == 4 && f.cooldown == 480 && f.sides == 8),
                "missing support fields");
            require(lycoris.abilities.count(a -> a instanceof SuppressionFieldAbility f && f.active &&
                f.range == 164 && f.reload == 120 && f.maxDelay == 120 && f.layer == 116) == 1,
                "missing Lycoris repair suppression");
            require(nelumbo.mineTier < 0 && lycoris.mineTier < 0 &&
                !nelumbo.commands.contains(mindustry.ai.UnitCommand.mineCommand) &&
                !lycoris.commands.contains(mindustry.ai.UnitCommand.mineCommand), "mining support unit");
            require(lycoris.abilities.count(a -> a instanceof UnitSpawnAbility f &&
                f.unit == bulbil && f.spawnTime == 1800) == 1, "missing native Bulbil deployment");
            require(bulbil.weapons.contains(w -> w instanceof RepairBeamWeapon beam && beam.targetBuildings &&
                beam.targetUnits && beam.repairSpeed == 3.85f && beam.bullet.healAmount == 1.35f) &&
                bulbil.defaultCommand == mindustry.ai.UnitCommand.repairCommand, "outdated Bulbil");
            // UnitSpawnAbility follows build speed. TimedKillUnit counts unscaled game ticks.
            // The drone definition is shared, so the fastest team sets the limit.
            float fastest = 0;
            for (int id : PLAYERS) fastest = Math.max(fastest, state.rules.unitBuildSpeed(Team.get(id)));
            require(fastest > 0, "no player can build units");
            float expected = (float)Math.floor(3600d / fastest) - 5;
            var drone = bulbil.create(state.rules.defaultTeam);
            require(expected > 0 && drone instanceof mindustry.gen.TimedKillc timer && timer.lifetime() == expected &&
                drone.controller() instanceof mindustry.ai.types.RepairAI,
                "Bulbil at " + fastest + "x needs RepairAI and lifetime " + expected + ", found " + bulbil.lifetime);
            System.out.println("Bulbil lifetime " + bulbil.lifetime + " matches " + fastest + "x build speed");
            System.out.println("PASS embedded Plantago upgrades, support fields, suppression and maintenance drones");
            for (String name : MINER_PROGRESS.keySet()) checkMinerWiring(name);
        }
    }

    // Resolve the live building again after SaveIO.load. An enabled but stalled
    // processor can retain a non-zero program counter from the saved game.
    private LogicBuild checkMinerWiring(String name) {
        var original = processors.get(name);
        var current = world.build(original.tileX(), original.tileY());
        require(current instanceof LogicBuild && current.block == Blocks.worldProcessor &&
            current.team == Team.sharded && current.enabled, "bad miner processor " + name);
        var wp = (LogicBuild)current;
        require(wp.links.isEmpty() && wp.executor.privileged && wp.executor.instructions.length > 0 &&
            wp.executor.instructions.length <= 1000 && !wp.executor.stop, "inactive or linked " + name);
        return wp;
    }

    private Map<String, Double> minerProgress() {
        var progress = new TreeMap<String, Double>();
        for (var entry : MINER_PROGRESS.entrySet()) {
            String name = entry.getKey();
            var wp = checkMinerWiring(name);
            var counter = wp.executor.optionalVar(entry.getValue());
            require(wp.ipt == 1000 && counter != null, "not initialized " + name);
            require(wp.executor.optionalVar("doralia.team").numi() == 4 &&
                wp.executor.optionalVar("max.team").numi() == 6, "wrong team settings " + name);
            progress.put(name, counter.num());
        }
        return progress;
    }

    private void advanceMiners() {
        for (int i = 0; i < 60; i++) tick();
        var before = minerProgress();
        for (int i = 0; i < 120; i++) tick();
        var after = minerProgress();
        for (String name : MINER_PROGRESS.keySet())
            require(after.get(name) > before.get(name), "stalled " + name + " " + before + " -> " + after);
        System.out.println("PASS embedded miner processors advanced " + before + " -> " + after);
    }

    private static void require(boolean ok, String why) {
        if (!ok) throw new IllegalStateException(why);
    }

    private static void tick() {
        Time.delta = 1;
        logic.update();
    }

    // The Blueprint Lab contains many unrelated helper scripts. Only this
    // processor must be unique. Never enable it or inject code from disk.
    private static LogicBuild interceptor() {
        LogicBuild found = null;
        for (var b : Groups.build) {
            if (!(b instanceof LogicBuild l) || b.block != Blocks.worldProcessor
                || !"scathe-antimissile".equals(identify(l.code))) continue;
            require(found == null, "duplicate interceptor");
            found = l;
        }
        require(found != null, "missing interceptor");
        require(found.enabled && found.team == Team.sharded && found.links.isEmpty(), "interceptor wiring");
        require(!found.executor.stop && found.executor.instructions.length > 0, "inactive interceptor");
        return found;
    }

    private static void checkScathe() throws Exception {
        var wp = interceptor();
        var code = normalize(wp.code);
        if (argv.length == 3) {
            var source = Files.readString(Path.of(argv[2], "scathe-antimissile-wp.mlog"));
            require(code.equals(normalize(source)), "interceptor source mismatch");
        }
        System.out.printf("scathe (%d,%d) team=%d instructions=%d code=%s%n",
            wp.tileX(), wp.tileY(), wp.team.id, wp.executor.instructions.length, hash(code));
        logic.play();
        Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){ return 1f/60f; }};
        for (int i = 0; i < 60; i++) tick();
        require(interceptor() == wp && wp.ipt == 100, "interceptor did not start");
        var copy = Core.settings.getDataDirectory().child("scathe.msav");
        SaveIO.write(copy);
        SaveIO.load(copy);
        wp = interceptor();
        require(normalize(wp.code).equals(code), "interceptor changed after reload");

        // Only modify the disposable, reloaded world. Keep the targets still
        // and run the real processor scheduler without other targeting logic.
        for (var unit : Groups.unit.copy()) unit.remove();
        var tile = world.tile(60, 60);
        var launcher = content.block("dp-peregrine");
        tile.setBlock(launcher == null ? Blocks.scathe : launcher, Team.sharded);
        var gun = (TurretBuild)tile.build;
        gun.liquids.add(Liquids.oil, 90);
        var ammo = Items.titanium;
        for (int i = 0; i < 35 && gun.acceptItem(gun, ammo); i++) gun.handleItem(gun, ammo);
        gun.updateConsumption();
        require(gun.hasAmmo() && gun.getAmmoContent() == ammo, "missing interceptor ammo " + ammo);
        var threats = new ArrayList<>(List.of("scathe-missile", "scathe-missile-phase",
                "scathe-missile-surge", "dp-meridian-missile-oblivion"));
        if (launcher != null) threats.addAll(PEREGRINE_MISSILES);
        for (var type : threats) {
            require(content.unit(type) != null, "missing missile " + type);
            var missile = content.unit(type).spawn(Team.crux, gun.x + 30 * tilesize, gun.y);
            awaitShooting(wp, gun, true);
            require(wp.executor.optionalVar("target").obj() == missile, "wrong target " + type);
            missile.remove();
            awaitShooting(wp, gun, false);
            System.out.println("PASS intercept and release " + type);
        }
    }

    private static void awaitShooting(LogicBuild wp, TurretBuild gun, boolean firing) {
        state.teams.updateTeamStats();
        for (int i = 0; i < 60 && gun.logicShooting != firing; i++) {
            Time.delta = 1;
            state.tick++;
            logicVars.update();
            wp.update();
        }
        require(gun.logicShooting == firing, "expected logicShooting=" + firing);
    }

    // Drive Logic.update itself: v160.8 decides whether to check victory BEFORE
    // world processors run. Testing only the rule value after setblock misses it.
    private static void shoot(mindustry.gen.Player player, float x, float y) {
        player.mouseX = x;
        player.mouseY = y;
        player.shooting = true;
        player.unit().aimX = x;
        player.unit().aimY = y;
        player.unit().isShooting = true;
    }

    private static mindustry.logic.LVar stockCell(int index) {
        var cell = (mindustry.world.blocks.logic.MemoryBlock.MemoryBuild)world.tile(1,0).build;
        var key = new mindustry.logic.LVar("key");
        key.setnum(index);
        var value = new mindustry.logic.LVar("value");
        cell.read(key, value);
        return value;
    }

    private static int initial(int id, int slot) { return 9000-id*100-slot; }
    private static int spent(int id, int slot) { return (slot+1)*id; }

    // Detached storage must stay empty on both v160.7 and v160.8.
    // Consumption is different per team and item to detect crossed balances.
    private static void checkBalances(List<String> cargo, boolean consumed) {
        for (int id : PLAYERS) {
            var team = Team.get(id);
            var vault = world.tile(60+40*id+3,120).build;
            require(team.cores().size==1 && vault != null && vault.block==Blocks.vault
                && vault.items!=team.core().items, "expected detached vault for team " + id);
            for (int offset=0;offset<cargo.size();offset++) {
                var item = content.item(cargo.get(offset));
                int reserve = stockCell(25*(id-1)+offset).numi();
                int expected = initial(id,offset)-4000-(consumed ? spent(id,offset) : 0);
                require(team.core().items.get(item)==4000 && vault.items.total()==0 && reserve==expected,
                    "team " + id + " " + item + " core=" + team.core().items.get(item)
                    + " vault=" + vault.items.get(item) + " reserve=" + reserve + " expected=" + expected);
            }
        }
    }

    // Real player input, processor scheduling and SaveIO. All fixture edits
    // affect only the disposable world loaded from the four-team PvP map.
    private static void checkSharedStock() throws Exception {
        require(world.width()==360 && world.height()==360 && state.rules.pvp, "requires Radiation Sickness");
        var pilots = new ArrayList<mindustry.gen.Player>();
        for (int id : PLAYERS) {
            var team = Team.get(id);
            int x = 60+40*id;
            for (var core : team.cores().copy()) core.tile.setBlock(Blocks.air);
            for (int i=x-3;i<=x+15;i++) for (int j=117;j<=123;j++) {
                world.tile(i,j).setBlock(Blocks.air);
                world.tile(i,j).setFloor(Blocks.stone.asFloor());
            }
            world.tile(x,120).setBlock(Blocks.coreShard,team);
            world.tile(x+12,120).setBlock(Blocks.coreShard,team);
            world.tile(x+3,120).setBlock(Blocks.vault,team);
            var player = mindustry.gen.Player.create();
            player.team(team);
            player.unit(mindustry.content.UnitTypes.alpha.spawn(team,x*8,124*8));
            player.add();
            pilots.add(player);
        }
        logic.play();
        Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){ return 1f/60f; }};
        for (int i=0;i<120;i++) tick();
        var cargo = new ArrayList<String>();
        for (int i=0;i<25;i++) cargo.add(((mindustry.type.Item)stockCell(250+i).obj()).name);
        require(new HashSet<>(cargo).size()==25 && cargo.get(0).equals("copper")
            && cargo.get(24).equals("dp-entangle-operator"), "invalid shared stock registry");
        for (int id : PLAYERS) {
            var core = Team.get(id).core();
            require(core.sense(mindustry.logic.LAccess.itemCapacity)==9000, "linked vault for team " + id);
            core.items.clear();
            for (int i=0;i<cargo.size();i++) core.items.set(content.item(cargo.get(i)),initial(id,i));
        }
        for (int i=0;i<300;i++) {
            for (var player : pilots) shoot(player,(60+40*player.team().id)*8,120*8);
            tick();
            require(!state.gameOver && state.rules.canGameOver, "unexpected victory rule change");
            if (pilots.stream().allMatch(p -> p.team().cores().size==1)) break;
        }
        for (var player : pilots) {
            player.shooting = player.unit().isShooting = false;
            player.remove();
            var car = Groups.unit.find(u -> u.team==player.team() && u.type==content.unit("dp-aleph") && !u.dead);
            require(car!=null,"missing MCV for team " + player.team());
            car.kill();
        }
        for (int i=0;i<120;i++) tick();
        checkBalances(cargo,false);
        var save = Core.settings.getDataDirectory().child("shared-stock.msav");
        SaveIO.write(save);
        SaveIO.load(save);
        state.set(GameState.State.playing);
        checkBalances(cargo,false);
        for (int id : PLAYERS) {
            var pool = Team.get(id).core().items;
            for (int i=0;i<cargo.size();i++) pool.remove(content.item(cargo.get(i)),spent(id,i));
        }
        for (int i=0;i<180;i++) tick();
        checkBalances(cargo,true);
        for (int id : PLAYERS) world.tile(60+40*id,120).setBlock(Blocks.coreShard,Team.get(id));
        for (int i=0;i<120;i++) tick();
        for (int id : PLAYERS) {
            var pool = Team.get(id).core().items;
            for (int i=0;i<cargo.size();i++) {
                require(pool.get(content.item(cargo.get(i)))==initial(id,i)-spent(id,i)
                    && stockCell((id-1)*25+i).numi()==0, "after rebuilding team " + id + " " + cargo.get(i));
            }
            require(stockCell(209+id).numi()==-1, "expected empty reserve for team " + id);
        }
        System.out.println("PASS four teams x 25 items, vault detach, MCV death, save/reload, partial and complete refill");
    }

    // Exercise the embedded program under normal scheduling. Reapply only
    // player input each tick, never the vehicle's position or raw aim fields.
    private static void checkNearDeployment() {
        require(world.width()==360 && world.height()==360 && state.rules.pvp, "requires Radiation Sickness");
        logic.play();
        Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){ return 1f/60f; }};
        for (int i=0; i<120; i++) tick();
        for (String id : List.of("dp-aleph", "dp-bet", "dp-gimel")) {
            var type = content.unit(id);
            require(type.aimDst == 0f, id + " minimum aim distance " + type.aimDst);
        }
        deployAt(80, 120, 0.125f, null);
        deployAt(100, 120, 0.875f, null);
        deployAt(120, 120, 2f, Team.sharded);
        deployAt(140, 120, 2f, Team.crux);
    }

    private static void deployAt(int x, int y, float offset, Team beltTeam) {
        var team = Team.sharded;
        for (int i=x-4; i<=x+4; i++) for (int j=y-4; j<=y+4; j++) {
            world.tile(i,j).setBlock(Blocks.air);
            world.tile(i,j).setFloor(Blocks.stone.asFloor());
        }
        var target = world.tile(x+Math.round(offset), y);
        if (beltTeam != null) target.setBlock(Blocks.conveyor, beltTeam);
        boolean hostile = beltTeam != null && beltTeam != team;
        // Keep the enemy belt alive longer than one hold. It must first take
        // ordinary crush damage, then leave an empty tile for a fresh hold.
        if (hostile) target.build.health = 1200f;
        int clearedAt = 0;
        var car = content.unit("dp-aleph").spawn(team, x*tilesize, y*tilesize);
        var driver = mindustry.gen.Player.create();
        driver.team(team);
        driver.unit(car);
        driver.set(car);
        driver.add();
        int elapsed = 0;
        while (elapsed < 300) {
            require(driver.unit()==car && !car.dead, "lost carrier before deployment");
            driver.mouseX = (x+offset)*tilesize;
            driver.mouseY = y*tilesize;
            driver.shooting = true;
            // Exercise the same minimum-distance handling as player input.
            car.aim(driver.mouseX, driver.mouseY);
            require(car.aimX==driver.mouseX && car.aimY==driver.mouseY, "aim moved off cursor");
            car.controlWeapons(true);
            tick();
            elapsed++;
            require(!state.gameOver && state.rules.canGameOver, "unexpected victory rule change");
            if (target.block() == Blocks.coreShard) break;
            require(car.within(x*tilesize, y*tilesize, 0.001f),
                "MCV drift after " + elapsed + " ticks to " + car.x/tilesize + "," + car.y/tilesize);
            if (beltTeam == team) require(target.block()==Blocks.conveyor, "friendly belt removed early");
            if (hostile && clearedAt == 0 && target.block()==Blocks.air) clearedAt = elapsed;
        }
        if (hostile) require(clearedAt > 60 && elapsed - clearedAt >= 60,
            "enemy belt bypassed or counted toward hold, cleared=" + clearedAt + " deployed=" + elapsed);
        require(elapsed>=60 && target.block()==Blocks.coreShard && target.build.tile==target
            && target.team()==team && !car.isValid(), "failed deploy at offset " + offset + " after " + elapsed + " ticks");
        driver.remove();
        System.out.printf("PASS stationary hold at %.3f tiles, conveyor=%s, cleared=%d, deployed in %d ticks%n",
            offset, beltTeam, clearedAt, elapsed);
    }

    private static void checkLastCore() {
        require(state.rules.canGameOver, "fixture must start with normal victory rules");
        var team = state.rules.defaultTeam;
        // Keep exactly two sides in PvP, so a single unguarded tick is fatal.
        if (state.rules.pvp) {
            Team.get(3).data().destroyToDerelict();
            Team.get(5).data().destroyToDerelict();
        }
        require(team.core() != null, "missing player core");
        var cores = team.cores().copy();
        for (int i=1; i<cores.size; i++) cores.get(i).tile.setBlock(Blocks.air);
        require(team.cores().size == 1, "expected one core after setup");
        // Blueprint Lab starts with an Erekir core. Use a supported Serpulo
        // core for the in-memory test only, without editing the map file.
        if (team.core().block == Blocks.coreAcropolis) {
            var tile = team.core().tile;
            tile.setBlock(Blocks.air);
            tile.setBlock(Blocks.coreShard, team);
        }
        var core = team.core();
        float x = core.x, y = core.y;
        logic.play();
        Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){ return 1f/60f; }};
        var player = mindustry.gen.Player.create();
        player.team(team);
        player.unit(mindustry.content.UnitTypes.alpha.spawn(team, x, y));
        player.add();
        for (int i=0; i<120; i++) tick();
        require(!state.gameOver && state.rules.canGameOver, "invalid start");
        if (Groups.build.contains(b -> b instanceof LogicBuild l && "mcv-core".equals(identify(l.code))
            && l.code.contains("set keep.last 1"))) {
            for (int i=0; i<240; i++) {
                shoot(player,x,y);
                tick();
                require(team.core()==core && state.rules.canGameOver && !state.gameOver, "sole core lost");
            }
            var extra = world.tile(core.tileX()+12, core.tileY());
            extra.setBlock(Blocks.coreShard,team);
            for (int i=0; i<300 && team.cores().size==2; i++) {
                shoot(player,x,y);
                tick();
                require(state.rules.canGameOver && !state.gameOver, "victory rule changed");
            }
            require(team.cores().size==1 && team.core().tile==extra, "spare core not packed");
            for (int i=0; i<240; i++) {
                shoot(player,extra.build.x,extra.build.y);
                tick();
                require(team.cores().size==1 && state.rules.canGameOver && !state.gameOver, "remaining core lost");
            }
            System.out.println("PASS embedded last-core lock, spare pack and remaining core lock");
            return;
        }
        for (int cycle=0; cycle<2; cycle++) {
            int armed = -1, packed = -1;
            for (int i=0; i<300; i++) {
                shoot(player, x, y);
                boolean enabled = state.rules.canGameOver;
                tick();
                if (!state.rules.canGameOver && armed < 0) armed = i;
                if (team.core() != null) continue;
                packed = i;
                System.out.printf("cycle=%d armed=%d removed=%d ruleAtStart=%s ruleAtEnd=%s gameOver=%s%n",
                    cycle, armed, packed, enabled, state.rules.canGameOver, state.gameOver);
                require(!enabled && !state.gameOver && !state.rules.canGameOver, "unprotected final core");
                break;
            }
            require(armed >= 0 && packed > armed, "no advance guard or failed to pack");
            player.shooting = player.unit().isShooting = false;
            for (int i=0; i<120; i++) {
                tick();
                require(!state.rules.canGameOver && !state.gameOver, "premature guard release");
            }
            var car = Groups.unit.find(u -> u.team == team && !u.dead &&
                (u.type == content.unit("dp-aleph") || u.type == content.unit("dp-bet") || u.type == content.unit("dp-gimel")));
            require(car != null, "no MCV");
            if (cycle == 0) {
                player.unit(car);
                for (int i=0; i<300 && team.core()==null; i++) {
                    shoot(player, x, y);
                    tick();
                    require(!state.gameOver, "game ended during redeployment");
                }
                require(team.core()!=null, "no redeployment");
                player.shooting = false;
                player.unit(mindustry.content.UnitTypes.alpha.spawn(team, x, y));
                for (int i=0; i<120; i++) tick();
                require(!state.gameOver && state.rules.canGameOver, "no recovery after deployment");
                System.out.println("PASS last core redeployed and victory rule restored");
            } else {
                car.kill();
                for (int i=0; i<300 && !state.gameOver; i++) tick();
                require(state.rules.canGameOver && state.gameOver, "last MCV lost but game did not end");
                System.out.println("PASS final MCV lost and normal game over triggered");
            }
        }
    }

    private static Set<Integer> crystals() {
        var result = new TreeSet<Integer>();
        var crystal = content.block("dp-activated-doralia");
        for (var tile : world.tiles) if (tile.block() == crystal && tile.team().id == 4)
            result.add(tile.x * 360 + tile.y);
        return result;
    }

    // Headless does not render or play audio. Observe the actual instructions
    // and their timing, then delegate to the engine unchanged.
    private static final class ImpactProbe {
        int sounds, alerts;
        double impactTick;
        boolean sawSight, sawFall, sawPulse;
        float firstY, firstSize;
        final BitSet slag = new BitSet();
        final BitSet center = new BitSet();

        ImpactProbe() {
            for (var tile : world.tiles) if (tile.floor() == Blocks.slag) {
                slag.set(tile.pos());
                if (tile.x >= 170 && tile.x < 190 && tile.y >= 170 && tile.y < 190)
                    center.set(tile.pos());
            }
            require(center.cardinality() == 288 && slag.cardinality()>288, "unexpected central slag footprint");
        }

        void observe(LogicBuild event) {
            var code = event.executor.instructions;
            for (int i = 0; i < code.length; i++) {
                var op = code[i];
                if (op instanceof LExecutor.PlaySoundI sound) {
                    require(!sound.positional && sound.id.name.equals("@sfx-explosionAfflict"),
                        "incorrect impact sound " + sound.id.name);
                    code[i] = exec -> {
                        sounds++;
                        impactTick = state.tick;
                        require(sound.volume.num()>0 && sound.pan.num()==0, "muted or panned impact");
                        op.run(exec);
                    };
                } else if (op instanceof LExecutor.FlushMessageI msg && msg.type == MessageType.announce) {
                    code[i] = exec -> {
                        if (exec.textBuffer.indexOf("PvP 保护结束") >= 0) {
                            require(sounds==1 && state.tick==impactTick, "announcement not on impact");
                            alerts++;
                        }
                        op.run(exec);
                    };
                } else if (op instanceof LExecutor.EffectI fx) {
                    require(fx.type != null, "unknown logic effect");
                }
            }
        }

        void sample() {
            if (state.tick == 35520) {
                sawSight = state.markers.has(8200) && state.markers.has(8201) && !state.markers.has(8204);
            } else if (state.tick == 35700 || state.tick == 35970) {
                var rock = (mindustry.game.MapObjectives.TextureMarker)state.markers.get(8204);
                require(rock!=null && "dp-sundial-meteor".equals(rock.texture.value), "missing meteor texture");
                require(rock.width>0 && rock.width==rock.height && rock.pos.x==179.5f*8, "bad meteor size or path");
                if (state.tick == 35700) {
                    firstY = rock.pos.y;
                    firstSize = rock.width;
                } else {
                    sawFall = firstY>rock.pos.y && rock.pos.y>179.5f*8 && firstSize<rock.width;
                    require(sounds==0 && !state.rules.objectiveFlags.contains(IMPACT), "early impact");
                    for (int pos=center.nextSetBit(0); pos>=0; pos=center.nextSetBit(pos+1))
                        require(world.tile(pos).floor()==Blocks.slag, "terrain changed before impact");
                }
            } else if (state.tick == 36010) {
                sawPulse = !state.markers.has(8204) && state.markers.has(8200) &&
                    world.tile(179,179).floor()==Blocks.charr && world.tile(170,179).floor()==Blocks.slag;
            }
        }

        void verify() {
            require(sawSight && sawFall && sawPulse, "missing sight, descent or shock front");
            require(sounds==1 && alerts==1 && impactTick>=36000 && impactTick<=36001,
                "incorrect impact tick/count " + impactTick + "/" + sounds + "/" + alerts);
            require(state.rules.objectiveFlags.contains(IMPACT), "missing impact flag");
            for (int id=8200; id<=8204; id++) require(!state.markers.has(id), "stale marker " + id);
            for (int pos=slag.nextSetBit(0); pos>=0; pos=slag.nextSetBit(pos+1))
                require(world.tile(pos).floor()==(center.get(pos) ? Blocks.charr : Blocks.slag), "bad floor at " + pos);
            System.out.printf("PASS meteor tick=%.0f, one global sound + PvP alert, %d char, %d slag retained%n",
                impactTick, center.cardinality(), slag.cardinality()-center.cardinality());
        }
    }

    private void checkCorners() {
        require(world.width() == 360 && world.height() == 360 && state.rules.pvp, "not Radiation Sickness");
        var mining = processors.get("doralia-mining");
        require(mining == world.build(2,2) && mining.team.id == 1 && mining.links.isEmpty(), "mining processor");
        require(world.tile(2,0).block() == Blocks.air, "MCV staging tile obstructed");
        var hud = processors.get("mcv-display");
        require(hud == world.build(5,0) && hud.team.id == 1 && hud.enabled && hud.links.isEmpty(),
            "MCV display needs one unlinked processor in the wall");
        int cells = 0;
        for (var tile : world.tiles) if (tile.block() == Blocks.worldCell) cells++;
        require(cells == 9, "unexpected world cell count " + cells);
        checkVacated(4, 4);
        for (int id : PLAYERS) {
            int dx = id == 2 || id == 3 ? -1 : 1;
            int dy = id == 2 || id == 5 ? -1 : 1;
            int x = dx < 0 ? world.width() - 1 : 0;
            int y = dy < 0 ? world.height() - 1 : 0;
            var op = processors.get("entangle-operator-" + id);
            var logistics = processors.get("entangle-logistics-" + id);
            var cell = world.build(x + 4*dx, y);
            require(op == world.build(x + 3*dx, y) && op.links.isEmpty(), "operator location for " + id);
            require(cell != null && cell.block == Blocks.worldCell && cell.team.id == id &&
                logistics.links.contains(l -> l.name.equals("cell2") && l.x == cell.tileX() && l.y == cell.tileY()),
                "cell2 location or link for " + id);
            checkVacated(x + 5*dx, y + 4*dy);
            checkVacated(x + 6*dx, y + 4*dy);
        }
        System.out.println("PASS all nine sites free, four mirrored operators and private cell2 links in the walls");
    }

    private static void checkVacated(int x, int y) {
        // Processor ownership is independent of the core that controls this corner.
        require(world.tile(x,y).block() == Blocks.air &&
            Arrays.stream(PLAYERS).anyMatch(id -> mindustry.world.Build.validPlace(Blocks.copperWall, Team.get(id), x, y, 0)),
            "old site unavailable at " + x + "," + y);
    }

    private void exercise(String mode) {
        require(Set.of("--full", "--quick", "--blocked", "--sealed").contains(mode), "unknown mode");
        require(world.width() == 360 && world.height() == 360 && state.rules.pvp, "not Radiation Sickness");
        require(processors.keySet().equals(SUITE), "missing processors");
        require(state.rules.canGameOver && !state.rules.objectiveFlags.contains(FLAG), "unexpected launch rules");
        require(Team.get(4).cores().isEmpty(), "ecology team in use");
        var mcv = processors.get("mcv-core");
        var cell = world.tile(mcv.tileX()+1, mcv.tileY());
        require(cell.block() == Blocks.worldCell && cell.team() == mcv.team && mcv.links.size == 1
            && mcv.links.first().name.equals("cell1") && mcv.links.first().x == cell.x && mcv.links.first().y == cell.y
            && world.tile(mcv.tileX()+2, mcv.tileY()).block() == Blocks.air, "bad cell1 or staging tile");
        for (var entry : processors.entrySet()) {
            var wp = entry.getValue();
            require(wp.enabled && (entry.getKey().startsWith("entangle-") || wp.team.id == 1),
                "disabled or wrong owner " + wp);
        }
        var event = processors.get("radiation-sickness");
        var blocked = mode.equals("--blocked");
        var sealed = mode.equals("--sealed");
        logic.play();
        Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){ return 1f/60f; }};
        advanceMiners();
        for (var entry : processors.entrySet()) {
            var wp = entry.getValue();
            System.out.printf("running %s counter=%d ipt=%d%n", entry.getKey(), wp.executor.counter.numi(), wp.ipt);
            require(wp.enabled && wp.executor.counter.numi()>0 && !wp.executor.stop, "inactive " + entry.getKey());
        }
        require(mcv.executor.optionalVar("ready.cell").obj() == cell.build, "MCV cell not initialized");
        require(mcv.executor.optionalVar("keep.last").numi() == 1 &&
                mcv.executor.optionalVar("manage.gameover").numi() == 0, "expected last-core lock without rule changes");
        checkLogisticsCells();
        require(content.block("dp-entangle-anchor").itemCapacity == 60, "sender capacity mismatch");
        require(processors.get("doralia-ecology").executor.optionalVar("as.base").numi() > 0, "no ecology scan");
        if (blocked) world.tile(179,162).setBlock(Blocks.copperWall, Team.sharded);
        if (sealed) {
            for (int x=176; x<=183; x++) for (int y=159; y<=166; y++)
                world.tile(x,y).setBlock(Blocks.copperWall, Team.sharded);
        }
        var impact = new ImpactProbe();
        impact.observe(event);
        if (!mode.equals("--full")) state.tick = 35160;
        for (int i=0; i<36200 && !state.rules.objectiveFlags.contains(FLAG); i++) {
            tick();
            impact.sample();
            // Model a server flag arriving one tick before local playback.
            if (blocked && state.tick == 35999) state.rules.objectiveFlags.add(IMPACT);
            if (sealed && state.tick == 36010) {
                // Restart partway through cooling. Repeat only unfinished terrain work.
                event.updateCode(event.code, false, null);
                event.executor.counter.numval = 0;
                impact.observe(event);
            }
        }
        impact.verify();
        require(state.tick >= 36000 && state.tick < 36150 && state.rules.objectiveFlags.contains(FLAG),
            "outbreak timing " + state.tick);
        System.out.println("event counter=" + event.executor.counter.numi() + " candidate=" + event.executor.optionalVar("candidate").numi());
        var sites = crystals();
        require(sites.size() == (sealed ? 0 : 16), "unexpected crystal sites " + sites);
        for (int pos : sites) require(sites.contains((359-pos%360)*360 + pos/360), "asymmetric cluster");
        if (sealed) {
            require(event.executor.optionalVar("candidate").numi() == 49, "search not exhausted");
            for (int x=176; x<=183; x++) for (int y=159; y<=166; y++)
                require(world.tile(x,y).block() == Blocks.copperWall, "overwritten wall in sealed zone");
        } else if (blocked) require(world.tile(179,162).block() == Blocks.copperWall, "wall overwritten");
        else require(sites.contains(179*360+162), "unexpected outbreak site");
        System.out.printf("PASS %s outbreak tick=%.0f nodes=%d blocked=%s%n", mode, state.tick, sites.size(), blocked);
        for (int i=0; i<10; i++) tick();
        require(event.executor.stop && !state.gameOver, "event failed to finish");
        for (var wp : processors.values()) if (wp != event) require(wp.enabled && !wp.executor.stop, "stopped " + wp);
        var copy = Core.settings.getDataDirectory().child("after.msav");
        SaveIO.write(copy);
        SaveIO.load(copy);
        require(state.rules.objectiveFlags.contains(FLAG), "event flag not persisted");
        // Recompile only the event in the reloaded copy. No ecology tick during this assertion.
        var reloaded = (LogicBuild)world.tile(2,1).build;
        var before = crystals();
        reloaded.updateCode(reloaded.code, false, null);
        impact.observe(reloaded);
        reloaded.executor.stop = false;
        reloaded.executor.counter.numval = 0;
        for (int i=0; i<500 && !reloaded.executor.stop; i++) reloaded.executor.runOnce();
        require(reloaded.executor.stop && before.equals(crystals()), "duplicated outbreak after reload");
        impact.verify();
        System.out.println("PASS save/load and one-shot event");
        // Resume the saved game before checking live links. A saved instruction
        // counter alone can be nonzero even while the world is still paused.
        var oldFrames = entangleFrames();
        double savedTick = state.tick;
        state.set(GameState.State.playing);
        advanceMiners();
        require(state.tick > savedTick, "world did not resume after reload");
        checkEntangleProgress(oldFrames);
        for (var wp : processors.values()) {
            var loaded = (LogicBuild)world.tile(wp.tileX(), wp.tileY()).build;
            require(loaded.enabled, "disabled after reload " + loaded);
            if (wp != event) require(!loaded.executor.stop && loaded.executor.counter.numi() > 0,
                "not active after reload " + loaded);
        }
        checkLogisticsCells();
        System.out.printf("PASS all %d enabled after reload, %d continuing%n", SUITE.size(), SUITE.size()-1);
        checkReloadedRefill();
        if (mode.equals("--full")) {
            SaveIO.load(copy);
            state.set(GameState.State.playing);
            for (int i=0; i<180; i++) tick();
            checkConcurrentRefill();
        }
        checkElimination();
    }

    private LogicBuild live(String name) {
        var original = processors.get(name);
        var current = world.build(original.tileX(), original.tileY());
        require(current instanceof LogicBuild && current.block == Blocks.worldProcessor && current.enabled,
            "missing or disabled " + name);
        var wp = (LogicBuild)current;
        require(wp.executor.privileged && !wp.executor.stop && wp.executor.instructions.length > 0 &&
            wp.executor.instructions.length <= 1000, "invalid or stopped " + name);
        return wp;
    }

    private Map<String, Double> entangleFrames() {
        var frames = new TreeMap<String, Double>();
        for (String name : processors.keySet()) if (name.startsWith("entangle-"))
            frames.put(name, live(name).executor.optionalVar("frameCnt").num());
        return frames;
    }

    private void checkEntangleProgress(Map<String, Double> before) {
        entangleFrames().forEach((name, value) -> require(value > before.get(name), "stalled " + name));
    }

    // Mixed maps can contain hundreds of helpers. Do not run or replace any
    // of those while checking the deployed logistics and operator programs.
    private void advanceEntangle(int[] owners) {
        state.teams.updateTeamStats();
        var programs = processors.keySet().stream().map(this::live).toList();
        var before = entangleFrames();
        for (int i=0; i<180; i++) {
            Time.delta = 1f;
            state.tick++;
            logicVars.update();
            for (var wp : programs) {
                wp.updateConsumption();
                wp.updateTile();
            }
            if (i==59) {
                checkEntangleProgress(before);
                before = entangleFrames();
            }
        }
        checkEntangleProgress(before);
        checkEntangleWiring(owners);
        System.out.println("PASS both embedded entanglement programs advanced for " + Arrays.toString(owners));
    }

    private void checkLogisticsCells() {
        var mcv = (LogicBuild)world.tile(0,0).build;
        require(mcv.optionalLink("cell1") == world.tile(1,0).build, "MCV storage changed");
        checkEntangleWiring(PLAYERS);
    }

    private void checkEntangleWiring(int[] owners) {
        for (String name : List.of("dp-entangle-anchor", "dp-entangle-vault"))
            require(content.block(name) instanceof StorageBlock storage && storage.coreMerge,
                "missing coreMerge for " + name);
        var used = new HashMap<mindustry.gen.Building, LogicBuild>();
        var ranges = new HashSet<Integer>();
        for (int id : owners) {
            var wp = live("entangle-logistics-" + id);
            var operator = live("entangle-operator-" + id);
            for (var program : List.of(wp, operator)) {
                require(program.team.id == id && program.executor.optionalVar("ti").numi() == id
                    && program.executor.optionalVar("frameCnt").numi() > 0, "wrong owner or idle " + program);
            }
            require(operator.links.isEmpty() && operator.executor.links.length == 0, "linked operator " + id);
            require(operator.executor.optionalVar("logScale").numi() == 40 &&
                operator.executor.optionalVar("blockReward").numi() == 8, "unexpected operator rates " + id);
            var ex = wp.executor;
            require(wp.links.size == 2 && ex.links.length == 2, "logistics requires two private cells for " + id);
            for (String key : List.of("cell1", "cell2")) {
                var cell = wp.optionalLink(key);
                require(cell != null && cell.block == Blocks.worldCell && cell.team == wp.team
                    && ex.optionalVar(key).obj() == cell && used.put(cell, wp) == null,
                    "invalid or shared " + key + " for " + id);
            }
            for (String name : List.of("aBase", "vBase", "lineBase")) {
                int base = ex.optionalVar(name).numi();
                int limit = name.equals("lineBase") ? 12 : 96;
                for (int i=0; i<limit; i++) require(ranges.add(base+i), "marker collision " + base);
            }
        }
        for (var b : Groups.build) if (b instanceof LogicBuild other) for (var link : other.links) {
            var owner = used.get(world.build(link.x, link.y));
            require(owner == null || owner == other, "second processor linked to private memory " + other);
        }
        System.out.printf("PASS %d logistics/operator pairs, %d private cells, distinct marker ranges%n",
            owners.length, used.size());
    }

    private static void requireMerged(Building port, Building core) {
        require(port instanceof StorageBuild storage && storage.linkedCore == core && port.items == core.items
            && port.enabled && port.team == core.team, "unmerged or disabled port " + port);
    }

    // Do this only after exercising all shipped programs. Use the actual DP
    // blocks without overriding coreMerge, forcing links or moving map devices.
    private static void checkMergedPorts() {
        var team = Arrays.stream(Team.all).filter(t -> t.id > 14 && t.core()==null).findFirst().orElseThrow();
        var anchor = content.block("dp-entangle-anchor");
        var vault = content.block("dp-entangle-vault");
        require(anchor.size==1 && vault.size==2 && anchor.itemCapacity==60 && vault.itemCapacity==200,
            "unexpected port sizes or capacities");
        outer: for (var tile : world.tiles) {
            int x = tile.x, y = tile.y;
            if (x<3 || x+2>=world.width() || y<1 || y+1>=world.height()) continue;
            for (int dx=-3; dx<=2; dx++) for (int dy=-1; dy<=1; dy++)
                if (world.tile(x+dx,y+dy).block()!=Blocks.air) continue outer;
            tile.setBlock(Blocks.coreShard, team);
            var core = team.core();
            int before = core.storageCapacity;
            world.tile(x+2,y).setBlock(anchor, team);
            world.tile(x-3,y).setBlock(vault, team);
            core.onProximityUpdate();
            requireMerged(world.build(x+2,y), core);
            requireMerged(world.build(x-3,y), core);
            require(core.storageCapacity==before+anchor.itemCapacity+vault.itemCapacity,
                "contact ports did not add capacity");
            System.out.println("PASS both native ports share core inventory and add 60 + 200 capacity");
            return;
        }
        throw new IllegalStateException("no empty core port test site");
    }

    // All measured core supply must flow through a real, unfiltered output.
    private static void installSender(Team team) {
        var core = team.core();
        var anchor = content.block("dp-entangle-anchor");
        outer: for (var edge : Edges.getEdges(core.block.size)) {
            var tile = world.tile(core.tileX()+edge.x,core.tileY()+edge.y);
            if (tile==null || tile.block()!=Blocks.air) continue;
            for (int d=0; d<4; d++)
                if (tile.nearby(d)!=null && tile.nearby(d).block()==Blocks.unloader) continue outer;
            tile.setBlock(anchor,team);
            core.onProximityUpdate();
            requireMerged(tile.build,core);
            return;
        }
        throw new IllegalStateException("no free output tile near " + core);
    }

    // Advance one reloaded processor at a time. The other teams must
    // receive neither a debit nor a delivery, even during the sample pass.
    private void checkReloadedRefill() {
        var fuel = content.item("dp-entangle-operator");
        for (int id : PLAYERS) {
            var team = Team.get(id);
            require(team.core() != null, "missing player core " + id);
            installSender(team);
            var source = team.core().items;
            source.clear();
            source.set(Items.copper, 1005+id);
            source.set(fuel, 1035+id);
            for (int i=0; i<5; i++) {
                int x=110+i*5, y=80+id*10;
                world.tile(x,y).setBlock(content.block("dp-entangle-vault"), team);
                world.tile(x,y).build.items.set(fuel, 200);
                world.tile(x,y+2).setBlock(Blocks.unloader, team);
            }
        }
        state.teams.updateTeamStats();
        for (int pass=0; pass<3; pass++) {
            if (pass==2) {
                var saved = Core.settings.getDataDirectory().child("samples.msav");
                SaveIO.write(saved);
                SaveIO.load(saved);
                state.set(GameState.State.playing);
                state.teams.updateTeamStats();
                for (int id : PLAYERS) for (int i=0; i<5; i++) {
                    var v = world.build(110+i*5,80+id*10).items;
                    require(v.get(Items.copper)==1 && v.get(fuel)==199, "lost sample on reload");
                    v.remove(Items.copper,1);
                    v.set(fuel,200);
                }
            }
            var served = new HashSet<Integer>();
            for (int id : PLAYERS) {
                refillPass(id, null);
                served.add(id);
                for (int owner : PLAYERS) {
                    var stock = Team.get(owner).core().items;
                    int count = switch (pass) {
                        case 0 -> served.contains(owner) ? 1 : 0; // Initial sample.
                        case 1 -> 1; // Holding it must not request more.
                        default -> served.contains(owner) ? 200 : 0; // Consumed.
                    };
                    int debit = 5 * (count + (pass==2 ? 1 : 0));
                    require(stock.get(Items.copper)==1005+owner-debit && stock.get(fuel)==1035+owner-debit,
                        "wrong debit on team " + owner + " pass " + pass + " running " + id);
                    for (int i=0; i<5; i++) {
                        var v = world.build(110+i*5,80+owner*10).items;
                        require(v.get(Items.copper)==count && v.get(fuel)==200-count,
                            "wrong receipt on team " + owner + " pass " + pass + " running " + id);
                    }
                }
            }
        }
        System.out.println("PASS 4 x 5 samples held at 1, saved, consumed and refilled to 200 without foreign writes");
    }

    // Infinite supply only during the large-network warmup. Retain per-tick
    // accounting for both sample and bulk transfers before the measured run.
    private void refillPass(int id, mindustry.gen.Building[] stores) {
        var wp = live("entangle-logistics-" + id);
        var frame = wp.executor.optionalVar("frameCnt");
        var core = Team.get(id).core();
        requireMerged(core.proximity.find(b -> b.block==content.block("dp-entangle-anchor")),core);
        var source = core.items;
        var fuel = content.item("dp-entangle-operator");
        int start = frame.numi();
        int previous = 0;
        for (int i=0; i<500 && frame.numi()==start; i++) {
            if (stores!=null) {
                source.set(Items.copper,3000);
                source.set(fuel,3000);
            }
            Time.delta=1;
            state.tick++;
            logicVars.update();
            wp.updateConsumption();
            wp.updateTile();
            if (stores!=null) {
                int total = 0;
                for (var vault : stores) {
                    int stock = vault.items.get(Items.copper);
                    require(stock == 200-vault.items.get(fuel), "preload vault ledger team " + id);
                    total += stock;
                }
                require(total-previous == 3000-source.get(Items.copper)
                    && total-previous == 3000-source.get(fuel), "preload core ledger team " + id);
                previous = total;
            }
        }
        require(frame.numi()==start+1 && wp.executor.optionalVar("spool").obj()==wp.optionalLink("cell1")
            && wp.executor.optionalVar("ledger").obj()==wp.optionalLink("cell2"),
            "reloaded processor did not use its own memory " + id);
    }

    private void checkElimination() {
        var team = Team.get(3);
        team.data().destroyToDerelict();
        require(team.cores().isEmpty(), "elimination fixture still has a core");
        for (int i=0; i<180; i++) tick();
        checkLogisticsCells();
        for (int id : PLAYERS) {
            if (id!=team.id) require(Team.get(id).core()!=null, "lost another player's core " + id);
        }
        System.out.println("PASS eliminated team 3, other player cores and all privileged links retained");
    }

    // Run the actual saved processors together with all other map logic.
    // Only demand and upstream supply are injected at tick boundaries.
    private void checkConcurrentRefill() {
        final int n=96;
        var fuel=content.item("dp-entangle-operator");
        var copper=mindustry.content.Items.copper;
        var others=new ArrayList<mindustry.type.Item>();
        for (var item : content.items()) {
            if (item!=copper && item!=fuel && (logicVars.lookupLogicId(item)>=0 || item.name.startsWith("dp-")))
                others.add(item);
        }
        // Keep test lanes outside the active Doralia outbreak around (180,180).
        int[] rows={42,95,257,309};
        var stores=new mindustry.gen.Building[PLAYERS.length][n];
        var before=new int[PLAYERS.length][n];
        var first=new int[PLAYERS.length][n];
        int low=99;
        for (int t=0; t<PLAYERS.length; t++) {
            var team=Team.get(PLAYERS[t]);
            installSender(team);
            var source=team.core().items;
            source.clear();
            for (var item : others) source.set(item,500);
            for (int j=0; j<n; j++) {
                int x=50+4*(j%48), y=rows[t]+6*(j/48);
                for (int dx=-1; dx<=2; dx++) for (int dy=-1; dy<=3; dy++)
                    require(world.tile(x+dx,y+dy).build==null, "occupied stress site " + x + "," + y);
                world.tile(x,y).setBlock(content.block("dp-entangle-vault"),team);
                stores[t][j]=world.tile(x,y).build;
                var v=stores[t][j].items;
                v.set(fuel,200);
                for (var item : others) v.set(item,200);
                world.tile(x,y+2).setBlock(Blocks.unloader,team);
            }
        }
        state.teams.updateTeamStats();
        // Start the measured 3600 ticks at 99 copper as before, but only
        // after all 96 wildcard requests have genuinely consumed a sample.
        for (int t=0; t<PLAYERS.length; t++) {
            refillPass(PLAYERS[t],stores[t]);
            for (var vault : stores[t]) {
                require(vault.items.get(copper)==1, "wrong initial sample " + vault);
                vault.items.remove(copper,1);
                vault.items.set(fuel,200);
            }
            refillPass(PLAYERS[t],stores[t]);
            for (var vault : stores[t]) {
                require(vault.items.get(copper)==200, "not activated " + vault);
                vault.items.set(copper,99);
            }
        }
        for (int step=1; step<=3600; step++) {
            for (int t=0; t<PLAYERS.length; t++) {
                var source=Team.get(PLAYERS[t]).core().items;
                source.set(copper,3000);
                source.set(fuel,3000);
                for (int j=0; j<n; j++) {
                    var vault=stores[t][j];
                    var owner=Team.get(PLAYERS[t]);
                    require(vault.isValid() && vault.team==owner && world.tile(vault.tileX(),vault.tileY()+2).team()==owner,
                        "test warehouse or gate lost to combat at tick " + step);
                    var v=vault.items;
                    require(v.get(copper)>0, "starvation at " + step + " team " + PLAYERS[t]);
                    v.remove(copper,1);
                    v.set(fuel,200);
                    before[t][j]=v.get(copper);
                    low=Math.min(low,before[t][j]);
                }
            }
            tick();
            for (int t=0; t<PLAYERS.length; t++) {
                var source=Team.get(PLAYERS[t]).core().items;
                int total=0;
                for (int j=0; j<n; j++) {
                    var v=stores[t][j].items;
                    int received=v.get(copper)-before[t][j];
                    require(received==200-v.get(fuel), "vault ledger at " + step + " team " + PLAYERS[t]);
                    if (received>0 && first[t][j]==0) first[t][j]=step;
                    total+=received;
                }
                require(total==3000-source.get(copper) && total==3000-source.get(fuel),
                    "core ledger at " + step + " team " + PLAYERS[t]);
            }
        }
        checkLogisticsCells();
        for (int t=0; t<PLAYERS.length; t++) {
            var stats=Arrays.stream(first[t]).summaryStatistics();
            require(stats.getMin()>0, "unserved vault");
            System.out.println("team " + PLAYERS[t] + " first sweep complete at " + stats.getMax());
        }
        System.out.println("PASS full world, 4 x 96 mixed, 3600 ticks, lowest copper=" + low);
    }
}

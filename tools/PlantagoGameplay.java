import arc.*;
import arc.backend.headless.HeadlessApplication;
import java.util.ArrayList;
import mindustry.ai.*;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.abilities.ForceFieldAbility;
import mindustry.entities.abilities.RepairFieldAbility;
import mindustry.entities.abilities.ShieldRegenFieldAbility;
import mindustry.entities.abilities.StatusFieldAbility;
import mindustry.entities.abilities.SuppressionFieldAbility;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.Block;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;
import mindustry.world.consumers.*;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java against the v160.8 server. No map or world processor required. */
public class PlantagoGameplay extends GlintGameplay {
    static final String[] line = {"plantago", "centaurea", "lilium", "nelumbo", "lycoris"};
    static final int fieldCap = 14000;
    static final float nelumboReload = 1.75f, nelumboBuild = 1.75f, nelumboSpeed = 1.2f;

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/plantago-gameplay/" + System.nanoTime()));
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
                var test = new PlantagoGameplay();
                logic = test;
                netServer = new NetServer();
                test.runChecks();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    void runChecks() {
        var machines = new Reconstructor[]{null, (Reconstructor)Blocks.additiveReconstructor,
            (Reconstructor)Blocks.multiplicativeReconstructor, (Reconstructor)Blocks.exponentialReconstructor,
            (Reconstructor)Blocks.tetrativeReconstructor};
        var original = new ArrayList<UnitType[][]>();
        for (int i = 1; i < machines.length; i++) {
            var rows = machines[i].upgrades;
            var copy = new UnitType[rows.size][];
            for (int j = 0; j < rows.size; j++) copy[j] = rows.get(j).clone();
            original.add(copy);
        }
        loadDefinitions();
        machines[0] = (Reconstructor)content.block("dp-spcific-reconstructor");
        for (int i = 1; i < machines.length; i++) {
            var prior = original.get(i - 1);
            var block = machines[i];
            int additions = 1 + (i <= 2 ? 1 : 0) + (i <= 3 ? 1 : 0); // Plantago, Glint, Wake
            check(block.upgrades.size == prior.length + additions, "upgrade count " + block);
            for (var row : prior) verifyPair(block, row[0], row[1]);
        }
        check(machines[0].upgrades.size == 6, "specialization count");
        verifyPair(machines[0], UnitTypes.flare, type("glint"));
        verifyPair(machines[1], type("glint"), type("skim"));
        verifyPair(machines[2], type("skim"), type("equinox"));
        verifyPair(machines[0], UnitTypes.crawler, type("mygalix"));
        verifyPair(machines[0], UnitTypes.nova, type("prelude"));
        verifyPair(machines[0], UnitTypes.risso, type("wake"));
        verifyPair(machines[0], UnitTypes.retusa, type("cyanonorm"));
        System.out.println("PASS all vanilla recipes, Glint line and specialization siblings");
        buildLine(machines);
        miningRanges();
        plantago();
        centaurea();
        crystalMiners();
        survival();
        supportFields();
        lycorisProtection();
        suppression();
        nelumboField();
        supportInFlight();
        nelumboOverlap();
    }

    static void verifyPair(Reconstructor block, UnitType in, UnitType out) {
        check(block.upgrades.count(row -> row[0] == in) == 1 &&
            block.upgrades.contains(row -> row[0] == in && row[1] == out), block + " changed " + in);
    }

    // The very same payload traverses all five real machines. Supply items once,
    // replenish liquids and simulate a fully powered grid. Never write efficiency or progress.
    void buildLine(Reconstructor[] machines) {
        arena();
        var payload = new UnitPayload(UnitTypes.mono.create(blue));
        for (int i = 0; i < machines.length; i++) {
            var block = machines[i];
            UnitType from = payload.unit.type, to = type(line[i]);
            verifyPair(block, from, to);
            int x = 15 + i * 25;
            world.tile(x, 20).setBlock(block, blue, 0);
            var b = (ReconstructorBuild)world.build(x, 20);
            check(b.acceptPayload(b, payload), block + " rejected " + from);
            b.handlePayload(b, payload);
            b.payVector.setZero();
            b.updateConsumption();
            b.updateTile();
            check(b.progress == 0 && b.efficiency == 0, block + " ran without supplies");
            var inputs = new ArrayList<ItemStack>();
            ConsumeLiquid coolant = null;
            for (var consumer : block.consumers) {
                if (consumer instanceof ConsumeItems items) for (var stack : items.items) {
                    check(b.acceptStack(stack.item, stack.amount, null) == stack.amount, "rejected " + stack);
                    b.handleStack(stack.item, stack.amount, null);
                    inputs.add(stack);
                }
                if (consumer instanceof ConsumeLiquid liquid) coolant = liquid;
            }
            check(!inputs.isEmpty(), "missing recipe " + block);
            int elapsed = 0;
            while (payload.unit.type == from && elapsed <= block.constructTime + 2) {
                if (b.power != null) b.power.status = 1;
                if (coolant != null) {
                    check(b.acceptLiquid(b, coolant.liquid), "rejected " + coolant.liquid);
                    b.handleLiquid(b, coolant.liquid, coolant.amount);
                }
                b.updateConsumption();
                b.updateTile();
                elapsed++;
            }
            check(payload.unit.type == to && payload.unit.team == blue && elapsed == block.constructTime,
                block + " output=" + payload.unit.type + " elapsed=" + elapsed + " progress=" + b.progress);
            check(b.items.total() == 0, block + " leftover materials");
            check(payload.unit.command().currentCommand() == (i < 2 ? UnitCommand.mineCommand : UnitCommand.moveCommand),
                "factory command " + to);
            System.out.printf("PASS %s -> %s in %d ticks, %s, fluid=%s power/tick=%.2f%n", from, to, elapsed,
                inputs, coolant == null ? "none" : coolant.liquid + "/" + (elapsed * coolant.amount),
                block.consPower == null ? 0f : block.consPower.usage);
            if (i < machines.length - 1) check(b.takePayload() == payload, "payload handoff " + block);
        }
        ticks(200);
        check(payload.unit.isAdded() && payload.unit.type == type("lycoris"), "T5 failed to exit");
    }

    void ticks(int count) {
        for (int i = 0; i < count; i++) tick();
    }

    void fresh() {
        arena();
        state.rules.coreIncinerates = false;
        world.tile(12, 12).setBlock(Blocks.coreShard, blue);
    }

    void deposit(int x, int y, Block overlay) {
        var t = world.tile(x, y);
        t.setBlock(Blocks.copperWall, blue);
        t.setOverlay(overlay);
        t.setBlock(Blocks.air);
        check(indexer.hasOre(t.drop()), "ore not indexed " + overlay);
    }

    Unit launch(String name) {
        return type(name).spawn(blue, 16 * tilesize, 12 * tilesize);
    }

    void miningRanges() {
        fresh();
        deposit(80, 80, Blocks.oreCoal);
        var ore = world.tile(80, 80);
        for (int i = 0; i < 3; i++) {
            var u = launch(line[i]);
            boolean remote = i == 1;
            float range = remote ? 160f : 70f;
            check(u.type.mineRange == range && u.type.mineHardnessScaling == !remote,
                u.type + " range / hardness scaling");
            // Probe the native target validator immediately inside and outside the limit.
            u.set(ore.worldx() - range + 0.125f, ore.worldy());
            check(u.validMine(ore), u.type + " cannot reach valid ore");
            u.set(ore.worldx() - range - 0.125f, ore.worldy());
            check(!u.validMine(ore) && u.validMine(ore, false), u.type + " invalid range cutoff");
        }
        System.out.println("PASS mining radii 70/160/70, only Centaurea ignores hardness");
    }

    void delivery(Unit u, Item item, int ticksPerItem) {
        var stock = blue.core().items;
        int initial = stock.get(item), peak = 0, first = -1, full = -1;
        for (int i = 0; i < 5000 && stock.get(item) == initial; i++) {
            tick();
            if (u.stack.amount == 0) continue;
            check(u.item() == item, u.type + " picked " + u.item() + " instead of " + item);
            if (first < 0) first = i;
            peak = Math.max(peak, u.stack.amount);
            if (full < 0 && peak == u.itemCapacity()) full = i;
        }
        check(peak == u.itemCapacity() && stock.get(item) - initial == peak && u.stack.amount == 0,
            u.type + " delivery " + item + " peak=" + peak + " received=" + (stock.get(item) - initial));
        // Count intervals between items, excluding travel to the ore and the core.
        check(full - first == (peak - 1) * ticksPerItem,
            u.type + " wrong mining period for " + item + ", first to last " + (full - first));
        System.out.printf("PASS %s delivered %d %s, first to last item %d ticks%n",
            u.type, peak, item, full - first);
    }

    void plantago() {
        fresh();
        var u = launch("plantago");
        ticks(420);
        check(u.mineTile == null && !u.hasItem(), "mined without ore");
        deposit(120, 30, Blocks.oreTitanium);
        deposit(40, 30, Blocks.oreCopper);
        ticks(420);
        check(!u.canMine(Items.titanium) && u.canMine(Items.coal) && u.mineTile == null && !u.hasItem(),
            "T1 mined titanium or auto-selected copper");
        var core = blue.core();
        core.items.set(Items.coal, core.storageCapacity);
        deposit(120, 80, Blocks.oreCoal);
        ticks(480);
        check(!u.hasItem() && u.mineTile == null && core.items.get(Items.coal) == core.storageCapacity,
            "mined into a full core");
        core.items.remove(Items.coal, u.itemCapacity());
        delivery(u, Items.coal, 25);
        check(core.items.get(Items.coal) == core.storageCapacity, "did not resume after freeing space");
        System.out.println("PASS T1 idle without coal, titanium locked, full-core pause and resume");
    }

    void centaurea() {
        fresh();
        deposit(18, 20, Blocks.oreCoal);
        deposit(120, 30, Blocks.oreTitanium);
        deposit(120, 100, Blocks.oreThorium);
        var u = launch("centaurea");
        check(!u.canMine(content.item("dp-doralia")), "T2 mined Doralia");
        blue.core().items.set(Items.titanium, 20);
        delivery(u, Items.thorium, 20);
        delivery(u, Items.titanium, 20);
        check(blue.core().items.get(Items.coal) == 0, "T2 auto-selected coal");
    }

    void crystalMiners() {
        String name = "lilium";
        fresh();
        deposit(95, 30, Blocks.oreTitanium);
        deposit(95, 60, Blocks.oreThorium);
        deposit(110, 105, content.block("dp-ore-doralia"));
        var u = launch(name);
        check(!u.canMine(content.item("dp-crystal-thorium")) && !u.type.mineWalls, name + " mining ceiling");
        float x = u.x, y = u.y;
        ticks(360);
        // Hovering aircraft wobble slightly even with no movement order.
        check(u.command().currentCommand() == UnitCommand.moveCommand && u.within(x, y, tilesize) &&
            u.mineTile == null && !u.hasItem(), name + " did not wait, command=" + u.command().currentCommand()
            + " distance=" + u.dst(x, y) + " mine=" + u.mineTile + " stack=" + u.stack);
        u.command().command(UnitCommand.mineCommand);
        // 4.25 mining speed with hardness 5, 3 and 4 respectively.
        delivery(u, content.item("dp-doralia"), 30);
        for (Item target : new Item[]{Items.titanium, Items.thorium}) {
            u.command().setStance(UnitStance.mineAuto);
            u.command().setStance(ItemUnitStance.getByItem(target));
            delivery(u, target, target == Items.titanium ? 23 : 26);
        }
    }

    void survival() {
        var assimilation = content.statusEffect("dp-assimtherizing");
        check(assimilation != null, "missing assimilation");
        float[] health = {2 * UnitTypes.mono.health, 2 * UnitTypes.poly.health, 2 * UnitTypes.mega.health,
            2 * UnitTypes.quad.health, 32000};
        int[] armor = {0, 0, 1, 3, 5};
        float[] regen = {6f, 6f, 12f, 21f, 0f};
        for (int i = 0; i < line.length; i++) {
            fresh();
            var u = launch(line[i]);
            check(u.maxHealth == health[i] && u.armor == armor[i],
                u.type + " HP/armor " + u.maxHealth + "/" + u.armor);
            if (!line[i].equals("lycoris")) {
                for (var ability : u.abilities) {
                    check(!(ability instanceof SuppressionFieldAbility), line[i] + " got suppression");
                }
            }
            u.health = u.maxHealth / 2f;
            float before = u.health;
            // Measure Nelumbo's passive regen before its own first field application.
            int frames = 60;
            ticks(frames);
            check(Math.abs(u.health - before - regen[i] * frames / 60f) < 0.05f,
                line[i] + " regen " + (u.health - before));
            for (var status : new StatusEffect[]{assimilation, StatusEffects.corroded}) {
                check(u.isImmune(status) == (i >= 2), line[i] + " immunity " + status);
                if (i >= 2) {
                    u.apply(status, 120);
                    tick();
                    check(!u.hasEffect(status), line[i] + " affected by " + status);
                }
            }
        }
        System.out.println("PASS double Mono-Quad HP, Lycoris 32000 HP, armor 0/0/1/3/5, regen 6/6/12/21/0 per second, T3-T5 double immunity");
    }

    // Stationary damaged ground units, with no intrinsic healing or weapons fire.
    static Unit patient(Team team, int x, int y) {
        var u = UnitTypes.fortress.spawn(team, x * tilesize, y * tilesize);
        u.controller(new NoAI());
        u.health = 200;
        return u;
    }

    static void verifyUnaided(Unit u, String label) {
        check(u.health == 200 && u.shield == 0, label + " unexpected hp/shield " + u.health + "/" + u.shield);
    }

    void supportFields() {
        for (int tier : new int[]{3, 5}) {
            String name = line[tier - 1];
            for (boolean mining : tier == 3 ? new boolean[]{false, true} : new boolean[]{false}) {
                fresh();
                String mode = name + (mining ? " mining" : " idle");
                var miner = type(name).spawn(blue, 72 * tilesize, 72 * tilesize);
                int barriers = 0;
                for (var ability : miner.abilities) {
                    check(!(ability instanceof StatusFieldAbility || ability instanceof RepairFieldAbility ||
                        ability instanceof ShieldRegenFieldAbility), mode + " unexpected allied support field");
                    if (ability instanceof ForceFieldAbility a) {
                        barriers++;
                        check(a.max == fieldCap && a.radius == 80 && a.sides == 8 &&
                            a.regen == 4 && a.cooldown == 480, mode + " force field settings");
                    }
                }
                check(barriers == (tier == 5 ? 1 : 0), mode + " force field count");
                // Probe both inside the barrier and across the former repair field.
                var near = patient(blue, 72, 78);
                var middle = patient(blue, 72, 88);
                var far = patient(blue, 72, 96);
                var enemy = patient(red, 72, 66);
                if (mining) {
                    // Start at the native MinerAI stand-off distance. No manual
                    // mineTile, movement lock, field triggers or timer changes.
                    deposit(72 + (int)(miner.type.mineRange / (2 * tilesize)), 72, content.block("dp-ore-doralia"));
                    miner.command().command(UnitCommand.mineCommand);
                }
                // Stay below the first drone launch to isolate the carrier's abilities.
                int pulses = tier == 5 ? 11 : 6;
                for (int p = 1; p <= pulses; p++) {
                    ticks(119);
                    verifyUnaided(near, mode + " before pulse");
                    tick();
                    verifyUnaided(near, mode + " near");
                    verifyUnaided(middle, mode + " middle");
                    verifyUnaided(far, mode + " far");
                    verifyUnaided(enemy, mode + " enemy");
                    if (mining) {
                        check(miner.mining() && miner.item() == content.item("dp-doralia") && miner.hasItem(),
                            mode + " lost mining target on pulse " + p);
                    } else {
                        check(!miner.mining() && !miner.hasItem() && miner.command().currentCommand() == UnitCommand.moveCommand,
                            mode + " did not stay idle");
                    }
                }
                System.out.printf("PASS %s, no ally repair or shield grants over %d ticks%n", mode, pulses * 120);
            }
        }
    }

    void lycorisProtection() {
        String name = "lycoris";
        fresh();
        var emitter = type(name).spawn(blue, 72 * tilesize, 72 * tilesize);
        emitter.health -= 400;
        emitter.shield -= 600;
        var group = new ArrayList<Unit>();
        for (int x = 66; x <= 78; x += 4) {
            for (int y = 66; y <= 78; y += 4) group.add(patient(blue, x, y));
        }
        ticks(120);
        for (var u : group) verifyUnaided(u, name + " group");
        check(emitter.shield == fieldCap - 120, "Lycoris should regenerate only its own barrier");
        var peer = type(name).spawn(blue, 80 * tilesize, 72 * tilesize);
        peer.health -= 400;
        ticks(120);
        check(peer.health == peer.maxHealth - 400 && emitter.health == emitter.maxHealth - 400,
            "Lycoris repaired itself or another carrier");
        check(emitter.shield == fieldCap, "Lycoris barrier did not stop at its cap");
        System.out.println("PASS Lycoris regenerates its barrier without healing itself or nearby carriers");
    }

    static Building mender(int x, int y, Team team) {
        world.tile(x, y).setBlock(Blocks.mender, team);
        world.tile(x + 1, y).setBlock(Blocks.powerSource, team);
        return world.build(x, y);
    }

    static Building damagedWall(int x, int y, Team team) {
        world.tile(x, y).setBlock(Blocks.copperWall, team);
        var wall = world.build(x, y);
        wall.damage(150f);
        return wall;
    }

    void suppression() {
        fresh();
        String mode = "lycoris suppression";
        var miner = type("lycoris").spawn(blue, 72 * tilesize, 72 * tilesize);
        int fields = 0;
        for (var ability : miner.abilities) {
            if (ability instanceof SuppressionFieldAbility a) {
                fields++;
                check(a.active && a.x == 0 && a.y == 0 && a.range == 164 && a.reload == 120 && a.maxDelay == 120,
                    mode + " configuration");
            }
        }
        check(fields == 1, mode + " field count");
        // Equal vanilla menders with independent power supplies. For a 1x1
        // building the native search includes its half-tile hit radius.
        var edge = mender(92, 72, red);
        var outside = mender(72, 94, red);
        var ally = mender(66, 72, blue);
        ticks(119);
        check(!edge.isHealSuppressed(), mode + " early pulse");
        tick();
        check(edge.isHealSuppressed(), mode + " missed 20-tile target");
        var blocked = damagedWall(90, 72, red);
        // A normal wall isn't suppressable. Even inside the circle it can be
        // healed by a mender that is outside the circle.
        var reachable = damagedWall(72, 92, red);
        var friendly = damagedWall(64, 72, blue);
        float initial = blocked.health;
        check(initial == reachable.health && initial == friendly.health && blocked.damaged(), mode + " setup");
        for (int i = 0; i < 480; i++) {
            tick();
            check(edge.isHealSuppressed() && !outside.isHealSuppressed() && !ally.isHealSuppressed(),
                mode + " building selection at " + i);
            check(blocked.health == initial, mode + " suppressed repair at " + i);
        }
        check(!miner.mining() && !miner.canMine(), mode + " command");
        check(edge.efficiency > 0 && reachable.health > initial && friendly.health > initial,
            mode + " powered repair controls");
        // Leave immediately after the fifth pulse. v160.8 stores an inclusive
        // deadline at the last application time + reload + 1.
        miner.command().command(UnitCommand.moveCommand);
        miner.set(125 * tilesize, 125 * tilesize);
        ticks(121);
        check(edge.isHealSuppressed() && blocked.health == initial, mode + " expired early");
        tick();
        check(!edge.isHealSuppressed(), mode + " failed to expire");
        ticks(240);
        check(blocked.health > initial, mode + " mender did not resume");
        System.out.printf("PASS %s, enemy mender blocked at 20 tiles, active at 22 and allied, " +
            "expired after 122 ticks, wall %.1f -> %.1f%n", mode, initial, blocked.health);
    }

    static void multipliers(Unit u, float reload, float build, float speed) {
        check(Math.abs(u.reloadMultiplier - reload) < 0.0001f &&
            Math.abs(u.buildSpeedMultiplier - build) < 0.0001f && Math.abs(u.speedMultiplier - speed) < 0.0001f,
            u.type + " reload/build/speed " + u.reloadMultiplier + "/" + u.buildSpeedMultiplier + "/" + u.speedMultiplier);
    }

    void nelumboField() {
        fresh();
        String mode = "idle";
        var effect = content.statusEffect("dp-nelumbo-overdrive");
        check(effect != null && effect.damage == -1.5f, "missing continuous healing");
        var miner = type("nelumbo").spawn(blue, 72 * tilesize, 72 * tilesize);
        miner.health -= 500;
        int fields = 0;
        for (var ability : miner.abilities) {
            check(!(ability instanceof RepairFieldAbility || ability instanceof ShieldRegenFieldAbility),
                "unexpected Nelumbo pulse");
            if (ability instanceof StatusFieldAbility f) {
                fields++;
                check(f.effect == effect && f.range == 112 && f.reload == 90 && f.duration == 105 && !f.onShoot &&
                    effect.effectChance == 0.02f,
                    "Nelumbo field settings");
            }
        }
        check(fields == 1, "Nelumbo status field count");
        var enemyMender = mender(78, 72, red);
        var wall = damagedWall(80, 72, red);
        float wallStart = wall.health;
        var ally = patient(blue, 72, 85);
        var far = patient(blue, 72, 88);
        var enemy = patient(red, 72, 66);
        ticks(89);
        check(ally.health == 200 && ally.getDuration(effect) == 0, mode + " premature buff");
        tick();
        // The emitter processes its own statuses before its field. Other units
        // may already have consumed one tick by the end of this update.
        check(miner.getDuration(effect) == 105 && ally.getDuration(effect) > 0, mode + " first refresh");
        for (int i = 1; i <= 180; i++) {
            float before = ally.health, self = miner.health;
            tick();
            check(ally.health - before == 1.5f && ally.shield == 0, mode + " ally healing at " + i);
            check(Math.abs(miner.health - self - 1.85f) < 0.001f, mode + " passive plus field at " + i);
            check(miner.getDuration(effect) == 105 - i % 90, mode + " field refresh at " + i);
            multipliers(ally, nelumboReload, nelumboBuild, nelumboSpeed);
            multipliers(miner, nelumboReload, nelumboBuild, nelumboSpeed);
            for (var other : new Unit[]{far, enemy}) {
                check(other.health == 200 && !other.hasEffect(effect), mode + " out of range / enemy");
                multipliers(other, 1, 1, 1);
            }
        }
        check(!miner.canMine() && miner.command().currentCommand() == UnitCommand.moveCommand, "idle interrupted");
        ally.set(105 * tilesize, 85 * tilesize);
        int remaining = (int)ally.getDuration(effect);
        ticks(remaining - 1);
        check(ally.getDuration(effect) == 1, "lost buff prematurely");
        tick();
        float after = ally.health;
        ticks(40);
        check(!ally.hasEffect(effect) && ally.health == after, "continued healing after leaving");
        multipliers(ally, 1, 1, 1);
        check(!enemyMender.isHealSuppressed() && wall.health > wallStart, "Nelumbo suppressed enemy mender");
        System.out.println("PASS nelumbo " + mode + " 90/105 ticks, 90 HP/s and 111 self, range, team, expiry, no suppression");
    }

    void supportInFlight() {
        for (String name : new String[]{"nelumbo", "lycoris"}) {
            fresh();
            var plane = type(name).spawn(blue, 32 * tilesize, 72 * tilesize);
            check(!plane.canMine() && !plane.type.commands.contains(UnitCommand.mineCommand),
                name + " exposed a mine order");
            for (var item : content.items()) check(!plane.canMine(item), name + " can mine " + item);
            var ally = patient(blue, 48, 76);
            // Starts outside suppression range and comes within reach during the first approach.
            var target = mender(55, 72, red);
            plane.command().commandPosition(new arc.math.geom.Vec2(120 * tilesize, 72 * tilesize));
            ticks(121);
            boolean nelumbo = name.equals("nelumbo");
            check(plane.x > (nelumbo ? 40 : 36) * tilesize && plane.vel.len() > 0.5f, name + " did not fly");
            check(target.isHealSuppressed() == !nelumbo, name + " suppression in flight");
            if (nelumbo) {
                check(ally.health > 200 && ally.hasEffect(content.statusEffect("dp-nelumbo-overdrive")),
                    "Nelumbo missed ally in flight");
            } else {
                check(plane.type.speed == 0.65f && plane.type.accel == 0.02f && plane.type.rotateSpeed == 0.75f,
                    "Lycoris flight settings");
                verifyUnaided(ally, "Lycoris in flight");
            }
        }
        System.out.println("PASS support while moving, no mine orders or mineable items");
    }

    void nelumboOverlap() {
        fresh();
        var effect = content.statusEffect("dp-nelumbo-overdrive");
        var first = type("nelumbo").spawn(blue, 72 * tilesize, 72 * tilesize);
        first.health = first.maxHealth / 2f;
        var group = new ArrayList<Unit>();
        for (int x = 69; x <= 81; x += 4) {
            for (int y = 66; y <= 78; y += 4) group.add(patient(blue, x, y));
        }
        var boosted = group.get(0);
        boosted.apply(StatusEffects.overclock, 240);
        var healthy = patient(blue, 75, 62);
        healthy.health = healthy.maxHealth;
        ticks(45);
        var second = type("nelumbo").spawn(blue, 78 * tilesize, 72 * tilesize);
        second.health = second.maxHealth / 2f;
        ticks(46);
        check(second.hasEffect(effect), "same-type ally missed buff before emitting its own field");
        ticks(46);
        // Offset both emitters by 45 ticks. All 16 damaged friends should get
        // exactly one effect, even when both sources keep refreshing it.
        float start = first.health, peer = second.health, before = group.get(1).health;
        ticks(60);
        check(Math.abs(first.health - start - 111) < 0.02f && Math.abs(second.health - peer - 111) < 0.02f,
            "same-type field stacked or reduced");
        for (var u : group) {
            check(u.health == before + 90 && u.hasEffect(effect) && u.getDuration(effect) <= 105,
                "group healing or stacking " + u.health);
            if (u != boosted) multipliers(u, nelumboReload, nelumboBuild, nelumboSpeed);
        }
        check(healthy.health == healthy.maxHealth && healthy.hasEffect(effect), "full-health target");
        multipliers(healthy, nelumboReload, nelumboBuild, nelumboSpeed);
        check(boosted.hasEffect(StatusEffects.overclock), "vanilla overclock removed");
        multipliers(boosted, nelumboReload * 1.25f, nelumboBuild, nelumboSpeed * 1.15f);
        System.out.println("PASS nelumbo 16/16 plus healthy ally, staggered overlap, same type, vanilla overclock");
    }
}

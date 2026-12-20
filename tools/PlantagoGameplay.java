import arc.*;
import arc.backend.headless.HeadlessApplication;
import java.util.ArrayList;
import mindustry.ai.*;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.abilities.RepairFieldAbility;
import mindustry.entities.abilities.ShieldRegenFieldAbility;
import mindustry.entities.abilities.StatusFieldAbility;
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
            check(block.upgrades.size == prior.length + (i <= 2 ? 2 : 1), "upgrade count " + block);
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
        plantago();
        centaurea();
        crystalMiners();
        survival();
        supportFields();
        lycorisLimits();
        nelumboField(false);
        nelumboField(true);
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

    void delivery(Unit u, Item item) {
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
        if (u.type == type("centaurea"))
            check(full - first == 29 * 20, "nonconstant T2 mining period " + (full - first));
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
        delivery(u, Items.coal);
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
        delivery(u, Items.thorium);
        delivery(u, Items.titanium);
        check(blue.core().items.get(Items.coal) == 0, "T2 auto-selected coal");
    }

    void crystalMiners() {
        for (String name : new String[]{"lilium", "nelumbo", "lycoris"}) {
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
            delivery(u, content.item("dp-doralia"));
            for (Item target : new Item[]{Items.titanium, Items.thorium}) {
                u.command().setStance(UnitStance.mineAuto);
                u.command().setStance(ItemUnitStance.getByItem(target));
                delivery(u, target);
            }
        }
    }

    void survival() {
        var assimilation = content.statusEffect("dp-assimtherizing");
        check(assimilation != null, "missing assimilation");
        float[] regen = {6f, 6f, 12f, 21f, 36f};
        for (int i = 0; i < line.length; i++) {
            fresh();
            var u = launch(line[i]);
            u.health -= 100;
            float before = u.health;
            // Measure Nelumbo's passive regen before its own first field application.
            int frames = i == 3 ? 29 : 60;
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
        System.out.println("PASS regen 6/6/12/21/36 per second, T3-T5 assimilation and corrosion immunity");
    }

    // Stationary damaged ground units, with no intrinsic healing or weapons fire.
    static Unit patient(mindustry.game.Team team, int x, int y) {
        var u = UnitTypes.fortress.spawn(team, x * tilesize, y * tilesize);
        u.controller(new NoAI());
        u.health = 200;
        return u;
    }

    static void verifyPatient(Unit u, int repair, int shield, int pulses, String label) {
        float hp = Math.min(u.maxHealth, 200 + repair * pulses);
        int protection = Math.min(300, shield * pulses);
        check(u.health == hp && u.shield == protection, label + " pulse " + pulses +
            " hp/shield " + u.health + "/" + u.shield + " expected " + hp + "/" + protection);
    }

    void supportFields() {
        for (int tier : new int[]{3, 5}) {
            int heal = tier == 5 ? 135 : 0;
            int shield = tier == 5 ? 60 : 0;
            String name = line[tier - 1];
            for (boolean mining : new boolean[]{false, true}) {
                fresh();
                String mode = name + (mining ? " mining" : " idle");
                var miner = type(name).spawn(blue, 72 * tilesize, 72 * tilesize);
                int heals = 0, shields = 0;
                for (var ability : miner.abilities) {
                    check(!(ability instanceof StatusFieldAbility), mode + " unexpected status field");
                    if (ability instanceof RepairFieldAbility a) {
                        heals++;
                        check(a.amount == heal && a.reload == 120 && a.range == 144,
                            mode + " repair field");
                    }
                    if (ability instanceof ShieldRegenFieldAbility a) {
                        shields++;
                        check(a.amount == shield && a.reload == 120 && a.range == 144 && a.max == 300,
                            mode + " shield field");
                    }
                }
                check(heals == (tier == 5 ? 1 : 0) && shields == (tier == 5 ? 1 : 0), mode + " ability count");
                // Native range checks include the target hit radius. Leave room for
                // that radius and idle hover, with a middle witness between 14 and 18.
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
                for (int p = 1; p <= 6; p++) {
                    ticks(119);
                    verifyPatient(near, heal, shield, p - 1, mode + " before pulse");
                    tick();
                    verifyPatient(near, heal, shield, p, mode + " near");
                    verifyPatient(middle, tier == 5 ? heal : 0, shield, p, mode + " middle");
                    verifyPatient(far, 0, 0, p, mode + " far");
                    verifyPatient(enemy, 0, 0, p, mode + " enemy");
                    if (mining) {
                        check(miner.mining() && miner.item() == content.item("dp-doralia") && miner.hasItem(),
                            mode + " lost mining target on pulse " + p);
                    } else {
                        check(!miner.mining() && !miner.hasItem() && miner.command().currentCommand() == UnitCommand.moveCommand,
                            mode + " did not stay idle");
                    }
                }
                System.out.printf("PASS %s, six 120-tick intervals, repair %d shield %d, ally shield %.0f%n",
                    mode, heal, shield, near.shield);
            }
        }
    }

    void lycorisLimits() {
        String name = "lycoris";
        int heal = 135, limit = 12;
        fresh();
        type(name).spawn(blue, 72 * tilesize, 72 * tilesize);
        var group = new ArrayList<Unit>();
        for (int x = 66; x <= 78; x += 4) {
            for (int y = 66; y <= 78; y += 4) group.add(patient(blue, x, y));
        }
        ticks(120);
        int healed = 0;
        for (var u : group) {
            if (u.health > 200) healed++;
            verifyPatient(u, u.health > 200 ? heal : 0, 60, 1, name + " group");
        }
        check(healed == limit, name + " healed " + healed + " of " + group.size());

        fresh();
        var emitter = type(name).spawn(blue, 72 * tilesize, 72 * tilesize);
        emitter.health -= 400;
        ticks(115);
        // Spawn two equally damaged peers late enough that neither can pulse.
        // Subtract the out-of-range peer's passive regeneration.
        var peer = type(name).spawn(blue, 80 * tilesize, 72 * tilesize);
        var control = type(name).spawn(blue, 105 * tilesize, 72 * tilesize);
        peer.health = control.health = emitter.health;
        ticks(5);
        float sameType = peer.health - control.health;
        check(Math.abs(sameType - heal * 0.25f) < 0.01f, name + " same type heal " + sameType);
        check(Math.abs(emitter.health - peer.health) < 0.01f, name + " self field heal");
        check(emitter.shield == 60, name + " self shield");
        System.out.printf("PASS %s healed %d/%d, same type and self bonus %.2f%n",
            name, healed, group.size(), sameType);
    }

    static void multipliers(Unit u, float reload, float build, float speed) {
        check(Math.abs(u.reloadMultiplier - reload) < 0.0001f &&
            Math.abs(u.buildSpeedMultiplier - build) < 0.0001f && Math.abs(u.speedMultiplier - speed) < 0.0001f,
            u.type + " reload/build/speed " + u.reloadMultiplier + "/" + u.buildSpeedMultiplier + "/" + u.speedMultiplier);
    }

    void nelumboField(boolean mining) {
        fresh();
        String mode = mining ? "mining" : "idle";
        var effect = content.statusEffect("dp-nelumbo-overdrive");
        check(effect != null && effect.damage == -0.75f, "missing continuous healing");
        var miner = type("nelumbo").spawn(blue, 72 * tilesize, 72 * tilesize);
        miner.health -= 500;
        int fields = 0;
        for (var ability : miner.abilities) {
            check(!(ability instanceof RepairFieldAbility || ability instanceof ShieldRegenFieldAbility),
                "unexpected Nelumbo pulse");
            if (ability instanceof StatusFieldAbility f) {
                fields++;
                check(f.effect == effect && f.range == 112 && f.reload == 30 && f.duration == 36 && !f.onShoot,
                    "Nelumbo field settings");
            }
        }
        check(fields == 1, "Nelumbo status field count");
        var ally = patient(blue, 72, 85);
        var far = patient(blue, 72, 88);
        var enemy = patient(red, 72, 66);
        if (mining) {
            deposit(85, 72, content.block("dp-ore-doralia"));
            miner.command().command(UnitCommand.mineCommand);
        }
        ticks(29);
        check(ally.health == 200 && ally.getDuration(effect) == 0, mode + " premature buff");
        tick();
        // The emitter processes its own statuses before its field. Other units
        // may already have consumed one tick by the end of this update.
        check(miner.getDuration(effect) == 36 && ally.getDuration(effect) > 0, mode + " first refresh");
        for (int i = 1; i <= 120; i++) {
            float before = ally.health, self = miner.health;
            tick();
            check(ally.health - before == 0.75f && ally.shield == 0, mode + " ally healing at " + i);
            check(Math.abs(miner.health - self - 1.1f) < 0.001f, mode + " passive plus field at " + i);
            check(miner.getDuration(effect) == 36 - i % 30, mode + " field refresh at " + i);
            multipliers(ally, 1.25f, 1.30f, 1.15f);
            multipliers(miner, 1.25f, 1.30f, 1.15f);
            for (var other : new Unit[]{far, enemy}) {
                check(other.health == 200 && !other.hasEffect(effect), mode + " out of range / enemy");
                multipliers(other, 1, 1, 1);
            }
        }
        if (mining) {
            check(miner.mining() && miner.hasItem() && miner.item() == content.item("dp-doralia"), "mining interrupted");
        } else {
            check(!miner.mining() && miner.command().currentCommand() == UnitCommand.moveCommand, "idle interrupted");
        }
        ally.set(105 * tilesize, 85 * tilesize);
        int remaining = (int)ally.getDuration(effect);
        ticks(remaining - 1);
        check(ally.getDuration(effect) == 1, "lost buff prematurely");
        tick();
        float after = ally.health;
        ticks(40);
        check(!ally.hasEffect(effect) && ally.health == after, "continued healing after leaving");
        multipliers(ally, 1, 1, 1);
        System.out.println("PASS nelumbo " + mode + " 30/36 ticks, 45 HP/s and 66 self, range, team, expiry");
    }

    void nelumboOverlap() {
        fresh();
        var effect = content.statusEffect("dp-nelumbo-overdrive");
        var first = type("nelumbo").spawn(blue, 72 * tilesize, 72 * tilesize);
        first.health -= 400;
        var group = new ArrayList<Unit>();
        for (int x = 69; x <= 81; x += 4) {
            for (int y = 66; y <= 78; y += 4) group.add(patient(blue, x, y));
        }
        var boosted = group.get(0);
        boosted.apply(StatusEffects.overclock, 240);
        var healthy = patient(blue, 75, 62);
        healthy.health = healthy.maxHealth;
        ticks(15);
        var second = type("nelumbo").spawn(blue, 78 * tilesize, 72 * tilesize);
        second.health -= 400;
        ticks(16);
        check(second.hasEffect(effect), "same-type ally missed buff before emitting its own field");
        ticks(16);
        // Offset both emitters by 15 ticks. All 16 damaged friends should get
        // exactly one effect, even when both sources keep refreshing it.
        float start = first.health, peer = second.health, before = group.get(1).health;
        ticks(60);
        check(Math.abs(first.health - start - 66) < 0.02f && Math.abs(second.health - peer - 66) < 0.02f,
            "same-type field stacked or reduced");
        for (var u : group) {
            check(u.health == before + 45 && u.hasEffect(effect) && u.getDuration(effect) <= 36,
                "group healing or stacking " + u.health);
            if (u != boosted) multipliers(u, 1.25f, 1.30f, 1.15f);
        }
        check(healthy.health == healthy.maxHealth && healthy.hasEffect(effect), "full-health target");
        multipliers(healthy, 1.25f, 1.30f, 1.15f);
        check(boosted.hasEffect(StatusEffects.overclock), "vanilla overclock removed");
        multipliers(boosted, 1.25f * 1.25f, 1.30f, 1.15f * 1.15f);
        System.out.println("PASS nelumbo 16/16 plus healthy ally, staggered overlap, same type, vanilla overclock");
    }
}

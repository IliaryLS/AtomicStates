import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.files.ZipFi;
import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.struct.Seq;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.ai.types.AssemblerAI;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.core.GameState;
import mindustry.entities.abilities.SuppressionFieldAbility;
import mindustry.entities.abilities.UnitSpawnAbility;
import mindustry.entities.effect.MultiEffect;
import mindustry.entities.effect.ParticleEffect;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.io.MapIO;
import mindustry.mod.data.*;
import mindustry.type.UnitType;
import mindustry.type.weapons.RepairBeamWeapon.HealBeamMount;
import static mindustry.Vars.*;

/** v160.8 desktop check. Run in an isolated directory. A map or exported ZIP checks the ore atlas only. */
public class PlantagoRender extends ClientLauncher {
    static final int width = 1440, height = 640;
    static Fi source, vanilla;
    static final String[] ids = {"plantago", "centaurea", "lilium", "nelumbo", "lycoris", "bulbil"};

    public static void main(String[] args) {
        if (args.length < 1 || args.length > 2) throw new IllegalArgumentException("Expected assets/ [vanilla-units/], pack.zip or map.msav");
        source = new Fi(args[0]);
        if (source.extension().equals("zip")) source = new ZipFi(source);
        if (args.length == 2) vanilla = new Fi(args[1]);
        System.setProperty("mindustry.data.dir", new Fi("plantago-test-home").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = width;
        cfg.height = height;
        cfg.initialVisible = false;
        cfg.disableAudio = true;
        cfg.vSyncEnabled = false;
        new SdlApplication(new PlantagoRender(), cfg);
    }

    static void loadAssets() {
        var assets = new Seq<DataAsset>();
        for (var kind : DataAssetType.all) {
            var dir = source.child(kind.folder);
            if (!dir.exists()) continue;
            dir.walk(file -> {
                if (!kind.extensions.contains(file.extension())) return;
                if (kind == DataAssetType.content) {
                    for (var type : ContentAsset.loadableContent) {
                        String folder = switch (type) {
                            case status -> "statuses";
                            case weather -> "weather";
                            default -> type.name() + "s";
                        };
                        if (folder.equals(file.parent().name())) {
                            assets.add(new ContentAsset(file.name(), type, file.readString()));
                            return;
                        }
                    }
                    throw new AssertionError(file);
                }
                var asset = kind.create();
                asset.readFromZip(file.absolutePath().substring(dir.absolutePath().length()+1).replace('\\','/'), file);
                assets.add(asset);
            });
        }
        state.data.load(assets);
        checkOrePages("load");
        // When building missing icons from raw sources the atlas is replaced before patches are reapplied.
        state.data.regenerateContentSprites(false);
        if (source instanceof ZipFi) checkOrePages("exported sprite cache");
        state.data.reloadImages();
        state.data.reloadContent(false);
        checkOrePages("reload");
        for (var a : state.data.getContent()) {
            if (a.errored) throw new AssertionError(a.name);
            if (a.warnings.any()) System.out.println("WARN " + a.name + " " + a.warnings);
        }
    }

    static void frame(float w, Color bg) {
        float h = w*height/width;
        Core.camera.position.set(w/2, h/2);
        Core.camera.resize(w,h);
        Core.camera.update();
        Core.graphics.clear(bg);
        Draw.flush();
        Draw.reset();
        Draw.proj(0,0,w,h);
        Draw.sort(true);
    }

    static void save(String name, int w, int h) {
        Draw.flush();
        Draw.sort(false);
        ScreenUtils.saveScreenshot(new Fi(name+".png"), (width-w)/2, (height-h)/2, w, h);
    }

    static void flight(Team team, float rotation, String image) {
        var types = new Seq<UnitType>();
        float margin = 14f, length = margin;
        for (var id : ids) {
            var t = content.unit("dp-" + id);
            if (t == null) throw new AssertionError("Missing unit " + id);
            var body = Core.atlas.find(t.name);
            var cell = Core.atlas.find(t.name + "-cell");
            if (!body.found() || body != t.region || !cell.found() || cell != t.cellRegion ||
                cell == Core.atlas.find("power-cell")) throw new AssertionError("Unexpected atlas binding for " + id);
            // This series has no separate -full or -ui overrides. Both icons use the outlined body.
            if (t.fullIcon != body || t.uiIcon != body) throw new AssertionError("Wrong unit icon for " + id);
            if (body.width != cell.width || body.height != cell.height)
                throw new AssertionError("Misaligned team layer on " + id);
            if (team == Team.sharded) {
                System.out.println(t.name + " body=" + body.width + "x" + body.height +
                    " cell=" + cell.width + "x" + cell.height + " full/ui=body engines=" + t.engines.size);
                for (var e : t.engines) System.out.println("  engine (" + e.x + ", " + e.y + ") radius=" + e.radius);
            }
            t.region.texture.setFilter(Texture.TextureFilter.nearest);
            t.cellRegion.texture.setFilter(Texture.TextureFilter.nearest);
            length += margin + Math.max(t.region.width, t.region.height) * t.region.scl();
            types.add(t);
        }
        frame(length, Color.valueOf("383c4b"));
        // Include the vertical shadow offset of the largest flyer in the crop.
        float x = margin, y = (length * height / width - UnitType.shadowTY) / 2f;
        for (var t : types) {
            float half = Math.max(t.region.width, t.region.height) * t.region.scl()/2;
            var u = t.spawn(team, x + half, y);
            u.rotation = rotation;
            u.elevation = 1;
            u.shadowAlpha = 0;
            u.shield = 0; // Keep the full force field out of the sprite lineup.
            u.draw();
            x += margin + half*2;
        }
        save(image, width, 544);
        Groups.clear();
    }

    // Measure source alpha before the client generates the outline, weapons, team cells or shadows.
    static String visibleSize(Fi path) {
        var p = new Pixmap(path);
        try {
            int x0 = p.width, y0 = p.height, x1 = -1, y1 = -1;
            for (int y = 0; y < p.height; y++) for (int x = 0; x < p.width; x++) {
                if (p.getA(x, y) == 0) continue;
                x0 = Math.min(x0, x);
                x1 = Math.max(x1, x);
                y0 = Math.min(y0, y);
                y1 = Math.max(y1, y);
            }
            if (x1 < 0) throw new AssertionError("Empty body " + path);
            return (x1 - x0 + 1) + "x" + (y1 - y0 + 1);
        } finally {
            p.dispose();
        }
    }

    // Local-only side-by-side captures. Both units share one projection, team and heading.
    static void compare() {
        String[] peers = {"mono", "poly", "mega", "quad", "oct"};
        // Non-transparent bounds of v160.8 core/assets-raw/sprites/units/<name>.png (19a0f40).
        // The distributed client atlas already includes outlines. Supply raw sources to remeasure.
        String[] bounds = {"32x32", "44x49", "84x79", "202x194", "330x358"};
        for (int i = 0; i < peers.length; i++) {
            var miner = content.unit("dp-" + ids[i]);
            var peer = content.unit(peers[i]);
            String ours = visibleSize(source.child("sprites").child(ids[i] + ".png"));
            String theirs = vanilla == null ? bounds[i] : visibleSize(vanilla.child(peers[i] + ".png"));
            System.out.println("VISIBLE T" + (i+1) + " " + miner.name + "=" + ours + " " + peer.name + "=" + theirs);

            peer.region.texture.setFilter(Texture.TextureFilter.nearest);
            peer.cellRegion.texture.setFilter(Texture.TextureFilter.nearest);
            float span = Math.max(Math.max(miner.region.width, miner.region.height) * miner.region.scl(),
                Math.max(peer.region.width, peer.region.height) * peer.region.scl());
            float h = span * 1.3f - UnitType.shadowTY, w = h * width / height;
            float dx = -UnitType.shadowTX / 2f, y = (h - UnitType.shadowTY) / 2f;
            frame(w, Color.valueOf("383c4b"));
            var flyer = ally(miner.name, w * 0.25f + dx, y, 90);
            var reference = ally(peer.name, w * 0.75f + dx, y, 90);
            flyer.shield = reference.shield = 0; // Compare aircraft without overlapping force fields.
            flyer.draw();
            reference.draw();
            save("compare-" + ids[i] + "-" + peers[i], width, height);
            Groups.clear();
        }
    }

    static final String[] stages = {"", "-normal", "-poor", "-trace"};

    // A valid atlas region on the ordinary sprite page draws as env-error in FloorRenderer.
    static void checkOrePages(String phase) {
        var env = Core.atlas.find("grass1").texture;
        for (String stage : stages) {
            var ore = content.block("dp-ore-doralia" + stage);
            if (ore == null || !Core.atlas.has(ore.name) || !ore.fullIcon.found() ||
                !ore.uiIcon.found() || ore.variantRegions.length != 3)
                throw new AssertionError(phase + " missing ore base or icons: " + stage);
            for (int i = 1; i <= 3; i++) {
                String name = "dp-ore-un" + stage + i;
                var region = ore.variantRegions[i - 1];
                if (!Core.atlas.has(ore.name + i) || !region.found() || region != Core.atlas.find(name) ||
                    region.texture != env || region.width != 32 || region.height != 32)
                    throw new AssertionError(phase + " expected " + name + " on the floor texture page");
            }
        }
        System.out.println("PASS " + phase + " Doralia 12/12 variants on the floor texture page");
    }

    static void ores() {
        frame(60, Color.valueOf("3b3d49"));
        for (int i = 0; i < stages.length; i++) {
            var t = content.block("dp-ore-doralia" + stages[i]);
            if (t.itemDrop != content.item("dp-doralia") || t.variantRegions.length != 3 ||
                !t.region.found() || !t.fullIcon.found()) throw new AssertionError(t.name);
            System.out.println(t.name + " region=" + t.region.found() + " icon=" + t.fullIcon.found() +
                " variants=" + t.variantRegions.length);
            for (int j = 0; j < 3; j++) {
                var r = t.variantRegions[j];
                if (!r.found() || r.width != 32 || r.height != 32) throw new AssertionError(t.name + " " + j);
                r.texture.setFilter(Texture.TextureFilter.nearest);
                float x = 30 + (i - 1.5f) * 8;
                float y = 60f * height / (width*2f) + (1 - j) * 8;
                Draw.rect(Blocks.stone.variantRegions[j], x, y, 8, 8);
                Draw.rect(r, x, y, 8, 8);
            }
        }
        save("ores", 768, 576);
    }

    static Unit ally(String id, float x, float y, float angle) {
        var u = content.unit(id).spawn(Team.sharded, x, y);
        u.rotation = angle;
        u.elevation = u.type.flying ? 1 : 0;
        u.shadowAlpha = 0;
        return u;
    }

    static void tickScene() {
        Time.update();
        state.teams.updateTeamStats();
        Groups.unit.updatePhysics();
        Groups.effect.update();
        Groups.unit.update();
    }

    // Exercise the real falling, crash and timed expiry paths, including client-side atlas lookups.
    static void petals() {
        Groups.clear();
        float w = 384, y = w*height/(2*width);
        var bg = Color.valueOf("343743");
        frame(w, bg);
        renderer.enableEffects = true;
        state.rules.fog = false;
        state.rules.unitCap = 100;
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1f;
        float[] centers = {26, 77, 139, 217, 321};
        var expected = new Seq<mindustry.entities.Effect>();
        for (int i = 0; i < centers.length; i++) {
            var unit = ally("dp-" + ids[i], centers[i], y, 90);
            // Show a carrier already in shield cooldown, so the shield break cannot hide the petals.
            for (var a : unit.abilities) {
                if (a instanceof mindustry.entities.abilities.ForceFieldAbility field)
                    unit.shield = -field.cooldown * field.regen;
            }
            if (!(unit.type.deathExplosionEffect instanceof MultiEffect burst) ||
                !unit.type.createWreck || unit.type.createScorch || unit.type.fallEngineEffect != Fx.none)
                throw new AssertionError("Invalid crash for " + ids[i]);
            checkPetal((ParticleEffect)unit.type.fallEffect);
            int count = 0, smoke = 0;
            for (var layer : burst.effects) {
                var p = (ParticleEffect)layer;
                if (p.region.equals("circle")) {
                    checkSmoke(p);
                    if (smoke != 0) throw new AssertionError("Duplicate smoke on " + ids[i]);
                    smoke = p.particles;
                } else {
                    checkPetal(p);
                    count += p.particles;
                }
                expected.add(p);
            }
            if (count == 0 || smoke == 0) throw new AssertionError("Incomplete crash for " + ids[i]);
            System.out.println(ids[i] + " petals=" + count + " smoke=" + smoke);
        }
        boolean capture = Boolean.getBoolean("plantago.frames");
        int impact = -1;
        for (int tick = 0; tick < 196; tick++) {
            if (tick == 34) Groups.unit.each(Unit::kill);
            if (tick >= 34) tickScene();
            if (impact < 0 && Groups.unit.isEmpty()) {
                impact = tick;
                for (var layer : expected) {
                    if (Groups.effect.count(e -> e.effect == layer) != 1)
                        throw new AssertionError("Missing crash layer " + layer);
                }
            }
            boolean still = impact >= 0 && tick == impact + 21;
            if (capture || still) {
                frame(w, bg);
                drawScene();
                if (still) save("petals", width, 448);
                if (capture) save(String.format("petal-%03d", tick), width, height);
            }
        }
        if (impact < 34 || Groups.effect.contains(e -> expected.contains(e.effect, true) ||
            e.effect instanceof ParticleEffect p &&
            p.region.startsWith("dp-plantago-petal")))
            throw new AssertionError("Incomplete crash fade");
        bulbilPetals(capture, bg);
        System.out.println("PASS simultaneous crashes at tick " + impact + ", fade, Bulbil kill and expiry");
        Groups.clear();
    }

    // Left: lethal hit. Right: natural expiry in the same tick.
    static void bulbilPetals(boolean capture, Color bg) {
        Groups.clear();
        float w = 144, y = w*height/(2*width);
        frame(w, bg);
        var shot = ally("dp-bulbil", w/3, y, 90);
        var expired = ally("dp-bulbil", 2*w/3, y, 90);
        if (capture) {
            drawScene();
            save("bulbil-before", 960, 448);
        }
        var burst = (MultiEffect)shot.type.deathExplosionEffect;
        for (var layer : burst.effects) checkPetal((ParticleEffect)layer);
        var timer = (mindustry.gen.TimedKillc)expired;
        timer.time(timer.lifetime()-1);
        shot.damage(shot.maxHealth * 2);
        tickScene();
        if (shot.isAdded() || expired.isAdded()) throw new AssertionError("Delayed Bulbil removal");
        for (var layer : burst.effects) {
            if (Groups.effect.count(e -> e.effect == layer && e.x < w/2) != 1 ||
                Groups.effect.count(e -> e.effect == layer && e.x > w/2) != 1)
                throw new AssertionError("Missing or duplicate Bulbil petal layer " + layer);
        }
        for (int tick = 0; tick < 46; tick++) {
            if (capture || tick == 14) {
                frame(w, bg);
                drawScene();
                if (tick == 14) save("bulbil-petals", 960, 448);
                if (capture) save(String.format("bulbil-petal-%03d", tick), 960, 448);
            }
            tickScene();
        }
        for (var layer : burst.effects) {
            if (Groups.effect.contains(e -> e.effect == layer))
                throw new AssertionError("Bulbil petals did not expire");
        }
    }

    static void checkSmoke(ParticleEffect p) {
        if (!Core.atlas.has(p.region) || p.particles <= 0 || p.lifetime > 45 ||
            p.layer >= Layer.bullet || p.lightOpacity != 0 || p.sizeTo <= p.sizeFrom ||
            p.colorFrom.a <= 0 || p.colorFrom.a > 0.4f || p.colorTo.a != 0)
            throw new AssertionError("Invalid crash smoke");
    }

    static void checkPetal(ParticleEffect p) {
        if (!p.region.startsWith("dp-plantago-petal") || !Core.atlas.has(p.region) ||
            p.colorTo.a != 0 || p.spin == 0 || p.lightOpacity != 0 || p.lifetime > 90)
            throw new AssertionError("Invalid petal " + p.region);
    }

    static void assembly() {
        Groups.clear();
        var block = (UnitAssembler)content.block("dp-unlimited-assembler");
        var drone = content.unit("dp-unlimited-drone");
        if (drone == null || block.droneType != drone || !drone.region.found() || !drone.cellRegion.found()
                || drone.region != Core.atlas.find(drone.name) || drone.cellRegion != Core.atlas.find(drone.name + "-cell")
                || drone.fullIcon != drone.region || drone.uiIcon != drone.region)
            throw new AssertionError("Missing assembler-specific drone sprite");
        drone.region.texture.setFilter(Texture.TextureFilter.nearest);
        drone.cellRegion.texture.setFilter(Texture.TextureFilter.nearest);
        frame(72, Color.valueOf("383c4b"));
        Team[] teams = {Team.sharded, Team.crux, Team.green};
        for (int i = 0; i < teams.length; i++) {
            var preview = drone.create(teams[i]);
            preview.set(12 + 24*i, 17.5f);
            preview.rotation = 90 - 45*i;
            preview.elevation = 1;
            preview.shadowAlpha = 0;
            preview.draw();
        }
        save("unlimited-drone", width, 440);

        // Use the factory's normal spawn, tether and positioning path. Simulate full supply for this render.
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1f;
        state.rules.unitCap = 100;
        world.tile(18, 12).setBlock(block, Team.sharded, 0);
        var factory = (UnitAssembler.UnitAssemblerBuild)world.tile(18, 12).build;
        for (int i = 0; i < 1600; i++) {
            factory.power.status = factory.efficiency = 1f;
            factory.updateTile();
            tickScene();
        }
        if (factory.units.size != 4 || factory.progress <= 0 || factory.warmup < 0.9f)
            throw new AssertionError("Assembler stalled " + factory.units.size + " " + factory.progress);
        frame(450, Color.valueOf("343743"));
        Draw.z(Layer.block);
        factory.draw();
        factory.drawTeam();
        for (var u : factory.units) {
            if (u.type != drone || !((AssemblerAI)u.controller()).inPosition())
                throw new AssertionError("Missing drone at corner " + u);
            u.draw();
        }
        save("assembly", 976, height);
        System.out.println("PASS assembly drones=" + factory.units.size + " progress=" + factory.progress);
        factory.tile.remove();
        Groups.clear();
    }

    static void support() {
        float w = 570f, y = w*height/(2*width), left = 139, right = 422;
        var bg = Color.valueOf("343743");
        frame(w, bg);
        renderer.enableEffects = true;
        state.rules.fog = false;
        state.rules.unitCap = 100;
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1f;

        // The right formation shows the carrier barrier without personal shields on its escorts.
        ally("dp-nelumbo", left, y, 90);
        Unit carrier = ally("dp-lycoris", right, y, 90);
        ally("dp-lilium", left-61, y+24, 70).health = 300;
        Unit escort = ally("dp-lilium", right+90, y+43, 110);
        ally("dp-lilium", left+59, y-28, 115).health = 360;
        Unit patient = ally("mace", left-53, y-39, 64);
        patient.health = 20;
        ally("dagger", left-31, y-55, 65).health = 10;
        ally("dp-plantago", left+24, y+61, 112).health = 50;
        ally("dp-plantago", left+51, y+46, 126).health = 40;
        ally("dp-lilium", right-91, y-42, 64);
        ally("dp-lilium", right+54, y-81, 110);
        ally("dp-lilium", right-57, y+79, 64);

        // The Mace has enough health to observe uninterrupted regeneration across four refreshes.
        var boost = content.statusEffect("dp-nelumbo-overdrive");
        if (boost == null) throw new AssertionError("Missing overdrive status");
        for (int tick = 1; tick <= 368; tick++) {
            // Two new arrivals receive their first buff on tick 360.
            if (tick == 271) {
                ally("dp-centaurea", left-22, y+68, 70).health = 110;
                ally("dp-centaurea", left+22, y-68, 110).health = 110;
            }
            float before = patient.health;
            tickScene();
            boolean boosted = tick >= 90;
            // The patient updates after the emitter and uses one tick of the status immediately.
            int remaining = boosted ? 105 - 1 - tick % 90 : 0;
            if (patient.hasEffect(boost) != boosted || patient.getDuration(boost) != remaining ||
                patient.health - before != (boosted ? 1.5f : 0f) ||
                patient.speedMultiplier != (boosted ? 1.2f : 1f) ||
                patient.reloadMultiplier != (boosted ? 1.75f : 1f) ||
                patient.buildSpeedMultiplier != (boosted ? 1.75f : 1f))
                throw new AssertionError("Overdrive tick " + tick + " duration=" + patient.getDuration(boost)
                    + " heal=" + (patient.health-before) + " speed=" + patient.speedMultiplier
                    + " reload=" + patient.reloadMultiplier + " build=" + patient.buildSpeedMultiplier);
            if (carrier.shield != 14000 || escort.hasEffect(boost) || escort.shield != 0)
                throw new AssertionError("Unexpected support on right at tick " + tick);
        }
        System.out.println("SUPPORT hp=" + patient.health + " speed=" + patient.speedMultiplier
            + " reload=" + patient.reloadMultiplier + " build=" + patient.buildSpeedMultiplier +
            " shield=" + escort.shield + " barrier=" + carrier.shield);
        if (Groups.effect.count(e -> e.effect == Fx.heal) != 2 ||
            !Groups.effect.contains(e -> e.effect == Fx.overdriveWave) ||
            Groups.effect.contains(e -> e.effect == Fx.shieldWave))
            throw new AssertionError("Unexpected field effects at capture");
        frame(w, bg);
        for (var u : Groups.unit) u.draw();
        for (var e : Groups.effect) e.draw();
        save("support", width, height);
    }

    static void bulbilRepair() {
        Groups.clear();
        float w = 396;
        var bg = Color.valueOf("343743");
        frame(w, bg);
        var parent = ally("dp-lycoris", 99, 88, 0);
        var type = content.unit("dp-bulbil");
        int spawners = 0;
        for (var a : parent.abilities) {
            if (a instanceof UnitSpawnAbility s && s.unit == type && s.spawnTime == 1800) spawners++;
        }
        if (spawners != 1) throw new AssertionError("Expected one native Bulbil spawner");
        for (int y = 6; y <= 14; y += 2) world.tile(40, y).setBlock(Blocks.titaniumWallLarge, parent.team);
        var wall = world.tile(40, 10).build;
        wall.damage(wall.maxHealth * 0.65f);
        float initial = wall.health;
        Unit patient = null;
        // Keep the damaged witness outside the beam so the drone continues repairing the wall.
        final int arrival = 1801, capture = 2045;
        int firstId = -1, retireAt = -1;
        for (int tick = 1; tick <= 5400; tick++) {
            if (tick == arrival) {
                // Inside the former support field, outside the repair drone’s route.
                patient = ally("dp-lilium", 42, 148, 30);
                patient.health = 200;
                ally("dp-lilium", 155, 44, -30);
            }
            float before = wall.health;
            tickScene();
            int count = Groups.unit.count(u -> u.type == type && u.team == parent.team);
            if (tick % 1800 == 0) {
                var newborn = Groups.unit.find(u -> u.type == type && u.team == parent.team &&
                    u instanceof mindustry.gen.TimedKillc timer && timer.time() <= 1);
                if (!(newborn instanceof mindustry.gen.TimedKillc timer) || timer.lifetime() != 3595)
                    throw new AssertionError("Missing timed Bulbil at tick " + tick);
                if (tick == 1800) {
                    firstId = newborn.id;
                    // EntityGroup may have already updated the newborn on its spawn tick.
                    retireAt = tick + (int)(timer.lifetime() - timer.time());
                    if (retireAt >= 5400) throw new AssertionError("First Bulbil would overlap the third");
                }
            }
            boolean retired = retireAt > 0 && tick >= retireAt;
            if (firstId != -1 && (Groups.unit.getByID(firstId) == null) != retired)
                throw new AssertionError("Unexpected first Bulbil lifetime at tick " + tick);
            int expected = tick / 1800 - (retired ? 1 : 0);
            if (count != expected || (tick <= 1800 && wall.health != initial))
                throw new AssertionError("Unexpected spawn or wall repair at tick " + tick + ", Bulbils=" + count);
            if (tick >= arrival && tick <= capture) {
                float hp = 200 + (tick - arrival + 1) * 0.2f;
                if (Math.abs(patient.health - hp) > 0.05f || patient.shield != 0)
                    throw new AssertionError("Unexpected direct support at tick " + tick + ", hp/shield=" +
                        patient.health + "/" + patient.shield);
            }
            if (tick == capture) {
                var drone = Groups.unit.find(u -> u.type == type);
                if (!(drone.mounts[0] instanceof HealBeamMount beam) || beam.target != wall ||
                    !beam.shoot || beam.strength < 0.9f || wall.health <= before || wall.health <= initial)
                    throw new AssertionError("No active repair beam at capture, wall=" + wall.health + " from " + initial);
                if (Groups.effect.contains(e -> e.effect == Fx.healWaveDynamic) ||
                    Groups.effect.contains(e -> e.effect == Fx.shieldWave))
                    throw new AssertionError("Unexpected repair or shield wave");
                System.out.println("BULBIL tick=" + tick + " wall=" + initial + "->" + wall.health +
                    " hp=" + patient.health + " shield=" + patient.shield);
                frame(w, bg);
                drawScene();
                save("bulbil-repair", width, height);
            }
        }
        System.out.println("PASS Bulbil spawns at ticks 1800, 3600 and 5400, first retired at " + retireAt);
        for (int y = 6; y <= 14; y += 2) world.tile(40, y).remove();
        Groups.clear();
    }

    static void suppression() {
        Groups.clear();
        float w = 234f;
        var bg = Color.valueOf("343743");
        frame(w, bg);
        var miner = ally("dp-lycoris", 62, 52, 0);
        boolean visible = false;
        for (var a : miner.abilities) {
            if (a instanceof SuppressionFieldAbility field && field.active && field.layer > Layer.flyingUnit
                && field.orbRadius > 0 && field.x == 0 && field.y == 0) visible = true;
        }
        if (!visible) throw new AssertionError("Missing central suppression orb above the aircraft");

        // A powered bank of hostile mend projectors behind a titanium wall.
        for (int y = 3; y <= 10; y++)
            world.tile(23, y).setBlock(y == 6 ? Blocks.powerSource : Blocks.battery, Team.crux);
        for (int y = 3; y <= 9; y += 2) {
            world.tile(19, y).setBlock(Blocks.titaniumWallLarge, Team.crux);
            world.tile(21, y).setBlock(Blocks.mendProjector, Team.crux);
            world.tile(24, y).setBlock(Blocks.mendProjector, Team.crux);
        }
        var target = world.tile(21, 5).build;
        var wall = world.tile(19, 5).build;
        float damaged = 0;
        for (int tick = 1; tick <= 236; tick++) {
            tickScene();
            if (tick == 120) {
                wall.damage(wall.maxHealth * 0.65f);
                damaged = wall.health;
            }
            Groups.powerGraph.update();
            Groups.build.update();
            if (target.isHealSuppressed() != (tick >= 120))
                throw new AssertionError("Unexpected suppression at tick " + tick);
        }
        System.out.println("SUPPRESS seeks=" + Groups.effect.count(e -> e.effect == Fx.regenSuppressSeek)
            + " sparks=" + Groups.effect.count(e -> e.effect == Fx.regenSuppressParticle)
            + " wallSuppressed=" + wall.isHealSuppressed()
            + " wall=" + wall.health + "/" + wall.maxHealth + " power=" + target.power.status);
        if (damaged >= wall.maxHealth || wall.health != damaged || target.power.status != 1 ||
            !Groups.effect.contains(e -> e.effect == Fx.regenSuppressSeek))
            throw new AssertionError("Missing suppression on enemy fortifications");
        frame(w, bg);
        drawScene();
        save("suppression", width, height);
    }

    static void drawScene() {
        Draw.z(Layer.block);
        for (var tile : world.tiles) {
            var b = tile.build;
            if (b == null || b.tile != tile) continue;
            b.block.region.texture.setFilter(Texture.TextureFilter.nearest);
            if (b.block.drawCached) b.drawCached();
            if (b.block.drawDynamic) b.draw();
            if (b.damaged()) b.drawCracks();
            b.drawTeam();
        }
        for (var u : Groups.unit) u.draw();
        for (var e : Groups.effect) e.draw();
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            logic.reset();
            if (source.extension().equals("msav")) {
                var map = MapIO.createMap(source, true);
                world.loadMap(map, map.rules());
                checkOrePages(source.name());
                System.exit(0);
                return;
            }
            loadAssets();
            if (source instanceof ZipFi) {
                System.exit(0);
                return;
            }
            world.beginMapLoad();
            world.resize(128,128).fill();
            for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
            world.endMapLoad();
            state.set(GameState.State.playing);
            // Manual captures draw outside the renderer's animated shield compositor.
            renderer.animateShields = false;
            ores();
            flight(Team.sharded, 90, "flight");
            flight(Team.crux, 180, "left");
            flight(Team.green, 0, "right");
            compare();
            petals();
            support();
            bulbilRepair();
            assembly();
            suppression();
            System.out.println("PASS");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}

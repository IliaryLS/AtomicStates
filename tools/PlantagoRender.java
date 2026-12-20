import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.struct.Seq;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.core.GameState;
import mindustry.entities.abilities.SuppressionFieldAbility;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.mod.data.*;
import mindustry.type.UnitType;
import static mindustry.Vars.*;

/** v160.8 desktop sprite check. Run in an isolated directory with the path to assets/ as argument. */
public class PlantagoRender extends ClientLauncher {
    static final int width = 1440, height = 640;
    static Fi source;
    static final String[] ids = {"plantago", "centaurea", "lilium", "nelumbo", "lycoris", "bulbil"};

    public static void main(String[] args) {
        if (args.length != 1) throw new IllegalArgumentException("Provide the path to assets/");
        source = new Fi(args[0]);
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
        state.data.regenerateContentSprites(false);
        state.data.reloadImages();
        state.data.reloadContent(false);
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
            if (t == null || !t.region.found() || !t.cellRegion.found() || !t.fullIcon.found()) throw new AssertionError(id);
            if (t.region.width != t.cellRegion.width || t.region.height != t.cellRegion.height)
                throw new AssertionError("Misaligned team layer on " + id);
            if (team == Team.sharded) {
                System.out.println(t.name + " body=" + t.region.width + "x" + t.region.height +
                    " cell=" + t.cellRegion.width + "x" + t.cellRegion.height + " engines=" + t.engines.size);
            }
            t.region.texture.setFilter(Texture.TextureFilter.nearest);
            t.cellRegion.texture.setFilter(Texture.TextureFilter.nearest);
            length += margin + Math.max(t.region.width, t.region.height) * t.region.scl();
            types.add(t);
        }
        frame(length, Color.valueOf("383c4b"));
        float x = margin;
        for (var t : types) {
            float half = Math.max(t.region.width, t.region.height) * t.region.scl()/2;
            var u = t.spawn(team, x + half, length * height / (width*2f));
            u.rotation = rotation;
            u.elevation = 1;
            u.shadowAlpha = 0;
            u.draw();
            x += margin + half*2;
        }
        save(image, width, 496);
        Groups.clear();
    }

    static void ores() {
        var stages = new String[]{"","-normal","-poor","-trace"};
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

    static void support() {
        float w = 570f, y = w*height/(2*width), left = 139, right = 422;
        var bg = Color.valueOf("343743");
        frame(w, bg);
        renderer.enableEffects = true;
        state.rules.fog = false;
        state.rules.unitCap = 100;
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1f;

        // Only the left formation is damaged, so the right formation shows shields in isolation.
        ally("dp-nelumbo", left, y, 90);
        ally("dp-lycoris", right, y, 90);
        ally("dp-lilium", left-61, y+24, 70).health = 300;
        Unit escort = ally("dp-lilium", right+90, y+43, 110);
        ally("dp-lilium", left+59, y-28, 115).health = 360;
        Unit patient = ally("dagger", left-53, y-39, 64);
        patient.health = 20;
        ally("dagger", left-31, y-55, 65).health = 10;
        ally("dp-plantago", left+24, y+61, 112).health = 50;
        ally("dp-plantago", left+51, y+46, 126).health = 40;
        ally("dp-lilium", right-91, y-42, 64);
        ally("dp-lilium", right+54, y-81, 110);
        ally("dp-lilium", right-57, y+79, 64);

        // The Dagger has no intrinsic regeneration. Check every tick through four field refreshes.
        var boost = content.statusEffect("dp-nelumbo-overdrive");
        if (boost == null) throw new AssertionError("Missing overdrive status");
        for (int tick = 1; tick <= 128; tick++) {
            // Two new arrivals receive their first buff on tick 120, during the first shield pulse.
            if (tick == 91) {
                ally("dp-centaurea", left-22, y+68, 70).health = 110;
                ally("dp-centaurea", left+22, y-68, 110).health = 110;
            }
            float before = patient.health;
            tickScene();
            boolean boosted = tick >= 30;
            // The Dagger updates after the emitter and uses the first tick of each 36-tick status immediately.
            int remaining = boosted ? 36 - 1 - tick % 30 : 0;
            if (patient.hasEffect(boost) != boosted || patient.getDuration(boost) != remaining ||
                patient.health - before != (boosted ? 0.75f : 0f) ||
                patient.speedMultiplier != (boosted ? 1.15f : 1f) ||
                patient.reloadMultiplier != (boosted ? 1.25f : 1f) ||
                patient.buildSpeedMultiplier != (boosted ? 1.3f : 1f))
                throw new AssertionError("Overdrive tick " + tick + " duration=" + patient.getDuration(boost)
                    + " heal=" + (patient.health-before) + " speed=" + patient.speedMultiplier
                    + " reload=" + patient.reloadMultiplier + " build=" + patient.buildSpeedMultiplier);
            if (escort.hasEffect(boost) || escort.shield != (tick >= 120 ? 60 : 0))
                throw new AssertionError("Unexpected support on right at tick " + tick);
        }
        System.out.println("SUPPORT hp=" + patient.health + " speed=" + patient.speedMultiplier
            + " reload=" + patient.reloadMultiplier + " build=" + patient.buildSpeedMultiplier + " shield=" + escort.shield);
        if (Groups.effect.count(e -> e.effect == Fx.heal) != 2 ||
            !Groups.effect.contains(e -> e.effect == Fx.overdriveWave) ||
            !Groups.effect.contains(e -> e.effect == Fx.shieldWave))
            throw new AssertionError("Missing field effects at capture");
        frame(w, bg);
        for (var u : Groups.unit) u.draw();
        for (var e : Groups.effect) e.draw();
        save("support", width, height);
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
        miner.draw();
        for (var e : Groups.effect) e.draw();
        save("suppression", width, height);
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            logic.reset();
            loadAssets();
            world.beginMapLoad();
            world.resize(128,128).fill();
            for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
            world.endMapLoad();
            state.set(GameState.State.playing);
            ores();
            flight(Team.sharded, 90, "flight");
            flight(Team.crux, 180, "left");
            flight(Team.green, 0, "right");
            support();
            suppression();
            System.out.println("PASS");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}

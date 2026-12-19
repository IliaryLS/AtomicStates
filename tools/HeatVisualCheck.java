import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.struct.Seq;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Liquids;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.world.Block;
import mindustry.world.blocks.heat.HeatConductor.HeatConductorBuild;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;
import mindustry.world.blocks.production.Separator.SeparatorBuild;
import static mindustry.Vars.*;

/** Controlled render with the actual v160.8 block, plan and atlas paths. Pass an editor-exported ZIP and output folder. */
public class HeatVisualCheck extends ClientLauncher {
    static Fi dir;
    static String zip;

    public static void main(String[] args) {
        zip = args[0];
        dir = new Fi(args[1]);
        dir.mkdirs();
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 640;
        new SdlApplication(new HeatVisualCheck(),cfg);
    }

    static Block verify(String id, String... layers) {
        Block b = content.block("dp-" + id);
        P1Gameplay.check(b.uiIcon.found() && b.fullIcon.found() && b.description != null, id);
        // Inspect the pixel edges at exactly 2x without changing the player's graphics settings.
        b.uiIcon.texture.setFilter(TextureFilter.nearest);
        b.fullIcon.texture.setFilter(TextureFilter.nearest);
        b.region.texture.setFilter(TextureFilter.nearest);
        for (var suffix : layers) {
            var r = Core.atlas.find(b.name+suffix);
            P1Gameplay.check(r.found() && r.width == b.size*32 && r.height == r.width, id+suffix);
            r.texture.setFilter(TextureFilter.nearest);
        }
        System.out.println(b.name+"  "+b.localizedName+"  "+b.uiIcon.width+"  "+b.description);
        return b;
    }

    static void center(float wx, float wy, int x, int y) {
        center(wx,wy,x,y,8);
    }

    static void center(float wx, float wy, int x, int y, float scale) {
        Draw.flush();
        Draw.reset();
        Draw.proj(wx-x/scale, wy-y/scale, Core.graphics.getWidth()/scale, Core.graphics.getHeight()/scale);
    }

    static void capture(int frame) {
        Gl.clearColor(.125f,.127f,.165f,1);
        Gl.clear(Gl.colorBufferBit);
        Time.time=frame;
        Block smelter = verify("phase-quench-smelter", "", "-bottom", "-liquid", "-doralian",
            "-piston0", "-piston1", "-piston-icon", "-glow", "-full");
        Block exchanger = verify("infinite-heat-exchanger", "", "-bottom", "-water", "-steam", "-rotor", "-heat", "-full");
        for (int i=0; i<2; i++) {
            var tile=world.tile(10+i*6,10);
            tile.setBlock(smelter,Team.sharded);
            var f=(SeparatorBuild)tile.build;
            f.warmup=i;
            f.totalProgress=frame*i;
            f.liquids.set(Liquids.slag,i*80);
            f.liquids.set(content.liquid("dp-liquid-doralian"),i*80);
            center(f.x,f.y,168+304*i,470);
            f.draw();
        }
        for (int i=0; i<4; i++) {
            var tile=world.tile(10+i*4,20);
            tile.setBlock(exchanger,Team.sharded);
            var h=(HeatCrafterBuild)tile.build;
            h.heat=h.sideHeat[i]=40;
            h.warmup=1;
            h.totalProgress=frame;
            h.liquids.set(Liquids.water,500);
            h.liquids.set(content.liquid("dp-steam-water"),420);
            center(h.x,h.y,704+156*i,532);
            h.draw();
            h.heat=h.sideHeat[i]=h.warmup=h.totalProgress=0;
            h.liquids.clear();
            center(h.x,h.y,704+156*i,372);
            if (i==0) h.draw();
            if (i==1) Draw.rect(exchanger.uiIcon,h.x,h.y,16,16);
            if (i==2) Draw.rect(smelter.uiIcon,h.x,h.y,16,16);
            if (i==3) exchanger.drawPlanRegion(new BuildPlan(tile.x,tile.y,0,exchanger),new Seq<>());
        }
        int row=0;
        for (String id : new String[]{"phonon-transmitter","phonon-router","copper-junction"}) {
            boolean pipe = id.equals("copper-junction");
            var block = pipe ? verify(id, "-bottom", "-water", "-steam", "-top")
                : verify(id, "", "-top1", "-top2", "-heat", "-full");
            int cy=224-88*row++;
            center(0,0,72,cy);
            Draw.rect(block.uiIcon,0,0,8,8);
            for (int rot=0; rot<4; rot++) {
                var tile = world.tile(10+rot*2,30+row*3);
                tile.setBlock(block,Team.sharded,rot);
                var build = tile.build;
                var plan = new BuildPlan(tile.x,tile.y,rot,block);
                center(plan.drawx(),plan.drawy(),196+rot*88,cy);
                block.drawPlanRegion(plan,new Seq<>());
                center(build.x,build.y,592+rot*88,cy);
                if (pipe) build.liquids.clear();
                else ((HeatConductorBuild)build).heat=0;
                build.draw();
                center(build.x,build.y,964+rot*88,cy);
                if (pipe) {
                    build.liquids.set(Liquids.water,70);
                    build.liquids.set(content.liquid("dp-steam-water"),70);
                } else ((HeatConductorBuild)build).heat=40;
                build.draw();
            }
        }
        Draw.flush();
        ScreenUtils.saveScreenshot(dir.child("workshop-"+frame+".png"));
        // The default plan can show ports from the full icon underneath the rotated top layer.
        for (int y : new int[]{224,136}) {
            for (int rot=0; rot<4; rot++) {
                var plan = ScreenUtils.getFrameBufferPixels(196+rot*88-32,y-32,64,64,false);
                var placed = ScreenUtils.getFrameBufferPixels(592+rot*88-32,y-32,64,64,false);
                P1Gameplay.check(java.util.Arrays.equals(plan,placed), "Plan differs from cold block at y="+y+" rot="+rot);
            }
        }
    }

    static void captureReleaser() {
        Gl.clear(Gl.colorBufferBit);
        var block = verify("infinite-heat-releaser", "", "-bottom", "-water", "-steam",
            "-top1", "-top2", "-heat", "-full");
        P1Gameplay.check(block.size == 1 && block.uiIcon.width == 32, "releaser footprint and icon");
        // Four screen pixels per sprite pixel for this single-tile detail view.
        for (int rot=0; rot<4; rot++) {
            var tile = world.tile(10+4*rot,50);
            tile.setBlock(block,Team.sharded,rot);
            var b = (HeatProducerBuild)tile.build;
            int x=84+164*rot;
            var plan = new BuildPlan(tile.x,tile.y,rot,block);
            center(plan.drawx(),plan.drawy(),x,412,16);
            block.drawPlanRegion(plan,new Seq<>());
            center(b.x,b.y,x,248,16);
            b.draw();
            center(b.x,b.y,x,84,16);
            b.heat=400;
            b.liquids.set(Liquids.water,450);
            b.liquids.set(content.liquid("dp-steam-water"),450);
            b.draw();
        }
        Draw.flush();
        ScreenUtils.saveScreenshot(dir.child("releaser.png"),0,0,660,496);
        for (int rot=0; rot<4; rot++) {
            int x=20+164*rot;
            var plan = ScreenUtils.getFrameBufferPixels(x,348,128,128,false);
            var placed = ScreenUtils.getFrameBufferPixels(x,184,128,128,false);
            P1Gameplay.check(java.util.Arrays.equals(plan,placed), "Releaser plan differs at rotation "+rot);
        }
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            logic.reset();
            P1Gameplay.loadPack(zip);
            capture(0);
            capture(7);
            capture(21);
            captureReleaser();
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

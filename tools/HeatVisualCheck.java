import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.files.ZipFi;
import arc.graphics.Gl;
import arc.graphics.Pixmap;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.gl.FrameBuffer;
import arc.struct.Seq;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Liquids;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.world.Block;
import mindustry.world.blocks.heat.HeatConductor.HeatConductorBuild;
import mindustry.world.blocks.heat.HeatProducer;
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
        Draw.proj(wx-x/scale, wy-y/scale, 1280/scale, 640/scale);
    }

    static void capture(int frame) {
        Gl.clearColor(.125f,.127f,.165f,1);
        Gl.clear(Gl.colorBufferBit);
        Time.time=frame;
        Block smelter = verify("phase-quench-smelter", "", "-bottom", "-liquid", "-doralian", "-glow", "-full");
        Block exchanger = verify("infinite-heat-exchanger", "", "-bottom1", "-bottom2", "-heat", "-full");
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
            var block = pipe ? verify(id, "", "-water-output1", "-water-output2",
                    "-dp-steam-water-output1", "-dp-steam-water-output2", "-full")
                : verify(id, "", "-top1", "-top2", "-heat", "-arrow-glow", "-full");
            if (id.equals("phonon-router")) verify(id, "-arrow");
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
                var warm = ScreenUtils.getFrameBufferPixels(964+rot*88-32,y-32,64,64,false);
                int green = (32*64+32)*4+1;
                P1Gameplay.check((warm[green]&255) > (placed[green]&255), "Arrow did not glow at y="+y+" rot="+rot);
            }
        }
    }

    static void captureExchanger() {
        Gl.clear(Gl.colorBufferBit);
        var block = verify("infinite-heat-exchanger", "", "-bottom1", "-bottom2", "-heat", "-full");
        var tile = world.tile(24, 20);
        tile.setBlock(block, Team.sharded);
        var b = (HeatCrafterBuild)tile.build;
        var steam = content.liquid("dp-steam-water");
        var samples = new byte[8][];
        Time.time = 0;
        // Cold: empty, water, steam, both. Hot: the same fill, with heat from each side.
        for (int i=0; i<8; i++) {
            int x=144+288*(i%4), y=i<4 ? 432 : 144;
            center(b.x,b.y,x,y,16);
            b.liquids.set(Liquids.water, i==0 || i==2 ? 0 : block.liquidCapacity);
            b.liquids.set(steam, i<2 ? 0 : block.liquidCapacity);
            java.util.Arrays.fill(b.sideHeat,0);
            if (i>=4) b.heat=b.sideHeat[i-4]=10;
            b.draw();
            Draw.flush();
            samples[i]=ScreenUtils.getFrameBufferPixels(x-128,y-128,256,256,true);
        }
        ScreenUtils.saveScreenshot(dir.child("exchanger.png"),0,0,1152,576);
        // Count only the original openings. The atlas also softens the surrounding metal.
        var shell = new Pixmap(new ZipFi(new Fi(zip)).child("sprites").child("infinite-heat-exchanger.png"));
        int water=0, vapor=0;
        for (int y=0; y<64; y++) for (int x=0; x<64; x++) {
            int p=((4*y+2)*256+4*x+2)*4;
            boolean middle=x>=22 && x<42 && y>=22 && y<42;
            // Water must stay outside the central 20 px steam pane, including its rim.
            for (int c=p; c<p+3; c++) {
                P1Gameplay.check(samples[0][c]==samples[middle?1:2][c], "liquid leaked between panes");
                P1Gameplay.check(samples[3][c]==samples[middle?2:1][c], "liquid mix changed a pane");
            }
            if (shell.getA(x,y)==0) {
                if (samples[0][p+2]!=samples[1][p+2]) water++;
                if (samples[0][p+2]!=samples[2][p+2]) vapor++;
            }
        }
        shell.dispose();
        P1Gameplay.check(water==286 && vapor==221, "water/steam pixels "+water+"/"+vapor);
        // Sample the outer glow. Adjacent sides overlap closer to the steam pane.
        int[][] vents={{62,26},{26,1},{1,37},{37,62}};
        for (int side=0; side<4; side++) {
            int p=((4*vents[side][1]+2)*256+4*vents[side][0]+2)*4;
            for (int i=0; i<4; i++) {
                int red=(samples[4+i][p]&255)-(samples[3][p]&255);
                P1Gameplay.check(i==side ? red>32 : red==0, "wrong heat vent "+side+" for input "+i);
            }
        }
    }

    static void captureSteamRouter() {
        Gl.clear(Gl.colorBufferBit);
        var block = (HeatProducer)verify("steam-router", "", "-bottom", "-heat", "-full");
        var tile = world.tile(40, 40);
        tile.setBlock(block, Team.sharded);
        var b = (HeatProducerBuild)tile.build;
        b.liquids.set(Liquids.water, block.liquidCapacity * .75f);

        // Heat reacts in one tick. Warmup can still be full when all steam has run out.
        float[] load = {0, .25f, 1, 0};
        byte[][] samples = new byte[load.length][];
        float prevZ = Draw.z();
        for (int i = 0; i < load.length; i++) {
            b.heat = block.heatOutput * load[i];
            b.warmup = (i == 1 || i == 3) ? 1f : 0f;
            int x = 80 + 160 * i;
            center(b.x, b.y, x, 80, 16);
            Draw.z(30f);
            Draw.sort(true);
            b.draw();
            Draw.flush();
            Draw.sort(false);
            samples[i] = ScreenUtils.getFrameBufferPixels(x - 64, 16, 128, 128, true);
        }
        Draw.z(prevZ);
        ScreenUtils.saveScreenshot(dir.child("steam-router.png"), 0, 0, 640, 160);
        P1Gameplay.check(java.util.Arrays.equals(samples[0], samples[3]), "steam router residual glow");
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
            int p = ((4*y + 2)*128 + 4*x + 2)*4;
            // The four outer plates are 4 px deep. Skip the antialiased edge.
            int dx = Math.min(x, 31-x), dy = Math.min(y, 31-y);
            if ((dx >= 5 && dy >= 5) || (dx < 6 && dy < 6)) {
                for (int c = p; c < p + 3; c++)
                    P1Gameplay.check(samples[0][c] == samples[2][c], "heat on router interior or corners");
            }
            if ((x == 15 && dy == 1) || (y == 15 && dx == 1)) {
                int cold = samples[0][p]&255, low = samples[1][p]&255, hot = samples[2][p]&255;
                P1Gameplay.check(cold < low && low < hot, "steam router heat did not follow output");
                P1Gameplay.check((samples[2][p+2]&255) > 240, "steam router heat should be white");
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

    static void captureThermalSteam() {
        var block=verify("thermal-steamgenerator", "", "-bottom", "-top", "-full");
        var tile=world.tile(24,64);
        tile.setBlock(block,Team.sharded);
        var b=tile.build;
        var plan=new BuildPlan(tile.x,tile.y,0,block);
        var samples=new byte[5][];
        Gl.clear(Gl.colorBufferBit);
        for (int i=0;i<samples.length;i++) {
            int x=48+i*96;
            center(b.x,b.y,x,48,4);
            if (i==3) block.drawPlanRegion(plan,new Seq<>());
            else if (i==4) Draw.rect(block.uiIcon,b.x,b.y,16,16);
            else {
                b.liquids.set(Liquids.water,i*.5f*block.liquidCapacity);
                b.draw();
            }
            Draw.flush();
            samples[i]=ScreenUtils.getFrameBufferPixels(x-32,16,64,64,false);
        }
        ScreenUtils.saveScreenshot(dir.child("thermal-steam.png"),0,0,480,96);
        P1Gameplay.check(java.util.Arrays.equals(samples[0],samples[3]),"Steam generator plan differs");
        int wet=0;
        for (int p=0;p<64*64;p++) {
            int offset=4*p;
            // Atlas antialiasing can round the edges of the two layers differently.
            for (int c=offset;c<offset+3;c++) {
                P1Gameplay.check(Math.abs((samples[0][c]&255)-(samples[4][c]&255))<=1,"Steam generator icon");
            }
            int dry=samples[0][offset+2]&255, mid=samples[1][offset+2]&255, full=samples[2][offset+2]&255;
            if (full-dry>32) {
                P1Gameplay.check(dry<mid && mid<full,"Steam generator water level");
                wet++;
            }
        }
        P1Gameplay.check(wet==386,"Steam generator window pixels "+wet);
    }

    static void captureSolar() {
        var block=verify("solar-collector", "", "-full", "-glass");
        var tile=world.tile(14,64);
        tile.setBlock(block,Team.sharded);
        var b=tile.build;
        var steam=content.liquid("dp-steam-water");
        var plan=new BuildPlan(tile.x,tile.y,0,block);
        // Dry, half full, full, steam only, both liquids, plan and icon.
        float[] water={0,.5f,1,0,1,0,0};
        byte[][] samples=new byte[water.length][];
        Gl.clear(Gl.colorBufferBit);
        for (int i=0;i<water.length;i++) {
            b.liquids.clear();
            b.liquids.set(Liquids.water,water[i]*block.liquidCapacity);
            if (i==3 || i==4) b.liquids.set(steam,block.liquidCapacity);
            int x=80+i*150;
            center(b.x,b.y,x,80,4);
            if (i==5) block.drawPlanRegion(plan,new Seq<>());
            else if (i==6) Draw.rect(block.uiIcon,b.x,b.y,32,32);
            else b.draw();
            Draw.flush();
            samples[i]=ScreenUtils.getFrameBufferPixels(x-64,16,128,128,true);
        }
        ScreenUtils.saveScreenshot(dir.child("solar-window.png"),0,0,1060,160);
        P1Gameplay.check(java.util.Arrays.equals(samples[0],samples[3]),"steam in dry window");
        P1Gameplay.check(java.util.Arrays.equals(samples[0],samples[5]),"placement preview differs");
        P1Gameplay.check(java.util.Arrays.equals(samples[2],samples[4]),"steam obscures water");
        // The engine antialiases each atlas region separately. A composited edge may
        // round one channel differently from the equivalent flat icon.
        int wet=0;
        for (int i=0;i<128*128;i++) {
            int p=4*i, x=i%128, y=i/128;
            for (int c=p;c<p+3;c++) {
                P1Gameplay.check(Math.abs((samples[0][c]&255)-(samples[6][c]&255))<=1,"solar icon mismatch");
                if (x<51 || x>=77 || y<51 || y>=77) {
                    P1Gameplay.check(samples[0][c]==samples[1][c] && samples[0][c]==samples[2][c],"water outside window");
                }
            }
            // Count the pane itself, excluding partially blended reflection edges.
            int dry=samples[0][p+2]&255, mid=samples[1][p+2]&255, full=samples[2][p+2]&255;
            if (full-dry>32) {
                P1Gameplay.check(dry<mid && mid<full,"water level");
                wet++;
            }
        }
        P1Gameplay.check(wet==539,"wet window pixels "+wet);
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            logic.reset();
            P1Gameplay.loadPack(zip);
            var target=new FrameBuffer(arc.graphics.Pixmap.Format.rgb888,1280,640);
            target.begin();
            Gl.clearColor(.125f,.127f,.165f,1);
            captureSolar();
            captureThermalSteam();
            capture(0);
            capture(7);
            capture(21);
            captureExchanger();
            captureReleaser();
            captureSteamRouter();
            target.end();
            target.dispose();
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

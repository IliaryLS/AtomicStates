import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.g2d.Draw;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.input.InputHandler;
import mindustry.io.JsonIO;
import mindustry.io.MapIO;
import mindustry.logic.LAssembler;
import mindustry.maps.Map;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import static mindustry.Vars.*;

/** Build from a desktop client in an isolated working directory. No mods or live map files required. */
public class TideBay extends PlantagoRender {
    static final String[] fleet = {"wake","flux","momentum","apex","frontier"};
    static final String[] labels = {"潮痕  护卫舰","潮汐  驱逐舰","潮涌  巡洋舰","潮极  战列舰","潮界  航空母舰"};
    static Fi repo, output, shots;
    static boolean verifyOnly, duel;
    // Let both processors run before capturing the port, including the initial roster wait.
    int frame, warmup;
    record View(String file, float x, float y, float zoom){}
    final View[] views = {
        new View("port",65,136,1.30f), new View("range",218,136,1.35f),
        new View("overview",192,136,0.455f), new View("north",221,226,1.18f),
        new View("bombing",323,136,1.36f),
        new View("escort",232,139,4.4f)
    };

    public static void main(String[] args) {
        if (args.length < 3) throw new IllegalArgumentException("ROOT OUT.msav QA_DIR [--duel ASSETS] [--verify]");
        repo = new Fi(args[0]);
        source = repo.child("assets");
        output = new Fi(args[1]);
        shots = new Fi(args[2]);
        for (int i=3;i<args.length;i++) {
            if (args[i].equals("--verify")) verifyOnly = true;
            else if (args[i].equals("--duel") && i+1<args.length) {
                duel = true;
                source = new Fi(args[++i]);
            } else throw new IllegalArgumentException(args[i]);
        }
        shots.mkdirs();
        System.setProperty("mindustry.data.dir", shots.child("client").absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = false;
        cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1600;
        cfg.height = 1000;
        new SdlApplication(new TideBay(),cfg);
    }

    static void program(int x, int y, String raw, boolean memory) {
        StringBuilder code = new StringBuilder();
        raw.lines().map(String::trim).filter(s -> !s.isEmpty() && !s.startsWith("#"))
            .forEach(s -> code.append(s).append('\n'));
        var parsed = LAssembler.read(code.toString(),true);
        if (parsed.size != code.toString().lines().filter(s -> !s.endsWith(":")).count())
            throw new AssertionError("truncated program");
        var tile = world.tile(x,y);
        tile.setBlock(Blocks.worldProcessor,Team.sharded);
        var b = (LogicBuild)tile.build;
        if (memory) b.links.add(new LogicLink(33,102,"cell1",true));
        b.updateCode(LAssembler.write(parsed),false,null);
        if (b.executor.instructions.length != parsed.size) throw new AssertionError("failed to assemble");
        for (var i : b.executor.instructions)
            if (i.getClass().getSimpleName().equals("NoopI")) throw new AssertionError("invalid instruction " + b.code);
        System.out.println("PROGRAM " + x + " " + parsed.size);
    }

    int serial = 500;
    StringBuilder text = new StringBuilder("setrate 900\n");
    void label(float x, float y, float size, String s) {
        label(++serial,x,y,size,s);
    }
    void label(int id, float x, float y, float size, String s) {
        size *= 2.32f;
        text.append("makemarker text "+id+" "+x+" "+y+" true\nsetmarker drawLayer "+id+" 126 0 0\n"
            +"setmarker fontSize "+id+" "+size+" 0 0\nprint \""+s+"\"\nsetmarker flushText "+id+" 0 0 0\n");
    }
    void segment(int x, int y, int x2, int y2, String color, float stroke) {
        int id = ++serial;
        text.append("makemarker line "+id+" 0 0 true\nsetmarker posi "+id+" 0 "+x+" "+y+"\n"
            +"setmarker posi "+id+" 1 "+x2+" "+y2+"\nsetmarker color "+id+" %"+color+" 0 0\n"
            +"setmarker stroke "+id+" "+stroke+" 0 0\nsetmarker outline "+id+" 0 0 0\nsetmarker drawLayer "+id+" 25 0 0\n");
    }
    void signage() {
        label(49,171,1.52f,"[accent]试 航 湾[]  /  01");
        label(47,166,1.02f,duel ? "[#69faff]远海对决" : "[#69faff]原版平衡");
        label(41,158,1.05f,"[white]Ctrl + 左键接管舰船");
        label(41,154,.94f,"[lightgray]V 回核心   离舰自动归港");
        label(37,146,1.0f,"[#8abcd1]演习开关");
        label(433,44,109,.94f,"[accent]当前靶舰  潮极");
        String[] controls = {"靶舰还击","中央换靶","重置归港","靶舰横移","潮涌护航"};
        for (int i=0;i<controls.length;i++) label(434+i,35,141-i*5,.96f,"[white]"+controls[i]);
        label(43,116,.92f,"[accent]换靶顺序");
        label(48,101,.88f,"[#69faff]蓝灯装填[]  [#8aff9a]绿灯就绪");
        label(43,112.5f,.88f,"[white]潮极 > 潮汐 > 潮涌");
        for(int i=0;i<5;i++) label(76,164-i*14-(i==4?6.5f:5),.96f,"[accent]"+labels[i]);
        label(104,145,1.03f,"[#8aeaff]直航门");
        label(104,127,.91f,"[lightgray]向东穿过 · 直达中场");
        for(int x : new int[]{103,106}) {
            segment(x-2,140,x,136,"78edffbb",2.6f);
            segment(x,136,x-2,132,"78edffbb",2.6f);
        }
        label(169,166,1.35f,"[#99e9ff]02   /   中央射击场");
        label(169,160,1,"[white]中线刻度为距靶格数");
        label(169,duel?81:108,1.15f,"[#a9dbff]向南   /   巡洋舰炮试区");
        label(232,248,1.2f,"[#a2dbe8]03   /   潜艇水道");
        label(230,211,.96f,"[white]开启还击 · 诱使黑藻下潜");
        label(230,65,1.2f,"[#a2dbe8]04   /   侧舷炮试区");
        label(230,29,1,"[white]试着比较舰首与侧舷的火力");
        label(330,151,1.15f,"[accent]05   /   越墙炮击与流云试投");
        label(330,121,.98f,"[white]从西侧瞄准中排或后排建筑");
        label(430,236,143,1.02f,"[salmon]潮极");
        label(431,230,234,1.02f,"[salmon]黑藻");
        label(432,230,52,1.02f,"[salmon]潮涌");
        label(439,-20,-20,.96f,"[#69faff]潮涌  碎潮护航");
        label(440,216,119,.95f,"[white]护航关  ·  点击切换并补靶");
        label(216,111,.85f,"[lightgray]保留本舰位置与装填");
        if (duel) {
            label(441,340,106,1.02f,"[salmon]远靶");
            label(105,109,1.02f,"[accent]06   /   远海校射   [white]靶心 (340, 100)");
            label(106,105,.9f,"[lightgray]M 展开地图 · 右键平移 · M 收起");
            for (int d:new int[]{256,224,192,160,144,136,112,96,64,32,0}) {
                int x=340-d;
                segment(x,96,x,93,"8abcd1dd",2);
                label(x,90,1.05f,"[#a4dfef]"+d);
            }
        }
        for (int d:new int[]{44,35,30,25,20,17,14,10,5,0}) {
            int x = 236-d;
            boolean near = d==17 || d==14;
            segment(x,132,x,near?129:130,near?"ffe089ff":"94c7e099",1.5f);
            segment(x,140,x,142,"94c7e099",1.2f);
            label(x,near?126:127,.86f,(near?"[accent]":"[#98bdd1]")+d);
        }
        text.append("stop\n");
        program(34,102,text.toString(),false);
    }

    void create() throws Exception {
        logic.reset();
        loadAssets();
        Rules r=Gamemode.sandbox.apply(new Rules());
        r.waves=r.waveTimer=r.waveSending=r.attackMode=r.pvp=r.canGameOver=r.lighting=r.fog=false;
        r.possessionAllowed=r.logicUnitControl=true;
        r.unitCap=12;
        r.unitCapVariable=false;
        r.disableUnitCap=false;
        r.unitDamageMultiplier=r.unitHealthMultiplier=1f;
        r.infiniteResources=true;
        r.fire=false;
        r.spawns.clear();
        state.rules=r;
        world.beginMapLoad();
        world.resize(384,272).fill();
        TideBayTerrain.build();
        if (duel) {
            for (int x=78;x<=354;x++) for(int y=92;y<=109;y++){
                var t=world.tile(x,y);
                t.setAir();
                if(!t.floor().isLiquid) t.setFloor(Blocks.water.asFloor());
            }
        }
        world.tile(52,136).setBlock(Blocks.coreNucleus,Team.sharded);
        world.tile(33,102).setBlock(Blocks.worldCell,Team.sharded);
        for(int y:new int[]{141,136,131,126,121}){
            var t=world.tile(43,y);
            t.setBlock(Blocks.worldSwitch,Team.sharded);
            t.build.enabled=false;
        }
        for(int x=214;x<=218;x++) for(int y=114;y<=116;y++) {
            var t=world.tile(x,y);
            t.setAir();
            t.setFloor((Math.abs(x-216)==2 ? Blocks.metalTiles7 : Blocks.darkPanel3).asFloor());
        }
        world.tile(216,115).setBlock(Blocks.worldSwitch,Team.sharded);
        world.build(216,115).enabled=false;
        // Concrete range with three discrete rows of stationary structures. No enemy core or waves.
        for(int x=314;x<=348;x++) for(int y=125;y<=147;y++){
            var t=world.tile(x,y);
            t.setAir();
            t.setFloor((Math.abs(y-136)==11 || x==314 || x==348 ? Blocks.metalTiles7 : Blocks.darkPanel3).asFloor());
        }
        for(int x:new int[]{318,330,342}) for(int y=128;y<=144;y+=4)
            world.tile(x,y).setBlock(Blocks.surgeWallLarge,Team.crux);
        world.endMapLoad();
        signage();
        program(32,102,"set longRange "+(duel?1:0)+"\n"+repo.child("scripts/tide-bay-wp.mlog").readString("UTF-8"),true);
        for(int i=0;i<5;i++) spawn(fleet[i],Team.sharded,76,164-i*14,0,0);
        spawn("apex",Team.crux,236,136,180,431);
        spawn("cyanonorm",Team.crux,230,227,180,432);
        spawn("momentum",Team.crux,230,45,180,433);
        if (duel) spawn("apex",Team.crux,340,100,180,435);
        var tags = new StringMap();
        tags.put("name","[#8abcd1]原子物态[] · [#ffda86]试航湾[] · "+(duel?"远海对决":"原版平衡"));
        tags.put("author","IliaryLS");
        tags.put("description","单人海战试航 · 选择沙盒模式。\n[accent]Ctrl + 左键[] 接管西港舰船，V 回核心。向东穿越直航门到中场。\n在西港或中央刻度下方切换[accent]潮涌护航[]，满血补靶，保留本舰位置与装填。靶舰默认停火，碎潮仍会拦截。\n北面反潜，南面比侧舷，东面试抛射越墙与流云投弹。");
        if(duel) tags.put("description",tags.get("description")+"\n[accent]远海校射[] 从西港以南的 (84, 100) 沿正东对准 (340, 100)，相距 256 格。");
        tags.put("genfilters","[]");
        tags.put("rules",JsonIO.write(r));
        var map=new Map(tags);
        MapIO.writeMap(output,map,true);
        System.out.println("WROTE "+output+" "+output.length());
    }

    static void spawn(String id,Team team,int x,int y,float heading,int flag){
        var u=content.unit("dp-"+id).spawn(team,x*tilesize,y*tilesize);
        u.rotation=heading;
        u.flag=flag;
    }

    void begin() throws Exception {
        if (!verifyOnly) create();
        logic.reset();
        var m=MapIO.createMap(output,true);
        if (!Gamemode.sandbox.valid(m)) throw new AssertionError("sandbox unavailable");
        var r=m.applyRules(Gamemode.sandbox);
        world.loadMap(m,r);
        if ((content.unit("dp-apex").range > 100*tilesize) != duel)
            throw new AssertionError("wrong balance profile");
        r.retainContentFields(state.rules);
        state.rules=r;
        System.out.println("LOAD "+m.plainName()+" assets="+state.data.getAllAssets().size+" units="+Groups.unit.size());
        if(world.isInvalidMap() || !state.data.getMissingAssets().isEmpty() || world.width()!=384 ||
            !r.possessionAllowed || r.waveTimer || r.waveSending || r.canGameOver) throw new AssertionError("invalid rules or assets "+world.isInvalidMap()+" "+state.data.getMissingAssets()+" "+JsonIO.write(r));
        for(var a:state.data.getContent()) if(a.errored) throw new AssertionError(a.name);
        logic.play();
        var core=UnitTypes.alpha.spawn(Team.sharded,52*8,136*8);
        player.team(Team.sharded);
        player.unit(core);
        player.set(core);
        player.add();
        player.locale="zh_CN";
        state.set(GameState.State.playing);
        Time.setDeltaProvider(()->1);
        Core.settings.put("bloom",false);
        Core.settings.put("animatedwater",false);
        Core.settings.put("pauseonminimize",false);
        renderer.animateShields=false;
        renderer.enableEffects=true;
    }
    @Override public void update(){
        if(!clientLoaded){super.update();return;}
        try{
            if(warmup==0) begin();
            int sequence = frame - (views.length-1)*12;
            if(sequence>=96){
                for(var u:Groups.unit) System.out.println(u.type.name+" "+u.x/8+","+u.y/8+" flag="+u.flag);
                logic.reset();
                editor.beginEdit(MapIO.createMap(output,true));
                if(world.width()!=384 || world.tile(52,136).block()!=Blocks.coreNucleus ||
                    !state.data.getMissingAssets().isEmpty()) throw new AssertionError("editor load");
                System.out.println("EDITOR PASS units="+Groups.unit.size()+" content="+state.data.getContent().size);
                System.exit(0);
            }
            var v=views[Math.min(frame/12,views.length-1)];
            // Exercise the actual at-sea switch on the loaded map, after saving it to disk.
            if(sequence==0){
                InputHandler.tileConfig(player,world.build(216,115),true);
                var dd=Groups.unit.find(u->u.type==content.unit("dp-flux") && u.team==Team.sharded);
                InputHandler.unitControl(player,dd);
                dd.set(222*tilesize,136*tilesize);
            }
            if(sequence==24){
                player.unit().aim(236*tilesize,136*tilesize);
                player.unit().controlWeapons(true);
            }
            if(sequence==29) player.unit().controlWeapons(false);
            float z=v.zoom;
            renderer.setScale(z);
            renderer.camerascale=z;
            Core.camera.position.set(v.x*8,v.y*8);
            Core.camera.resize(Core.graphics.getWidth()/z,Core.graphics.getHeight()/z);
            Core.camera.update();
            Time.delta=1;
            Core.assets.update();
            if(state.isPaused()) state.set(GameState.State.playing);
            logic.update();
            renderer.draw();
            Draw.flush();
            warmup++;
            if(frame==0 && (state.markers.get(430)==null || state.markers.get(501)==null)) {
                if(warmup>=300) {
                    for(int x : new int[]{32,34}){
                        var b=(LogicBuild)world.build(x,102);
                        System.err.println("processor "+x+" enabled="+b.enabled+" ipt="+b.ipt+" pc="+b.executor.counter.numval);
                    }
                    throw new AssertionError("missing range or port signage at tick "+state.tick);
                }
                return;
            }
            frame++;
            if((sequence<0 && frame%12==0) || sequence==56)
                ScreenUtils.saveScreenshot(shots.child(v.file+".png"));
            if(sequence==95){
                var screen=Groups.unit.find(u->u.flag==434);
                var bb=Groups.unit.find(u->u.flag==431);
                if(screen==null || screen.mounts[8].totalShots+screen.mounts[9].totalShots==0 ||
                    bb==null || !bb.damaged()) throw new AssertionError("escort engagement failed");
                System.out.println("SCREEN hull HP "+bb.health);
            }
        }catch(Throwable e){
            e.printStackTrace();
            System.exit(1);
        }
    }
}

import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.Time;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.io.*;
import mindustry.maps.Map;
import mindustry.mod.data.*;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;

/** Build with the v160.8 client and matching Arc headless backend. See docs/issue-261. */
public class FirstStrike implements ApplicationListener {
    static final String NAME="DP-[#8abcd1]First [#FFB6C1]Strike [white]——先发制人（重置版）";
    static final String AUTHOR="Ili[#8abcd1]ary[#654321]艾铭[#6335F8]";
    static final String PATCH="patch-first-strike.json";
    static final String DESCRIPTION="""
        [#8abcd1]原子物态 3.3[]　·　先发制人（重置版）　｜　16 国争夺 87 区
        [accent]选择 PvP 模式。[]单人可玩。空国由世处指挥，有人加入即交还。
        [white]① 夺核[]　指挥星辉攻击灰圈内的中立核心，击破即占领。每国每种常规单位上限 3。战略导弹摧毁核心后只留中立核，第三国也能抢。保留飞地就能反击。
        [white]② 备战[]　地区每 10 秒交付物资。卸载器贴核，机械泵供油。钛井自动反导，进攻井由你接管或用逻辑指挥。开火后保持瞄准。
        [white]③ 越洋[]　两侧蓝箭头连接同一纬度。对岸目标在射程内时，来弹越界后有 2 秒进场时间。经纬需 12 热量、多诺莉安和浓缩钍。
        [white]④ 终局[]　最后存活一国获胜。也可拆掉进攻井，打开本国核心正北紧贴的开关。各国签约后停火 30 秒，再共同裁军 60 秒。南极可看演示。
        [lightgray]原图署名 Iliary 艾铭　·　地理原型 春日野悠《THEWORD 世界》
        [@pvpProtect=0][@noSkills][@banSkills][@disableSkill][banteam227]""";
    static final Path DIR=Path.of("tools/first_strike"), LOGIC=Path.of("scripts/first-strike");
    static String[] argv;
    static Fi file;
    static Globe globe;
    static void check(boolean pass,String why){if(!pass)throw new AssertionError(why);}
    static Block b(String id){return Globe.block(id);}
    static Item it(String name){
        var item=content.item(name);
        if(item==null)throw new IllegalArgumentException("Unknown item "+name);
        return item;
    }
    public static void main(String[] args){
        if(args.length<2)throw new IllegalArgumentException("FirstStrike build|check MAP [options]");
        argv=args;
        platform=new Platform(){};
        net=new mindustry.net.Net(args[0].equals("host") ? new mindustry.net.FirstStrikeLoopback() : platform.getNet());
        new HeadlessApplication(new FirstStrike(), e->{e.printStackTrace();System.exit(1);});
    }

    @Override public void init(){
        try{
            var work=Path.of(System.getProperty("firststrike.data","dist/261"));
            Core.settings.setDataDirectory(new Fi(work.resolve("headless-"+System.nanoTime()).toFile()));
            headless=true;
            loadLocales=false;
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            mods.loadModPatches();
            logic=new Logic();
            netServer=new NetServer();
            Core.graphics=new arc.mock.MockGraphics(){@Override public float getDeltaTime(){return 1f/60f;}};
            file=new Fi(Path.of(argv[1]).toAbsolutePath().toFile());
            globe=new Globe();
            if(argv[0].equals("host")){
                FirstStrikeHost.listen(Integer.parseInt(argv[2]));
                return;
            }
            if(argv[0].equals("build")) build();
            else FirstStrikeCheck.run(argv);
            System.exit(0);
        }catch(Throwable err){err.printStackTrace();System.exit(1);}
    }

    @Override public void update(){
        if(argv[0].equals("host"))FirstStrikeHost.tick();
    }

    /** Read the isolated pack prepared by run.ps1, then append the map-specific CP. */
    static void assets() throws Exception{
        var list=new Seq<DataAsset>();
        for(var kind:DataAssetType.all){
            Path dir=Path.of(System.getProperty("firststrike.data"),"assets",kind.folder);
            if(!Files.exists(dir))continue;
            try(var paths=Files.walk(dir)){
                // Keep large Vorbis files last so their setup packets remain in
                // the outer DEFLATE window. All encoded audio stays byte-identical.
                Comparator<Path> order=Comparator.naturalOrder();
                if(kind==DataAssetType.sound)order=Comparator
                    .comparing((Path p)->p.toString().endsWith(".ogg"))
                    .thenComparingLong(p->p.toFile().length()).thenComparing(order);
                for(var p:paths.filter(Files::isRegularFile).sorted(order).toList()){
                    var f=new Fi(p.toFile());
                    if(!kind.extensions.contains(f.extension()))continue;
                    if(kind==DataAssetType.content){
                        boolean found=false;
                        for(var type:ContentAsset.loadableContent){
                            var folder=switch(type){case status -> "statuses"; case weather -> "weather"; default -> type.name()+"s";};
                            if(folder.equals(f.parent().name())){
                                list.add(new ContentAsset(f.name(),type,Files.readString(p)));
                                found=true;
                                break;
                            }
                        }
                        check(found,p.toString());
                    }else{
                        var a=kind.create();
                        a.readFromZip(dir.relativize(p).toString().replace('\\','/'),f);
                        list.add(a);
                    }
                }
            }
        }
        // This local status cannot substitute for the game's disarmed effect,
        // to which Oblivion is immune. The globe processor uses it only at expiry.
        String safety="first-strike-safe.json";
        list.add(new ContentAsset(safety,mindustry.ctype.ContentType.status,Files.readString(DIR.resolve(safety))));
        var patch=new PatchAsset(Files.readString(DIR.resolve(PATCH)));
        patch.setPath(PATCH);
        list.add(patch);
        state.data.load(list);
        verifyAssets();
    }

    static void verifyAssets(){
        check(state.data.getMissingAssets().isEmpty(),"Missing embedded assets "+state.data.getMissingAssets());
        for(var p:state.data.getPatches())check(!p.error&&p.warnings.isEmpty(),p.path+" "+p.warnings);
        for(var a:state.data.getContent())check(!a.errored && !a.content.hasErrored(),a.path+" "+a.warnings);
        check(state.data.getPatches().contains(p->p.path.endsWith(PATCH)),"Local CP missing");
        System.out.println("Assets "+state.data.getAllAssets().size+" patches "+state.data.getPatches().size);
    }

    static Rules rules(){
        Rules r=Gamemode.pvp.apply(new Rules());
        r.pvp=r.attackMode=r.coreCapture=r.possessionAllowed=r.polygonCoreProtection=true;
        // Server autoPause may precede the very first world-processor frame.
        // Economy / treaty reopen vanilla victory only after settlement.
        r.canGameOver=false;
        r.fire=r.damageExplosions=r.coreDestroyClear=r.waves=r.waveTimer=r.waveSending=false;
        // Immediate core-change cleanup also disbands a country during
        // autoPause. Economy and globe retire confirmed defeats instead.
        r.cleanupDeadTeams=false;
        r.pvpAutoPause=r.derelictRepair=r.ghostBlocks=r.unitCapVariable=false;
        r.logicUnitControl=r.allowCoreUnloaders=r.hideBannedBlocks=r.blockWhitelist=true;
        r.allowEditWorldProcessors=r.allowEnvironmentDeconstruct=false;
        // Opt-in for the server-side exception. Vanilla and unmodified Wayzer ignore this tag.
        r.tags.put("as261-empty-teams","world-ai-v1");
        r.tags.put("@pvpProtect","0");
        r.unitCap=3;
        r.unitCostMultiplier=.1f;
        r.unitMineSpeedMultiplier=2;
        r.unitCrashDamageMultiplier=0;
        r.blockHealthMultiplier=100;
        r.deconstructRefundMultiplier=.5f;
        r.enemyCoreBuildRadius=0;
        r.solarMultiplier=1.5f;
        r.waveTeam=Team.get(255);
        r.spawns.clear(); r.weather.clear();
        r.loadout.clear();
        r.loadout.addAll(ItemStack.with(Items.copper,2400,Items.lead,2750,Items.graphite,1400,
            Items.silicon,1300,Items.titanium,1150,Items.metaglass,750,Items.thorium,550,Items.plastanium,850,
            Items.coal,500,Items.sand,500,Items.surgeAlloy,100,Items.phaseFabric,100,it("dp-crystal-thorium"),65));
        for(int i=0;i<256;i++){
            if(i>17&&i!=226&&i!=227)continue;
            var t=r.teams.get(Team.get(i));
            t.aiCoreSpawn=t.rtsAi=t.buildAi=t.prebuildAi=t.cheat=t.infiniteResources=false;
            // A neutral Shard has 259 effective HP. A held core keeps the nuclear-war 100x multiplier.
            if(i==0)t.blockHealthMultiplier=.00140f;
            if(i==226||i==227)t.blockHealthMultiplier=10000;
        }
        r.bannedBlocks.clear();
        // A positive list keeps new transport, core and launch mechanics out until reviewed.
        String allow="""
            conveyor titanium-conveyor plastanium-conveyor armored-conveyor bridge-conveyor phase-conveyor
            junction router distributor sorter inverted-sorter overflow-gate underflow-gate unloader container vault
            mechanical-pump rotary-pump impulse-pump conduit pulse-conduit plated-conduit liquid-router liquid-container
            liquid-tank liquid-junction bridge-conduit phase-conduit water-extractor oil-extractor
            mechanical-drill pneumatic-drill laser-drill blast-drill cultivator spore-press coal-centrifuge
            graphite-press multi-press silicon-smelter silicon-crucible kiln plastanium-compressor phase-weaver
            surge-smelter cryofluid-mixer pyratite-mixer blast-mixer melter separator disassembler pulverizer
            power-node power-node-large surge-tower battery battery-large solar-panel solar-panel-large
            combustion-generator steam-generator differential-generator rtg-generator thorium-reactor
            copper-wall copper-wall-large titanium-wall titanium-wall-large plastanium-wall plastanium-wall-large
            thorium-wall thorium-wall-large phase-wall phase-wall-large surge-wall surge-wall-large door door-large
            duo scatter scorch hail wave lancer arc parallax swarmer salvo fuse ripple cyclone segment tsunami
            spectre meltdown foreshadow mender mend-projector force-projector repair-point
            ground-factory air-factory naval-factory additive-reconstructor multiplicative-reconstructor
            payload-conveyor payload-router message switch micro-processor logic-processor hyper-processor
            memory-cell memory-bank logic-display large-logic-display illuminator
            dp-peregrine dp-meridian dp-emagnetic-concentrator dp-atomic-transmutator dp-doralian-melter
            dp-crystal-thorium-wall dp-lead-wall dp-radioactive-bore dp-spcific-reconstructor
            dp-micro-electricity-heater dp-phonon-waveguide dp-combustion-boiler dp-heat-exchanger
            dp-steam-router dp-copper-junction dp-thermal-steamgenerator dp-stirling-generator dp-current-generator
            dp-solar-collector dp-highpress-tank dp-annealing dp-station-radar
            """;
        for(var id:allow.strip().split("\\s+"))r.bannedBlocks.add(b(id));
        for(String id:List.of("dp-aleph","dp-bet","dp-gimel")){
            var unit=content.unit(id);
            check(unit!=null,"Missing mobile core "+id);
            r.bannedUnits.add(unit);
        }
        return r;
    }

    static Building place(int x,int y,Block block,int team){
        var tile=world.tile(x,y);
        check(tile!=null && tile.block()==air,"Occupied "+x+","+y+" for "+block+" "+tile);
        tile.setBlock(block,Team.get(team));
        return tile.build;
    }
    static void messageAt(int x,int y,String text){
        var note=(MessageBuild)place(x,y,worldMessage,1);
        note.message.setLength(0);
        note.message.append(text);
    }

    static void mount(Globe.Region r,boolean defense){
        int side=defense?-1:1, a=r.radius();
        int u=r.x()+side*(a+1), y=r.y(), x=u+(defense?-3:2);
        var feeder=(UnloaderBuild)place(u,y,unloader,r.team());
        feeder.sortItem=defense?Items.titanium:it("dp-crystal-thorium");
        feeder.enabled=false;
        place(x,y,b("dp-peregrine"),r.team());
        place(x,y+3,mechanicalPump,r.team());
        place(x+1,y+3,mechanicalPump,r.team());
    }
    static void cities(){
        for(var r:globe.regions){
            place(r.x(),r.y(),r.capital()?coreNucleus:coreShard,r.team());
            if(!r.capital()) continue;
            if(r.armed())mount(r,false);
            else mount(r,true);
            place(r.x(),r.y()+3,switchBlock,r.team()).enabled=false;
        }
    }

    static void build() throws Exception{
        logic.reset();
        assets();
        state.rules=rules();
        world.beginMapLoad();
        world.resize(Globe.W,Globe.H).fill();
        globe.draw();
        cities();
        Antarctic.install();
        world.endMapLoad();
        Programs.install();
        var tags=new StringMap();
        tags.put("name",NAME);
        tags.put("description",DESCRIPTION);
        tags.put("author",AUTHOR);
        tags.put("genfilters","[]");
        tags.put("rules",JsonIO.write(state.rules));
        var temp=file.sibling(file.name()+".building");
        MapIO.writeMap(temp,new Map(tags),true);
        Files.move(temp.file().toPath(),file.file().toPath(),StandardCopyOption.REPLACE_EXISTING);
        System.out.println("Wrote "+file+" "+file.length()+" B");
    }
}

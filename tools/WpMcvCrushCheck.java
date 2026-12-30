import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.*;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.MapIO;
import mindustry.net.Net;
import mindustry.logic.LExecutor;
import mindustry.logic.LAccess;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import static mindustry.Vars.*;

/**
 * Run from a scratch directory with the v160.8 core and server classpath.
 * WpMcvCrushCheck RADIATION.msav ORIGINAL.mlog CANDIDATE.mlog [ticks|--clearance]
 * Loads the four-team Radiation map into memory and simulates a server at
 * 60 ticks/s. Counts LogicExplosionCallPacket sends before client fan-out.
 * Use a v2.7 original for strict timing and damage parity. Older unfiltered
 * references still run the historical damage and kill-time comparisons.
 */
public class WpMcvCrushCheck implements ApplicationListener {
    static String[] args;
    static final int X=80, Y=120;
    static final Team friend=Team.sharded, foe=Team.get(14);
    static final String[] vehicles={"dp-aleph","dp-bet","dp-gimel"};
    static int duration=600;
    static boolean clearance;
    static Capture capture;
    LogicBuild wp;
    static class Capture extends Net {
        boolean running;
        int total, peak, tick;
        double raw;
        Capture(){super(null);}
        public boolean server(){return running;}
        public boolean active(){return running;}
        public boolean client(){return false;}
        public void send(Object o,boolean reliable){
            if (!running || !(o instanceof LogicExplosionCallPacket p)) return;
            check(!reliable && p.team==friend && p.radius==tilesize && p.ground && !p.air &&
                !p.pierce && !p.effect,"unexpected explosion parameters");
            check(p.damage>=0 && p.damage<=125,"invalid elapsed-time damage "+p.damage);
            raw+=p.damage;
            total++;
            peak=Math.max(peak,++tick);
        }
        void resetCounts(){total=peak=tick=0;raw=0;}
    }
    static void check(boolean condition,String msg){if (!condition) throw new AssertionError(msg);}
    static class App extends HeadlessApplication {
        App(){super(new WpMcvCrushCheck(),e->{e.printStackTrace();System.exit(1);});}
        void posted(){runnables.run();}
    }
    public static void main(String[] argv) {
        if(argv.length<3 || argv.length>4) throw new IllegalArgumentException("MAP ORIGINAL CANDIDATE [ticks|--clearance]");
        clearance=argv.length==4 && argv[3].equals("--clearance");
        if(argv.length==4 && !clearance)duration=Integer.parseInt(argv[3]);
        check(duration>=600,"requires at least 600 ticks per test");
        args=argv;
        platform=new Platform(){};
        net=capture=new Capture();
        new App();
    }
    public void init(){
        try {
            Core.settings.setDataDirectory(Core.files.local("dist/wp-crush-"+System.nanoTime()));
            loadLocales=false;
            headless=true;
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
            var map=MapIO.createMap(new Fi(Path.of(args[0]).toAbsolutePath().toFile()), true);
            var rules=map.rules();
            world.loadMap(map,rules);
            state.rules=rules;
            logic.play();
            Core.graphics=new arc.mock.MockGraphics(){public float getDeltaTime(){return 1f/60f;}};
            wp=(LogicBuild)world.build(0,0);
            check(wp.enabled && wp.code.contains("@dp-aleph"),"requires Radiation Sickness");
            for(int i=X-10;i<=X+30;i++) for(int j=Y-10;j<=Y+10;j++){
                world.tile(i,j).setBlock(Blocks.air);
                world.tile(i,j).setFloor(Blocks.stone.asFloor());
            }
            for(int n=0;n<120;n++) tick();
            var oldCode=Files.readString(Path.of(args[1]));
            var newCode=Files.readString(Path.of(args[2]));
            if(clearance){
                for(int tier=0;tier<vehicles.length;tier++)
                    for(String mode:List.of("ground","south","edge","outside","stuck","player","convoy","air","enemy",
                            "blocked","wallExit","deepExit"))
                        clearance(newCode,tier,mode);
                System.out.println("PASS three tiers of friendly clearance");
                System.exit(0);
            }
            boolean strict=oldCode.contains("jump deploy_test_tile equal crush.tick @tick");
            System.out.println("Ticks per run: "+duration);
            for(String id:vehicles)for(String scenario:List.of("empty","moving","edge","large","wall","ally",
                    "neighbor","contact","driveUnit","driveWall","kill")){
                var key=id+" "+scenario;
                var before=run(id,scenario,oldCode,false);
                var after=run(id,scenario,newCode,false);
                var replay=run(id,scenario,newCode,true);
                System.out.printf(Locale.ROOT,"%s packets %d -> %d (unfiltered %d) peak %d -> %d scans %d -> %d hp lost %.2f -> %.2f (unfiltered %.2f) kill %d -> %d%n",
                    key,before.packets,after.packets,replay.packets,before.peak,after.peak,before.scans,after.scans,
                    before.damage,after.damage,replay.damage,before.kill,after.kill);
                check(Arrays.equals(after.loss,replay.loss) && after.kill==replay.kill && after.scans==replay.scans,
                    key+" missed damage while filtering");
                if(strict)check(Arrays.equals(before.loss,after.loss) && before.kill==after.kill &&
                    before.scans==after.scans && before.packets==after.packets && before.peak==after.peak &&
                    before.raw==after.raw,key+" changed pulse timing or damage");
                // Since v2.7 the reference may also suppress empty-tile broadcasts.
                check(before.scans>0 && replay.packets>0 && after.scans>0,key+" inactive");
                if(List.of("empty","moving","neighbor").contains(scenario))
                    check(after.packets==0,key+" unnecessary broadcast");
                if(List.of("empty","moving","neighbor","ally").contains(scenario))
                    check(before.damage==0 && after.damage==0,key+" unexpected damage");
                else check(before.damage>0 && after.damage>0,key+" no damage");
                // Independent natural runs can sample a moving edge one pulse
                // earlier or later. One raw pulse is capped at 500 * 0.25.
                check(Math.abs(before.damage-after.damage)<=0.05f*before.damage+125f,key+" damage drift");
                if(scenario.equals("kill"))check(before.kill>0 && after.kill>0 &&
                    Math.abs(before.kill-after.kill)<=duration/before.scans,key+" delayed or missed kill");
            }
            for(int i=0;i<vehicles.length;i++){
                int side=3+i,limit=side-2;
                Stats single=null;
                for(int width=1;width<=limit+1;width++){
                    boolean allowed=width<=limit;
                    String key=vehicles[i]+" enemy wall "+width;
                    var result=run(vehicles[i],"enemy"+width,newCode,false);
                    System.out.printf(Locale.ROOT,"%s limit=%d packets=%d scans=%d raw=%.1f lost=%.1f%n",
                        key,limit,result.packets,result.scans,result.raw,result.damage);
                    check(result.scans>0,key+" inactive");
                    if(allowed){
                        check(result.damage>0,key+" not damaged");
                        check(Math.abs(result.packets-result.scans)<=1,key+" missing edge pulse");
                        // Multi-tile buildings can attenuate damage themselves.
                        // Compare the unmodified explosion input at one contact.
                        if(width==1)single=result;
                        else check(result.packets==single.packets && result.raw==single.raw,key+" changed raw damage");
                    }else{
                        check(result.damage==0 && result.packets==0,key+" exceeds tier limit");
                    }
                }
                var ally=run(vehicles[i],"friendly"+limit,newCode,false);
                check(ally.packets>0 && ally.damage==0,vehicles[i]+" friendly wall");
            }
            System.out.println("PASS empty suppression, movement, unit damage and tiered building limits, strict="+strict);
            System.exit(0);
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
    }
    void tick(){
        Time.delta=1;
        capture.tick=0;
        logic.update();
        ((App)Core.app).posted();
    }

    // Exercise a real player hold and the normal index rebuild. Follow the
    // velocity writes directly so ordinary movement, drag or combat knockback
    // cannot be mistaken for a push by the MCV.
    void clearance(String code,int tier,String mode){
        String key=vehicles[tier]+" "+mode;
        wp.updateCode(code,false,null);
        wp.ipt=50;
        wp.executor.counter.numval=0;
        wp.accumulator=0;
        for(int n=0;n<120;n++)tick();
        var core=List.of(Blocks.coreShard,Blocks.coreFoundation,Blocks.coreNucleus).get(tier);
        float cx=(X+(core.size%2==0?0.5f:0))*tilesize;
        float cy=(Y+(core.size%2==0?0.5f:0))*tilesize;
        float edge=cx+core.size*tilesize/2f;
        boolean player=mode.equals("player"),stuck=mode.equals("stuck"),convoy=mode.equals("convoy");
        boolean enemy=mode.equals("enemy"),air=mode.equals("air");
        boolean south=mode.equals("south"),blocked=mode.equals("blocked");
        boolean unsafe=mode.equals("wallExit")||mode.equals("deepExit");
        boolean movable=mode.equals("ground")||mode.equals("edge")||stuck||south||blocked||unsafe;
        boolean waitForExit=stuck||player||convoy;
        var car=content.unit(vehicles[tier]).spawn(friend,(X-2)*tilesize,Y*tilesize);
        var driver=Player.create();
        driver.team(friend);
        driver.unit(car);
        driver.set(car);
        driver.add();
        var type=air?UnitTypes.flare:convoy?content.unit("dp-aleph"):UnitTypes.dagger;
        float x=switch(mode){
            case "edge" -> edge+type.hitSize/2f-0.5f;
            case "outside" -> edge+type.hitSize/2f+1f;
            case "south" -> cx;
            default -> cx+0.5f*tilesize;
        };
        float y=south?cy-tilesize*0.5f:cy;
        var other=type.spawn(enemy?foe:friend,x,y);
        var second=Player.create();
        if(player){
            second.team(friend);
            second.unit(other);
            second.set(other);
            second.add();
        }else if(convoy){
            var ai=new mindustry.ai.types.LogicAI();
            ai.controller=wp;
            ai.controlTimer=1000;
            other.controller(ai);
        }else if(enemy)other.apply(mindustry.content.StatusEffects.disarmed,1000f);
        int[] writes={0};
        var instructions=wp.executor.instructions;
        for(int i=0;i<instructions.length;i++)if(instructions[i] instanceof LExecutor.SetPropI prop){
            instructions[i]=ex->{
                if(prop.of.obj()==other){
                    var attr=prop.type.obj();
                    check(south ? attr==LAccess.velocityY && prop.value.num()<0 :
                        attr==LAccess.velocityX && prop.value.num()>0,key+" unexpected property "+attr);
                    check(Math.abs(prop.value.num())<=12,key+" excessive shove");
                    writes[0]++;
                }
                prop.run(ex);
            };
        }
        var pad=world.tile(X,Y);
        var obstruction=world.tile(X+1,Y-1);
        var exit=world.tile(X+core.size/2+1,Math.round(cy/tilesize));
        if(blocked)obstruction.setBlock(Blocks.copperWall,friend);
        if(mode.equals("wallExit"))exit.setBlock(Blocks.copperWall,friend);
        if(mode.equals("deepExit"))exit.setFloor(Blocks.deepwater.asFloor());
        capture.resetCounts();
        capture.running=true;
        int t=-100;
        for(;t<420 && pad.block()!=core;t++){
            check(!car.dead && driver.unit()==car && !state.gameOver,key+" lost driver at "+t);
            boolean pin=waitForExit && t<150;
            if(pin||enemy||t<0){
                other.set(x,y);
                other.vel.setZero();
                other.snapInterpolation();
            }
            if(blocked && t==150)obstruction.setAir();
            if(unsafe && t==150){
                exit.setAir();
                exit.setFloor(Blocks.stone.asFloor());
            }
            if(waitForExit && t==150){
                check(pad.block()==Blocks.air && other.isValid(),key+" built while occupied");
                other.set(edge+6*tilesize,cy);
                other.vel.setZero();
                other.snapInterpolation();
            }
            if(enemy)other.health=10000;
            driver.mouseX=cx;
            driver.mouseY=cy;
            driver.shooting=t>=0;
            car.aim(cx,cy);
            car.controlWeapons(driver.shooting);
            tick();
            if(t<0||!movable||((blocked||unsafe) && t<150))check(writes[0]==0,key+" unexpected push at "+t);
            if(pin||(unsafe && t<150))check(pad.block()==Blocks.air,key+" built while occupied");
            if(!enemy)check(other.isValid(),key+" occupant died at "+t);
        }
        check(pad.block()==core && pad.team()==friend && t>=60,key+" failed to deploy after "+t);
        if(waitForExit)check(t>=150 && t<210,key+" failed to keep completed hold at "+t);
        if(blocked)check(t>=210,key+" counted blocked time");
        float distance=south?cy-other.y:other.x-cx;
        if(movable)check(writes[0]>0 && distance-other.hitSize/2f>=edge-cx-0.01f,key+" failed to clear");
        if(enemy)check(capture.total>0,key+" lost enemy crush");
        System.out.println("PASS "+key+" pushes="+writes[0]+" deployed="+t);
        capture.running=false;
        driver.remove();
        if(player)second.remove();
        if(other.isAdded())other.remove();
        pad.setAir();
    }
    // Run the same candidate once more with the original explosion restored on
    // every fresh empty result. Executing the original instruction inline keeps
    // exactly the same per-tick positions, scan timing and elapsed-time damage.
    void unfiltered(String code){
        var instructions=wp.executor.instructions;
        var lines=code.lines().map(String::strip).filter(s->!s.isEmpty() && !s.startsWith("#") && !s.endsWith(":")).toList();
        check(lines.size()==instructions.length,"compiled length");
        int skip=lines.indexOf("jump deploy_test_tile equal crush.tick @tick");
        int pulse=lines.indexOf("explosion i.team x.check y.check 1 Crush.damage crushAir? crushGround? false 0");
        check(skip>=0 && pulse>=0,"missing pulse");
        var jump=(LExecutor.JumpI)instructions[skip];
        var blast=(LExecutor.ExplosionI)instructions[pulse];
        instructions[skip]=ex->{
            jump.run(ex);
            if(ex.counter.numi()==jump.address)blast.run(ex);
        };
    }

    record Stats(int packets,int peak,int scans,float damage,float[] loss,int kill,double raw){}
    Stats run(String id,String scenario,String code,boolean replay){
        // @time = state.tick / 60 * 1000. Start at the same host tick to
        // compare the same floating-point boundaries of 500 ms probes.
        state.tick=120;
        wp.updateCode(code,false,null);
        if(replay)unfiltered(code);
        wp.ipt=50;
        wp.executor.counter.numval=0;
        wp.accumulator=0;
        for(int n=0;n<120;n++)tick();
        boolean drive=scenario.equals("moving") || scenario.startsWith("drive");
        boolean kill=scenario.equals("kill");
        var car=content.unit(id).spawn(friend,X*tilesize,Y*tilesize);
        var driver=Player.create();
        driver.team(friend);
        driver.unit(car);
        driver.set(car);
        driver.add();
        // Team 14 is outside the processor's player loop. Put the hitbox
        // 0.25 world units inside the outermost pulse with its center outside.
        int right=X+(id.equals("dp-aleph")?1:2);
        Unit target=null;
        Building wall=null;
        float targetX=X*tilesize;
        if(List.of("edge","large","ally","contact","driveUnit","kill").contains(scenario)){
            var kind=List.of("large","contact").contains(scenario)?UnitTypes.reign:UnitTypes.dagger;
            if(scenario.equals("driveUnit"))targetX=(X+5)*tilesize;
            if(List.of("edge","large","ally").contains(scenario))
                targetX=(right+1)*tilesize+kind.hitSize/2f-0.25f;
            target=kind.spawn(scenario.equals("ally")?friend:foe,targetX,Y*tilesize);
            target.apply(mindustry.content.StatusEffects.disarmed,duration+60f);
            if(kill)target.health=1800;
        }
        if(List.of("wall","neighbor","driveWall").contains(scenario)){
            boolean neighbor=scenario.equals("neighbor");
            int tile=scenario.equals("driveWall")?X+5:neighbor?right+1:right;
            int row=scenario.equals("driveWall")?Y+1:Y;
            world.tile(tile,row).setBlock(neighbor?Blocks.copperWallLarge:Blocks.copperWall,foe);
            wall=world.build(tile,row);
            check(wall!=null && (!neighbor || world.build(right,Y)==null),"invalid wall fixture");
        }
        if(scenario.startsWith("enemy") || scenario.startsWith("friendly")){
            int width=Integer.parseInt(scenario.substring(scenario.length()-1));
            var block=switch(width){
                case 1 -> Blocks.scrapWall;
                case 2 -> Blocks.scrapWallLarge;
                case 3 -> Blocks.scrapWallHuge;
                case 4 -> Blocks.scrapWallGigantic;
                default -> throw new AssertionError("invalid width "+width);
            };
            // The wall reaches one outer corner. Placing it over the
            // driver instead would let the engine kill the moving unit.
            int anchor=right+(width-1)/2;
            world.tile(anchor,anchor-X+Y).setBlock(block,scenario.startsWith("friendly")?friend:foe);
            wall=world.build(right,right-X+Y);
            check(wall!=null && wall.block.size==width && wall.block.solid,"invalid "+scenario);
        }
        capture.resetCounts();
        capture.running=true;
        float damage=0;
        int died=-1;
        var loss=new float[duration];
        int frame=wp.executor.optionalVar("frame").numi();
        for(int i=0;i<loss.length;i++){
            check(driver.unit()==car && !car.dead && !state.gameOver,"lost control in "+scenario+" at "+i);
            // Move at a constant speed on each leg of a 10-tile route, no teleport on reversal.
            float x=(X+(drive?(120-Math.abs(i%240-120))/12f:0))*tilesize;
            car.set(x,Y*tilesize);
            car.snapInterpolation();
            driver.set(car);
            car.vel.setZero();
            car.health=100000;
            driver.mouseX=x;
            driver.mouseY=Y*tilesize;
            driver.shooting=false;
            car.aim(driver.mouseX,driver.mouseY);
            car.controlWeapons(false);
            float hp=0;
            if(target!=null && died<0){
                target.set(targetX,Y*tilesize);
                target.snapInterpolation();
                target.vel.setZero();
                // Keep sustained-contact targets alive between pulses.
                // Only the kill scenario drains a finite health pool.
                if(!kill)target.health=10000;
                hp=target.health;
            }
            if(wall!=null)wall.health=10000;
            tick();
            if(target!=null && died<0){
                loss[i]=hp-Math.max(0,target.health);
                if(target.dead || !target.isAdded())died=i+1;
            }
            if(wall!=null)loss[i]=10000-wall.health;
            damage+=loss[i];
        }
        int frames=wp.executor.optionalVar("frame").numi()-frame;
        capture.running=false;
        driver.remove();
        car.remove();
        if(target!=null && died<0)target.remove();
        if(wall!=null)wall.tile.setAir();
        return new Stats(capture.total,capture.peak,frames,damage,loss,died,capture.raw);
    }
}

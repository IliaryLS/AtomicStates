import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.util.ScreenUtils;
import mindustry.ClientLauncher;
import arc.ApplicationListener;
import mindustry.gen.*;
import mindustry.core.NetClient;
import static mindustry.Vars.*;

/** A hidden desktop client with an isolated profile. The test match uses only loopback. */
public class FirstStrikePeer extends ClientLauncher {
    static Fi dir;
    static String seat;
    static int port,delay;
    static boolean peace,coast,defense,expiry;
    static int gx=301,gy=368,tx=FirstStrikeHost.tx,ty=FirstStrikeHost.ty;
    boolean travelled,incoming;
    double seenAt;
    double initialPayments=-1,lastChecked=-1;
    int stable;
    long started,last;
    int joined,successful,together;
    boolean connecting;
    double dual=-1;
    int handled,ballots,disarmedFrames;
    boolean sawDisarmament,guardDuty;
    final java.util.Set<Integer> heavyIds=new java.util.HashSet<>(), flashIds=new java.util.HashSet<>();
    boolean sawTi,sawLight;
    double lightTick;
    void expiryTest(){
        var wall=world.build(FirstStrikeHost.witnessX,FirstStrikeHost.witnessY);
        if(wall==null||wall.health!=wall.maxHealth||DefenseChecks.flashes()!=0)
            throw new AssertionError("Unexpected explosion on "+seat);
        if(Groups.unit.contains(u->u.team.id==16&&u.type.name.equals("dp-meridian-missile-oblivion"))){
            seenAt=state.tick;
        }else if(seenAt>0&&state.tick-seenAt>120){
            if(successful<90)throw new AssertionError("Missed restored world on "+seat);
            System.out.printf("PASS PEER %s saw restored Oblivion end at %.0f without blast or wall damage%n",seat,seenAt);
            System.exit(0);
        }
    }
    void airDefense(){
        for(var u:Groups.unit){
            if(u.team.id==5&&u.type.name.equals("dp-peregrine-missile-counterpoint")){
                if(!u.isMissile())throw new AssertionError("Old Counterpoint entity on "+seat);
                sawTi=true;
            }
            if(u.team.id!=16)continue;
            switch(u.type.name){
                case "dp-meridian-missile-oblivion" -> heavyIds.add(u.id);
                case "dp-meridian-oblivion-flash" -> {
                    if(heavyIds.size()!=2||!sawTi)throw new AssertionError("Burst during interception on "+seat);
                    flashIds.add(u.id);
                }
                case "dp-peregrine-missile-photolysis" -> {
                    if(!u.type.targetable)throw new AssertionError("Old Photolysis on "+seat);
                    lightTick=state.tick;
                    sawLight=true;
                }
            }
        }
        if(sawLight&&state.tick-lightTick>110){
            if(flashIds.size()!=1||heavyIds.size()!=2||successful<90)
                throw new AssertionError("Rounds="+heavyIds+" flashes="+flashIds+" mission="+successful);
            System.out.println("PASS PEER "+seat+" saw Counterpoint, two heavy rounds, one airburst and targetable Photolysis");
            System.exit(0);
        }
    }
    @Override public void add(ApplicationListener module){
        // Drive only the local player's normal control fields, before the ordinary client sync.
        if(module instanceof NetClient)super.add(new ApplicationListener(){
            @Override public void update(){
                if(dual<0||peace||defense||expiry||state.gameOver||!state.isGame()||player.dead())return;
                if(!seat.equals("Alpha")){
                    if(coast&&!travelled){
                        if(player.unit().x/8<200)travelled=true;
                        else player.unit().moveAt(new arc.math.geom.Vec2(player.unit().speed(),0));
                    }
                    return;
                }
                if(player.unit() instanceof BlockUnitc block&&block.tile()==world.build(gx,gy)){
                    player.unit().aimX=player.mouseX=tx*8;
                    player.unit().aimY=player.mouseY=ty*8;
                    player.unit().isShooting=player.shooting=true;
                    handled++;
                }else if(together%60==10){
                    var gun=(mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild)world.build(gx,gy);
                    System.out.println("PEER control "+gun+" from "+player.unit().type+" with players="+Groups.player.size());
                    if(gun!=null)Call.unitControl(player,gun.unit());
                }
            }
        });
        super.add(module);
    }
    public static void main(String[] args){
        dir=new Fi(args[0]);
        dir.mkdirs();
        seat=args[1];
        port=Integer.parseInt(args[2]);
        delay=Integer.parseInt(args[3]);
        peace=args.length>4&&args[4].equals("peace");
        coast=args.length>4&&args[4].equals("coast");
        defense=args.length>4&&args[4].equals("defense");
        expiry=args.length>4&&args[4].equals("expiry");
        if(coast){gx=86;gy=389;tx=602;ty=412;}
        System.setProperty("mindustry.data.dir",dir.child("home").absolutePath());
        var cfg=new SdlConfig();
        cfg.width=1104;
        cfg.height=700;
        cfg.disableAudio=false;
        cfg.initialVisible=false;
        cfg.vSyncEnabled=false;
        new SdlApplication(new FirstStrikePeer(),cfg);
    }
    @Override public void update(){
        super.update();
        if(!clientLoaded)return;
        try{
            var now=System.currentTimeMillis();
            if(started==0){
                started=now;
                player.name=seat;
                Core.settings.put("sfxvol",0);
                Core.settings.put("musicvol",0);
                Core.settings.put("ambientvol",0);
                Core.settings.put("pauseonminimize",false);
                Core.settings.put("fpscap",60);
                Core.settings.put("bloom",false);
            }
            if(!connecting&&now-started>=delay){
                connecting=true;
                netClient.beginConnecting();
                net.connect("127.0.0.1",port,()->System.out.println("PEER connected "+seat));
            }
            if(now-last>=2000){
                last=now;
                System.out.printf("PEER %s state=%s tick=%.0f width=%d team=%d net=%s markers=%d mission=%s%n",
                    seat,state.getState(),state.tick,world.width(),player.team().id,net.client(),state.markers.size(),state.rules.mission);
            }
            if(net.client()&&state.isGame()&&world.width()==750){
                joined++;
                if(joined==90){
                    FirstStrike.verifyAssets();
                    ScreenUtils.saveScreenshot(dir.child("arrival.png"));
                }
                String mission=state.rules.mission;
                boolean beta=seat.equals("Beta");
                String country=beta?(coast?"加拿大":"阿根廷"):peace?"印尼":coast?"西欧":"中国";
                int team=beta?(coast?11:16):peace?6:coast?3:2;
                if(mission!=null&&mission.contains(country)&&state.markers.has(2611000)&&player.team().id==team)successful++;
                if(Groups.player.size()==2){
                    together++;
                    if(dual<0)dual=state.tick;
                }
                if(defense&&together>0)airDefense();
                if(expiry&&together>0)expiryTest();
                if(peace && together>90 && !state.gameOver){
                    var sw=seat.equals("Alpha")?world.build(308,285):world.build(658,203);
                    if(sw!=null && !sw.enabled && together%60==45 && sw.team==player.team()){
                        Call.tileConfig(player,sw,true);
                        ballots++;
                    }
                    // One signatory remains on an interceptor when the agreement takes effect.
                    if(beta&&sawDisarmament&&player.team().id==16&&!player.dead()){
                        var gun=(mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild)world.build(652,200);
                        if(player.unit() instanceof BlockUnitc block && block.tile()==gun)guardDuty=true;
                        else if(together%60==10&&gun!=null&&gun.team==player.team())Call.unitControl(player,gun.unit());
                    }
                    if(mission!=null&&mission.contains("共同裁军")&&++disarmedFrames==60){
                        sawDisarmament=true;
                        ScreenUtils.saveScreenshot(dir.child("treaty.png"));
                    }
                }
                if(coast&&beta&&together>40){
                    double payments=FirstStrikeCheck.val(371,5,"payments");
                    if(initialPayments<0)initialPayments=payments;
                    else if(initialPayments!=payments)throw new AssertionError("Client executed server grants "+initialPayments+" -> "+payments);
                    if(travelled&&player.x/8<200&&state.tick>lastChecked+0.95){stable++;lastChecked=state.tick;}
                }
                if(coast&&together>90){
                    if(!incoming&&Groups.unit.contains(u->u.team.id==3&&u.x/8>520&&u.type.name.equals("dp-peregrine-missile-requiem"))){
                        incoming=true;
                        seenAt=state.tick;
                        ScreenUtils.saveScreenshot(dir.child("arrival-at-rim.png"));
                    }
                    if(together%300==0 && beta)
                        System.out.printf("COAST local pilot=%.1f/%.1f moved=%s%n",player.x/8,player.y/8,travelled);
                    if(incoming&&state.tick-seenAt>=420){
                        if(successful<180 || (beta?stable<120:handled==0))throw new AssertionError("Missing crossing on "+seat);
                        System.out.println("PASS PEER "+seat+" full natural opening, saw incoming round");
                        System.exit(0);
                    }
                }
                if(together==360)ScreenUtils.saveScreenshot(dir.child("play.png"));
                if(state.gameOver){
                    if(successful<90||joined<120||together<90)throw new AssertionError("Missing initial map state");
                    if(peace){
                        if(ballots==0||!sawDisarmament||(beta&&!guardDuty)||!state.won||player.team().id!=6)
                            throw new AssertionError("Peace team="+player.team()+" voted="+ballots+" disarmed="+sawDisarmament+" won="+state.won);
                    }else{
                        if(seat.equals("Alpha")&&handled==0)throw new AssertionError("No turret control");
                        if(state.won!=seat.equals("Alpha"))throw new AssertionError("Wrong result on "+seat);
                        if(world.build(FirstStrikeHost.tx,FirstStrikeHost.ty)!=null)throw new AssertionError("Target still present on "+seat);
                    }
                    ScreenUtils.saveScreenshot(dir.child("outcome.png"));
                    System.out.println("PASS PEER "+seat+" received world, local mission, markers, won="+state.won+" team="+player.team().id);
                    System.exit(0);
                }
            }
            if(joined>120&&!net.client())throw new AssertionError("Lost game connection");
            if(now-started>=(coast?262000:peace?186000:100000))throw new AssertionError("Match timeout");
        }catch(Throwable err){err.printStackTrace();System.exit(1);}
    }
}

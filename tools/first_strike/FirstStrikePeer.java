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
    static boolean peace,coast,defense,expiry,capture,reserve;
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
    boolean neutral;
    Building previousSite;
    void reserveTest(boolean beta){
        if(state.gameOver)throw new AssertionError("Premature victory "+seat);
        var capital=world.build(151,413);
        var site=world.build(578,327);
        if(dual<0)return;
        if(previousSite==null&&site!=null&&site.team.id==14)previousSite=site;
        // A faster peer may have already passed and disconnected.
        if(state.tick-dual<345)return;
        if(successful<90||capital==null||capital.team.id!=5||capital.health!=3493||
            site==null||site.team.id!=14||site.health!=3461||site==previousSite||
            (beta&&player.team().items().get(FirstStrike.it("dp-myriad-alloy"))!=18193))
            throw new AssertionError("Missing transfer on "+seat+" mission="+successful+
                " capital="+(capital==null?"none":capital.team.id+"/"+capital.health)+
                " site="+(site==null?"none":site.team.id+"/"+site.health)+" unchanged="+(site==previousSite)+
                " balance="+player.team().items().get(FirstStrike.it("dp-myriad-alloy")));
        ReserveChecks.mountAt(151,413,5,true);
        ReserveChecks.mountAt(578,327,14,false);
        System.out.printf("PASS PEER %s reserve takeover, country=%d health=%.1f AI health=%.1f balance=%d%n",
            seat,player.team().id,capital.health,site.health,player.team().items().get(FirstStrike.it("dp-myriad-alloy")));
        System.exit(0);
    }
    void captureTest(boolean beta){
        var c=world.build(296,368);
        if(c==null)return;
        if(c.team.id==0){
            neutral=true;
            if(!beta||handled>0)return;
            var fighter=Groups.unit.find(u->u.team==player.team()&&u.type==mindustry.content.UnitTypes.flare&&u.within(c,26*8));
            if(fighter==null)return;
            Call.commandUnits(player,new int[]{fighter.id},c,null,new arc.math.geom.Vec2(c.x,c.y),false,true);
            handled++;
            System.out.println("PEER order to attack neutral capital id="+fighter.id);
        }else if(c.team.id==16&&neutral&&++stable>=90){
            if(successful<90||state.gameOver||(beta&&handled!=1)||mindustry.game.Team.get(2).cores().size!=3)
                throw new AssertionError("Capture drift on "+seat);
            System.out.println("PASS PEER "+seat+" saw neutral capital, native capture, three surviving enclaves");
            System.exit(0);
        }
    }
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
                if(dual<0||peace||defense||expiry||capture||reserve||state.gameOver||!state.isGame()||player.dead())return;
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
        capture=args.length>4&&args[4].equals("capture");
        reserve=args.length>4&&args[4].equals("reserve");
        if(coast){gx=123;gy=224;tx=658;ty=200;}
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
                    ScenarioChecks.checkTextLayers();
                    ScreenUtils.saveScreenshot(dir.child("arrival.png"));
                }
                String mission=state.rules.mission;
                boolean beta=seat.equals("Beta");
                String country=beta?(reserve?"俄罗斯":peace?"印尼":"阿根廷"):peace?"阿根廷":coast?"南非":"中国";
                int team=beta?(reserve?5:peace?17:16):peace?16:coast?1:2;
                if(mission!=null&&mission.contains(country)&&state.markers.has(2611000)&&player.team().id==team)successful++;
                if(Groups.player.size()==2){
                    together++;
                    if(dual<0)dual=state.tick;
                }
                if(reserve)reserveTest(beta);
                if(defense&&together>0)airDefense();
                if(expiry&&together>0)expiryTest();
                if(capture&&together>0)captureTest(beta);
                if(peace && together>90 && !state.gameOver){
                    var sw=beta?world.build(308,285):world.build(658,203);
                    if(sw!=null && !sw.enabled && together%60==45 && sw.team==player.team()){
                        Call.tileConfig(player,sw,true);
                        ballots++;
                    }
                    // One signatory remains on an interceptor when the agreement takes effect.
                    if(beta&&sawDisarmament&&player.team().id==17&&!player.dead()){
                        var gun=(mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild)world.build(302,282);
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
                    if(!incoming&&Groups.unit.contains(u->u.team.id==1&&u.x/8>520&&u.type.name.equals("dp-peregrine-missile-requiem"))){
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
                        if(ballots==0||!sawDisarmament||(beta&&!guardDuty)||!state.won||player.team().id!=16)
                            throw new AssertionError("Peace team="+player.team()+" voted="+ballots+" disarmed="+sawDisarmament+" won="+state.won);
                    }else{
                        if(seat.equals("Alpha")&&handled==0)throw new AssertionError("No turret control");
                        if(state.won!=seat.equals("Alpha"))throw new AssertionError("Wrong result on "+seat);
                        var lastCore=world.build(FirstStrikeHost.tx,FirstStrikeHost.ty);
                        if(lastCore==null||lastCore.team.id!=0)throw new AssertionError("Missing neutral last core on "+seat);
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

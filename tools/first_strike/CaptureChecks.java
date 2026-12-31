import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.entities.Units;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import static mindustry.Vars.*;

/** Exercise v160.8 capture with actual unit weapons, native core damage and missile warheads. */
final class CaptureChecks extends FirstStrikeCheck {
    static Unit attack(int id,Building core){
        var fighter=UnitTypes.flare.spawn(Team.get(id),core.x,core.y-6*8);
        check(fighter.isCommandable(),"Flare must accept a player's order");
        fighter.command().commandTarget(core);
        return fighter;
    }
    static int waitFor(Building old,int id,int timeout){
        int elapsed=0;
        while(old.isValid() && elapsed<timeout){step(1);elapsed++;}
        var next=world.build(old.tileX(),old.tileY());
        check(next!=null&&old!=next&&next.team.id==id,"Expected capture by "+id+" instead of "+next+
            " after "+elapsed+" ticks, old hp="+old.health);
        return elapsed;
    }
    static void cap(){
        step(100);
        check(Team.neoplastic.ignoreUnitCap && Team.neoplastic.cores().isEmpty(),"Uncapped player team");
        // The standard surge submunition has a base-game network id. The map
        // disallows Scathe and uses the inert type only to observe actual impacts.
        var trace=content.unit("scathe-missile-surge-split");
        check(trace.weapons.isEmpty()&&trace.abilities.isEmpty()&&trace.speed==0&&trace.lifetime==48
            &&!trace.targetable&&!trace.hittable&&!trace.drawBody&&!trace.drawMinimap&&!trace.targetGround
            &&!state.rules.bannedBlocks.contains(Blocks.scathe)&&state.rules.blockWhitelist,"Armed impact trace");
        var craft=new java.util.LinkedHashSet<mindustry.type.UnitType>();
        for(var block:state.rules.bannedBlocks){
            if(block instanceof mindustry.world.blocks.units.UnitFactory f)
                for(var plan:f.plans)craft.add(plan.unit);
            if(block instanceof mindustry.world.blocks.units.Reconstructor f)
                for(var upgrade:f.upgrades)craft.add(upgrade[1]);
        }
        craft.removeIf(state.rules.bannedUnits::contains);
        for(var type:craft)check(type.useUnitCap,"Cap exemption on "+type.name);
        for(var type:new mindustry.type.UnitType[]{UnitTypes.alpha,UnitTypes.beta,UnitTypes.gamma})
            for(var weapon:type.weapons)check(weapon.bullet.buildingDamageMultiplier==0,"Drone capture "+type.name);
        System.out.printf("CAP %d factory and reconstructor outputs count toward limits, drones deal no building damage%n",craft.size());
        for(int id:Globe.TEAMS){
            var team=Team.get(id);
            var c=team.core();
            for(int i=0;i<3;i++){
                check(Units.canCreate(team,UnitTypes.flare),"Early cap for team "+id);
                UnitTypes.flare.spawn(team,c.x,c.y+4*8);
                step(1);
            }
            check(!Units.canCreate(team,UnitTypes.flare)&&Units.canCreate(team,UnitTypes.dagger),
                "Fourth Flare or independent type cap team "+id);
            for(String name:new String[]{"dp-peregrine-missile-requiem","dp-peregrine-missile-photolysis",
                "dp-peregrine-missile-counterpoint","dp-peregrine-missile-fractal","dp-meridian-missile-oblivion",
                "scathe-missile-surge-split"})check(!content.unit(name).useUnitCap,"Weapon counts against troop cap "+name);
        }
        System.out.println("CAP 16 countries: each can build three Flares, not a fourth, and still build Daggers");
    }

    static void territory(){
        step(120);
        var target=world.build(296,368);
        var owner=Team.get(2);
        int oldBases=owner.cores().size;
        var attacker=Team.get(3);
        int oldStock=attacker.core().items.get(Items.silicon);
        int oldCount=attacker.cores().size;
        target.health=150;
        burst("peregrine-missile-requiem",attacker,target);
        step(120);
        var ruin=world.build(296,368);
        check(!target.isValid()&&ruin.team==Team.derelict&&ruin.block==Blocks.coreNucleus,
            "A strike must leave a neutral capital");
        check(owner.cores().size==oldBases-1&&owner.cores().size>0&&num(1,401)==0&&num(1,509)>0,"Enclave");
        check(attacker.cores().size==oldCount&&attacker.core().items.get(Items.silicon)==oldStock,
            "A missile cannot take territory or drain the launcher's economy");
        var idle=UnitTypes.flare.spawn(Team.get(16),ruin.x,ruin.y-6*8);
        idle.controller(new NoAI());
        float life=ruin.health;
        step(960);
        check(ruin.isValid()&&ruin.team==Team.derelict&&ruin.health==life,"Parking is not an attack");
        idle.remove();
        // Capture should succeed even when the observer is paused.
        var regions=proc(370,5);
        regions.enabled=false;
        attack(16,ruin);
        int elapsed=waitFor(ruin,16,1800);
        var taken=(CoreBuild)world.build(296,368);
        check(taken.iframes>0&&num(1,401)==0,"Expected native capture with no processor");
        regions.enabled=true;
        step(60);
        check(taken.isValid()&&num(1,401)==16,"Third party capture not reflected in atlas");
        System.out.printf("CAPITAL lost=1 enclave=%d strikeStock=%d idle=960 thirdParty=16 assault=%.1fs%n",
            owner.cores().size,oldStock,elapsed/60f);
    }

    static Unit burst(String id,Team side,Building at){
        var unit=content.unit("dp-"+id).spawn(side,at.x,at.y);
        unit.controller(new NoAI());
        unit.vel.setZero();
        unit.rotation=0;
        if(!id.endsWith("fractal-core"))unit.damage(50000);
        return unit;
    }
    static void strikes() throws Exception{
        String[] kinds={"peregrine-missile-requiem","peregrine-missile-photolysis","peregrine-missile-fractal-core",
            "meridian-missile-oblivion","beam"};
        for(int i=0;i<kinds.length;i++){
            if(i>0){logic.reset();load();}
            step(90);
            var team=Team.get(17);
            var original=world.build(296,368);
            int count=team.cores().size;
            // Always include a non-firing ally nearby to distinguish a detonation from a garrison.
            var idle=UnitTypes.flare.spawn(team,original.x,original.y-7*8);
            idle.controller(new NoAI());
            original.health=2;
            if(kinds[i].equals("beam")){
                var type=content.unit("dp-peregrine-missile-photolysis");
                var round=type.spawn(team,original.x-80,original.y);
                round.controller(new NoAI());
                round.rotation=0;
                type.weapons.get(1).bullet.create(round,team,round.x,round.y,0);
            }else burst(kinds[i],team,original);
            // Run past the travelling ring and the entire 5080-tick EMP field.
            step(i==3?5500:360);
            var now=world.build(296,368);
            check(!original.isValid()&&now.team==Team.derelict&&num(1,401)==0
                &&team.cores().size==count&&val(370,5,"strikes")>0,"Strike captured a capital: "+kinds[i]);
            // The Antarctic demonstration fires independently for teams 226 and 227.
            check(!Groups.unit.contains(u->u.team==team&&u.type==content.unit("scathe-missile-surge-split")),"Leaked impact");
            System.out.println("IMPACT "+kinds[i]+" neutral, country "+team.id+" owns "+count);
        }
    }
    static void rings() throws Exception{
        var team=Team.get(17);
        for(int range:new int[]{21,41,63,74}){
            if(range!=21){logic.reset();load();}
            step(90);
            var target=world.build(296,368);
            target.health=.01f;
            int count=team.cores().size;
            var shot=content.unit("dp-meridian-missile-oblivion").spawn(team,target.x-range*8,target.y);
            shot.controller(new NoAI());
            shot.damage(50000);
            int elapsed=0;
            while(target.isValid()&&elapsed<345){step(1);elapsed++;}
            step(380);
            var now=world.build(296,368);
            System.out.printf("RING range=%d hit=%d owner=%d corrections=%.0f%n",range,elapsed,now.team.id,val(370,5,"strikes"));
            check(!target.isValid()&&now.team==Team.derelict&&team.cores().size==count,"Shock wave took district at "+range);
        }
    }

    static void crossfire() throws Exception{
        // A unit of the firing team must still be able to take a district
        // before the wave reaches it, and again after the front has passed.
        for(int elapsed:new int[]{3,218}){
            if(elapsed>3){logic.reset();load();}
            step(90);
            var team=Team.get(17);
            var target=world.build(296,368);
            var round=content.unit("dp-meridian-missile-oblivion").spawn(team,target.x-60*8,target.y);
            round.controller(new NoAI());
            round.damage(50000);
            step(elapsed);
            check(target.isValid(),"Shock wave unexpectedly destroyed the intact target");
            target.health=.01f;
            var walker=UnitTypes.dagger.spawn(team,target.x,target.y-4*8);
            walker.controller(new NoAI());
            var shell=walker.type.weapons.first().bullet;
            shell.create(walker,team,walker.x,walker.y,90);
            step(40);
            var owner=world.build(296,368).team;
            System.out.printf("CROSSFIRE t=%d owner=%d%n",elapsed,owner.id);
            check(owner==team&&num(1,401)==team.id,"Ordinary hit outside an advancing shock wave");
        }
    }

    static void patrol(){
        human(2);
        step(180);
        var craft=new java.util.LinkedHashSet<mindustry.type.UnitType>();
        for(var block:state.rules.bannedBlocks){
            if(block instanceof mindustry.world.blocks.units.UnitFactory f)
                for(var plan:f.plans)craft.add(plan.unit);
            if(block instanceof mindustry.world.blocks.units.Reconstructor f)
                for(var upgrade:f.upgrades)craft.add(upgrade[1]);
        }
        craft.removeIf(state.rules.bannedUnits::contains);
        for(var type:craft)check(type.useUnitCap,"Cap exemption on "+type.name);
        for(var type:new mindustry.type.UnitType[]{UnitTypes.alpha,UnitTypes.beta,UnitTypes.gamma})
            for(var weapon:type.weapons)check(weapon.bullet.buildingDamageMultiplier==0,"Drone capture "+type.name);
        System.out.printf("CAP %d factory and reconstructor outputs count toward limits, drones deal no building damage%n",craft.size());
        for(int id:Globe.TEAMS){
            var owner=Team.get(id);
            check(Groups.unit.count(u->u.team==owner&&u.type==UnitTypes.flare)==1,"Initial patrol for "+id);
            if(id!=2)check(MatchChecks.scout(id)!=null,"Missing AI Flare "+id);
        }
        var team=Team.get(17);
        MatchChecks.scout(17).kill();
        step(200);
        check(MatchChecks.scout(17)!=null,"Missing replacement pilot");
        MatchChecks.scout(17).kill();
        step(900);
        check(MatchChecks.scout(17)==null,"AI ignored its replacement cooldown");
        step(1450);
        check(MatchChecks.scout(17)!=null&&Groups.unit.count(u->u.team==team&&u.type==UnitTypes.flare)==1,
            "AI spawned duplicate Flares or failed to recover");
        System.out.println("PATROL 16 single opening Flares, paid replacement, cooldown and one recovered pilot");
    }

    // Exercise the engine's server-only branch in accelerated rounds. No
    // connections, peers or packets are simulated here. See FirstStrikeHost
    // for the separate real TCP/UDP test with two desktop clients.
    static mindustry.net.Net serverRules(){
        return new mindustry.net.Net(platform.getNet()){
            @Override public boolean server(){return true;}
            @Override public boolean active(){return true;}
            @Override public void send(Object message,boolean reliable){}
        };
    }

    static void settlement(boolean server){
        var previous=net;
        try{
            if(server)net=serverRules();
            human(2);
            human(16);
            var victor=Team.get(2);
            var defeated=Team.get(16);
            var finalCore=world.build(658,200);
            for(int id:Globe.TEAMS)if(id!=2)
                for(var c:Team.get(id).cores().copy())if(c!=finalCore)c.tile.setAir();
            step(120);
            check(!state.gameOver&&num(1,506)==2,"Last exchange fixture");
            // An outgoing weapon has a genuine moving ring. It should hit
            // an exposed neutral core only after the launch country falls.
            var remote=world.build(377,415);
            check(remote.team==Team.derelict,"Neutral late target");
            remote.health=.01f;
            var missile=content.unit("dp-meridian-missile-oblivion").spawn(defeated,remote.x+63*8,remote.y);
            missile.controller(new NoAI());
            missile.damage(50000);
            step(20);
            finalCore.health=1;
            burst("peregrine-missile-requiem",victor,finalCore);
            step(70);
            check(!state.gameOver&&world.build(658,200).team==Team.derelict&&remote.isValid(),
                "Premature settlement or strike annexation");
            step(155);
            check(!state.gameOver&&!remote.isValid()&&world.build(377,415).team==Team.derelict,
                "Last salvo reclaimed a district");
            step(300);
            check(state.gameOver&&victor.cores().size>0&&defeated.cores().isEmpty()&&num(1,506)==1,
                "Stale combatant at settlement");
            System.out.printf("SETTLEMENT server=%s alive=%d outgoing=neutral final=neutral over=true%n",server,num(1,506));
        }finally{net=previous;}
    }

    static void salvo(){
        step(90);
        // A simultaneous volley on 16 neutral Shards. Several explosions can also
        // hit the same district a second time through delayed fragments.
        var attacker=Team.get(2);
        int held=attacker.cores().size;
        for(int i=44;i<60;i++){
            var r=globe.regions.get(i);
            burst("peregrine-missile-requiem",attacker,world.build(r.x(),r.y()));
        }
        step(210);
        for(int i=44;i<60;i++){
            var r=globe.regions.get(i);
            check(world.build(r.x(),r.y()).team==Team.derelict && num(1,400+i)==0,"Salvo captured "+r);
        }
        check(held==attacker.cores().size && val(370,5,"strikes")>=16,"Rocket salvo changed the attacker's territory");
        System.out.printf("SALVO 16 simultaneous impacts: %.0f corrections, %d owned%n",val(370,5,"strikes"),held);
    }
    static void recover(){
        human(16);
        proc(369,4).enabled=false;
        step(100);
        Groups.unit.copy().each(u->{if(u.type==UnitTypes.flare)u.remove();});
        int i=44;
        var r=globe.regions.get(i);
        var site=world.build(r.x(),r.y());
        var craft=attack(16,site);
        step(200);
        check(site.team==Team.derelict&&site.health>0&&site.health<site.maxHealth,"Attack did not start");
        float health=site.health;
        int age=num(1,504);
        ScenarioChecks.roundTrip();
        check(num(1,504)==age&&num(1,500)==87,"Lost match clock or atlas");
        check(r.name().equals(cell(1,i+300).obj()),"Region name at load");
        if(Groups.player.find(p->p.team().id==16)==null)human(16);
        var restored=Groups.unit.getByID(craft.id);
        site=world.build(r.x(),r.y());
        check(restored!=null&&restored.team.id==16&&site.team==Team.derelict&&site.health==health,"Lost attack on load");
        restored.command().commandTarget(site);
        int spent=waitFor(site,16,900);
        step(45);
        check(num(1,400+i)==16&&num(1,504)>age,"Restored ownership or clock");
        System.out.printf("RESUME capture nation=16 hp=%.1f age=%d -> %d attack %.1fs%n",health,age,num(1,504),(200+spent)/60f);
    }
}

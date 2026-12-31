import arc.Core;
import arc.util.Time;
import java.util.*;
import mindustry.content.*;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.logic.*;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import static mindustry.Vars.*;

/** Fixtures exercise the loaded map and its processors, not a reimplementation of their rules. */
final class ScenarioChecks extends FirstStrikeCheck {
    static void checkTextLayers()throws ReflectiveOperationException{
        var layer=mindustry.game.MapObjectives.ObjectiveMarker.class.getDeclaredField("drawLayer");
        layer.setAccessible(true);
        int labels=0;
        for(var code:List.of(Antarctic.tutorial(),Antarctic.arrows())){
            for(String line:code.lines().toList()){
                if(!line.startsWith("makemarker text "))continue;
                int id=Integer.parseInt(line.split(" ")[2]);
                var marker=state.markers.get(id);
                check(marker instanceof mindustry.game.MapObjectives.TextMarker,"Missing text marker "+id);
                check(layer.getFloat(marker)==156f,"Text marker "+id+" on layer "+layer.getFloat(marker));
                labels++;
            }
        }
        check(labels>0,"No training labels");
        System.out.println("LABELS count="+labels+" layer=156");
    }

    static void layout()throws Exception{
        int cores=0,procs=0,cellCount=0,walls=0,notes=0;
        for(var tile:world.tiles){
            if(tile.block()==Blocks.worldProcessor)procs++;
            if(tile.block()==Blocks.worldCell)cellCount++;
            if(tile.block()==Blocks.worldMessage)notes++;
            if(tile.build!=null&&tile.build.tile==tile&&tile.block() instanceof mindustry.world.blocks.storage.CoreBlock)cores++;
            if(tile.x>=368&&tile.x<=382&&tile.y>=1&&tile.y<=6&&
                (tile.x==368||tile.x==382||tile.y==1||tile.y==6)){
                check(tile.block()==b("colored-wall")&&tile.extraData==0x89bcd1ff,"Polar wall "+tile);
                walls++;
            }
        }
        for(int[] p:new int[][]{{351,36},{425,42},{468,42}}){
            var t=world.tile(p[0],p[1]);
            check(t.block()==Blocks.air&&t.floor()==Blocks.ice&&t.overlay()==Blocks.air,"Ice "+t);
        }
        for(int x=312;x<=332;x++)for(int y=316;y<=336;y++){
            var tile=world.tile(x,y);
            check(tile.floor().isLiquid && tile.overlay()==Blocks.air && tile.block()==Blocks.air,"Open water "+tile);
        }
        boolean site=SiteMap.installed();
        check(cores==87 && procs==Programs.sources().size()+(site?1:0) && walls==38&&cellCount==9&&notes==3,"Map layout");
        var r=state.rules;
        var allowed=rules().bannedBlocks;
        check(r.pvp&&r.attackMode&&r.blockWhitelist&&r.coreCapture&&!r.coreDestroyClear,"Mode");
        check(r.blockHealthMultiplier==100 && r.unitCostMultiplier==.1f&&r.unitMineSpeedMultiplier==2,"Independent balance");
        check(r.teams.get(Team.derelict).blockHealthMultiplier==.00140f,"Neutral hit points");
        String title=state.map.name();
        check("world-ai-v1".equals(r.tags.get("as261-empty-teams"))
            &&(title.endsWith("——先发制人-Re")||title.endsWith("——先发制人（重置版）")),"Server exemption");
        check(r.tags.getInt("@pvpProtect",600)==0
            &&state.map.tags.get("description","").contains("[@pvpProtect=0]"),"PvP protection override");
        check(!r.unitCapVariable&&!r.disableUnitCap&&r.unitCap==3,"Fixed type cap");
        for(int i:Globe.TEAMS)check(mindustry.entities.Units.getCap(Team.get(i))==3,"Cap "+i);
        for(var block:content.blocks())check(r.isBanned(block)!=allowed.contains(block),"Whitelist "+block);
        for(String id:List.of("core-shard","core-foundation","core-nucleus","dp-core-marine","dp-warp-gate","dp-heavy-warp-gate","scathe"))
            check(r.isBanned(b(id)),"Unrestricted "+id);
        for(String id:List.of("dp-aleph","dp-bet","dp-gimel"))
            check(r.bannedUnits.contains(content.unit(id)),"Unrestricted vehicle "+id);
        for(String id:List.of("dp-peregrine","dp-meridian","dp-doralian-melter","dp-combustion-boiler","unloader","mechanical-pump","switch"))
            check(!r.isBanned(b(id)),"Unbuildable "+id);
        check(!r.bannedUnits.contains(UnitTypes.flare),"Unbuildable scout");
        for(var sector:globe.regions){
            var c=world.build(sector.x(),sector.y());
            check(c.team.id==sector.team()&&c.block==(sector.capital()?Blocks.coreNucleus:Blocks.coreShard),"Region "+sector);
        }
        step(450);
        if(site)verifyPrograms(false);
        checkTextLayers();
        check(num(1,500)==87&&num(1,501)==0&&num(1,504)==0&&num(1,506)==16,"Empty server");
        check(num(1,503)==0&&val(371,4,"firedCount")==0,"Empty diplomacy");
        check(Team.derelict.cores().size==43 && Team.derelict.core().items.get(Items.scrap)==2000
            && Team.derelict.core().items.total()==2000,"Neutral count or starting items");
        System.out.printf("LAYOUT %d sectors %d WP %d walls %d notes %d allowed neutralStock=%d age=%d%n",cores,procs,walls,notes,allowed.size,Team.derelict.core().items.total(),num(1,504));
    }
    static void legacy(String original)throws Exception{
        logic.reset();
        var source=new arc.files.Fi(new java.io.File(original));
        check(source.exists()&&!source.equals(file),"Distinct reference map required");
        var map=mindustry.io.MapIO.createMap(source,true);
        var rules=map.applyRules(mindustry.game.Gamemode.pvp);
        world.loadMap(map,rules);
        rules.retainContentFields(state.rules);
        state.rules=rules;
        state.set(GameState.State.playing);
        logic.play();
        Time.setDeltaProvider(()->1f);
        step(180);
        System.out.printf("LEGACY health=%.1f ruins=%.2f banned=%d/%d whitelist=%s cap=%d capture=%s clearance=%s%n",
            rules.blockHealthMultiplier,rules.teams.get(Team.derelict).blockHealthMultiplier,rules.bannedBlocks.size,
            rules.bannedUnits.size,rules.blockWhitelist,rules.unitCap,rules.coreCapture,rules.coreDestroyClear);
        for(var p:state.data.getPatches())if(p.error||p.warnings.size>0)
            System.out.println("LEGACY warning in "+p.path+" "+p.warnings);
        int count=Groups.build.count(b->b.block==Blocks.worldProcessor);
        check(count==10&&state.data.getAllAssets().size==410,"Expected v1.7");
        var legacy=Core.settings.getDataDirectory().child("legacy-roundtrip.msav");
        SaveIO.write(legacy);
        check(SaveIO.isSaveValid(legacy),"Legacy write");
        logic.reset();
        load();
        step(160);
        check(Groups.build.count(b->b.block==Blocks.worldProcessor)==Programs.sources().size(),"Reset missing");
        logic.reset();
        SaveIO.load(legacy);
        state.set(GameState.State.playing);
        Time.setDeltaProvider(()->1f);
        step(120);
        check(Groups.build.count(b->b.block==Blocks.worldProcessor)==10&&state.data.getAllAssets().size==410,"Legacy changed");
        check(proc(351,36).code.contains("@scathe-missile")&&proc(425,42).code.contains("@thisx")&&
            proc(468,42).code.contains("@scathe-missile-phase"),"Original scripts changed");
        check(world.tile(374,5).block()==Blocks.air && world.tile(376,5).block()==Blocks.air,"Injected into v1.7");
        logic.reset();
        load();
        step(120);
        check(num(1,500)==87&&num(1,501)==0,"Reload after legacy");
        System.out.println("PASS legacy save retained old processors and assets across version switches");
    }
    static void roundTrip(){
        var snapshot=Core.settings.getDataDirectory().child("resume-"+(int)state.tick+".msav");
        int before=(int)state.tick;
        SaveIO.write(snapshot);
        check(SaveIO.isSaveValid(snapshot),"Save file");
        SaveIO.load(snapshot);
        state.set(GameState.State.playing);
        Time.setDeltaProvider(()->1f);
        Time.delta=1;
        System.out.printf("RESUME clock=%d -> %.0f bytes=%d processors=%d%n",before,state.tick,snapshot.length(),Groups.build.count(b->b.block==Blocks.worldProcessor));
        check(Math.abs(state.tick-before)<=1,"Save clock");
        verifyAssets();
    }
    static int trainingShots(){
        int shots=0;
        for(int[] p:new int[][]{{322,23},{329,23},{336,23},{414,72},{479,72}})
            shots+=((ItemTurretBuild)world.build(p[0],p[1])).totalShots;
        return shots;
    }
    static void demonstration(boolean reload)throws ReflectiveOperationException{
        human(2);
        int[] xs={351,425,468},ys={36,42,42},teams={227,226,226},fired={0,0,0};
        String[] types={"requiem","requiem","photolysis"};
        int[] last={-1,-1,-1},first={-1,-1,-1},shots={0,0,0};
        int south=0,north=0,photo=0;
        for(int i=0;i<60*105;i++){
            step(1);
            if(i==899)check(trainingShots()==0,"Early training volley during join window");
            if(reload && i==60*36){
                roundTrip();
                checkTextLayers();
                if(Groups.player.isEmpty())human(2);
                Arrays.fill(last,-1);
                for(int j=0;j<3;j++)fired[j]=(int)val(374+j,5,"launches");
                System.out.println("DEMO restored launches "+Arrays.toString(fired));
                continue;
            }
            for(int j=0;j<3;j++){
                int now=(int)val(374+j,5,"launches");
                var type=content.unit("dp-peregrine-missile-"+types[j]);
                var team=Team.get(teams[j]);
                int n=Groups.unit.count(u->u.team==team&&u.type==type);
                check(n<=1,"Repeated demo unit "+j+" t="+i);
                if(j>0 && (i==10 || i==60 || i==120 || i==200 || i==360) && n>0){
                    var checkSpeed=Groups.unit.find(u->u.team==team&&u.type==type);
                    if(i==60)check(Math.abs(checkSpeed.sense(LAccess.speed)-2)<.01&&checkSpeed.y/8>ys[j],"Northbound speed "+j);
                    System.out.printf("DEMO speed lane=%d t=%d speed=%.3f factor=%.3f raw=%.3f y=%.2f%n",j,i,checkSpeed.sense(LAccess.speed),checkSpeed.speedMultiplier,checkSpeed.vel.len(),checkSpeed.y/8);
                }
                if(now==fired[j])continue;
                var missile=Groups.unit.find(u->u.team==team&&u.type==type);
                check(missile!=null && missile.within(xs[j]*8,ys[j]*8,4),"Demo origin "+j+" "+now+" at "+i);
                check(arc.math.Angles.angleDist(missile.rotation,j==0?270:90)<1,"Launch heading "+j);
                int dt=i-last[j];
                if(last[j]>=0)check(dt>=(j==1?899:599),"Demo interval "+j);
                if(first[j]<0)first[j]=i;
                shots[j]++;
                last[j]=i;fired[j]=now;
                System.out.printf(Locale.ROOT,"DEMO %d t=%d xy=%.2f/%.2f rot=%.0f speed=%.2f%n",j,i,missile.x/8,missile.y/8,missile.rotation,missile.sense(LAccess.speed));
            }
        }
        for(int x:new int[]{322,329,336})south+=((ItemTurretBuild)world.build(x,23)).totalShots;
        north=((ItemTurretBuild)world.build(414,72)).totalShots;
        photo=((ItemTurretBuild)world.build(479,72)).totalShots;
        System.out.printf("DEMO launch times %s totals %s defence=%d/%d/%d%n",Arrays.toString(first),Arrays.toString(shots),south,north,photo);
        check(first[0]>=1199&&first[0]<=1203&&first[1]<=2&&first[2]<=2,"First volley");
        check(shots[0]>=7&&shots[1]>=5&&shots[2]>=4,"Demo replenishment");
        check(south>0&&north>0&&photo>0,"Demo defences");
    }
    static void logistics(){
        int id=4;
        var team=Team.get(id);
        var core=team.core();
        var add=place(399,366,Blocks.additiveReconstructor,id);
        var mult=place(409,366,Blocks.multiplicativeReconstructor,id);
        for(int x=391;x<=392;x++)for(int y=366;y<=367;y++){
            Globe.paint(x,y,Blocks.stone);
            world.tile(x,y).setOverlay(Blocks.oreLead);
        }
        var drill=place(391,366,Blocks.mechanicalDrill,id);
        drill.enabled=false;
        drill.items.add(Items.lead,9);
        int lead=core.items.get(Items.lead),si=core.items.get(Items.silicon),g=core.items.get(Items.graphite);
        int ti=core.items.get(Items.titanium),glass=core.items.get(Items.metaglass);
        step(120);
        for(var building:List.of(add,mult)){
            for(var item:List.of(Items.silicon,Items.graphite,Items.titanium,Items.metaglass)){
                System.out.printf("SUPPLY %s %s %d/%d%n",building.block,item,building.items.get(item),building.getMaximumAccepted(item));
            }
        }
        check(add.items.get(Items.silicon)==8&&add.items.get(Items.graphite)==8,"T2 supply");
        check(mult.items.get(Items.silicon)==26&&mult.items.get(Items.titanium)==16&&mult.items.get(Items.metaglass)==8,"T3 supply");
        System.out.printf("SUPPLY drill=%d first=%s core=%d last=%d c=%d fetched=%d held=%.0f sent=%.0f%n",
            drill.items.total(),drill.senseObject(LAccess.firstItem),core.items.get(Items.lead),lead,core.storageCapacity,team.data().getBuildings(Blocks.mechanicalDrill).size,val(372,5,"held"),val(372,5,"sent"));
        check(drill.items.empty()&&core.items.get(Items.lead)==lead+9,"Drill transfer");
        check(si==core.items.get(Items.silicon)+add.items.get(Items.silicon)+mult.items.get(Items.silicon),"Silicon conservation");
        check(g==core.items.get(Items.graphite)+add.items.get(Items.graphite),"Graphite conservation");
        check(ti==core.items.get(Items.titanium)+mult.items.get(Items.titanium),"Titanium conservation");
        check(glass==core.items.get(Items.metaglass)+mult.items.get(Items.metaglass),"Glass conservation");
        add.items.remove(Items.silicon,2);
        step(160);
        check(si-2==core.items.get(Items.silicon)+add.items.get(Items.silicon)+mult.items.get(Items.silicon),"Top up spent stock");
        core.items.set(Items.lead,core.storageCapacity);
        drill.items.add(Items.lead,9);
        step(120);
        check(drill.items.get(Items.lead)==9,"No loss to a full core");
        System.out.println("SUPPLY conservation and overflow passed");
    }
}

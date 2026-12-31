import arc.struct.Seq;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import mindustry.content.Blocks;
import mindustry.logic.LAssembler;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import static mindustry.Vars.*;

/** All program specialisation lives here. Global pack scripts remain unmodified. */
final class Programs extends FirstStrike {
    record Source(int x,int y,String name,String code,int cells){
        // Four restoration processors also share the single inventory cell
        // in their row. The first eight links on all other programs stay put.
        int cellY(int i){return y==2&&i==4?2:3;}
    }
    static String file(String name)throws IOException{return Files.readString(LOGIC.resolve(name+".mlog"));}
    static String replace(String code,String old,String replacement){
        if(code.indexOf(old)<0 || code.indexOf(old)!=code.lastIndexOf(old))
            throw new IllegalArgumentException("Unexpected upstream program structure at "+old);
        return code.replace(old,replacement);
    }
    static String table(){
        var s=new StringBuilder("setrate 240\nread n cell1 500\njump done greaterThan n 0\n");
        var footprint=Endgame.footprint();
        int i=0;
        for(var r:globe.regions){
            int site=Endgame.site(r,footprint);
            if(site!=0)s.append("write "+site+" cell2 "+(400+i)+"\n");
            s.append("write "+r.key()+" cell1 "+i+"\nwrite \""+r.name()+"\" cell1 "+(300+i)+"\n");
            if(r.industry()!=0)s.append("write "+r.industry()+" cell1 "+(200+i)+"\n");
            if(r.team()!=0)s.append("write "+r.team()+" cell1 "+(400+i)+"\n");
            i++;
        }
        return s+"write "+i+" cell1 500\ndone:\nstop\n";
    }
    static String grant(String id,String quantity,int factor){
        it(id);
        return "sensor stock c @"+id+"\nop mul qty "+quantity+" "+factor+
            "\nop add level stock qty\nsetprop @"+id+" c level\n";
    }
    static String economy() throws IOException{
        var grants=grant("copper","production",12)+grant("lead","production",21)+grant("graphite","production",5)+
            grant("coal","production",12)+grant("metaglass","production",4)+grant("silicon","production",9)+grant("titanium","production",7)+
            grant("plastanium","production",9)+grant("thorium","production",4)+grant("dp-crystal-thorium","production",2)+
            grant("dp-crystal-thorium","fuel",17)+grant("dp-doralia","ore",48)+grant("dp-einsteinium","ore",20)+
            // The three melters use 45 fabric. A surviving crystal district can rebuild
            // even when the original two sites and the starting stock have been lost.
            grant("phase-fabric","ore",1);
        var clear=new StringBuilder();
        for(var stack:state.rules.loadout)clear.append("setprop @"+stack.item.name+" neutral 0\n");
        return file("economy").replace("__GRANTS__",grants).replace("__CLEAR__",clear);
    }

    // Preserve v2.8's ownership, old aim, oil, mixed-stack and target validation logic.
    // Three independent seven-bit-per-side groups stay below the 53-bit integer limit.
    // Only the visits to defending launchers are partitioned; every defence sees all 16 countries.
    static String defense() throws IOException{
        var code=Files.readString(Path.of("scripts/scathe-antimissile-wp.mlog")).replace("\r","");
        code=replace(code,"setrate 100","setrate 300");
        code=replace(code,"set maxTeam 6","set maxTeam 17");
        code=replace(code,"jump census greaterThanEq i.team minTeam","""
            jump low_group notEqual i.team 12
            set upperMask mask
            set mask 0
            low_group:
            jump keep_group notEqual i.team 6
            set middleMask mask
            set mask 0
            keep_group:
            jump census greaterThanEq i.team minTeam
            set lowerMask mask
            op or mask mask middleMask
            op or mask mask upperMask""");
        code=replace(code,"set teamid minTeam","select teamid lessThan @thisx 375 1 10\nselect lastTeam lessThan @thisx 375 9 17");
        code=replace(code,"jump team_loop lessThanEq teamid maxTeam","jump team_loop lessThanEq teamid lastTeam");
        code=replace(code,"set threats mask","set threats lowerMask");
        return replace(code,"jump enemy_team_loop greaterThan threats 0","""
            jump not_middle notEqual i.team 7
            set threats middleMask
            not_middle:
            jump not_upper notEqual i.team 13
            set threats upperMask
            not_upper:
            jump enemy_team_loop lessThanEq i.team maxTeam""");
    }

    static String reserve()throws IOException{
        // Identical code in four processors. Read all actual items, including
        // DP content which is missing from v160.8's built-in @itemCount.
        int width=content.items().size;
        check(18*width<=512,"National inventory cell is full");
        var capture=new StringBuilder("op mul slot t "+width+"\n");
        var refund=new StringBuilder("op mul slot t "+width+"\n");
        for(var item:content.items()){
            capture.append("sensor amount home @"+item.name+"\nwrite amount cell5 slot\nop add slot slot 1\n");
            // Preserve the final balance, including late purchases. Only use
            // an earlier, larger value if losing cores truncated this item.
            refund.append("sensor current balance @"+item.name+"\nread prior cell5 slot\n"+
                "op max high current prior\nselect amount equal current ceiling high current\n"+
                "setprop @"+item.name+" home amount\nop add slot slot 1\n");
        }
        var teams=new StringBuilder();
        var primary=new StringBuilder();
        var secondary=new StringBuilder();
        var save=new StringBuilder();
        for(int i=0;i<4;i++){
            String a="s"+i;
            teams.append("op add "+a+"t offset "+(i+1)+"\n");
            if(i==1)teams.append("jump sixth notEqual "+a+"t 6\nset "+a+"t 17\nsixth:\n");
            // The first or last saved site may have fallen to a real attack
            // between our snapshot and the forced kills. Keep the native order
            // and select both endpoints only from confirmed restorations.
            primary.append("""
                set $fix 0
                jump $skip lessThanEq $end $start
                set t $t
                fetch coreCount size t 0 0
                jump $skip greaterThan size 0
                fetch playerCount humans t 0 0
                jump $vacant equal humans 0
                read wake cell3 319
                jump $skip notEqual wake @tick
                $vacant:
                set index $start
                $seek:
                op add back @counter 1
                jump restore always 0 0
                jump $first notEqual restored null
                op add index index 1
                jump $seek lessThan index $end
                jump $skip always 0 0
                $first:
                set $fix index
                op add lost t 300
                write 0 cell3 lost
                $skip:
                """.replace("$",a));
            secondary.append("""
                jump $next equal $fix 0
                set t $t
                set index $fix
                read balance list index
                $more:
                op add index index 1
                jump $refund greaterThanEq index $end
                op add back @counter 1
                jump restore always 0 0
                jump $more always 0 0
                $refund:
                fetch core home t 0 0
                jump $next strictEqual home null
                sensor ceiling balance @itemCapacity
                op add back @counter 1
                jump credit always 0 0
                """.replace("$",a));
            save.append("""
                set t $t
                set $start cursor
                fetch coreCount size t 0 0
                jump $empty lessThan size 1
                op add lost t 300
                read out cell3 lost
                jump $empty notEqual out 0
                op add back @counter 1
                jump snapshot always 0 0
                """.replace("$",a));
            save.append(a+"empty:\nset "+a+"end cursor\n");
            secondary.append(a+"next:\n");
        }
        return file("reserve").replace("__COUNT__",Integer.toString(globe.regions.size()))
            .replace("__TEAMS__",teams).replace("__PRIMARY__",primary)
            .replace("__SECONDARY__",secondary).replace("__SAVE__",save)
            .replace("__CAPTURE__",capture).replace("__CREDIT__",refund);
    }

    static String arsenal()throws IOException{
        var blocks=List.of(b("dp-peregrine"),Blocks.mechanicalPump,Blocks.mechanicalPump,Blocks.unloader);
        return replace(file("arsenal"),"__BILL__",bill(blocks));
    }
    static String bill(List<mindustry.world.Block> blocks){
        // Sum the checked-out recipes rather than relying on stale costs in the AI.
        var bill=new TreeMap<String,Integer>();
        for(var bl:blocks){
            for(var stack:bl.requirements)bill.merge(stack.item.name,stack.amount,Integer::sum);
        }
        var check=new StringBuilder();
        var pay=new StringBuilder();
        bill.forEach((item,cost)->{
            check.append("sensor bill."+item+" core @"+item+"\njump next lessThan bill."+item+" "+cost+"\n");
            pay.append("op sub left bill."+item+" "+cost+"\nsetprop @"+item+" core left\n");
        });
        return check.toString()+pay;
    }
    static String overlay()throws IOException{
        var table=new StringBuilder();
        for(int i:Globe.TEAMS){
            var color=mindustry.game.Team.get(i).color.cpy();
            table.append("jump tint"+i+" notEqual side "+i+"\nset tint %"+color+
                "\nset ink \"[#"+color.lerp(arc.graphics.Color.white,.42f)+"]\"\njump tinted always 0 0\ntint"+i+":\n");
        }
        return file("overlay").replace("__COLORS__",table+"tinted:");
    }
    static String demo(int x,int y,int team,String kind,int direction,int delay,int period){
        // A reloaded processor may have lost the object reference even while the missile lives.
        // Unique demo team/type pairs are never included in the player-team census.
        return """
            setrate 18
            jump check greaterThan due 0
            set due %d
            check:
            jump pause lessThan @tick due
            op add due @tick %d
            fetch unitCount live %d 0 @dp-peregrine-missile-%s
            jump pause greaterThan live 0
            spawn @dp-peregrine-missile-%s %d %d %d %d missile
            %s
            op add launches launches 1
            pause:
            wait 0
            jump check always 0 0
            """.formatted(delay*60,period*60,team,kind,kind,x,y,direction,team,direction==90?"setprop @speed missile 2":"");
    }
    static final String SERVER="jump authority equal @client 0\nremote:\nstop\nauthority:\n";
    static String guardHost(String code){
        // A remote peer can resume at the server's saved instruction counter. An entry
        // guard alone does not stop resumed AI, supplies or launches. Recheck after
        // yields and on each cycle, preserving all relative @counter subroutine calls.
        if(!code.startsWith(SERVER))return code;
        return code.replaceAll("(?m)^(wait [^\\r\\n]+|pass:|round:|check:|region:|side:|nation:|transfer:|ratified:|loop:)$",
            "$1\njump remote notEqual @client 0");
    }
    static List<Source> sources()throws IOException{
        var list=new ArrayList<Source>();
        list.add(new Source(369,5,"atlas",table(),2));
        list.add(new Source(370,5,"regions",SERVER+file("territory"),3));
        list.add(new Source(371,5,"industry",SERVER+economy(),3));
        list.add(new Source(372,5,"supply",SERVER+file("logistics"),1));
        list.add(new Source(373,5,"defence-west",SERVER+defense(),0));
        list.add(new Source(374,5,"demo-one",SERVER+demo(351,36,227,"requiem",-90,20,10),0));
        list.add(new Source(375,5,"demo-two",SERVER+demo(425,42,226,"requiem",90,0,15),0));
        list.add(new Source(376,5,"demo-three",SERVER+demo(468,42,226,"photolysis",90,0,10),0));
        list.add(new Source(377,5,"defence-east",SERVER+defense(),0));
        list.add(new Source(369,4,"expedition",SERVER+file("expedition"),3));
        list.add(new Source(370,4,"arsenal",SERVER+arsenal(),3));
        list.add(new Source(371,4,"command",SERVER+file("command"),4));
        // All four programs have the same links and bytecode. Their x coordinate
        // selects a disjoint group of four countries and a private transit ledger.
        var transit=replace(file("globe"),"setrate 500","""
            setrate 500
            op sub district @thisx 378
            op add cellIndex district 4
            getlink ledger cellIndex
            op mul firstTeam district 4
            op add firstTeam firstTeam 1
            op add lastTeam firstTeam 3
            jump bounds equal district 0
            op add lastTeam lastTeam 1
            jump bounds equal district 1
            op add firstTeam firstTeam 1
            bounds:""")
            .replace("__FIRST__","firstTeam").replace("__LAST__","lastTeam").replace("__CELL__","ledger");
        for(int j=0;j<4;j++)list.add(new Source(378+j,4,"globe-"+j,transit,8));
        var airborne=new StringBuilder();
        for(String kind:List.of("peregrine-missile-requiem","peregrine-missile-photolysis","peregrine-missile-fractal",
            "peregrine-missile-fractal-core","meridian-missile-oblivion")){
            airborne.append("fetch unitCount flights t 0 @dp-"+kind+"\nop add inFlight inFlight flights\n");
        }
        list.add(new Source(372,4,"treaty",SERVER+replace(file("treaty"),"__AIRBORNE__",airborne.toString()),3));
        list.add(new Source(373,4,"briefing",file("briefing"),1));
        list.add(new Source(374,4,"overlay",overlay(),1));
        list.add(new Source(375,4,"demonstration",SERVER+file("demonstration"),1));
        list.add(new Source(376,4,"antarctic",Antarctic.tutorial(),0));
        list.add(new Source(377,4,"coast",Antarctic.arrows(),0));
        list.add(new Source(377,3,"commission",SERVER+Endgame.construct(),3));
        list.add(new Source(378,3,"upkeep",SERVER+Endgame.upkeep(),3));
        String reserve=SERVER+reserve();
        for(int i=0;i<4;i++)list.add(new Source(369+i,2,"reserve-"+i,reserve,5));
        return list;
    }

    static String compile(Source s){
        var lines=guardHost(s.code).lines().map(String::strip).filter(l->!l.isEmpty()&&!l.startsWith("#")).toList();
        int n=(int)lines.stream().filter(l->!l.endsWith(":")).count();
        check(n>0 && n<=1000,"Length "+s.name+" "+n);
        var asm=LAssembler.read(String.join("\n",lines),true);
        check(asm.size==n,"Truncated "+s.name+" "+asm.size+"/"+n);
        String packed=LAssembler.write(asm);
        for(var l:packed.lines().toList()){
            check(!l.equals("noop") && !l.contains("__"),s.name+" bad statement "+l);
            if(l.startsWith("jump ")){
                int addr=Integer.parseInt(l.split(" ")[1]);
                check(addr>=0&&addr<n,s.name+" bad jump "+l);
            }
        }
        return packed;
    }
    // autoPause can suspend this map before the first processor update.
    // Store real building references, resolved by MemoryBuild.afterReadAll
    // when the map is loaded. This lets the normal positive-HP test work
    // even if the very first empty-server cleanup happened while paused.
    static void seedReserve(int group,LogicBuild processor){
        var list=(mindustry.world.blocks.logic.MemoryBlock.MemoryBuild)world.build(369+group,3);
        var key=new mindustry.logic.LVar("index");
        var value=new mindustry.logic.LVar("core");
        int cursor=group<2?100:320;
        for(int seat=0;seat<4;seat++){
            int id=Globe.TEAMS[group*4+seat];
            processor.executor.optionalVar("s"+seat+"start").setnum(cursor);
            for(var r:globe.regions)if(r.team()==id){
                var c=world.build(r.x(),r.y());
                check(c!=null&&c.team.id==id,"Missing initial core "+r.name());
                key.setnum(cursor++);
                value.setobj(c);
                list.write(key,value);
            }
            processor.executor.optionalVar("s"+seat+"end").setnum(cursor);
        }
    }

    static void install()throws IOException{
        for(int i=0;i<8;i++)place(369+i,3,Blocks.worldCell,1);
        place(373,2,Blocks.worldCell,1);
        for(var s:sources()){
            var p=(LogicBuild)place(s.x,s.y,Blocks.worldProcessor,1);
            p.links=new Seq<>();
            for(int i=0;i<s.cells;i++)p.links.add(new LogicLink(369+i,s.cellY(i),"cell"+(i+1),true));
            p.updateCode(compile(s),false,null);
            p.tag="先发制人 · "+s.name;
            if(s.name.startsWith("reserve-"))seedReserve(s.x-369,p);
            check(p.executor.instructions.length>0,"Empty "+s.name);
            for(var ins:p.executor.instructions)
                check(!ins.getClass().getSimpleName().equals("NoopI"),"Noop in "+s.name);
            System.out.printf("WP %s @%d,%d %d%n",s.name,s.x,s.y,p.executor.instructions.length);
        }
    }
}

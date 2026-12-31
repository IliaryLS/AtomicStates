import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.MapIO;
import mindustry.logic.*;
import mindustry.net.Net;
import mindustry.type.Item;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;
import mindustry.world.blocks.storage.StorageBlock.StorageBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;
import static mindustry.content.Items.*;

/**
 * Compile with WpEntangleCheck.java, run WpEntangleAuthorityCheck P.msav [scripts].
 * Headless, in memory only. Switch native client/server roles without sockets.
 * Replays the relevant MCV inventory and tile RPCs in a headless fixture.
 *
 * Scope of the authority check (v0.17 / v1.3, 1000 IPT, normal efficiency):
 * Sample native tick boundaries through direct transfers, Core refills,
 * subscriptions, receipt dispatch and mining. Clients can mirror confirmed
 * ordinary storage balances. Only the host can originate those receipts.
 * Passive grants are also tested with the minimum accumulated budget for
 * the two wait tiers. These fixtures do not bound arbitrary logistics passes.
 *
 * A join exactly after a guard outside settlement can still finish a local
 * sort write (cell1 or cell2[416..511], up to four heap references) or one
 * adjacent CPU disable. Neither broadcasts. These are distinct from cargo,
 * fuel, subscriptions in cell2[0..415], or mining-cell and job writes.
 * The reloads sampled below check for all writes at those particular PCs.
 */
public class WpEntangleAuthorityCheck implements ApplicationListener {
    static final Team owner=Team.get(6);
    static final class LocalNet extends Net {
        boolean online, joining;
        SetTileCallPacket removed;
        LogicBuild sender;
        final List<SyncVariableCallPacket> receipts=new ArrayList<>();
        double lastBurst=Double.NEGATIVE_INFINITY;
        int burstSize;
        int sent;
        LocalNet(){super(null);}
        @Override public boolean server(){return online && !joining;}
        @Override public boolean client(){return online && joining;}
        @Override public boolean active(){return online;}
        @Override public void send(Object msg,boolean reliable) {
            sent++;
            check(server(),"unexpected client packet "+msg.getClass());
            if(msg instanceof SetTileCallPacket p && p.block==air && removed==null) {
                check(reliable && p.tile==world.tile(40,40),"unexpected core removal");
                removed=p;
                return;
            }
            check(msg instanceof SyncVariableCallPacket && !reliable,"unexpected RPC "+msg.getClass());
            var p=(SyncVariableCallPacket)msg;
            check(p.building==sender && sender.team==owner && p.value instanceof Double,
                "receipt from wrong processor, team or type");
            if(state.tick!=lastBurst){
                check(state.tick-lastBurst>=8,"receipt batches less than eight ticks apart");
                lastBurst=state.tick;
                burstSize=0;
            }
            var slot=sender.executor.optionalVar(p.variable);
            check(burstSize<4 && slot!=null && slot.name.equals("mail"+burstSize) && !slot.isobj &&
                slot.num()==(Double)p.value,
                "unexpected receipt slot "+p.variable);
            double value=(Double)p.value;
            check(value>0 && value<(1L<<53) && value==(long)value,"invalid receipt word");
            long word=(long)value;
            var endpoint=world.build((int)(word>>32)&2047,(int)(word>>21)&2047);
            boolean anchor=(word&255)==255;
            check(endpoint instanceof StorageBuild store && store.team==owner && store.linkedCore==null &&
                store.block==content.block(anchor?"dp-entangle-anchor":"dp-entangle-vault"),
                "receipt addressed outside this team's independent storage");
            burstSize++;
            receipts.add(p);
        }
        void role(boolean client) {
            online=true;
            joining=client;
            logicVars.update();
            check(logicVars.get("@client",true).numi()==(client?1:0),"wrong client role");
        }
    }
    static String input,route,operator;
    static LocalNet local;
    Item fuel;
    LogicBuild logistics,issuer;
    int joins, localEffects, dispatchJoins, dispatchWait;
    Building mirrorTarget;
    final Map<Item,Integer> expectedMirror=new HashMap<>();
    public static void main(String[] args) throws Exception {
        input=args[0];
        Path scripts=Path.of(args.length==1?"scripts":args[1]);
        route=WpEntangleCheck.loadScript(scripts.resolve("entangle-logistics-wp.mlog"));
        operator=WpEntangleCheck.loadScript(scripts.resolve("entangle-operator-wp.mlog"));
        platform=new Platform(){};
        net=local=new LocalNet();
        new HeadlessApplication(new WpEntangleAuthorityCheck(),e->{e.printStackTrace();System.exit(1);});
    }

    static void check(boolean b,String msg){if(!b) throw new AssertionError(msg);}
    @Override public void init() {
        try {
            Core.settings.setDataDirectory(Core.files.local("dist/authority/settings-"+System.nanoTime()));
            loadLocales=false;headless=true;loadSettings();mindustry.Vars.init();UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();content.createBaseContent();
            content.createModContent();content.init();mods.loadModPatches();
            logic=new Logic();netServer=new NetServer();netClient=new NetClient();
            var map=MapIO.createMap(new Fi(Path.of(input).toAbsolutePath().toFile()),true);
            world.loadMap(map,map.rules());state.rules=map.rules();
            check(owner.cores().isEmpty()&&!state.rules.disableWorldProcessors,"need enabled P fixture and free team 6");
            fuel=content.item("dp-entangle-operator");
            local.sender=logistics=install(90,route,2);
            // The earlier wait of the same duration guards subscription resets.
            dispatchWait=route.lines().toList().lastIndexOf("wait 0.0005");
            issuer=install(96,operator,0);
            System.out.printf("Core=%s, map=%s, logistics=%d, operator=%d%n",
                Tile.class.getProtectionDomain().getCodeSource().getLocation(),map.plainName(),
                logistics.executor.instructions.length, issuer.executor.instructions.length);
            detached();
            mining();
            for(int n:new int[]{32,33,64})passiveBatch(n);
            check(dispatchJoins==2,"missed the direct or Core receipt dispatch join");
            System.out.println("PASS "+joins+" native processor reloads including "+dispatchJoins+
                " at dispatch, "+local.receipts.size()+" host receipts, no client settlement or unexpected RPCs");
            System.exit(0);
        }catch(Throwable e){e.printStackTrace();System.exit(1);}
    }

    Tile free(int x,int y) {
        Tile t=world.tile(x,y);
        check(t!=null && t.build==null, "occupied test site "+t);
        t.setBlock(air);t.setFloor(stone.asFloor());
        return t;
    }
    LogicBuild install(int x,String source,int cells) {
        var tile=free(x,100);tile.setBlock(worldProcessor,owner);
        var wp=(LogicBuild)tile.build;
        for(int i=1;i<=cells;i++){
            free(x+i,100).setBlock(worldCell,owner);
            wp.links.add(new LogicLink(x+i,100,"cell"+i,true));
        }
        wp.updateCode(source);
        wp.efficiency=1;
        check(wp.executor.links.length==cells && wp.executor.instructions.length==source.lines().count(),"bad processor");
        return wp;
    }
    void step(LogicBuild wp){
        Time.delta=1;
        state.tick++;
        logicVars.update();
        int before=local.receipts.size();
        wp.updateTile();
        if(local.receipts.size()!=before){
            check(wp==logistics && wp.executor.optionalVar("staged").num()==0,"batch still pending after sync");
            for(int i=0;i<4;i++)check(wp.executor.optionalVar("mail"+i).num()==0,"stale mail"+i+" after sync");
        }
    }
    static byte[] save(LogicBuild wp) {
        var bytes=new ByteArrayOutputStream();
        wp.write(new Writes(new DataOutputStream(bytes)));
        return bytes.toByteArray();
    }
    static void restore(LogicBuild wp,byte[] data,int pc) {
        wp.read(new Reads(new DataInputStream(new ByteArrayInputStream(data))),wp.version());
        wp.enabled=false;
        wp.updateTile(); // Recompile and restore the native PC before enabling execution.
        wp.enabled=true;
        wp.efficiency=1;
        check(wp.executor.counter.numi()==pc,"program counter lost across load, expected "+pc);
    }

    // Fail even on idempotent writes outside the explicitly replayed receipt.
    // Drawing and localized message flushes stay enabled.
    void observe(LogicBuild wp) {
        var code=wp.executor.instructions;
        for(int i=0;i<code.length;i++){
            var op=code[i];
            if(op instanceof LExecutor.EffectI effect)
                code[i]=exec->{
                    check(mirrorTarget!=null && "wave".equals(effect.type.name) &&
                        effect.x.numi()==mirrorTarget.tileX() && effect.y.numi()==mirrorTarget.tileY(),
                        "client pulse without a matching receipt");
                    localEffects++;
                    effect.run(exec);
                };
            if(op instanceof LExecutor.SetPropI set){
                int at=i;
                code[i]=exec->{
                    var expected=expectedMirror.remove(set.type.obj());
                    check(wp==logistics && set.of.obj()==mirrorTarget && expected!=null &&
                        set.value.num()==expected,"unexpected client inventory write at "+at);
                    set.run(exec);
                };
            }
            if(op instanceof LExecutor.WriteI ||
               op instanceof LExecutor.ControlI || op instanceof LExecutor.SyncI ||
               op instanceof LExecutor.OpI calc && calc.op==LogicOp.rand){
                int at=i;
                code[i]=exec->{throw new AssertionError("client executed "+op.getClass().getSimpleName()+" at "+at);};
            }
        }
    }
    void join(LogicBuild wp) {
        int pc=wp.executor.counter.numi(), packets=local.sent;
        if(wp==logistics && pc==dispatchWait){
            check(wp.executor.optionalVar("staged").num()>0,"empty receipt dispatch");
            dispatchJoins++;
        }
        byte[] data=save(wp);
        double before=state.tick;
        local.role(true);
        restore(wp,data,pc);
        observe(wp);
        int start=wp.executor.optionalVar("frameCnt").numi();
        for(int i=0;i<40 && wp.executor.optionalVar("frameCnt").numi()<=start+1;i++)step(wp);
        check(wp.executor.optionalVar("frameCnt").numi()>start+1,"stuck client at "+pc);
        check(packets==local.sent,"new client packets");
        state.tick=before;
        local.role(false);
        restore(wp,data,pc);
        joins++;
    }
    // Sample real tick-cut snapshots, including waits inside the server pass.
    void hostPass(LogicBuild wp) {
        int start=wp.executor.optionalVar("frameCnt").numi(),packets=local.sent;
        int receipts=local.receipts.size();
        var pcs=new HashSet<Integer>();
        for(int i=0;i<50;i++){
            step(wp);
            if(pcs.add(wp.executor.counter.numi())) join(wp);
            if(wp.executor.optionalVar("frameCnt").numi()>start){
                int allowed=wp==logistics?local.receipts.size()-receipts:0;
                check(local.sent==packets+allowed,"unexpected server packets");
                return;
            }
        }
        throw new AssertionError("stuck host");
    }

    void detached() {
        for(int pos:new int[]{40,70,90}) for(int x=pos-3;x<=pos+3;x++)
            for(int y=pos-3;y<=pos+3;y++) free(x,y);
        Tile home=world.tile(40,40),away=world.tile(70,70),a=world.tile(38,40),b=world.tile(42,40);
        var sender=content.block("dp-entangle-anchor");
        var receiver=content.block("dp-entangle-vault");
        var target=world.tile(90,90);
        var gate=world.tile(90,92);
        byte[] correction=null;
        for(boolean client:new boolean[]{false,true}){
            local.online=false;
            home.setBlock(coreShard,owner);
            away.setBlock(coreShard,owner);
            for(var t:List.of(home,away)){
                world.tile(t.x-2,t.y).setBlock(sender,owner);
                world.tile(t.x+2,t.y).setBlock(receiver,owner);
            }
            check(home.build.sense(LAccess.itemCapacity)==8520 && home.build.items==away.build.items &&
                home.build.items==a.build.items && home.build.items==b.build.items,"not shared");
            home.build.items.clear();
            home.build.items.set(copper,8520);
            target.setBlock(receiver,owner);
            gate.setBlock(unloader,owner);
            ((UnloaderBuild)gate.build).sortItem=copper;
            target.build.items.set(fuel,200);
            local.role(client);
            if(!client){
                // The MCV first withdraws from shared stock. This is not a tile RPC.
                home.build.setProp(copper,0d);
                home.setNet(air,owner,0);
                away.build.setProp(copper,4260d);
                check(local.removed!=null && a.build.items.total()==0 && b.build.items.total()==0,"bad debit");
            }else{
                var p=local.removed;
                check(home==p.tile,"wrong tile");
                Tile.setTile(p.tile,p.block,p.team,p.rotation);
                check(a.build.items.get(copper)==60 && b.build.items.get(copper)==200,"missing client split");
            }
            check(home.build==null && ((StorageBuild)a.build).linkedCore==null &&
                ((StorageBuild)b.build).linkedCore==null,"bad detachment");
            state.teams.updateTeamStats();
            // Start a separate fixture. Mid-pass joins use the native saved PC in join().
            logistics.updateCode(route,false,null);
            if(client){
                observe(logistics);
                state.markers.remove(9100+256*owner.id);
                state.markers.remove(9196+256*owner.id);
            }
            int sent=local.sent;
            for(int i=0;i<20;i++)step(logistics);
            check(sent==local.sent,"unexpected logistics packet");
            check(target.build.items.get(copper)==0 && target.build.items.get(fuel)==200,"phantom delivery");
            if(client){
                check(state.markers.has(9100+256*owner.id)&&state.markers.has(9196+256*owner.id),"missing diamonds");
                NetClient.blockSnapshot((short)3,correction);
                check(a.build.items.total()==0 && b.build.items.total()==0,"correction failed");
                int before=localEffects;
                target.build.items.set(copper,2); // Simulate an unrelated stock increase.
                for(int i=0;i<30;i++)step(logistics);
                check(localEffects==before && local.sent==sent,"stock increase triggered a false pulse");

                // Replay only the first confirmed direct sample. Accept its two
                // absolute balances once, even if the same packet arrives twice.
                var first=local.receipts.get(0);
                mirrorTarget=target.build;
                expectedMirror.put(copper,1);
                expectedMirror.put(fuel,199);
                first.handleClient();
                for(int i=0;i<20;i++)step(logistics);
                check(expectedMirror.isEmpty() && target.build.items.get(copper)==1 &&
                    target.build.items.get(fuel)==199 && localEffects==before+1,
                    "missing receipt balances or local pulse");
                mirrorTarget=null;
                first.handleClient();
                for(int i=0;i<20;i++)step(logistics);
                check(localEffects==before+1 && local.sent==sent,"duplicate feedback or client packet");
                System.out.println("PASS client split 60+200, no phantom delivery, snapshot corrected, diamonds and one confirmed pulse");
            }else{
                var bytes=new ByteArrayOutputStream();
                var writes=new Writes(new DataOutputStream(bytes));
                for(Tile t:List.of(a,b,target)){
                    writes.i(t.build.pos());writes.s(t.block().id);t.build.writeSync(writes);
                }
                correction=bytes.toByteArray();
                // Reload during both direct and Core refills and a subscription reset.
                ((UnloaderBuild)gate.build).sortItem=null;
                a.build.items.set(copper,60);
                // Seed two inactive slots from sequence 0. Even a short batch
                // must clear the tail before a later save can retain it.
                for(int i=2;i<4;i++)logistics.executor.optionalVar("mail"+i).setnum(
                    ((long)target.x<<32) | ((long)target.y<<21) | (1<<8) | 199);
                hostPass(logistics);
                check(target.build.items.get(copper)==1,"lost direct sample");
                target.build.items.set(copper,0);
                a.build.items.clear();
                away.build.items.set(fuel,500);
                hostPass(logistics);
                check(target.build.items.get(copper)==199 && away.build.items.get(fuel)==301,"wrong Core debit");
                ((UnloaderBuild)gate.build).sortItem=copper;
                hostPass(logistics);
                // Allow any queued Core receipt to reach its next eight-tick window.
                for(int i=0;i<20;i++)step(logistics);
                check(local.receipts.size()==3,"expected direct pair and one Core-to-vault receipt");
            }
            local.online=false;
            target.setAir();gate.setAir();
            away.build.items.clear();away.setAir();
            for(Tile t:List.of(a,b,world.tile(68,70),world.tile(72,70)))t.setAir();
        }
    }
    void mining(){
        var synth=free(70,70);synth.setBlock(content.block("dp-operator-synthesizer"),owner);
        synth.build.items.set(phaseFabric,50);synth.build.efficiency=1;
        var board=free(72,70);board.setBlock(message,owner);
        var bank=free(70,72);bank.setBlock(memoryCell,owner);
        var cpu=free(68,70);cpu.setBlock(microProcessor,owner);
        var memory=(MemoryBuild)bank.build;
        var text=(MessageBuild)board.build;
        state.teams.updateTeamStats();
        local.role(true);
        observe(issuer);
        int sent=local.sent;
        for(int i=0;i<30;i++)step(issuer);
        check(text.message.length()>0 && WpEntangleCheck.read(memory,1)==0 && synth.build.items.get(fuel)==0 &&
            cpu.build.enabled && sent==local.sent,"missing guide or client side effects");
        local.role(false);
        issuer.updateCode(operator);
        hostPass(issuer);
        check(WpEntangleCheck.read(memory,1)>0 && WpEntangleCheck.read(memory,63)==36 && !cpu.build.enabled,"host did not initialize");
        WpEntangleCheck.write(memory,2,-1);
        hostPass(issuer);
        check(WpEntangleCheck.read(memory,2)==0,"host did not repair");
        WpEntangleCheck.write(memory,2,WpEntangleCheck.pending(memory).solve(memory));
        int previous=synth.build.items.get(fuel);
        hostPass(issuer);
        check(WpEntangleCheck.read(memory,2)==0 && synth.build.items.get(fuel)>=previous+8,"lost payment");
        bank.setAir();
        synth.build.items.set(fuel,0);
        int start=issuer.executor.optionalVar("frameCnt").numi();
        int ticks=0;
        while(issuer.executor.optionalVar("frameCnt").numi()<start+120 && ticks<500){
            step(issuer);
            ticks++;
        }
        check(synth.build.items.get(fuel)==43 && Math.abs(ticks-360)<=1,"unexpected passive pacing in "+ticks+" ticks");
        System.out.println("PASS local board, host-only jobs, repairs, payment and 43 passive grants in "+ticks+" ticks");
        cpu.setAir(); // Isolate the eight-item payment from passive grants.
        bank.setBlock(memoryCell,owner);
        legacySettlement(synth.build,(MemoryBuild)bank.build);
        bank.setAir();
        synth.setAir();
    }

    void legacySettlement(Building syn,MemoryBuild cell){
        int wake=operator.lines().toList().indexOf("wait reserve");
        check(wake>=0,"missing mining settlement wait");
        for(int i=0;i<12;i++)step(issuer); // Drain the last passive round and populate the new cell.
        int packets=local.sent;
        var failed=new ArrayList<String>();
        for(String scenario:List.of("shutdown","phase loss","withdrawal","normal")){
            var job=WpEntangleCheck.pending(cell);
            int answer=job.solve(cell), before=syn.items.get(fuel);
            WpEntangleCheck.write(cell,2,answer);
            for(int i=0;i<20 && issuer.executor.counter.numi()!=wake;i++)step(issuer);
            check(issuer.executor.counter.numi()==wake && issuer.executor.optionalVar("pay").numi()==1 &&
                issuer.executor.instructions[wake] instanceof LExecutor.WaitI wait && wait.curTime>=0.002 &&
                syn.items.get(fuel)==before,"expected a valid unpaid answer at the native wait");
            // Only the issuer ticks. The synthesizer still reports its previous efficiency.
            switch(scenario){
                case "shutdown" -> syn.enabled=false;
                case "phase loss" -> syn.items.set(phaseFabric,0);
                case "withdrawal" -> WpEntangleCheck.write(cell,2,0);
            }
            check(syn.efficiency>0,"expected stale positive efficiency");
            if(!scenario.equals("normal")){
                int submitted=scenario.equals("withdrawal")?0:answer;
                for(int i=0;i<12;i++){
                    step(issuer);
                    if(syn.items.get(fuel)!=before || WpEntangleCheck.read(cell,0)!=job.target() ||
                       WpEntangleCheck.read(cell,1)!=job.seed() || WpEntangleCheck.read(cell,2)!=submitted){
                        failed.add(scenario+" at tick "+(i+1)+", paid="+(syn.items.get(fuel)-before));
                        break;
                    }
                }
                syn.enabled=true;
                syn.items.set(phaseFabric,50);
            }
            if(scenario.equals("withdrawal"))continue;
            for(int i=0;i<15;i++)step(issuer);
            check(syn.items.get(fuel)==before+8 && WpEntangleCheck.pending(cell).seed()!=job.seed(),
                scenario+" failed to pay once and advance the job");
        }
        check(failed.isEmpty(),"mining settlement changed while blocked: "+failed);
        check(local.sent==packets,"unexpected mining packets");
        System.out.println("PASS legacy answers held across shutdown and phase loss, paid once on recovery, withdrawal and resubmission");
    }

    void passiveBatch(int n){
        var sites=new Building[n];
        for(int i=0;i<sites.length;i++){
            int x=115+i%8*7, y=110+i/8*7;
            for(int dx=-2;dx<=4;dx++)for(int dy=-2;dy<=2;dy++)free(x+dx,y+dy);
            world.tile(x,y).setBlock(content.block("dp-operator-synthesizer"),owner);
            var syn=sites[i]=world.build(x,y);
            syn.items.set(phaseFabric,50);
            syn.efficiency=1;
            syn.applyBoost(2.75f,600);
            world.tile(x+2,y).setBlock(content.block("dp-quantum-processor"),owner);
        }
        state.teams.updateTeamStats();
        issuer.updateCode(operator,false,null);
        issuer.accumulator=0;
        int wake=operator.lines().toList().indexOf("wait guard");
        check(wake>=0,"missing passive batch wait");
        for(int i=0;i<20 && issuer.executor.counter.numi()!=wake;i++)step(issuer);
        int updates=n<=32?1:2, budget=960*updates;
        // With delta=1, the longer wait can be saved both halfway through and just before payment.
        for(int stage=1;stage<=updates;stage++){
            if(stage>1)step(issuer);
            check(issuer.executor.counter.numi()==wake && issuer.executor.optionalVar("pending").numi()==n,
                "expected "+n+" grants waiting at stage "+stage);
            float available=issuer.accumulator;
            join(issuer);
            check(issuer.executor.instructions[wake] instanceof LExecutor.WaitI wait &&
                wait.value.num()==0.016*updates && Math.abs(wait.curTime-stage/60f)<1e-6 &&
                issuer.accumulator==available,"wrong wait or lost progress after rejoining batch of "+n);
        }
        for(int i=0;i<n;i++){
            check(issuer.executor.optionalVar("buf"+i).obj()==sites[i],"lost batch reference "+i);
            check(sites[i].items.get(fuel)==0,"paid before the wait");
        }
        byte[] queued=save(issuer);
        double queuedTick=state.tick;
        settleBatch(n,budget);
        for(var syn:sites)checkGrant(syn);

        state.tick=queuedTick;
        restore(issuer,queued,wake);
        for(var syn:sites)syn.items.set(fuel,0);
        issuer.changeTeam(Team.crux);
        settleBatch(0,budget);
        issuer.changeTeam(owner);

        state.tick=queuedTick;
        restore(issuer,queued,wake);
        // Spread rejections across the batch so aborting at the first failure
        // would also skip recipients that are still eligible.
        // Leave stale positive efficiency readings on shutdown and loss of phase fabric.
        sites[0].enabled=false;
        sites[5].items.set(phaseFabric,0);
        sites[11].items.set(fuel,100);
        sites[16].efficiency=0;
        sites[23].changeTeam(Team.crux);
        sites[31].tile.setAir();
        settleBatch(n-6,budget);
        for(int i=0;i<sites.length;i++)switch(i){
            case 0,5,16,23,31 -> check(sites[i].items.get(fuel)==0,"invalid grant at site "+i);
            case 11 -> check(sites[i].items.get(fuel)==100,"overfilled recipient");
            default -> checkGrant(sites[i]);
        }
        System.out.println("PASS mid-batch join, "+n+" grants, shutdown, phase loss, cap, zero efficiency, capture and removal");
        for(var syn:sites){
            world.tile(syn.tileX()+2,syn.tileY()).setAir();
            syn.tile.setAir();
        }
    }

    void checkGrant(Building syn){
        // One quantum processor at 2.75x supplies 452 operators over 120 rounds.
        int actual=syn.items.get(fuel);
        check(actual==3 || actual==4,"missed or duplicate grant at "+syn.tile+" amount="+actual);
    }

    void settleBatch(int expected,int budget){
        int pc=issuer.executor.counter.numi(), packets=local.sent;
        var code=issuer.executor.instructions;
        check(code[pc] instanceof LExecutor.WaitI wait && wait.curTime>=wait.value.num() && issuer.accumulator>=budget,
            "lost wait time or instruction budget on reload");
        // Use only the guaranteed budget. Count even idempotent writes and
        // require the round to finish in a single native update.
        issuer.accumulator=budget;
        int frame=issuer.executor.optionalVar("frameCnt").numi();
        var original=code.clone();
        int[] count={0,0};
        for(int i=0;i<code.length;i++){
            var op=original[i];
            code[i]=exec->{
                count[0]++;
                if(op instanceof LExecutor.SetPropI)count[1]++;
                op.run(exec);
            };
        }
        try{step(issuer);}
        finally{System.arraycopy(original,0,code,0,code.length);}
        check(count[0]<=budget && count[1]==expected && issuer.executor.optionalVar("frameCnt").numi()==frame+1,
            "split or repeated passive batch: steps="+count[0]+" writes="+count[1]);
        check(local.sent==packets,"unexpected batch packets");
        System.out.println("PASS "+count[1]+" grants in "+count[0]+"/"+budget+" steps including frame tail");
    }
}

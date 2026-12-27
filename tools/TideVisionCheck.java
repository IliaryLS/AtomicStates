import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import java.util.Map;
import java.util.function.BooleanSupplier;
import mapScript.StraitSalvo;
import mapScript.StraitVision;
import mindustry.core.*;
import mindustry.entities.bullet.EmptyBulletType;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.net.Net;
import mindustry.net.NetConnection;
import static mindustry.Vars.*;

/** Run in a scratch directory with the path to the compiled Strait map as the sole argument. */
public class TideVisionCheck {
    static final Team blue = Team.sharded, red = Team.crux;
    static class Viewer extends NetConnection {
        int shown, cleared;
        float lastX;
        Viewer(Team team) {
            super("test");
            player = Player.create();
            player.con = this;
            player.team(team);
        }
        public boolean isConnected(){ return true; }
        public void send(Object packet, boolean reliable) {
            if (packet instanceof CreateMarkerCallPacket add) {
                check(reliable,"unreliable marker");
                lastX = ((TextMarker)add.marker).pos.x;
                shown++;
            } else if (packet instanceof RemoveMarkerCallPacket) cleared++;
        }
        public void close(){}
    }

    static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    static void await(BooleanSupplier ready, String reason) throws InterruptedException {
        long limit = Time.millis()+3000;
        do {
            state.teams.updateTeamStats();
            fogControl.update();
            if (ready.getAsBoolean()) return;
            Thread.sleep(5);
        } while (Time.millis() < limit);
        throw new AssertionError("fog timeout: "+reason);
    }
    static Unit spawn(String id, Team team, int x, int y) {
        return content.unit("dp-"+id).spawn(team,x*tilesize,y*tilesize);
    }
    static void pos(Unit u, int x, int y) { u.set(x*tilesize,y*tilesize); }

    static void run(Fi map) throws Exception {
        SaveIO.load(map);
        state.set(GameState.State.playing);
        Time.delta = 1;
        check(state.rules.fog && state.rules.pvp, "expected scripted PvP map with fog");
        var a = new Viewer(blue);
        var b = new Viewer(red);
        var v = new StraitVision(Map.of("a",a.player,"b",b.player));
        var dd = spawn("flux",blue,140,144);
        var bb = spawn("apex",red,230,144);
        v.track(dd);
        v.track(bb);
        v.update(0);
        await(() -> !bb.inFogTo(blue) && dd.inFogTo(red), "asymmetric surface ranges");
        check(v.indicator(dd,0).contains("隐蔽中") && v.indicator(bb,0).contains("海面"),"HUD");

        var salvo = new StraitSalvo(java.util.List.of("wake","flux","momentum","apex"));
        salvo.setOnMainShot(owner -> {v.fired(owner,6); return kotlin.Unit.INSTANCE;});
        var tube = dd.type.weapons.find(w -> w.bullet.underwater);
        tube.bullet.create(dd, dd.team, dd.x, dd.y, 0f);
        salvo.update();
        v.update(0);
        check(!v.indicator(dd,0).contains("主炮暴露"),"torpedo caused gun bloom");
        var gun = dd.type.weapons.find(w -> w.bullet instanceof EmptyBulletType && !w.bullet.underwater);
        gun.bullet.create(dd,dd.team,dd.x,dd.y,0f);
        salvo.update();
        v.update(6);
        check(v.indicator(dd,6).contains("主炮暴露 12"),"main battery flash");
        await(() -> !dd.inFogTo(red), "gun bloom");
        v.update(720);
        v.update(726);
        check(!v.indicator(dd,726).contains("主炮暴露"), "bloom not expired");
        pos(dd,146,144);
        v.update(780);
        await(() -> dd.inFogTo(red), "fade");
        check(b.shown==1 && a.shown==0 && b.lastX==140*tilesize, "private marker at last confirmed position");
        v.update(1680);
        check(b.cleared==1, "15s memory expiry");
        System.out.println("PASS asymmetric ranges, live gun proxy, 12s exposure, 1s fade, 15s team-only marker");

        pos(dd,148,144);
        pos(bb,156,216);
        check(StraitVision.blocked(dd,bb),"expected ridge");
        v.update(1686);
        v.update(1746);
        await(() -> bb.inFogTo(blue), "blocked northern ridge");
        var ally = spawn("wake",blue,176,144);
        check(!StraitVision.blocked(ally,bb),"open east flank");
        v.track(ally);
        v.update(1752);
        await(() -> !bb.inFogTo(blue),"shared spotting");
        ally.remove();
        v.update(1812);
        await(() -> bb.inFogTo(blue),"lost spotter");
        var plane = spawn("frontier-saiun",blue,150,155);
        v.update(1818);
        check(v.indicator(bb,1818).contains("空中"),"air spotting over ridge");
        await(() -> !bb.inFogTo(blue), "air sweep");
        plane.remove();
        v.update(1878);
        await(() -> bb.inFogTo(blue), "lost aircraft");
        pos(dd,176,144);
        v.update(1884);
        await(() -> !bb.inFogTo(blue),"flank opens line of sight");
        pos(bb,184,144);
        v.update(1890);
        check(v.indicator(dd,1890).contains("近距") && v.indicator(bb,1890).contains("近距"),"8-tile detection");
        await(() -> !bb.inFogTo(blue), "last contact before sinking");
        System.out.println("PASS ridge, friend relay, scout loss, air over ridge, flank, proximity");

        // Sinking a red ship dirties red fog, not blue fog. The blue eye must move
        // home and stay alive long enough for the blue fog worker to see it.
        var sight = content.unit("dp-strait-vision");
        var eye = Groups.unit.find(u -> u.team == blue && u.type == sight);
        check(eye != null && eye.within(bb,bb.hitSize), "missing blue eye on the target");
        bb.kill();
        pos(dd,60,144);
        v.update(1896);
        // Register the distant ship first so its sighting will be processed before
        // the current contact expires during the later swap.
        var other = spawn("apex",red,306,144);
        v.track(other);
        var next = spawn("apex",red,184,144);
        v.track(next);
        v.update(1902);
        check(!v.spotted(next), "replacement already revealed");
        await(() -> next.inFogTo(blue) && next.isSyncHidden(blue), "stale sight at the sinking site");
        check(eye.isValid() && eye.within(blue.core(),1), "eye not parked at blue core");

        pos(dd,176,144);
        v.update(1908);
        await(() -> !next.inFogTo(blue), "reveal after sinking");
        check(v.spotted(next) && eye.within(next,next.hitSize), "parked eye not reused");
        pos(dd,298,144);
        v.update(1968);
        check(!v.spotted(next) && v.spotted(other), "contact swap");
        await(() -> next.inFogTo(blue) && !other.inFogTo(blue), "same-scan eye transfer");
        check(eye.within(other,other.hitSize) &&
            Groups.unit.count(u -> u.team == blue && u.type == sight) == 1, "extra blue eyes");
        other.kill();
        v.update(1974);
        v.close();
        check(!Groups.unit.contains(u -> u.type==sight), "leaked beacon");
        System.out.println("PASS sinking clears fog, reveal, same-scan eye reuse and teardown");
    }

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener(){
            public void init() {
                try {
                    Core.settings.setDataDirectory(Core.files.local("vision-"+System.nanoTime()));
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
                    run(new Fi(args[0]));
                    System.exit(0);
                } catch (Throwable t) { t.printStackTrace(); System.exit(1); }
            }
        },t -> {t.printStackTrace();System.exit(1);});
    }
}

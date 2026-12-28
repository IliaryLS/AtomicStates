import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.g2d.Draw;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.content.*;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.io.*;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import static mindustry.Vars.*;

/** Import the six-room release into v160.8, add maintenance and re-open in the editor.
 * The original export stays cold. Only the disposable round-trip copy is played. */
public class MaintenanceExport extends TutorialDistricts {
    public static void main(String[] args) {
        input = new Fi(args[0]);
        out = new Fi(args[1]);
        preview = args.length > 2 && args[2].equals("--preview");
        District.check(!out.child("interior.msav").exists(), "Choose a fresh output directory");
        out.mkdirs();
        System.setProperty("mindustry.data.dir", out.child("client").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = 1440;
        cfg.height = 864;
        cfg.disableAudio = true;
        cfg.initialVisible = cfg.vSyncEnabled = false;
        new SdlApplication(new MaintenanceExport(),cfg);
    }

    @Override void export() throws Exception {
        logic.reset();
        var map = MapIO.createMap(input, true);
        editor.beginEdit(map);
        District.check(map.name().equals("退潮以后") && editor.width()==512 && editor.height()==384, "map");
        for (var t : world.tiles) {
            if (t.build instanceof LogicBuild wp) preserved.put(wp.pos(), signature(wp));
        }
        var before = snapshot();
        verify(preserved);
        String[] csv = {null};
        editor.load(() -> csv[0] = Maintenance.install(out));
        verify(preserved);
        var after = snapshot();
        for (var t:world.tiles) {
            int i=t.x+t.y*512;
            District.check(after[i].equals(before[i]) || after[i].wasVacant(before[i]),"changed old tile "+t);
            if (t.build instanceof LogicBuild wp) code.put(wp.pos(),signature(wp));
        }
        // Rules tags persist in match saves. Map tags allow server tools to inspect the file offline.
        var rules = map.rules();
        rules.deconstructRefundMultiplier=0f;
        rules.tags.put("asMaintenance","1");
        rules.tags.put("asProtected",csv[0]);
        state.rules.deconstructRefundMultiplier=0f;
        state.rules.tags.putAll(rules.tags);
        String data=JsonIO.write(rules);
        editor.tags.put("rules", data);
        editor.tags.put("asMaintenance","1");
        editor.tags.put("asProtected",csv[0]);
        editor.tags.put("description",map.tags.get("description") +
            "\n[accent]全图拆除返还为零。[] 固定设施可自动修复。需要重做实验时，在本区维护台先开左侧，再开右侧确认。");
        var target=out.child("interior.msav");
        MapIO.writeMap(target,editor.createMap(target),true);
        logic.reset();
        map = MapIO.createMap(target,true);
        editor.beginEdit(map);
        verify(code);
        System.out.println("reload: refund="+map.rules().deconstructRefundMultiplier+" protected="+map.rules().tags.size);
        District.check(map.rules().deconstructRefundMultiplier==0f && csv[0].equals(map.rules().tags.get("asProtected")), "refund or tags");
        var copy = out.child("editor-copy.msav");
        MapIO.writeMap(copy, editor.createMap(copy), true);
        logic.reset();
        map=MapIO.createMap(copy,true);
        world.loadMap(map,map.rules());
        state.rules=map.rules();
        District.check(!world.isInvalidMap() && !state.rules.infiniteResources && !state.rules.waves, "rules");
        District.check(state.rules.deconstructRefundMultiplier==0f && csv[0].equals(state.rules.tags.get("asProtected")), "save tags");
        verify(code);
        District.check(java.util.Arrays.equals(after,snapshot()), "changed tiles on reload");
        System.out.println("PASS editor, embedded programs="+code.size()+" protected="+csv[0].lines().count()+" refund=0");
    }

    @Override void startPreview() {
        state.set(GameState.State.playing);
        var unit=UnitTypes.alpha.spawn(Team.sharded, 304*8, 200*8);
        player.team(Team.sharded);
        player.unit(unit);
        player.set(unit);
        player.locale="zh_CN";
        unit.rotation=90;
        player.add();
        Time.setDeltaProvider(()->1f);
        Core.settings.put("bloom",false);
        Core.settings.put("animatedwater",false);
    }

    @Override void visit() {
        float z=4.5f;
        renderer.setScale(z);
        renderer.camerascale=z;
        Core.camera.position.set(300*8,200*8);
        Core.camera.resize(Core.graphics.getWidth()/z,Core.graphics.getHeight()/z);
        Core.camera.update();
        Time.delta=1;
        Core.assets.update();
        if(frame==540) world.tile(294,201).remove();
        if(frame==995) world.build(302,195).enabled=true;
        if(frame==1100) world.build(306,195).enabled=true;
        state.tick=frame;
        logic.update();
        String snap = null;
        if(frame>540 && shot==0 && world.build(294,201)!=null) {
            arrival=frame;
            shot=1;
        }
        if(shot==1 && frame==arrival+15) snap="repair";
        if(frame==1060) snap="confirm";
        if(frame==1195) snap="countdown";
        if(frame==1580) snap="reset";
        if(frame%10==0 || snap!=null) {
            renderer.draw();
            Draw.flush();
            if(snap!=null) ScreenUtils.saveScreenshot(out.child(snap+".png"));
        }
        if(frame++==1590) {
            District.check(shot==1 && world.build(294,201).power.status > .9f, "power after repair");
            System.out.println("PASS local repair + reset");
            System.exit(0);
        }
    }
}

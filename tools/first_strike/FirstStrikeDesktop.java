import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.PixmapIO;
import arc.graphics.g2d.Draw;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.core.GameState;
import mindustry.game.Gamemode;
import mindustry.io.MapIO;
import mindustry.maps.Map;
import mindustry.content.Blocks;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import static mindustry.Vars.*;

/** v160.8 desktop. Use a disposable profile, never open the user's game data. */
public class FirstStrikeDesktop extends ClientLauncher {
    static Fi input,dir;
    int frame;
    record Shot(String id,float x,float y,float scale){}
    static final Shot[] shots={
        new Shot("earth",375,280,.25f), new Shot("asia",248,367,.84f),
        new Shot("opening",296,368,2.4f), new Shot("south",391,63,.522f), new Shot("lane",357,42,1.12f),
        new Shot("coast",326,338,1.4f),new Shot("edge",86,275,.94f),
        new Shot("atlantic",649,358,.86f),new Shot("antarctic",413,78,1.18f)};
    public static void main(String[] args){
        input=new Fi(args[0]);
        dir=new Fi(args[1]);dir.mkdirs();
        System.setProperty("mindustry.data.dir",dir.child("home").absolutePath());
        var cfg=new SdlConfig();
        cfg.width=1536;cfg.height=1152;
        cfg.disableAudio=false;
        cfg.initialVisible=cfg.vSyncEnabled=false;
        new SdlApplication(new FirstStrikeDesktop(),cfg);
    }
    static void verify(String mode){
        if(world.width()!=750 || world.height()!=560 || world.isInvalidMap()) throw new AssertionError(mode);
        FirstStrike.verifyAssets();
        int n=0;
        for(var t:world.tiles) if(t.block()==Blocks.worldProcessor){
            var l=(LogicBuild)t.build;
            if(l.executor.instructions.length==0 || !l.enabled || t.y>10) throw new AssertionError("Bad logic "+t);
            n++;
        }
        {
            for(var p:new int[][]{{351,36},{425,42},{468,42}}){
                var t=world.tile(p[0],p[1]);
                if(t.block()!=Blocks.air || t.floor()!=Blocks.ice || t.overlay()!=Blocks.air)throw new AssertionError(t);
            }
            for(int x=374;x<=376;x++) if(world.tile(x,5).block()!=Blocks.worldProcessor)
                throw new AssertionError("demo "+x);
        }
        System.out.println(mode+" PASS processors="+n+" assets="+state.data.getAllAssets().size);
    }
    @Override public void update(){
        if(!clientLoaded){super.update();return;}
        try{
            if(frame==0){
                Core.settings.put("sfxvol",0);
                Core.settings.put("musicvol",0);
                Core.settings.put("ambientvol",0);
                logic.reset();
                var map=MapIO.createMap(input,true);
                var preview=MapIO.generatePreview(map);
                PixmapIO.writePng(dir.child("preview.png"),preview);
                preview.dispose();
                var r=map.applyRules(Gamemode.pvp);
                world.loadMap(map,r);
                r.retainContentFields(state.rules);
                state.rules=r;
                verify("PLAY");
                logic.play();state.set(GameState.State.playing);
                Time.setDeltaProvider(()->1f);
                Core.settings.put("bloom",false);
                Core.settings.put("animatedwater",false);
                Core.settings.put("pauseonminimize",false);
                renderer.animateShields=true;
                if(mindustry.graphics.Shaders.shield==null)throw new AssertionError("Shield shader unavailable");
                // Rendering the same SDL frame repeatedly would count its wall time on each step.
                // Use a fixed 60 Hz clock while advancing the scene for screenshots.
                var display=Core.graphics;
                Core.graphics=new arc.mock.MockGraphics(){@Override public float getDeltaTime(){return 1f/60f;}};
                try{for(int i=0;i<150;i++){Time.delta=1;logic.update();}}
                finally{Core.graphics=display;}
            }
            if(frame==shots.length*6){
                logic.reset();
                editor.beginEdit(MapIO.createMap(input,true));
                verify("EDITOR");
                var exported=dir.child("editor.msav");
                MapIO.writeMap(exported,new Map(editor.tags),true);
                logic.reset();
                editor.beginEdit(MapIO.createMap(exported,true));
                verify("EDITOR-REOPEN");
                System.exit(0);
            }
            var s=shots[frame/6];
            renderer.setScale(s.scale);
            renderer.camerascale=s.scale;
            Core.camera.position.set(s.x*tilesize,s.y*tilesize);
            Core.camera.resize(Core.graphics.getWidth()/s.scale,Core.graphics.getHeight()/s.scale);
            Core.camera.update();
            Time.delta=1;
            Core.assets.update();
            if(state.isPaused())state.set(GameState.State.playing);
            logic.update();
            renderer.draw();Draw.flush();
            if(++frame%6==0){
                System.out.println("SHOT "+s.id+" age="+(long)state.tick+" mission="+state.rules.mission);
                ScreenUtils.saveScreenshot(dir.child(s.id+".png"));
                if(s.id.equals("antarctic")){
                    // Render the same tick twice to isolate the shield pass from unit motion.
                    renderer.animateShields=false;
                    renderer.draw();Draw.flush();
                    ScreenUtils.saveScreenshot(dir.child("antarctic-static.png"));
                    renderer.animateShields=true;
                }
            }
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}

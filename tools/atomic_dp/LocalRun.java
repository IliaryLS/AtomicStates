import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import mindustry.core.*;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.game.Team;
import mindustry.io.MapIO;
import mindustry.mod.Mods;
import mindustry.net.*;
import mindustry.world.blocks.production.GenericCrafter;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.util.zip.*;
import java.security.MessageDigest;
import static mindustry.Vars.*;
import static java.nio.charset.StandardCharsets.ISO_8859_1;

/** Offline Rhino test using two synthetic connections, a temporary world and no sockets. */
public class LocalRun implements ApplicationListener {
  static Path root, mapfile;
  static String script;
  static boolean hosting;
  static ArrayList<NetConnection> clients = new ArrayList<>();
  static Player adm, guest;
  static int begins=0, syncs=0;
  static String confirmation;
  static class LocalNet extends Net {
    LocalNet(){super(null);}
    public boolean server(){return hosting;}
    public boolean active(){return hosting;}
    public boolean client(){return false;}
    public void send(Object msg, boolean reliable){
      String n=msg.getClass().getSimpleName();
      if(n.contains("WorldDataBegin")) {begins++;System.out.println("RELOAD_EVENT "+n);}
    }
    public Iterable<NetConnection> getConnections(){return clients;}
  }
  public static class FakeConn extends NetConnection {
    public FakeConn(){super("127.0.0.1");uuid=usid=UUID.randomUUID().toString();hasConnected=true;}
    public void send(Object msg, boolean reliable){
      String s=msg.getClass().getSimpleName();
      if(s.contains("SendMessage")){
        try {
          for(var f:msg.getClass().getFields()) if(f.getType()==String.class && f.get(msg)!=null) {
            String message=(String)f.get(msg);
            System.out.println("TEXT "+player.name+" "+message);
            if (message.contains("/asdp confirm ")) confirmation=message.split("/asdp confirm ")[1].substring(0,8);
          }
        }catch(Exception e){throw new RuntimeException(e);}
      }else if(!s.contains("StreamChunk")) System.out.println("SEND "+player.name+" "+s);
    }
    public void close(){}
  }
  static class LocalServer extends NetServer {
    public void sendWorldAndAssets(Player p){syncs++;super.sendWorldAndAssets(p);}
  }
  static Player connect(String name, int team, boolean admin){
    Player p=Player.create();p.name=name;p.admin=admin;p.team(Team.get(team));p.con=new FakeConn();
    p.con.player=p;clients.add(p.con);p.add();return p;
  }
  static void js(String name, String code){
    String out=mods.getScripts().runConsole(code);
    System.out.println("CONSOLE "+name+" => "+out);
  }
  static void require(boolean ok,String text){if(!ok) throw new AssertionError(text);}
  static String dig(byte[] data)throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
  }
  static byte[] region(Path file)throws Exception{
    try(var d=new DataInputStream(new InflaterInputStream(Files.newInputStream(file)))){
      require(d.readInt()==0x4d534156&&d.readInt()==13,"wrong save"); d.skipNBytes(d.readInt());
      return d.readNBytes(d.readInt());
    }
  }
  static float craft(){return ((GenericCrafter)content.block("dp-atomic-transmutator")).craftTime;}
  public static void main(String[] args)throws Exception{
    mapfile=Path.of(args[0]);root=Files.createTempDirectory(Path.of("."),"localgame-").toAbsolutePath();
    System.out.println("RUN="+root);
    script=Files.readString(Path.of(args[1])).replace("__ASDP_HOME__","\""+root.toString().replace('\\','/')+"/jobs\"")
      .replace("__ASDP_BUILD__","\"test\"");
    headless=true;loadLocales=false;platform=new Platform(){};net=new LocalNet();
    new HeadlessApplication(new LocalRun(),e->{e.printStackTrace();System.exit(1);});
  }
  public void init(){
    try{
      Core.settings.setDataDirectory(new Fi(root.resolve("config").toFile()));
      loadSettings();mods=new Mods(){public void load(){}};
      mindustry.Vars.init();
      UI.loadColors();mindustry.ui.Fonts.loadContentIconsHeadless();
      content.createBaseContent();content.createModContent();content.init();
      logic=new Logic();netServer=new LocalServer();
      var map=MapIO.createMap(new Fi(mapfile.toFile()),true);
      world.loadMap(map,map.rules());state.rules=map.rules();
      state.set(GameState.State.playing);hosting=true;
      System.out.println("START build="+Version.buildString()+" AS="+craft()+" count="+state.data.getAllAssets().size+" pvp="+state.rules.pvp);
      adm=connect("admin",3,true);guest=connect("guest",5,false);
      js("install","var sb = new java.lang.StringBuilder();\n"+script+"\nString(sb)");
      js("inspect","var me = Groups.player.first(); [me.name,typeof me.admin, !!me.admin,me.isAdded(),me.team(),Groups.player.size(),asdp.registered()].join(' ')");
      netServer.clientCommands.handleMessage("/asdp check develop",guest);
      netServer.clientCommands.handleMessage("/asdp check bad-branch",adm);
      require(!Files.exists(root.resolve("jobs/pending")),"unauthorized or invalid request queued");
      netServer.clientCommands.handleMessage("/asdp check main",adm);
      require(Files.exists(root.resolve("jobs/pending")),"no main request");
      String job = Files.readString(root.resolve("jobs/pending")).strip();
      netServer.clientCommands.handleMessage("/asdp cancel",adm);
      require("expired".equals(mods.getScripts().runConsole("asdp.rpc(\"take\",\""+job+"\")")),"cancel failed");
      step(0);
    }catch(Throwable e){e.printStackTrace();System.exit(1);}
  }
  static void step(int n)throws Exception{
    if(n>=4){ System.out.println("TEST-PASS"); System.exit(0); }
    System.out.println("STAGE="+n+" users="+Groups.player.size()+" admin="+adm.isAdded()+" guest="+guest.isAdded());
    if(!adm.isAdded())NetServer.connectConfirm(adm); if(!guest.isAdded())NetServer.connectConfirm(guest);
    require(Groups.player.size()==2&&adm.isAdded()&&guest.isAdded(),"players not restored");
    Files.deleteIfExists(root.resolve("jobs/pending"));
    confirmation=null;
    netServer.clientCommands.handleMessage("/asdp check develop",adm);
    String jid=Files.readString(root.resolve("jobs/pending")).strip();
    js("take","var jid='"+jid+"'; asdp.rpc('take',jid)");
    var folder=root.resolve("jobs").resolve(jid);
    Files.createDirectories(folder);
    js("snapshot","asdp.rpc('snapshot',jid)");
    var data=region(folder.resolve("preview.msav"));
    String src=new String(data,ISO_8859_1);String key="\"craftTime\":"+(int)craft()+".0,\"credit\":";
    String repl="\"craftTime\":"+(int)(craft()+1)+".0,\"credit\":";
    int off=src.indexOf("atomic-transmutator.json");
    require(off>=0,"missing AS");
    int pos=src.indexOf(key,off);require(pos>=0&&pos<off+2000,"cannot find craftTime");
    byte[] payload=(src.substring(0,pos)+repl+src.substring(pos+key.length())).getBytes(ISO_8859_1);
    if (n==3)payload=Arrays.copyOf(payload, 16);
    Files.write(folder.resolve("region.bin"),payload);
    var total=state.data.getAllAssets().size;
    js("ready","asdp.rpc('ready',jid,{sha:'1234567890abcd',total:"+(total+(n==1?1:0))+",added:0,changed:1,kept:"+(total-1)+",before:'"+dig(data)+"',after:'"+dig(payload)+"'})");
    var code=confirmation;
    require(code!=null,"no confirmation");
    System.out.println("CONFIRM "+code);
    if(n==2) Files.write(folder.resolve("region.bin"),data);
    netServer.clientCommands.handleMessage("/asdp confirm "+code,guest);
    netServer.clientCommands.handleMessage("/asdp confirm bad-code",adm);
    confirmation = null;
    netServer.clientCommands.handleMessage("/asdp status",adm);
    require(code.equals(confirmation), "unauthorized confirmation changed job");
    int original=begins, oldSyncs=syncs;
    float originalCraft=craft();
    state.wave=87+n;
    netServer.clientCommands.handleMessage("/asdp confirm "+code,adm);
    Core.app.post(()->{
      try{
        js("after","[Vars.state.isPlaying(), Vars.state.wave].join(' | ')");
        var before=folder.resolve("before.msav");var after=folder.resolve("updated.msav");
        System.out.printf("RESULT stage=%d craft=%s before=%s updated=%s clients=%d admin=%s team=%d guest=%s team=%d reloads=%d syncs=%d wave=%d game=%s%n",n,craft(), Files.exists(before),Files.exists(after),Groups.player.size(),adm.admin,adm.team().id,guest.admin,guest.team().id,begins-original,syncs-oldSyncs,state.wave,state.isPlaying());
        if(Files.exists(before))System.out.println("PREVIEW="+dig(data)+" BEFORE="+dig(region(before)));
        require(Files.exists(before)&&Files.exists(after)==(n!=2),"missing/unexpected files");
        require(craft()==originalCraft+(n==0?1:0),"wrong craft time");
        require(state.wave==87+n&&state.isPlaying()&&state.rules.pvp,"game lost");
        require(adm.admin&&adm.team().id==3&&!guest.admin&&guest.team().id==5,"player changed");
        require((n==2?0:2)==syncs-oldSyncs,"wrong sync count");
        step(n+1);
      }catch(Throwable e){e.printStackTrace();System.exit(1);}
    });
  }
}

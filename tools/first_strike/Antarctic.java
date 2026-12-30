import java.io.IOException;
import java.nio.file.Files;
import mindustry.content.*;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;

/** The training area has no cores, player orders, scoring districts or links to the live batteries. */
final class Antarctic extends FirstStrike {
    static void example(int x,int y,int team,Item ammo){
        for(int i=-4;i<=3;i++)for(int j=-2;j<=3;j++){
            var tile=world.tile(x+i,y+j);
            tile.setFloor((i==-4||j==-2?metalFloor:darkPanel3).asFloor());
        }
        place(x,y,b("dp-peregrine"),team);
        for(int i=0;i<2;i++){
            Globe.paint(x+i,y+3,tar);
            place(x+i,y+3,mechanicalPump,team);
        }
        var supply=(ItemSourceBuild)place(x-3,y,itemSource,team);
        supply.outputItem=ammo;
        place(x-2,y,titaniumConveyor,team);
    }

    static void install()throws IOException{
        // Keep all the original message boards, including the two in the polar control room.
        for(int[] xy:new int[][]{{380,5},{381,5},{749,0}}){
            int x=xy[0],y=xy[1];
            String text=Files.readString(DIR.resolve("boards/"+x+"-"+y+".txt")).stripTrailing();
            if(x==381) text+="\n重置版　重绘世界。攻核占领、东西互通、空国指挥与共同裁军。";
            messageAt(x,y,text);
            if(x==749) world.build(x,y).changeTeam(Team.get(227));
        }
        example(322,23,226,Items.titanium);
        example(329,23,226,Items.titanium);
        example(336,23,226,Items.titanium);
        example(414,72,227,Items.titanium);
        example(479,72,227,Items.titanium);
        example(311,68,227,it("dp-crystal-thorium"));
        example(322,68,227,Items.titanium);
        // A wide dark instrument line under each of the three flight corridors.
        for(int x:new int[]{351,425,468}){
            int from=x==351?15:42,to=x==351?36:83;
            for(int y=from+2;y<to;y+=3)for(int sign:new int[]{1,-1}){
                Globe.paint(x+sign*4,y,metalFloor);
            }
        }
    }

    static final class Markers{
        final StringBuilder s=new StringBuilder("setrate 220\n");
        int id;
        Markers(int start){id=start;}
        // v160.8 draws 124..126 through the shield shader, including the upper edge.
        // Keep both the training labels and the two static coast signs above it.
        void label(int x,int y,double scale,String text){
            int m=id++;
            s.append("makemarker text "+m+" "+x+" "+y+" true\nsetmarker drawLayer "+m+
                " 156 0 0\nsetmarker fontSize "+m+" "+scale+" 0 0\nprint \""+text+
                "\"\nsetmarker flushText "+m+" 0 0 0\n");
        }
        void line(int x,int y,int x2,int y2,String color,double width){
            int m=id++;
            s.append("makemarker line "+m+" 0 0 true\nsetmarker posi "+m+" 0 "+x+" "+y+
                "\nsetmarker posi "+m+" 1 "+x2+" "+y2+"\nsetmarker color "+m+" %"+color+
                " 0 0\nsetmarker stroke "+m+" "+width+" 0 0\nsetmarker outline "+m+
                " 0 0 0\nsetmarker drawLayer "+m+" 25 0 0\n");
        }
        void column(int x,int y,String caption,String... rows){
            label(x,y,5.2,"[#ffda9a]"+caption);
            for(String row:rows)label(x,y-=5,3.9,row);
        }
        String done(){return s+"stop\n";}
    }

    static String tutorial(){
        var key=new Markers(2611200);
        key.label(375,113,8.6,"[#8abcd1]先发[#ffb6c1]制人[white]（重置版）  ·  南极演习场");
        key.line(210,105,540,105,"567f99",2.2);
        key.column(246,98,"01  攻核占领",
            "选中星辉，攻击灰圈内的核心。","击破即换旗，地区开始供给。","常规部队每国每种上限 3 个。",
            "导弹毁核后，中立核可再抢。","首都失守，飞地仍可反击。");
        key.column(317,98,"02  建井备战","贴核心放卸载器，选一种弹药。","两台机械泵供油，钛井自动反导。",
            "进攻井用手动接管或自写逻辑。","开火后保持准星，直到命中。");
        key.label(317,62,3.1,"[#ffb6c1]浓缩钍     [#99dfff]钛");
        key.column(375,98,"03  航线与射程","两侧蓝箭头连接同一纬度。","向对岸目标瞄准，近路自动生效。","来弹越界后有 2 秒进场时间。",
            "巡弋常规射程 225 格。","经纬需 12 热量及液态多诺莉安。",
            "寂灭被炮火击毁仍会引爆。","正面迎击可集中四座钛井。");
        key.column(425,98,"04  休止符","[#ffb6c1]浓缩钍  × 13","重型爆破，避开己方阵地。","每 15 秒检查补发。");
        key.column(470,98,"05  光解","[#99dfff]銰  × 13","前盾可反射，偏转能穿盾。","激光五倍破盾，每 10 秒检查补发。");
        key.column(539,98,"06  共同裁军","各国拆除经纬和非钛巡弋。","打开本国核心正北紧贴的开关。","真人全签，停火 30 秒。","空国响应后，再守约 60 秒。","撤签或重建进攻井会中断。");
        key.column(291,56,"地区产出","[#ffb6c1]♦ 浓缩钍   [#81e6ff]♦ 多诺晶、銰与相织布","每 10 秒结算，普通地区也有物资。","标准钻头的矿物自动入核。");
        key.label(351,45,4.3,"[#ffda9a]偏转  /  反导演示");
        key.label(351,40,2.9,"20 秒首发，向南飞行");
        key.label(328,17,2.8,"[#8abcd1]三井轮值，专供钛");
        key.label(425,36,3.5,"[#ffb6c1]休止符  ↑");
        key.label(468,36,3.5,"[#8abcd1]光解  ↑");
        key.label(417,25,3.5,"[#8bd6bd]最后存活的国家获胜，或共同裁军。");
        key.label(385,16,2.7,"[lightgray]演示井只用于训练，演示队伍不参与胜负。");
        return key.done();
    }

    static String arrows(){
        var latitude=new Markers(2611560);
        latitude.s.append("""
            set id 2611500
            set y 145
            row:
            op sub d y 280
            op div d d 270
            op mul d d d
            op sub d 1 d
            op sqrt d d 0
            op mul d d 362
            op sub d d 4
            op floor d d 0
            set sign -1
            side:
            op mul edge d sign
            op add x edge 375
            op mul offset sign 4
            op sub inner x offset
            set wing -2
            line:
            op add y2 y wing
            makemarker line id 0 0 true
            setmarker posi id 0 x y
            setmarker posi id 1 inner y2
            setmarker color id %8abcd1 0 0
            setmarker stroke id 2.4 0 0
            setmarker outline id 0 0 0
            setmarker drawLayer id 25 0 0
            op add id id 1
            op add wing wing 4
            jump line lessThanEq wing 2
            op add sign sign 2
            jump side lessThanEq sign 1
            op add y y 25
            jump row lessThanEq y 495
            """);
        for(int sign:new int[]{-1,1})latitude.label(375+sign*341,280,3.8,"[#9fe5ff]东西互通");
        return latitude.done();
    }
}

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Pixel sources for #15. Run with JDK 17 from the repo root. No filtering or external textures. */
public class HeatSprites {
    static final int ink = 0x353440, pit = 0x262531, coal = 0x484755, dark = 0x5e5b6c,
        metal = 0x888897, light = 0xb5b8c7, steel = 0xdce0ec, white = 0xfffdf8,
        rust = 0xa84c38, copper = 0xdc673a, orange = 0xff9047, hot = 0xffcf78,
        gold = 0xeac34f, bronze = 0xa87137, lemon = 0xffed99, water = 0x7891cf;
    static File dir;

    // Coordinates are inclusive. Turns are counterclockwise, as in BuildPlan.
    static class Layer extends BufferedImage {
        final int n;
        int turn;
        Layer(int n) { super(n, n, TYPE_INT_ARGB); this.n = n; }

        void dot(int x, int y, int c) {
            for (int i = 0; i < turn; i++) {
                int t = x;
                x = y;
                y = n - 1 - t;
            }
            setRGB(x, y, c < 0 ? 0 : 0xff000000 | c);
        }
        void box(int x, int y, int r, int b, int c) {
            cut(x,y,r,b,0,c);
        }
        void cut(int x, int y, int r, int b, int d, int c) {
            for (int j = y; j <= b; j++) {
                int inset = Math.max(0, d - Math.min(j-y,b-j));
                for (int i = x+inset; i <= r-inset; i++) dot(i,j,c);
            }
        }
        void rim(int margin, int d, int c) {
            cut(margin,margin,n-margin-1,n-margin-1,d,c);
        }
        // A square-ended pipe with a 45-degree elbow, mirrored into each quadrant.
        void pipe(int low, int bend, int high, int width, int c) {
            for (int j=low; j<=high; j++) for (int i=low; i<=high; i++) {
                int k = Math.min(Math.min(i-low, j-low), i+j-bend-low);
                if (k >= 0 && k < width) dot(i,j,c);
            }
        }
        Layer over(Layer... layers) {
            var g = createGraphics();
            for (var layer : layers) g.drawImage(layer,0,0,null);
            g.dispose();
            return this;
        }
        void save(String name) throws IOException {
            ImageIO.write(this, "PNG", new File(dir,name + ".png"));
        }
    }

    static void conductor(boolean split) throws IOException {
        String name = split ? "phonon-router" : "phonon-transmitter";
        var body = new Layer(32);
        var face = new Layer(32);
        var heat = new Layer(32);
        body.rim(0,3,ink);
        body.rim(1,3,coal);
        body.rim(3,4,pit);
        for (int q=0; q<4; q++) {
            body.turn=q;
            body.cut(1,1,10,10,2,q==2?light:dark);
            body.cut(2,1,9,8,2,q==1?dark:metal);
            body.box(4,4,6,6,ink);
            body.box(4,4,6,4,light);
            body.box(11,0,20,6,ink);
            body.box(12,0,19,3,coal);
        }
        for (int pass=0; pass<2; pass++) {
            for (int q=0; q<4; q++) {
                face.turn = heat.turn = q;
                boolean lit = (q<2) == (pass==0);
                if (!split && q%2!=0) {
                    face.cut(10,7,29,24,3,ink);
                    face.box(24,10,29,21,lit?light:dark);
                    face.box(24,12,27,19,metal);
                    face.box(25,13,28,18,ink);
                    face.box(26,14,27,17,orange);
                    continue;
                }
                face.box(15,8,29,23,ink);
                face.box(16,9,28,22,lit?metal:dark);
                face.box(16,11,31,20,ink);
                face.box(16,13,31,18,coal);
                heat.box(16,14,31,17,white);
            }
            face.turn = heat.turn = 0;
            if (split) {
                face.rim(9,4,pit);
                face.rim(11,3,copper);
                face.rim(12,2,orange);
                face.rim(14,1,hot);
                heat.rim(12,2,white);
            } else {
                face.box(0,9,31,22,ink);
                face.box(0,11,31,20,coal);
                face.box(0,14,31,17,pit);
                heat.box(0,14,31,17,white);
            }
            for (int q=0; q<4; q++) {
                face.turn=q;
                if (q==2 || (!split && q!=0)) continue;
                int[] tips=split?new int[]{29}:new int[]{14,26};
                for (int tip : tips) for (int j=9;j<=22;j++) {
                    int x=tip-Math.max(j-16,15-j);
                    face.box(x-4,j,x,j,light);
                    face.box(x-2,j,x,j,white);
                }
            }
            // Keep the flow arrows readable even when heatFrac exceeds 1.
            for (int y=0; y<32; y++) for (int x=0; x<32; x++) {
                int c = face.getRGB(x,y) & 0xffffff;
                if (c==white || c==light || c==hot) heat.setRGB(x,y,0);
            }
            face.save(name+"-top"+(pass+1));
            if (pass==0) new Layer(32).over(body,face).save(name+"-full");
        }
        heat.save(name+"-heat");
        body.save(name);
    }

    static void exchanger() throws IOException {
        String name = "infinite-heat-exchanger";
        var base=new Layer(64);
        var top=new Layer(64);
        var blue=new Layer(64);
        var steam=new Layer(64);
        var rotor=new Layer(64);
        var heat=new Layer(64);
        base.rim(0,5,ink);
        base.rim(2,5,coal);
        base.rim(6,8,pit);
        base.rim(13,11,dark);
        base.rim(15,10,ink);
        for (int q=0; q<4; q++) {
            top.turn=base.turn=rotor.turn=q;
            var fluid = q%2==0?blue:steam;
            fluid.turn=q;
            int shade = q==1?dark:q==3?light:metal;
            top.cut(1,1,19,19,5,ink);
            top.cut(2,2,18,18,4,shade);
            top.cut(4,4,16,16,4,ink);
            top.cut(6,6,14,14,2,q%2==0?water:light);
            base.cut(7,7,13,13,2,pit);
            top.cut(7,7,13,13,2,-1);
            fluid.cut(7,7,13,13,2,white);
            top.cut(19,0,44,10,3,ink);
            top.cut(21,1,42,8,2,shade);
            top.box(24,2,39,7,ink);
            top.box(25,3,38,6,0x683f3b);
            top.box(29,9,34,14,ink);
            top.box(30,9,33,14,0x683f3b);
            base.pipe(10,26,30,4,q%2==0?0x455684:metal);
            fluid.pipe(10,26,30,4,white);
            // Swept blades rotate under the fixed outer cowl and hub.
            rotor.cut(32,16,36,31,2,dark);
            for (int i=0; i<9; i++) {
                rotor.box(32-i,17+i,37-i,17+i,metal);
                rotor.box(32-i,17+i,33-i,17+i,light);
            }
        }
        top.turn=0;
        top.rim(12,11,ink);
        top.rim(14,10,light);
        top.rim(16,9,dark);
        top.rim(17,9,-1);
        top.rim(23,5,ink);
        top.rim(25,4,steel);
        top.rim(27,3,ink);
        top.rim(29,2,orange);
        heat.box(57,25,60,38,white);
        heat.box(49,30,54,33,white);
        base.save(name+"-bottom");
        blue.save(name+"-water");
        steam.save(name+"-steam");
        rotor.save(name+"-rotor");
        heat.save(name+"-heat");
        top.save(name);
        new Layer(64).over(base,rotor,top).save(name+"-full");
    }

    static Layer piston(boolean lit) {
        var p = new Layer(128);
        p.cut(80,54,115,73,3,pit);
        p.box(85,56,115,71,lit?dark:light);
        p.box(85,lit?56:59,115,lit?68:71,metal);
        p.box(85,lit?56:69,115,lit?58:71,steel);
        p.cut(79,55,87,72,2,ink);
        p.box(81,57,85,70,rust);
        p.box(81,58,83,69,orange);
        p.box(81,60,82,67,hot);
        p.box(89,56,91,71,dark);
        return p;
    }

    static void smelter() throws IOException {
        String name="phase-quench-smelter";
        var bed=new Layer(128);
        var lid=new Layer(128);
        var slag=new Layer(128);
        var fluid=new Layer(128);
        var glow=new Layer(128);
        var pistons=new Layer(128);
        var east=piston(true);
        var west=piston(false);
        bed.rim(0,13,ink);
        bed.rim(3,12,coal);
        bed.rim(9,10,dark);
        bed.rim(12,10,pit);
        bed.rim(35,17,ink);
        bed.rim(37,16,metal);
        bed.rim(40,14,dark);
        bed.rim(42,13,pit);
        bed.rim(44,12,0x673c39);
        bed.rim(47,10,0x9a4c39);
        slag.rim(44,12,white);
        glow.rim(49,9,0x98412d);
        glow.rim(53,6,0xffbc72);
        for (int q=0; q<4; q++) {
            lid.turn=bed.turn=fluid.turn=pistons.turn=glow.turn=q;
            var arm=q<2?east:west;
            for (int y=54;y<74;y++) for (int x=79;x<=115;x++)
                if (arm.getRGB(x,y)!=0) pistons.dot(x,y,arm.getRGB(x,y)&0xffffff);
            // Corner armor with three parallel diagonal air intakes.
            for (int y=2;y<=43;y++) for (int x=2;x<=43;x++) {
                int t=x+y;
                if (t<16 || t>60) continue;
                int c=ink;
                if (x>=4 && x<=41 && y>=4 && y<=41 && t>=18 && t<=57) {
                    c = q==3?light:q==1?dark:metal;
                    if (x<8 || y<8 || t<23 || x>37 || y>37 || t>52) {
                        boolean lit = switch(q) {
                            case 0 -> y<8 || x>37;
                            case 1 -> x>37 || y>37 || t>52;
                            case 2 -> x<8 || y>37;
                            default -> x<8 || y<8 || t<23;
                        };
                        c=lit?(q==3?steel:light):(q==1?coal:dark);
                    }
                    if (t>=32 && t<=44 && Math.abs(x-y)<=16 && Math.floorMod(x-y+3,12)<6)
                        c=t>41?coal:ink;
                }
                lid.dot(x,y,c);
            }
            // Paired coolant channels and four fluid gauges.
            for (int k : new int[]{29,36}) {
                bed.pipe(k,43,52,5,bronze);
                bed.pipe(k,43,52,3,gold);
                bed.pipe(k,43,52,1,lemon);
            }
            lid.cut(42,27,51,42,2,ink);
            lid.cut(44,29,49,40,1,bronze);
            lid.box(45,30,48,39,gold);
            lid.cut(27,42,42,51,2,ink);
            lid.cut(29,44,40,49,1,bronze);
            lid.box(30,45,39,48,gold);
            lid.cut(23,23,36,36,4,ink);
            lid.cut(25,25,34,34,3,light);
            lid.cut(27,27,32,32,1,-1);
            bed.cut(27,27,32,32,1,0x345446);
            fluid.cut(27,27,32,32,1,white);
            // Cylinder cap, fixed sleeve, hot indicators and crucible lips.
            lid.cut(105,45,127,82,6,ink);
            lid.cut(107,47,125,80,5,q<2?light:coal);
            lid.cut(109,49,123,78,4,q<2?metal:dark);
            lid.box(120,53,125,74,ink);
            lid.box(122,54,125,73,q<2?steel:metal);
            lid.box(110,56,116,71,ink);
            lid.box(112,58,114,69,copper);
            glow.box(112,58,114,69,white);
            lid.cut(97,49,108,78,3,ink);
            lid.cut(99,51,106,76,2,q<2?light:dark);
            lid.box(100,54,103,73,q<2?steel:metal);
            for (int i=0;i<10;i++) {
                bed.box(46+i,52-i,49+i,54-i,rust);
                glow.box(47+i,52-i,48+i,53-i,hot);
            }
        }
        lid.turn=glow.turn=0;
        lid.rim(55,8,rust);
        lid.rim(57,6,orange);
        lid.rim(59,4,hot);
        lid.rim(61,2,white);
        glow.rim(55,8,-1);
        bed.save(name+"-bottom");
        fluid.save(name+"-doralian");
        slag.save(name+"-liquid");
        glow.save(name+"-glow");
        east.save(name+"-piston0");
        west.save(name+"-piston1");
        pistons.save(name+"-piston-icon");
        lid.save(name);
        lid.save(name+"-icon");
        new Layer(128).over(bed,pistons,lid).save(name+"-full");
    }

    public static void main(String[] args) throws IOException {
        dir = new File(args.length>0 ? args[0] : "assets/sprites");
        dir.mkdirs();
        conductor(false);
        conductor(true);
        exchanger();
        smelter();
    }
}

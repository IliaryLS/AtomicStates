import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Run from the repo root. Pass --windows to rebuild just the collector and the two heat converters. */
public class HeatSprites {
    static final int hole = -1, well = 0x2e2f34;
    static final int shadow = 0x4a4b53, grey = 0x6e7080, steel = 0x989aa4, silver = 0xb0bac0;
    static final int red = 0xbc5452, rose = 0xea8878, peach = 0xfeb380;
    static final int ice = 0xd1efff, blue = 0x8ca9e8, navy = 0x6569c9, white = 0xffffff;
    static final int fired = 0xb83b2c, alloy = 0xff8a47, gold = 0xffb87c;
    static File dir;

    // All coordinates are pixel boundaries. The right and bottom coordinates are exclusive.
    // Quarter turns follow the game. Light comes from the upper right in world space.
    static class Layer extends BufferedImage {
        final int n;
        int turn;
        Layer(int n) { super(n, n, TYPE_INT_ARGB); this.n = n; }

        void put(int x, int y, int c) {
            for (int i=0; i<turn; i++) {
                int t=x;
                x=y;
                y=n-1-t;
            }
            setRGB(x, y, c==hole ? 0 : 0xff000000 | c);
        }

        void rect(int x, int y, int r, int b, int c) {
            cut(x,y,r,b,0,c);
        }

        void cut(int x, int y, int r, int b, int bevel, int c) {
            for (int j=y; j<b; j++) {
                int trim=Math.max(0,bevel-Math.min(j-y,b-1-j));
                for (int i=x+trim; i<r-trim; i++) put(i,j,c);
            }
        }

        // Each horizontal scan line cuts one continuous span. Edges are straight or 45 degrees.
        void face(int c, int... xy) {
            for (int y=0; y<n; y++) {
                int left=n, right=0;
                for (int i=0, j=xy.length-2; i<xy.length; j=i, i+=2) {
                    int y1=xy[j+1], y2=xy[i+1];
                    if ((y1>y)==(y2>y)) continue;
                    int slope=(xy[i]-xy[j])/(y2-y1);
                    int x=xy[j]+slope*(y-y1)+Math.min(0,slope);
                    left=Math.min(left,x);
                    right=Math.max(right,x);
                }
                for (int x=left; x<right; x++) put(x,y,c);
            }
        }

        // Only the additive heat mask has soft edges. The hardware stays on the pixel grid.
        void radiate(int radius) {
            var source=new Layer(n).over(this);
            for (int y=0; y<n; y++) for (int x=0; x<n; x++) {
                int d=radius*radius;
                for (int i=Math.max(0,x-radius); i<=Math.min(n-1,x+radius); i++) {
                    for (int j=Math.max(0,y-radius); j<=Math.min(n-1,y+radius); j++) {
                        if (source.getRGB(i,j)!=0) d=Math.min(d,(x-i)*(x-i)+(y-j)*(y-j));
                    }
                }
                int alpha=(int)(174*Math.pow(1-Math.sqrt(d)/radius,2));
                if (alpha>0) setRGB(x,y,(alpha<<24)|0xff6e9e);
            }
        }

        void center(int radius, int bevel, int c) {
            cut(n/2-radius,n/2-radius,n/2+radius,n/2+radius,bevel,c);
        }

        // Facets of a square casting, with an optional chamfer and a flat strip along the diagonal.
        void casting(int x, int y, int r, int b, int bevel, int band, int dark, int mid, int light) {
            for (int j=y; j<b; j++) {
                int trim=Math.max(0,bevel-Math.min(j-y,b-1-j));
                for (int i=x+trim; i<r-trim; i++) {
                    int u=2*i+1-x-r, v=2*j+1-y-b;
                    int plane=switch(turn) {
                        case 0 -> u-v;
                        case 1 -> u+v;
                        case 2 -> v-u;
                        default -> -u-v;
                    };
                    put(i,j,plane>2*band ? light : plane < -2*band ? dark : mid);
                }
            }
        }

        // A pair of opposing mitres on a horizontal port, facing right.
        void notch(int tip, int halfWidth, int depth, int c) {
            for (int i=0; i<halfWidth; i++) {
                int r=tip-i;
                rect(r-depth,n/2-1-i,r,n/2-i,c);
                rect(r-depth,n/2+i,r,n/2+1+i,c);
            }
        }

        Layer over(Layer... layers) {
            var g=createGraphics();
            for (var layer : layers) g.drawImage(layer,0,0,null);
            g.dispose();
            return this;
        }

        void save(String name) throws IOException {
            ImageIO.write(this,"PNG",new File(dir,name+".png"));
        }
    }

    static void conductor(boolean split) throws IOException {
        String name=split ? "phonon-router" : "phonon-transmitter";
        // The hand-drawn set uses a separate arrow and single-port overlays.
        // Keep it intact. An empty output directory still reproduces the old art.
        if (new File(dir, name+"-arrow.png").isFile()) return;
        var body=new Layer(32);
        var heat=new Layer(32);
        body.casting(0,0,32,32,0,9,shadow,grey,steel);
        body.center(16,8,grey);
        for (int pass=0; pass<2; pass++) {
            var top=new Layer(32);
            // Build plans draw the unrotated full icon first. Cover its ports before turning.
            top.center(16,8,grey);
            for (int q=0; q<4; q++) {
                top.turn=q;
                boolean lit=(q<2)==(pass==0);
                if ((q&1)==1 && !split) {
                    top.face(lit?steel:shadow, 23,16, 30,9, 32,9, 32,23, 30,23);
                    continue;
                }
                top.face(lit?peach:red, 21,16, 28,9, 32,9, 32,23, 28,23);
                top.face(rose, 21,16, 25,12, 28,12, 32,16, 28,20, 25,20);
            }
            top.turn=0;
            if (split) {
                top.center(8,6,grey);
                top.center(5,4,pass==0?shadow:steel);
                top.center(2,1,grey);
                for (int q : new int[]{0,1,3}) {
                    top.turn=q;
                    top.notch(30,5,3,white);
                }
            } else {
                top.cut(5,6,27,26,8,pass==0?shadow:steel);
                top.cut(5,9,27,23,5,grey);
                for (int tip : new int[]{16,24}) {
                    top.notch(tip,6,3,white);
                }
            }
            top.save(name+"-top"+(pass+1));
            if (pass==0) new Layer(32).over(body,top).save(name+"-full");
        }
        body.save(name);
        for (int q=0; q<4; q+=split?1:2) {
            heat.turn=q;
            heat.face(white, 17,16, 25,8, 32,8, 32,24, 25,24);
        }
        heat.turn=0;
        if (split) heat.center(5,4,white);
        else heat.rect(3,12,29,20,white);
        heat.radiate(8);
        if (split) {
            for (int q : new int[]{0,1,3}) {
                heat.turn=q;
                heat.notch(30,5,3,hole);
            }
        } else {
            for (int tip : new int[]{16,24}) heat.notch(tip,6,3,hole);
        }
        heat.save(name+"-heat");
    }


    // The unmodified full icon defines both the panel and the reflection. Leave only
    // the dark pane open above DrawLiquidTile, keeping the reflection on a single layer.
    static void solarGlass() throws IOException {
        var full=ImageIO.read(new File("assets/sprites/solar-collector-full.png"));
        var bed=new Layer(32);
        bed.rect(0,0,32,32,shadow);
        bed.save("solar-collector-bottom");
        var glass=new Layer(128);
        for (int y=0; y<128; y++) for (int x=0; x<128; x++) {
            int c=full.getRGB(x,y);
            boolean pane=x>=51 && x<77 && y>=51 && y<77 && c==(0xff000000|shadow);
            if (!pane) glass.setRGB(x,y,c);
        }
        glass.save("solar-collector-glass");
    }

    static void exchanger() throws IOException {
        String name="infinite-heat-exchanger";
        var base=new Layer(64);
        var top=new Layer(64);
        var water=new Layer(64);
        var steam=new Layer(64);
        var rotor=new Layer(64);
        var heat=new Layer(64);
        base.rect(0,0,64,64,well);
        top.casting(0,0,64,64,0,15,shadow,grey,steel);
        top.center(32,12,grey);

        // Hot faces stop at the edge of the diagonal tubes.
        for (int q=0; q<4; q++) {
            top.turn=rotor.turn=q;
            top.face(q<2?steel:shadow, 44,32, 58,18, 64,18, 64,46, 58,46);
            top.face(q<2?peach:red, 51,32, 61,22, 64,22, 64,42, 61,42);
            top.face(rose, 57,32, 64,25, 64,39);
            rotor.face(steel, 35,32, 35,24, 39,20, 30,20, 30,23, 32,25, 32,32);
        }
        heat.face(white, 47,32, 59,20, 64,20, 64,44, 59,44);
        heat.radiate(9);

        // Water in the NE, steam in the SW. The rim is raised and the inner lip recessed.
        for (int q=0; q<2; q++) {
            top.turn=q==0?3:1;
            var liquid=q==0?water:steam;
            liquid.turn=top.turn;
            top.face(q==0?shadow:steel, 36,21, 50,7, 57,14, 43,28);
            top.face(q==0?steel:shadow, 36,21, 50,7, 54,11, 40,25);
            top.face(grey, 41,20, 50,11, 53,14, 44,23);
            top.cut(0,0,36,36,15,grey);
            top.casting(4,4,32,32,10,4,q==0?navy:silver,q==0?blue:ice,q==0?ice:white);
            top.casting(8,8,28,28,7,3,q==0?blue:ice,grey,shadow);
            top.cut(10,10,26,26,5,hole);
            liquid.cut(10,10,26,26,5,white);
        }
        top.turn=0;
        top.casting(17,17,47,47,10,5,shadow,grey,steel);
        top.center(11,6,hole);
        top.casting(28,28,36,36,2,1,grey,steel,silver);
        base.save(name+"-bottom");
        top.save(name);
        water.save(name+"-water");
        steam.save(name+"-steam");
        heat.save(name+"-heat");
        rotor.save(name+"-rotor");
        new Layer(64).over(base,rotor,top).save(name+"-full");
    }

    static void releaser() throws IOException {
        String name="infinite-heat-releaser";
        var bed=new Layer(32);
        var frame=new Layer(32);
        var water=new Layer(32);
        var steam=new Layer(32);
        var heat=new Layer(32);
        bed.rect(0,0,32,32,well);
        frame.casting(0,0,32,32,0,9,shadow,grey,steel);
        frame.center(16,8,grey);

        // Fixed gauges leave the middle of every side free for the rotating outlet.
        for (int q=0; q<2; q++) {
            frame.turn=q==0?3:1;
            var liquid=q==0?water:steam;
            liquid.turn=frame.turn;
            frame.casting(1,1,11,11,3,2,q==0?navy:silver,q==0?blue:ice,q==0?ice:white);
            frame.cut(4,4,9,9,1,hole);
            liquid.cut(4,4,9,9,1,white);
            frame.casting(20,2,30,12,4,1,shadow,grey,steel);
            frame.casting(23,5,27,9,1,0,steel,grey,shadow);
        }
        frame.turn=0;
        frame.casting(8,8,24,24,6,3,grey,steel,silver);
        frame.center(6,3,shadow);
        bed.save(name+"-bottom");
        frame.save(name);
        water.save(name+"-water");
        steam.save(name+"-steam");

        for (int pass=0; pass<2; pass++) {
            var top=new Layer(32);
            boolean lit=pass==0;
            top.face(lit?shadow:steel, 0,11, 3,11, 8,16, 3,21, 0,21);
            top.face(grey, 0,13, 3,16, 0,19);
            top.face(lit?steel:shadow, 17,16, 23,10, 32,10, 32,22, 23,22);
            // The outlet rotates independently of the gauges. Keep the raised edge bright
            // for east/north and shade it for west/south, without reversing the chevrons.
            top.face(rose, 20,16, 25,11, 32,11, 32,21, 25,21);
            top.face(lit?peach:red, 25,11, 32,11, 32,21, 30,21, 25,16);
            top.face(lit?red:peach, 20,16, 23,13, 23,16, 28,21, 25,21);
            top.face(shadow, 9,14, 12,11, 18,11, 23,16, 18,21, 12,21, 9,18);
            for (int tip : new int[]{16,22}) top.notch(tip,5,3,white);
            top.save(name+"-top"+(pass+1));
            if (lit) new Layer(32).over(bed,frame,top).save(name+"-full");
        }
        heat.face(white, 15,16, 20,11, 32,11, 32,21, 20,21);
        heat.radiate(5);
        for (int tip : new int[]{16,22}) heat.notch(tip,5,3,hole);
        heat.save(name+"-heat");
    }

    static Layer piston(boolean lit) {
        var p=new Layer(128);
        p.rect(90,55,114,73,lit?steel:grey);
        p.rect(90,60,114,68,lit?silver:steel);
        p.cut(84,49,98,79,6,lit?silver:grey);
        p.face(lit?gold:fired, 82,57, 90,49, 94,49, 94,79, 90,79, 82,71);
        p.face(alloy, 82,57, 88,51, 88,77, 82,71);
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
        bed.rect(0,0,128,128,well);
        slag.center(30,16,white);
        lid.casting(0,0,128,128,0,12,grey,steel,silver);
        lid.center(64,34,steel);
        lid.casting(16,16,112,112,30,11,grey,steel,silver);
        lid.center(36,20,shadow);
        lid.center(30,16,hole);

        for (int q=0; q<4; q++) {
            pistons.turn=q;
            var arm=q<2?east:west;
            for (int y=0; y<arm.n; y++) for (int x=0; x<arm.n; x++) {
                int color=arm.getRGB(x,y);
                if (color!=0) pistons.put(x,y,color&0xffffff);
            }

            lid.turn=fluid.turn=glow.turn=q;
            // Diagonal quench channels and their forked alloy collars.
            int rail=q==3?steel:q==1?shadow:grey;
            lid.face(rail, 0,16, 16,0, 36,20, 20,36);
            lid.face(rail, 0,29, 17,46, 17,55, 0,38);
            lid.face(rail, 29,0, 46,17, 55,17, 38,0);
            lid.face(shadow, 6,14, 14,6, 31,23, 23,31);
            lid.face(hole, 11,19, 19,11, 29,21, 21,29);
            fluid.face(white, 11,19, 19,11, 29,21, 21,29);
            lid.face(q==1?grey:q==3?silver:steel, 12,38, 38,12, 51,25, 25,51);
            lid.face(q==1?fired:q==3?gold:alloy, 19,39, 39,19, 46,26, 26,46);
            glow.face(white, 19,39, 39,19, 46,26, 26,46);
        }
        for (int q=0; q<4; q++) {
            lid.turn=q;
            boolean lit=q<2;
            // Slots for the sliding heads. Their stems disappear under the fixed dies.
            lid.rect(92,52,113,76,hole);
            lid.face(lit?silver:grey, 101,51, 114,38, 128,38, 128,90, 114,90, 101,77);
            lid.face(lit?steel:shadow, 109,55, 121,43, 128,43, 128,85, 121,85, 109,73);
            lid.face(lit?gold:fired, 114,59, 126,47, 128,47, 128,81, 126,81, 114,69);
            lid.face(alloy, 119,64, 128,55, 128,73);
        }
        glow.turn=0;
        glow.center(19,10,0x98462e);
        glow.center(12,7,0xffd17d);
        glow.center(6,3,white);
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
        boolean windows=args.length>0 && args[0].equals("--windows");
        int output=windows ? 1 : 0;
        dir=new File(args.length>output ? args[output] : "assets/sprites");
        dir.mkdirs();
        exchanger();
        releaser();
        solarGlass();
        if (windows) return;
        conductor(false);
        conductor(true);
        smelter();
    }
}

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Original 5 x 5 Warp Gate pixel sources. Run from the project root with
 * java tools/WarpGateSprites.java
 * All pixels use grid coordinates. Mechanical faces have octagonal cuts.
 * Native turret art points up, while the payload exit points right.
 */
public final class WarpGateSprites {
    static final int N=160, C=N/2;
    static final int black=0x23232d, depth=0x2e2e39, dark=0x41414e, iron=0x585968,
        steel=0x747784, grey=0x989aa4, light=0xb0bac0, edge=0xd5dbe1;
    static final int copper=0x9c4033, rust=0xd85b39, orange=0xff8a47, gold=0xffbc82;
    static final int plum=0x402f60, indigo=0x60419e, iris=0x8853da,
        violet=0xb67dff, lilac=0xdcbaff, white=0xfff2ff;
    // Faces in clockwise order starting with the north edge.
    static final int[] frame={light,edge,light,grey,iron,iron,steel,grey};
    static final int[] rim={grey,light,grey,steel,dark,dark,iron,steel};
    static final int[] under={iron,steel,iron,dark,depth,depth,dark,iron};
    static final int[] glass={iris,iris,violet,lilac,lilac,violet,iris,indigo};

    static boolean oct(int x,int y,int r,int s){
        return Math.max(x,y)<r && x+y<r+s;
    }
    static int side(int x,int y,int s){
        if(y < -s) return x < -s ? 7 : x>=s ? 1 : 0;
        if(y >= s) return x < -s ? 5 : x>=s ? 3 : 4;
        return x<0 ? 6 : 2;
    }
    static int abs(int x){return x<0 ? -1-x : x;}
    static int base(int x,int y){
        int a=abs(x), b=abs(y), h=a+b, m=Math.max(a,b), n=Math.min(a,b);
        int f=side(x,y,32);
        int c=black;
        if(oct(a,b,79,70)) c=under[f];
        if(oct(a,b,75,69)) c=iron;
        if(oct(a,b,72,69)) c=dark;
        if(m>=66 && n<26) c=depth;
        if(m>=66 && n<19) c=dark;
        if(m>=70 && m<76 && n<12)c=iron;
        if(m>=73 && m<76 && n<12)c=steel;
        if(oct(a,b,68,29)) c=black;
        if(oct(a,b,64,28)) c=under[f];
        if(oct(a,b,57,25)) c=depth;
        if(oct(a,b,47,20)) c=black;
        if(oct(a,b,37,16)) c=plum;
        if(oct(a,b,33,14)) c=indigo;
        if(oct(a,b,29,13)) c=plum;
        if(oct(a,b,24,10)) c=black;
        // Four light rays cut into a recessed, diamond-shaped aperture.
        if(n<3 && m>=15 && m<31) c=iris;
        if(h<20)c=indigo;
        if(h<16)c=violet;
        if(h<12)c=(x<0)==(y<0)?lilac:iris;
        if(h<8)c=black;
        if(h<4)c=lilac;
        return c;
    }
    // Rigid corner housings and the copper power feeds sit above the conveyor.
    static int top(int x,int y){
        int a=abs(x),b=abs(y),h=a+b,m=Math.max(a,b),n=Math.min(a,b);
        if(n<24 || h<94 || m>=80 || h>=154)return -1;
        boolean high=y<0, right=x>0;
        int c=black;
        if(m<77 && n>=27 && h>=98 && h<151)c=high?grey:iron;
        if(m<72 && n>=30 && h>=99)c=high?steel:dark;
        if(h>=106 && m<68)c=black;
        if(h>=110 && m<65)c=iron;
        // Twin sockets on either side of the feed.
        if(m>=68 && n>=34 && n<43)c=depth;
        if(m>=69 && n>=36 && n<41)c=high?light:steel;
        if(n>=44 && h>=100 && m<77 && h<149)c=high?(right?edge:light):(right?grey:steel);
        if(n>=48 && h>=104 && m<73 && h<143)c=dark;
        if(n>=52 && h>=111 && m<70 && h<138)c=high?gold:rust;
        if(n>=55 && h>=115 && m<68 && h<134)c=orange;
        if(n>=59 && h>=121 && m<68 && h<134)c=rust;
        if(h<104 && n>=36 && m<66)c=dark;
        if(h>=95 && h<100 && n>=41)c=black;
        return c;
    }
    static int port(int x,int y,boolean out){
        int u=out?x:-1-x,v=abs(y);
        if(u<40 || v>=24)return -1;
        int c= v>=21?iron : v>=17?black :depth;
        if(v<17 && (u+2)%12<8)c=dark;
        if(v<12 && u+v>=74 && u+v<=79)c=out?gold:violet;
        if(v>=17 && v<21 && u>65)c=out?orange:iris;
        return c;
    }
    // Moving left and right half rings. The split leaves room for the locks.
    static int ring(int x,int y){
        int a=abs(x), b=abs(y), h=a+b;
        if(a<8 || !oct(a,b,59,25) || oct(a,b,33,14))return -1;
        int f=side(x,y,20);
        int c=under[f];
        if(oct(a,b,56,24))c=frame[f];
        if(oct(a,b,52,22))c=rim[f];
        if(oct(a,b,47,20))c=under[f];
        if(oct(a,b,44,19))c=black;
        if(oct(a,b,41,17))c=glass[f];
        if(oct(a,b,36,16))c=(f==3||f==4||f==5)?white:lilac;
        // Wide metal facet with an amber inlay on each diagonal.
        if(a>=22 && b>=22 && h>=66){
            if(h<70)c=dark;
            else if(h<78)c=y<0?grey:steel;
            else c=y<0?edge:light;
            int q=Math.abs(a-b);
            if(q<=18 && h<81 && h>=68)c=depth;
            if(q<=13 && h<79 && h>=70)c=y<0?gold:orange;
        }
        if(a<13 && b>=43)c=dark;
        if(a<14 && b>=48 && b<55)c=steel;
        if(a>41 && b<20)c=dark;
        if(a>41 && b>=15 && b<19)c=y<0?grey:iron;
        return c;
    }
    static int arm(int x,int y){
        int a=abs(x),b=abs(y),s=abs(a-54);
        int c=ring(x,y);
        if(!oct(s,b,17,8))return c;
        int f=side(x<0?53-a:a-54,y,7);
        c=black;
        if(oct(s,b,14,7))c=frame[f];
        if(oct(s,b,11,5))c=under[f];
        if(s+b<12)c=depth;
        if(s+b<9)c=y<0?lilac:iris;
        if(s+b<6)c=violet;
        if(s+b<3)c=white;
        return c;
    }
    static int lock(int x,int y){
        int a=abs(x),b=abs(y);
        if(a>=17 || b<40 || b>=63 || a+b>74 || b-a<29)return -1;
        int c=under[side(x,y<0?y+52:y-52,9)];
        if(a<14 && b>=44 && b<60 && a+b<71 && b-a>=33)c=y<0?light:steel;
        if(a<11 && b<57 && b>=44 && b-a>=37)c=dark;
        if(a<7 && b>=45 && b<55 && b-a>=41)c=y<0?gold:rust;
        if(a<7 && b>=49 && b<54)c=orange;
        return c;
    }
    interface Pixel { int at(int x,int y); }
    static BufferedImage make(Pixel fn){
        BufferedImage out=new BufferedImage(N,N,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<N;y++)for(int x=0;x<N;x++){
            int c=fn.at(x-C,y-C);
            if(c!=-1)out.setRGB(x,y,0xff000000|c);
        }
        return out;
    }
    static BufferedImage outline(BufferedImage layer){
        return make((x,y)->{
            for(int j=-2;j<=2;j++)for(int i=-2;i<=2;i++){
                int u=x+C+i,v=y+C+j;
                if(Math.abs(i)+Math.abs(j)<=3 && u>=0 && v>=0 && u<N && v<N && layer.getRGB(u,v)!=0)return black;
            }
            return -1;
        });
    }
    static BufferedImage combine(BufferedImage... parts){
        BufferedImage out=new BufferedImage(N,N,BufferedImage.TYPE_INT_ARGB);
        for(var p:parts)for(int y=0;y<N;y++)for(int x=0;x<N;x++){
            int c=p.getRGB(x,y);if(c!=0)out.setRGB(x,y,c);
        }
        return out;
    }
    static void save(String suffix, BufferedImage image)throws IOException{
        ImageIO.write(image,"png",Path.of("assets/sprites/warp-gate"+suffix+".png").toFile());
    }
    public static void main(String[] args)throws IOException{
        var base=make(WarpGateSprites::base);
        var top=make(WarpGateSprites::top);
        var in=make((x,y)->port(x,y,false));
        var out=make((x,y)->port(x,y,true));
        var l=make((x,y)->x<0?arm(x,y):-1);
        var r=make((x,y)->x>=0?arm(x,y):-1);
        var cap=make(WarpGateSprites::lock);
        var ol=outline(l);var or=outline(r);var oc=outline(cap);
        var rotor=combine(ol,or,oc,l,r,cap);
        save("-base",base);save("-in",in);save("-out",out);save("-top",top);
        save("-left",l);save("-right",r);save("-cap",cap);
        save("-left-outline",ol);save("-right-outline",or);save("-cap-outline",oc);
        save("",rotor);save("-full",combine(base,out,top,rotor));
    }
}

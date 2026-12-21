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
    static final int black=0x23232d, depth=0x30303c, dark=0x444451, iron=0x5a5c6c,
        steel=0x787b8b, grey=0x9b9eac, light=0xbac1cc, edge=0xd5dbe1;
    static final int rust=0xc75d3f, orange=0xff8a47, gold=0xffbd80;
    static final int plum=0x432e63, iris=0x925bd9,
        violet=0xb67dff, lilac=0xdcbaff, white=0xfff2ff;

    static boolean oct(int x,int y,int r,int s){
        return Math.max(x,y)<r && x+y<r+s;
    }
    static int abs(int x){return x<0 ? -1-x : x;}

    static int base(int x,int y){
        int a=abs(x), b=abs(y), h=a+b;
        // A single cut crystal, with open space around it when the arms move.
        if(h<7)return black;
        if(h<21)return y<0 ? (x<0?lilac:white) : (x<0?iris:violet);
        if(oct(a,b,34,15))return black;
        if(oct(a,b,48,20))return plum;
        if(oct(a,b,66,28))return depth;
        if(Math.min(a,b)<18)return dark;
        if(Math.min(a,b)<26)return iron;
        return black;
    }

    // Each corner is one chamfered plate with a broad copper contact.
    static int top(int x,int y){
        int a=abs(x), b=abs(y), h=a+b, m=Math.max(a,b), n=Math.min(a,b);
        if(n<25 || h<95 || h>=154)return -1;
        if(n>=46 && h>=108 && m<71){
            if(h>=129)return y<0?gold:rust;
            return orange;
        }
        if(m>=73)return y<0?light:iron;
        if(h<104)return y<0?iron:dark;
        return y<0?grey:steel;
    }

    static int port(int x,int y,boolean out){
        int u=out?x:-1-x, v=abs(y);
        if(u<40 || v>=25)return -1;
        if(v>=17)return y<0?steel:iron;
        if(v<14 && u+v>=74 && u+v<80)return out?gold:violet;
        return depth;
    }

    // One continuous energy band inside each silver half. The armor is
    // shaded by facet, with a single wide bevel along the outside edge.
    static int ring(int x,int y){
        int a=abs(x), b=abs(y);
        if(a<8 || !oct(a,b,61,26) || oct(a,b,31,13))return -1;
        if(oct(a,b,43,18))return y<0?violet:lilac;
        boolean bevel=!oct(a,b,55,23);
        if(b<21)return x<0 ? (bevel?iron:steel) : (bevel?light:grey);
        if(a<21)return y<0 ? (bevel?edge:light) : (bevel?iron:steel);
        return y<0 ? (bevel?light:grey) : (bevel?iron:steel);
    }

    static int arm(int x,int y){
        int a=abs(x), b=abs(y), s=abs(a-54);
        if(!oct(s,b,17,9))return ring(x,y);
        if(s+b<13)return y<0?lilac:violet;
        return y<0?iron:dark;
    }

    static int lock(int x,int y){
        int a=abs(x), b=abs(y);
        if(a>=17 || b<40 || b>=61 || a+b>=73 || b-a<29)return -1;
        if(a<11 && b>=44 && b<57 && b-a>=38)return b<52?orange:(y<0?gold:rust);
        return y<0?iron:dark;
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

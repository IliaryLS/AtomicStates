import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Pixel sources for the six StackConveyor regions. Run java tools/EntangleConveyorSprites.java. */
public final class EntangleConveyorSprites {
    static final int N=32, CLEAR=-1, shadow=0x332e45, dark=0x3f394f, steel=0xa9a5b9,
        violet=0xb67dff, lilac=0xceacff;

    // Fold along the boundary between the two central pixels.
    static int abs(int i){ return i<0 ? -1-i : i; }

    // Movement, intake and discharge use the same pivot. No floor under the glyphs.
    static int deck(int x,int y,int mode){
        int a=abs(x), b=abs(y), h=a+b;
        if(mode==0){
            int d=x+b;
            if(b>=8 || x<-5 || x>=6 || d<-1 || d>=8) return CLEAR;
            if(b>=7 || x<-4 || x>=5 || d<1 || d>=6) return shadow;
            return y<0 ? lilac : violet;
        }
        if(h>=(mode==1 ? 8 : 10) || mode==2 && h<3) return CLEAR;
        if(h>=(mode==1 ? 6 : 8) || mode==2 && h<5) return shadow;
        return y<0 ? lilac : violet;
    }

    // Only the right edge is exported. The game rotates it onto unconnected sides.
    static int edge(int x,int y){
        int b=abs(y);
        if(x<12 || x>14 || b>=9 || b+x>=23) return CLEAR;
        return x==12 ? shadow : steel;
    }

    static int stack(int x,int y){
        int a=abs(x), b=abs(y), h=a+b;
        if(a>=11 || b>=11 || h>=16) return CLEAR;
        if(h>=13) return h==15 ? shadow : violet;
        return dark;
    }

    public static void main(String[] args) throws Exception {
        String[] suffix={"-0","-1","-2","-edge","-stack",""};
        for(int part=0;part<suffix.length;part++){
            var image=new BufferedImage(N,N,BufferedImage.TYPE_INT_ARGB);
            for(int y=-16;y<16;y++) for(int x=-16;x<16;x++){
                int color=switch(part){
                    case 3 -> edge(x,y);
                    case 4 -> stack(x,y);
                    case 5 -> {
                        int side=edge(abs(y),x);
                        yield side>=0 ? side : deck(x,y,0);
                    }
                    default -> deck(x,y,part);
                };
                if(color!=CLEAR) image.setRGB(x+16,y+16,0xff000000|color);
            }
            var path=Path.of("assets/sprites/entangle-conveyor"+suffix[part]+".png");
            ImageIO.write(image,"png",path.toFile());
        }
    }
}

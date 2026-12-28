import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Pixel sources for the six StackConveyor regions. Run java tools/EntangleConveyorSprites.java. */
public final class EntangleConveyorSprites {
    static final int N=32, clear=0, steel=0xffa9a5b9, violet=0xffb67dff;
    static final int[] glowAlpha={255,86,56,35,20,10,4};

    // Fold along the boundary between the two central pixels.
    static int abs(int i){ return i<0 ? -1-i : i; }

    // Only the right edge is exported. The game rotates it onto unconnected sides.
    static int edge(int x,int y){
        int b=abs(y);
        return x>=13 && x<=14 && b<9 && b+x<23 ? steel : clear;
    }

    // Movement, intake and discharge share a pivot. The UI icon adds both rails.
    static int pixel(int part,int x,int y){
        int a=abs(x), b=abs(y), h=a+b;
        return switch(part){
            case 0 -> b<7 && x>=-4 && x<5 && x+b>=1 && x+b<6 ? violet : clear;
            case 1 -> h<6 ? violet : clear;
            case 2 -> h>=5 && h<8 ? violet : clear;
            case 3 -> edge(x,y);
            // Leave the item itself exposed between four moving points of light.
            case 4 -> a<10 && b<10 && h>=14 && h<=16 ? violet : clear;
            case 5 -> edge(b,x)!=clear ? steel : pixel(0,x,y);
            default -> throw new IllegalArgumentException();
        };
    }

    // Bake a soft falloff into the alpha channel. No power connection or per-tile light.
    static int illuminate(int part,int x,int y){
        int color=pixel(part,x,y);
        if(color!=clear || part==3) return color;
        int radius=glowAlpha.length-1, nearest=radius+1;
        for(int dx=-radius;dx<=radius;dx++) for(int dy=-radius;dy<=radius;dy++){
            int d=Math.abs(dx)+Math.abs(dy);
            if(d<nearest && pixel(part,x+dx,y+dy)==violet) nearest=d;
        }
        return nearest>radius ? clear : (glowAlpha[nearest]<<24) | (violet&0xffffff);
    }

    public static void main(String[] args) throws Exception {
        String[] suffix={"-0","-1","-2","-edge","-stack",""};
        for(int part=0;part<suffix.length;part++){
            var image=new BufferedImage(N,N,BufferedImage.TYPE_INT_ARGB);
            for(int y=-16;y<16;y++) for(int x=-16;x<16;x++){
                image.setRGB(x+16,y+16,illuminate(part,x,y));
            }
            var path=Path.of("assets/sprites/entangle-conveyor"+suffix[part]+".png");
            ImageIO.write(image,"png",path.toFile());
        }
    }
}

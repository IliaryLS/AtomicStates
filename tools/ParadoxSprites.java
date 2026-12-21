import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Three-tile power plant. Run java tools/ParadoxSprites.java from the repo root.
 * The three interrupted rings share a pivot between the four central pixels.
 * Without arguments writes game assets only. Pass --preview to also export
 * nearest-neighbour inspection sheets into dist/paradox-preview.
 */
public final class ParadoxSprites {
    static final int N=96, C=N/2, clear=-1;
    static final int pit=0x16151f, shadow=0x2d2d3a, dark=0x474957, iron=0x5d6071,
        steel=0x797e90, grey=0x9ca2b1, silver=0xc2cad4;
    static final int orange=0xff8a47, amber=0xffc48a;
    static final int iris=0x7046a6, violet=0xb67dff, white=0xf0e8ff;

    // Coordinates run from -48 to 47. Reflect around the pixel boundary.
    static int abs(int i){ return i<0 ? -1-i : i; }

    static boolean oct(int a,int b,int r,int h){
        return a<r && b<r && a+b<h;
    }

    // Single steel sill on each side of the well.
    static int base(int x,int y){
        int a=abs(x), b=abs(y), m=Math.max(a,b);
        if(a+b>=89)return clear;
        if(oct(a,b,38,54))return pit;
        if(m<40)return shadow;
        if(m>=45)return a>b ? iron : y<0 ? grey : shadow;
        return b>a && y<0 ? iron : dark;
    }

    // Keep the three tracks legible when they turn past one another.
    static int outer(int x,int y){
        int a=abs(x), b=abs(y);
        if(!oct(a,b,35,49) || oct(a,b,28,39) || Math.min(a,b)<5)return clear;
        return oct(a,b,30,42)?iron:steel;
    }

    static int middle(int x,int y){
        int a=abs(x), b=abs(y);
        if(!oct(a,b,25,35) || oct(a,b,20,28) || Math.abs(a-b)<6)return clear;
        return oct(a,b,22,31)?iris:violet;
    }

    static int inner(int x,int y){
        int a=abs(x), b=abs(y);
        if(!oct(a,b,17,24) || oct(a,b,14,20) || Math.min(a,b)<3)return clear;
        return white;
    }

    // Fixed masses overhang the outer track. Light hits the north bevel
    // of each housing and the upper edge of its raised orange plate.
    static boolean plate(int a,int b){
        return Math.abs(a-b)<8 && a+b>=59 && a+b<78;
    }

    static int top(int x,int y){
        int a=abs(x), b=abs(y), n=Math.min(a,b), h=a+b;
        boolean up=y<0;
        if(oct(a,b,10,14))return 0;
        if(oct(a,b,12,17))return iris;
        if(n<15 || h<48 || h>=89)return clear;
        if(h<51 || n<17)return shadow;
        if(plate(a,b))return (up?h>=73:h<64)?amber:orange;
        if(Math.abs(a-b)<8 && h>=55 && h<83 && (up?h<59:h>=78))return dark;
        if(h>=83 || Math.max(a,b)>=45)return up?silver:dark;
        if(h<55 || n<21)return up?iron:grey;
        return up?grey:steel;
    }

    static int glow(int x,int y){
        int a=abs(x), b=abs(y);
        if(oct(a,b,12,17) && !oct(a,b,10,14))return violet;
        return plate(a,b)?orange:clear;
    }

    interface Pixel { int at(int x,int y); }

    static BufferedImage make(Pixel f){
        var img=new BufferedImage(N,N,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<N;y++)for(int x=0;x<N;x++){
            int rgb=f.at(x-C,y-C);
            if(rgb!=clear)img.setRGB(x,y,0xff000000|rgb);
        }
        return img;
    }

    static BufferedImage join(BufferedImage... parts){
        var img=new BufferedImage(N,N,BufferedImage.TYPE_INT_ARGB);
        for(var part:parts)for(int y=0;y<N;y++)for(int x=0;x<N;x++){
            int c=part.getRGB(x,y);
            if(c!=0)img.setRGB(x,y,c);
        }
        return img;
    }

    static void save(String suffix,BufferedImage img)throws IOException{
        ImageIO.write(img,"png",Path.of("assets/sprites/paradox-reactor"+suffix+".png").toFile());
    }

    static BufferedImage rotate(BufferedImage img,double degrees){
        double s=Math.sin(Math.toRadians(degrees)), c=Math.cos(Math.toRadians(degrees));
        return make((x,y)->{
            int a=(int)Math.floor((x+0.5)*c-(y+0.5)*s)+C;
            int b=(int)Math.floor((x+0.5)*s+(y+0.5)*c)+C;
            if(a<0 || b<0 || a>=N || b>=N)return clear;
            int rgba=img.getRGB(a,b);
            return rgba==0 ? clear : rgba&0xffffff;
        });
    }

    static BufferedImage zoom(BufferedImage img,int scale){
        var result=new BufferedImage(N*scale,N*scale,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<N*scale;y++)for(int x=0;x<N*scale;x++)
            result.setRGB(x,y,img.getRGB(x/scale,y/scale));
        return result;
    }

    static void preview(BufferedImage base,BufferedImage outer,BufferedImage middle,
                        BufferedImage inner,BufferedImage top)throws IOException{
        Path path=Files.createDirectories(Path.of("dist/paradox-preview"));
        ImageIO.write(zoom(join(base,outer,middle,inner,top),6),"png",path.resolve("full-6x.png").toFile());
        var sheet=new BufferedImage(928,320,BufferedImage.TYPE_INT_RGB);
        var g=sheet.createGraphics();
        g.setColor(new java.awt.Color(pit));
        g.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
        for(int i=0;i<3;i++){
            int t=i*41;
            var frame=join(base,rotate(outer,t*0.38),rotate(middle,-t*0.65),rotate(inner,t*1.1),top);
            g.drawImage(zoom(frame,3),16+i*304,16,null);
        }
        g.dispose();
        ImageIO.write(sheet,"png",path.resolve("ring-check.png").toFile());
    }

    public static void main(String[] args)throws IOException{
        var base=make(ParadoxSprites::base);
        var outer=make(ParadoxSprites::outer);
        var middle=make(ParadoxSprites::middle);
        var inner=make(ParadoxSprites::inner);
        var top=make(ParadoxSprites::top);
        var full=join(base,outer,middle,inner,top);
        save("",base);
        save("-outer",outer);
        save("-middle",middle);
        save("-inner",inner);
        save("-top",top);
        save("-glow",make(ParadoxSprites::glow));
        save("-full",full);
        if(args.length==1 && args[0].equals("--preview"))preview(base,outer,middle,inner,top);
    }
}

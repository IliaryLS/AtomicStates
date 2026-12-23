import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** From the repo root, java tools/CaesuraSprites.java [--preview]. */
public final class CaesuraSprites {
    static final int N=128, C=N/2;
    static final int ink=0x292934, well=0x363744, dark=0x474958, iron=0x626575,
        steel=0x808495, gray=0x9fa5b0, light=0xc3cbd4;
    static final int plum=0x4e3578, iris=0x8955ca, violet=0xb67dff, lilac=0xdbb9ff,
        white=0xf5eaff, orange=0xff8a47, copper=0xb85a37, gold=0xffc187;
    static final Path sprites=Path.of("assets/sprites");
    static BufferedImage image(int size){return new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);}

    // Half profile, mirrored at the end. The top edge of the muzzle is 48 px above the pivot.
    static void face(Graphics2D g,int rgb,int... points){
        int n=points.length/2;
        int[] x=new int[n], y=new int[n];
        for(int i=0;i<n;i++){
            x[i]=points[2*i]; y[i]=points[2*i+1];
            int j=(i+1)%n, dx=Math.abs(x[i]-points[2*j]), dy=Math.abs(y[i]-points[2*j+1]);
            if(dx*dy!=0 && dx!=dy)throw new IllegalArgumentException("Off-grid edge at "+x[i]+","+y[i]);
        }
        g.setColor(new Color(rgb));
        g.fillPolygon(x,y,n);
    }

    static void chassis(Graphics2D g){
        face(g,well,0,36, 23,36, 45,58, 45,91, 25,111, 16,111, 9,118, 0,118);
        face(g,iron,0,41, 23,41, 40,58, 40,92, 25,107, 0,107);
        face(g,dark,0,58, 22,58, 39,75, 39,92, 18,113, 0,113);
        face(g,well,0,55, 20,55, 33,68, 33,89, 17,105, 0,105);
        face(g,dark,24,80, 30,80, 30,89, 15,104, 9,104, 9,95);
        face(g,iron,25,85, 30,85, 17,98, 12,98);
        face(g,steel,0,100, 15,100, 15,106, 8,113, 0,113);
        face(g,iron,0,105, 11,105, 11,110, 8,113, 0,113);
        face(g,well,0,106, 7,106, 7,109, 0,109);
    }

    static void shoulder(Graphics2D g){
        face(g,well,28,41, 39,41, 55,57, 55,84, 31,108, 24,108, 24,94, 34,84, 34,65, 28,59);
        face(g,steel,31,42, 39,42, 55,58, 55,82, 33,104, 26,104, 26,90, 38,78, 38,64, 31,57);
        face(g,light,31,42, 39,42, 55,58, 55,65, 37,47, 31,47);
        face(g,gray,37,47, 49,59, 49,80, 38,91, 38,64, 37,63);
        face(g,iron,55,76, 55,84, 33,106, 26,106, 26,100, 31,100);
        face(g,dark,32,55, 44,67, 44,83, 26,101, 26,90, 36,80, 36,65, 32,61);
        face(g,copper,33,62, 40,69, 40,81, 33,88);
        face(g,orange,33,62, 40,69, 40,75, 33,68);
        face(g,gold,33,62, 40,69, 40,72, 33,65);
    }

    static void rail(Graphics2D g){
        face(g,well,5,16, 17,16, 25,24, 25,42, 32,49, 32,72, 23,81, 15,73, 15,55, 5,45);
        face(g,iron,5,16, 17,16, 25,24, 25,42, 31,48, 31,66, 24,73, 18,67, 18,52, 5,39);
        face(g,gray,5,16, 17,16, 22,21, 22,46, 27,51, 27,61, 12,46, 12,27, 5,20);
        face(g,light,5,16, 17,16, 22,21, 12,21, 5,28);
        face(g,steel,12,26, 17,21, 17,46, 27,56, 27,61, 12,46);
        face(g,plum,5,25, 12,18, 12,43, 18,49, 18,56, 5,43);
        face(g,violet,5,25, 10,20, 10,42, 15,47, 15,52, 5,42);
        face(g,lilac,5,25, 10,20, 10,26, 5,31);
        face(g,dark,19,54, 27,62, 27,68, 22,73, 19,70);
    }

    static void lens(Graphics2D g){
        // Suspended prism with a dark collar. The two halves of the collar break at the equator.
        face(g,ink,0,47, 28,75, 0,103);
        face(g,steel,0,49, 25,74, 25,78, 0,103);
        face(g,light,0,49, 25,74, 18,74, 0,56);
        face(g,iron,0,96, 18,78, 25,78, 0,103);
        face(g,well,0,56, 20,76, 0,96);
        face(g,plum,0,60, 16,76, 0,92);
        face(g,iris,0,60, 16,76, 10,76, 0,86);
        face(g,violet,0,60, 16,76, 0,76);
        face(g,lilac,0,60, 8,68, 0,76);
        face(g,white,0,69, 7,76, 0,83);
        face(g,well,18,74, 28,74, 28,78, 18,78);
    }

    static void heat(Graphics2D g){
        face(g,violet,5,25, 10,20, 10,42, 15,47, 15,52, 5,42);
        face(g,white,5,25, 7,23, 7,41, 5,39);
        face(g,violet,0,60, 16,76, 0,92);
        face(g,white,0,66, 10,76, 0,86);
        face(g,orange,33,62, 40,69, 40,75, 33,68);
    }

    static BufferedImage turret(boolean hot){
        var half=image(N);
        var g=half.createGraphics();
        if(hot)heat(g);
        else {chassis(g); shoulder(g); rail(g); lens(g);}
        g.dispose();
        var whole=image(N);
        for(int y=0;y<N;y++)for(int i=0;i<C;i++){
            int c=half.getRGB(i,y);
            whole.setRGB(C-1-i,y,c);
            whole.setRGB(C+i,y,c);
        }
        if(hot)return whole;
        // Manual three-pixel outline with diagonal corners.
        var result=image(N);
        for(int y=0;y<N;y++)for(int x=0;x<N;x++){
            if(whole.getRGB(x,y)==0)continue;
            for(int u=-3;u<=3;u++)for(int v=-3;v<=3;v++)
                if(Math.abs(u)+Math.abs(v)<=4)result.setRGB(x+u,y+v,0xff000000|ink);
        }
        g=result.createGraphics();
        g.drawImage(whole,0,0,null);
        g.dispose();
        return result;
    }

    static BufferedImage icon(boolean pause){
        var icon=image(32);
        var g=icon.createGraphics();
        for(int i=0;i<2;i++){
            if(pause){
                face(g,0x488ab6,2,9, 9,2, 16,2, 16,5, 10,5, 5,10, 5,16, 2,16);
                face(g,0x78dcf4,9,10, 11,8, 14,8, 14,22, 12,24, 9,24);
                face(g,0xdafcff,9,10, 11,8, 14,8, 14,12, 9,17);
            }else{
                face(g,iris,2,10, 10,2, 10,7, 23,7, 29,13, 29,15, 24,15, 21,12, 10,12, 10,18);
                face(g,violet,2,10, 10,2, 10,7, 23,7, 26,10, 8,10, 6,12, 4,12);
                face(g,white,2,10, 10,2, 10,5, 5,10);
            }
            g.rotate(Math.PI,16,16);
        }
        g.dispose();
        return icon;
    }

    static void save(BufferedImage image,String sprite)throws Exception{
        ImageIO.write(image,"png",sprites.resolve(sprite+".png").toFile());
    }

    public static void main(String[] args)throws Exception{
        var turret=turret(false);
        var heat=turret(true);
        var daze=icon(false);
        var pause=icon(true);
        // Identical to Serpulo block-4. Avoid duplicating it in the shipped sprite atlas.
        var full=ImageIO.read(sprites.resolve("wasteland-base.png").toFile());
        var g=full.createGraphics();
        g.drawImage(turret,0,0,null);
        g.dispose();
        save(turret,"caesura");
        save(heat,"caesura-heat");
        save(full,"caesura-full");
        save(daze,"daze");
        save(pause,"phasepause");
        if(args.length==1 && args[0].equals("--preview")){
            var preview=new BufferedImage(736,512,BufferedImage.TYPE_INT_RGB);
            g=preview.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.setColor(new Color(0x20212a)); g.fillRect(0,0,736,512);
            g.drawImage(full,0,0,512,512,null);
            g.drawImage(full,560,48,null);
            g.drawImage(daze,560,208,128,128,null);
            g.drawImage(pause,560,352,128,128,null);
            g.dispose();
            ImageIO.write(preview,"png",Files.createDirectories(Path.of("dist")).resolve("caesura-preview.png").toFile());
        }
    }
}

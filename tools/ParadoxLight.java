import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import static java.lang.Math.*;

/** Procedural light masks for dp-paradox-reactor. Run java tools/ParadoxLight.java. */
public final class ParadoxLight {
    // The disk and its secondary image share the same narrow luminous ridges.
    static double bell(double x){ return exp(-x*x); }
    static double clamp(double x){ return min(1,max(0,x)); }
    static double ridges(double x){
        return 0.86*bell(x/0.053)+0.6*bell((x-0.13)/0.035)+0.5*bell((x+0.09)/0.024)
            +0.55*bell(x/0.22)+0.12*bell(x/0.62);
    }

    // A small fixed palette keeps soft falloff affordable in embedded maps.
    static int light(double v,double warmth){
        if(v<0.021)return 0;
        int warm=v>1.3?0xfffbed:v>0.88?0xffe0ac:v>0.51?0xffae63:0xff733c;
        int cool=v>1.3?0xfffaff:v>0.88?0xe3cfff:v>0.51?0xc086ff:v>0.25?0xab5dff:0x7529ef;
        int mix=(int)round(5*clamp(warmth)),rgb=0;
        for(int i=0;i<24;i+=8){
            int channel=((cool>>i&255)*(5-mix)+(warm>>i&255)*mix)/5;
            rgb|=channel<<i;
        }
        int a=(int)round(31*clamp(v*1.22));
        return (a*255/31<<24)|rgb;
    }

    static int disk(double x,double y){
        double r=hypot(x,y), a=abs(x), theta=atan2(y,x);
        double side=0.88-0.27*tanh(x*1.35);
        // Near side of the disk grazes the shadow. The far side bends above and below it.
        double across=y-0.29*exp(-0.31*x*x);
        double falloff=pow(clamp(1-pow(a/3.85,2)),2);
        double stripe=across/(0.74+0.14*a);
        double front=side*falloff*(ridges(stripe)+0.25*bell(stripe/0.5));
        front*=0.95+0.13*sin(36*stripe+x*3);
        if(r<0.994){
            // Opaque shadow with only the near side of the hot disk in front.
            int c=light(front,1);
            double f=round(15*clamp(front*1.22))/15;
            return 0xff000000 | (int)(4+((c>>16&255)-4)*f)<<16 |
                (int)(2+((c>>8&255)-2)*f)<<8 | (int)(11+((c&255)-11)*f);
        }
        double horizon=(1.56*bell((r-1.025)/0.038)+0.45*bell((r-1.04)/0.14))*(1+0.23*cos(3*theta));
        double bend=hypot(x,y*(y<0?1:1.25))-1.4;
        double arc=ridges(bend)*(y<0?0.84:0.56)*side*clamp(1.5*abs(y));
        double haze=0.28*bell((r-1.36)/0.54)+0.18*bell(y/0.62)*falloff;
        double value=horizon+arc+front+haze;
        // Interpolate the hot disk into the violet arcs without a sharp colour seam.
        double warm=1.4*front+arc*clamp(0.56-0.52*x+0.27*y);
        return light(value,warm/max(1e-9,value));
    }

    // Two trailing arms. Radial phase varies across each arm so the knots are elongated.
    static int spiral(double x,double y){
        double r=hypot(x,y);
        if(r<0.19||r>1)return 0;
        double a=atan2(y,x), p=a+2.22*log(r);
        double t=sin(p);
        double envelope=clamp((r-0.19)*13)*pow(1-r,1.65);
        double stream=bell(t/0.46)*(0.34+0.21*cos(16*r+3*a))
            +0.82*bell(t/0.09)+0.39*bell((t-0.36)/0.048)+0.42*bell((t+0.52)/0.04);
        double knots=pow(0.5+0.5*cos(15*p+4*a),12)*pow(0.5+0.5*cos(9*a-25*r),6);
        return light((stream+1.75*knots+0.09)*envelope,0);
    }

    // Orbiting hot spots leave tapered, slightly eccentric filaments around the disk.
    static double filament(double x,double y,double radius,double angle){
        double u=x*cos(angle)+y*sin(angle), v=y*cos(angle)-x*sin(angle);
        double tail=atan2(v,u);
        if(tail < -0.4)tail+=2*PI;
        double d=hypot(u,v)-radius-0.12*tail;
        double fade=clamp(1+tail*7)*exp(-max(0,tail)*1.55);
        double strands=bell(d/0.042)+0.52*bell((d-0.105)/0.026)+0.4*bell(d/0.21);
        double knot=2.3*bell(hypot(u-radius,v)/0.11)+0.47*bell(hypot(u-radius,v)/0.31)
            +1.25*bell((u-radius)/0.043)*bell(v/0.59)
            +0.94*bell(v/0.038)*bell((u-radius)/0.4);
        return knot+strands*fade;
    }

    static int corona(double x,double y){
        double r=hypot(x,y);
        if(r<1 || r>2.32)return 0;
        double gold=filament(x,y,1.78,0.55);
        double violet=0.83*filament(x,y,1.58,-2.19);
        double haze=0.21*bell((r-1.26)/0.43);
        double value=gold+violet+haze;
        return light(value*clamp((2.32-r)*3),gold/value);
    }

    interface Field { int sample(double x,double y); }

    static void render(String suffix,int w,int h,double scale,Field field)throws Exception {
        var img=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)
            img.setRGB(x,y,field.sample((x+0.5-w/2)/scale,(y+0.5-h/2)/scale));
        ImageIO.write(img,"png",Path.of("assets/sprites/paradox-reactor-"+suffix+".png").toFile());
    }

    public static void main(String[] args)throws Exception {
        render("corona",112,112,24,ParadoxLight::corona);
        render("disk",192,104,24,ParadoxLight::disk);
        render("spiral",144,144,72,ParadoxLight::spiral);
        render("flare",128,48,24,(x,y)->light((1.9*bell(y/0.046)+0.37*bell(y/0.21))*bell(x/1.42)
            +1.63*bell(hypot(x,y)/0.53),0));
    }
}

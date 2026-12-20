import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** North-facing source sprites for the two heavy miners and their scout.
 * Compile together with PlantagoSprites. All edges are checked by Hull. */
public class HighMinerSprites {
    static final int voids=0x343545, shadow=0x414455, dark=0x565666, steel=0x6e7080;
    static final int grey=0x989aa4, rim=0xb0bac0, ash=0xc6ccd5, white=0xe5edf2, pearl=0xfafbff;
    static final int amber=0x996b37, gold=0xeac34f, sun=0xffed9e, flame=0xf59940;
    static final int rose=0xa53b49, red=0xe95055, tip=0xff987c, blood=0x672d44;
    static final int team=0xe3a880, light=0xefe4ca, blue=0x416d9c, ice=0xabdffa;

    // Octagonal housing centred on a hardpoint. x=0 denotes the fuselage.
    static void hub(PlantagoSprites.Hull p, int x, int y, int r, int a, int b) {
        int c = r / 2;
        if(x==0) p.plate(a,b, 0,y-r, c,y-r, r,y-c, r,y+c, c,y+r, 0,y+r);
        else p.plate(a,b, x-c,y-r, x+c,y-r, x+r,y-c, x+r,y+c, x+c,y+r, x-c,y+r, x-r,y+c, x-r,y-c);
    }
    static void cell(PlantagoSprites.Hull p, int y, int r) {
        int c=r/2;
        p.panel(team, 0,y-r, c,y-r, r,y-c, r,y+c, c,y+r, 0,y+r);
        p.panel(light, 0,y-r, c,y-r, r,y-c, r,y, c,y+r-c, 0,y+r-c);
    }

    // A low golden fan. The drive pods sit behind the front pair of petals.
    static void nelumbo(Path out) throws IOException {
        var p = new PlantagoSprites.Hull(94,178);
        p.plate(voids,shadow, 0,22, 18,22, 65,69, 65,128, 40,153, 18,153, 0,135);
        p.plate(dark,steel, 0,44, 14,44, 51,81, 51,112, 26,137, 0,137);
        p.plate(shadow,dark, 0,102, 26,102, 26,152, 0,178);
        p.plate(grey,rim, 0,122, 15,122, 15,153, 0,168);
        p.plate(amber,gold, 0,130, 7,130, 7,155, 0,162);

        // Recessed engine vanes and coolant slots.
        p.plate(shadow,dark, 23,105, 47,105, 57,115, 57,147, 51,153, 29,153, 23,147);
        p.plate(steel,grey, 27,119, 52,119, 52,142, 48,146, 31,146, 27,142);
        p.plate(blue,blue, 29,147, 51,147, 51,153, 29,153);
        p.plate(ice,ice, 33,149, 47,149, 47,153, 33,153);
        for(int y=128;y<=138;y+=5) p.plate(shadow,dark, 31,y, 48,y, 48,y+2, 31,y+2);

        // Swept aft leaves.
        p.plate(dark,steel, 44,95, 80,95, 80,133, 54,159, 54,125, 44,115);
        p.plate(steel,grey, 52,104, 77,104, 77,132, 56,153, 56,122, 52,118);
        p.plate(amber,gold, 62,120, 76,106, 76,129, 62,143);
        p.plate(gold,sun, 71,111, 76,106, 76,129, 71,134);

        // Lateral vector plates, cut through at the leading edge.
        p.plate(shadow,dark, 31,72, 50,53, 94,53, 94,90, 68,116, 49,116, 31,98);
        p.plate(grey,ash, 36,77, 55,58, 94,58, 94,84, 67,111, 51,111, 36,96);
        p.plate(amber,flame, 42,88, 72,58, 94,58, 94,76, 66,104, 53,104, 42,93);
        p.plate(gold,gold, 50,86, 78,58, 94,58, 94,70, 68,96, 60,96);
        p.plate(sun,pearl, 61,75, 78,58, 94,58, 89,63, 79,63, 67,75);
        p.panel(team, 79,94, 92,81, 92,89, 79,102);

        // Front petals and bright axial collector.
        p.plate(steel,grey, 9,42, 44,7, 55,7, 55,26, 75,26, 75,51, 43,83, 9,83);
        p.plate(ash,white, 13,42, 48,7, 55,7, 55,29, 72,29, 72,48, 46,74, 13,74);
        p.plate(amber,flame, 20,57, 48,29, 72,29, 72,40, 42,70, 20,70);
        p.plate(gold,sun, 31,53, 55,29, 72,29, 44,57, 31,57);
        p.plate(sun,pearl, 46,38, 55,29, 72,29, 68,33, 57,33, 52,38);
        p.plate(grey,ash, 15,41, 49,7, 49,25, 20,54, 15,54);
        p.plate(amber,gold, 21,41, 44,18, 44,26, 21,49);
        p.plate(shadow,dark, 0,0, 6,0, 24,18, 24,53, 13,64, 0,64);
        p.plate(ash,white, 0,0, 5,0, 21,16, 21,46, 9,58, 0,58);
        p.plate(gold,sun, 0,4, 15,19, 15,37, 0,52);
        p.plate(amber,flame, 0,12, 8,20, 8,35, 0,43);

        hub(p,0,89,43,shadow,dark);
        hub(p,0,87,39,grey,ash);
        hub(p,0,87,34,amber,gold);
        hub(p,0,87,29,voids,shadow);
        cell(p,87,21);
        p.plate(blue,blue, 0,54, 9,54, 5,58, 0,58);
        p.plate(ice,ice, 0,53, 8,53, 6,55, 0,55);
        p.save(out,"nelumbo");
    }

    static void bulbil(Path out) throws IOException {
        var p=new PlantagoSprites.Hull(16,34);
        p.plate(shadow,dark, 0,4, 4,4, 16,16, 16,25, 11,25, 6,20, 6,33, 0,33);
        p.plate(rose,red, 3,5, 8,0, 11,0, 11,8, 16,13, 16,21, 3,8);
        p.plate(tip,tip, 8,0, 11,0, 11,4, 8,7);
        hub(p,0,16,9,steel,grey);
        cell(p,16,6);
        p.plate(ice,ice, 0,30, 4,30, 4,33, 0,33);
        p.save(out,"bulbil");
    }

    // The carrier has recurved red petals, two drone bays, and a light filament on each outer arm.
    static void lycoris(Path out) throws IOException {
        var p=new PlantagoSprites.Hull(150,288);
        p.plate(voids,shadow, 0,54, 32,54, 103,125, 103,194, 60,237, 0,237);
        p.plate(dark,steel, 0,61, 28,61, 88,121, 88,183, 47,224, 0,224);

        // Wing roots, trailing spurs and engines.
        p.plate(blood,rose, 10,190, 60,190, 85,215, 85,251, 68,268, 68,222, 48,202, 10,202);
        p.plate(dark,steel, 28,183, 60,183, 79,202, 79,232, 65,246, 41,246, 28,233);
        p.plate(grey,rim, 36,189, 58,189, 72,203, 72,228, 62,238, 43,238, 36,231);
        p.plate(blue,blue, 41,236, 70,236, 70,245, 41,245);
        p.plate(ice,ice, 46,240, 66,240, 66,247, 46,247);
        for(int y=211;y<232;y+=7) p.plate(shadow,dark, 44,y, 66,y, 66,y+4, 44,y+4);
        p.plate(shadow,dark, 0,174, 24,174, 41,191, 41,255, 8,288, 0,288);
        p.plate(rose,red, 0,199, 12,199, 35,222, 35,253, 5,283, 0,283);
        p.plate(red,tip, 0,229, 12,229, 12,271, 0,283);
        p.plate(voids,shadow, 0,214, 6,214, 6,261, 0,267);

        // Outer hooked petals.
        p.plate(shadow,dark, 62,157, 104,115, 130,115, 150,135, 150,185, 119,216, 119,185, 97,185, 66,216, 62,216);
        p.plate(rose,red, 83,147, 110,120, 129,120, 150,141, 150,181, 125,206, 125,169, 116,160, 83,160);
        p.plate(red,tip, 90,145, 115,120, 129,120, 149,140, 149,152, 128,131, 116,131, 102,145);
        p.plate(blood,rose, 91,171, 118,171, 118,203, 82,239, 82,220, 99,203, 99,188, 91,180);
        p.plate(red,tip, 104,178, 113,178, 113,202, 82,233, 82,225, 104,203);
        // Antennae protrude between the blades.
        p.plate(amber,gold, 56,119, 110,65, 133,65, 133,71, 112,71, 62,121, 56,121);
        hub(p,135,68,9,gold,sun);
        p.plate(amber,gold, 62,189, 68,189, 68,208, 102,242, 102,261, 96,261, 96,244, 62,210);
        hub(p,99,260,8,gold,sun);

        // Tall dorsal crescents.
        p.plate(blood,rose, 32,96, 32,45, 61,16, 102,16, 117,31, 117,69, 100,86, 100,45, 93,38, 80,38, 63,55, 63,95, 47,111);
        p.plate(rose,red, 39,94, 39,44, 67,16, 102,16, 117,31, 117,55, 109,63, 109,39, 97,27, 78,27, 53,52, 53,80);
        p.plate(red,tip, 49,44, 77,16, 102,16, 109,23, 79,23, 55,47, 49,47);
        p.plate(steel,grey, 32,112, 90,54, 90,78, 60,108, 60,130, 32,130);
        p.plate(rose,red, 46,113, 86,73, 86,87, 61,112, 61,128, 46,128);
        p.plate(shadow,dark, 0,0, 12,0, 38,26, 38,86, 24,100, 0,100);
        p.plate(rose,red, 0,0, 12,0, 33,21, 33,76, 16,93, 0,93);
        p.plate(red,tip, 0,0, 10,0, 28,18, 28,34, 0,6);
        p.plate(dark,steel, 0,17, 18,35, 18,62, 0,80);
        p.plate(ice,ice, 0,27, 10,37, 10,49, 0,39);

        // Two independent launch bays.
        hub(p,91,150,37,voids,shadow);
        hub(p,91,149,32,grey,ash);
        hub(p,91,149,27,dark,steel);
        hub(p,91,149,20,voids,shadow);
        p.panel(team, 76,145, 91,130, 106,145, 106,158, 91,143, 76,158);
        p.plate(blue,ice, 81,164, 101,164, 101,169, 81,169);

        hub(p,0,143,68,shadow,dark);
        hub(p,0,143,62,steel,grey);
        hub(p,0,143,54,rose,red);
        hub(p,0,143,45,voids,shadow);
        cell(p,143,34);
        p.plate(gold,sun, 0,85, 25,85, 19,91, 0,91);
        p.plate(gold,sun, 0,195, 19,195, 25,201, 0,201);
        p.save(out,"lycoris");
    }

    // The two chevrons leave room for a repair cross at status-icon scale.
    static void overdrive(Path out) throws IOException {
        var p = new PlantagoSprites.Hull(12,24);
        p.plate(gold,sun, 0,0, 3,0, 10,7, 10,11, 8,11, 1,4, 0,4);
        p.plate(amber,gold, 0,7, 2,7, 7,12, 7,15, 5,15, 1,11, 0,11);
        p.plate(gold,sun, 7,20, 12,15, 12,19, 7,24, 5,24, 5,22);
        p.plate(white,pearl, 0,14, 2,14, 2,17, 5,17, 5,21, 2,21, 2,24, 0,24);
        PlantagoSprites.write(p.body, out, "nelumbo-overdrive");
    }

    public static void main(String[] args) throws IOException {
        Path out=Files.createDirectories(Path.of(args[0]));
        nelumbo(out);
        lycoris(out);
        bulbil(out);
        overdrive(out);
    }
}

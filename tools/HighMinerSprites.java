import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** North-facing support aircraft. Compile with PlantagoSprites.java. */
public final class HighMinerSprites {
    static final int base = PlantagoSprites.base, mid = PlantagoSprites.mid, top = PlantagoSprites.top;
    static final int pink = PlantagoSprites.pink, rose = PlantagoSprites.rose;
    static final int team = PlantagoSprites.team, shade = PlantagoSprites.shade;

    private static void nelumbo(Path out) throws IOException {
        var p = new PlantagoSprites.Hull(98,188);
        // Faceted fan. The three pairs of leaves share a solid root, with
        // clear notches between the leading edges and around the central nozzle.
        p.face(base, 0,0, 9,0, 30,21, 30,33, 39,42, 65,16, 73,16, 78,21,
            78,53, 68,63, 83,63, 98,78, 98,113, 82,129, 74,129, 68,123,
            60,131, 73,144, 73,156, 41,188, 32,188, 18,174, 18,159,
            26,151, 0,151);
        // A straight exhaust lip keeps the flame clear of the aft vanes.
        p.face(mid, 19,119, 35,103, 51,119, 51,130, 68,147, 68,155,
            44,179, 30,179, 22,171, 22,165, 38,149, 19,130);
        p.face(top, 40,128, 52,128, 66,142, 66,148, 59,155, 40,136);
        p.bar(base, 37,169, 6,-13);
        p.bar(rose, 26,137, 7,11);
        p.bar(pink, 26,132, 7,11);
        p.face(mid, 0,100, 24,124, 24,130, 8,146, 0,146);

        // Outer sweep, with one long inset on each wing.
        p.face(mid, 29,77, 43,63, 83,63, 98,78, 98,105, 81,122, 74,122);
        p.face(top, 46,70, 60,56, 76,56, 98,78, 98,95, 82,111, 73,111, 54,92, 54,78);
        p.face(mid, 62,74, 73,63, 83,63, 93,73, 93,83, 72,104, 62,94);
        p.bar(rose, 67,95, 8,-15);
        p.bar(pink, 67,90, 8,-15);
        p.face(base, 47,81, 53,81, 80,108, 73,115, 47,89);
        p.marker(82,110,6);

        // Long inner petals lean forward from the central deck.
        p.face(mid, 12,69, 65,16, 73,16, 78,21, 78,47, 40,85, 12,85);
        p.face(top, 15,66, 65,16, 73,16, 78,21, 78,32, 36,74, 15,74);
        p.bar(base, 39,72, 6,-22);
        p.bar(rose, 45,55, 10,-19);
        p.bar(pink, 45,49, 10,-19);
        p.diamond(mid, 67,24,4);

        // Shoulder cut, central petal and overdrive emitter.
        p.face(base, 0,10, 22,32, 22,41, 58,77, 58,101, 45,114, 0,114);
        p.face(mid, 0,9, 10,9, 30,29, 30,39, 56,65, 56,91,
            42,105, 30,105, 0,75);
        p.face(top, 0,0, 9,0, 30,21, 30,39, 39,48, 29,58, 0,29);
        p.face(mid, 0,7, 5,7, 22,24, 22,39, 0,61);
        p.face(rose, 0,11, 10,21, 10,43, 0,53);
        p.face(pink, 0,11, 10,21, 10,35, 0,45);
        p.bar(top, 18,49, 8,20);
        p.diamond(base, 17,66,4);
        p.bar(base, 27,56, 5,14);
        p.marker(46,82,8);
        p.face(top, 0,62, 8,62, 34,88, 34,97, 19,112, 0,112);
        p.face(mid, 0,84, 29,113, 0,142);
        p.face(base, 0,100, 22,122, 22,128, 0,106);
        p.face(rose, 0,116, 14,130, 14,136, 0,122);
        p.face(pink, 0,110, 14,124, 14,131, 0,117);
        p.panel(shade, 0,68, 5,68, 17,80, 17,87, 0,104);
        p.panel(team, 0,68, 5,68, 17,80, 0,97);
        p.save(out, "nelumbo");
    }

    private static void lycoris(Path out) throws IOException {
        var p = new PlantagoSprites.Hull(164,336);
        // Long dorsal spine, swept outer arms and cleft tail. Leave a slot
        // at the root of each aft arm for an engine on the +/-56 px axes.
        p.face(base, 0,0, 16,0, 32,16, 32,44, 44,56, 44,74, 53,83,
            74,62, 74,38, 88,24, 102,24, 128,50, 128,91, 113,106,
            164,157, 164,193, 145,212, 125,212, 114,223, 138,247,
            138,265, 109,294, 85,294, 75,284, 75,265, 68,258, 44,258,
            32,270, 32,314, 10,336, 0,336);

        // Upper split petals. The pink facets span the folded leading edges.
        p.face(mid, 50,86, 74,62, 74,38, 88,24, 102,24, 128,50, 128,77,
            96,109, 66,109, 50,93);
        p.face(top, 74,38, 88,24, 102,24, 128,50, 128,64, 116,76, 74,76);
        p.face(base, 74,58, 85,47, 93,47, 103,57, 103,78, 74,107);
        p.face(rose, 82,40, 92,30, 100,30, 122,52, 122,63, 111,74, 104,74, 82,52);
        p.face(pink, 82,40, 92,30, 100,30, 122,52, 111,63, 105,63);
        p.bar(mid, 60,82, 9,-21);

        // Aft arms contain the two drone cradles, with a clear line between
        // the brighter forward shields and the darker service deck.
        p.face(mid, 38,216, 55,199, 105,199, 105,219, 138,252, 138,258,
            110,286, 92,286, 78,272, 78,256, 68,246, 48,246, 38,236);
        p.face(top, 76,224, 90,210, 98,210, 128,240, 114,254, 106,254);
        p.bar(rose, 95,234, 10,18);
        p.bar(pink, 95,228, 10,18);
        p.face(base, 85,259, 92,252, 104,252, 113,261, 113,266,
            102,277, 93,277, 85,269);
        p.marker(99,264,9);
        p.face(base, 31,226, 41,216, 60,216, 74,230, 74,241, 68,247,
            44,247, 31,234);
        p.bar(mid, 34,226, 7,10);
        p.bar(mid, 48,220, 8,10);

        // Wide shoulders intersect the launch bays on one diagonal.
        p.face(mid, 45,99, 64,80, 101,80, 164,143, 164,185, 146,203,
            129,203, 112,220, 96,220, 76,200, 76,167, 45,136);
        p.face(top, 60,84, 98,84, 164,150, 164,175, 145,194, 122,171,
            111,171, 60,120);
        p.face(mid, 76,90, 92,90, 152,150, 152,164, 139,177, 76,114);
        p.bar(rose, 99,113, 14,39);
        p.bar(pink, 99,105, 14,39);
        p.bar(top, 63,92, 11,27);
        p.diamond(base, 70,100,7);
        p.diamond(mid, 153,177,6);
        p.marker(133,186,10);

        // The two flat octagonal doors are recessed under a single upper lip.
        p.face(base, 58,148, 81,125, 102,125, 126,149, 126,180,
            99,207, 80,207, 58,185);
        p.face(top, 58,148, 81,125, 102,125, 126,149, 126,162,
            100,136, 85,136, 58,163);
        p.face(mid, 67,158, 83,142, 101,142, 117,158, 117,176, 99,194, 85,194, 67,176);
        p.face(base, 67,158, 83,142, 101,142, 117,158, 117,167, 98,148, 86,148, 67,167);
        p.panel(shade, 75,167, 91,151, 107,167, 107,180, 91,164, 75,180);
        p.panel(team, 75,167, 91,151, 107,167, 107,174, 91,158, 75,174);
        p.bar(base, 93,202, 7,10);

        // Central keel and aft team pennant.
        p.face(mid, 0,190, 29,190, 60,221, 60,232, 32,260, 32,304, 9,327, 0,327);
        p.face(top, 0,219, 7,219, 36,248, 20,264, 0,244);
        p.face(base, 0,235, 24,259, 24,299, 0,323);
        p.face(mid, 0,255, 17,272, 17,294, 0,311);
        p.panel(shade, 0,266, 10,276, 10,291, 0,301);
        p.panel(team, 0,266, 10,276, 10,283, 0,293);
        p.bar(base, 27,197, 9,16);

        // Broad front carapace. Keep the centre of the field emitter clear
        // and put team panels on the nose, rear and the two drone hatches.
        p.face(base, 0,27, 16,27, 47,58, 47,80, 73,106, 73,138, 53,158,
            53,201, 25,229, 0,229);
        p.face(mid, 0,0, 16,0, 32,16, 32,44, 47,59, 47,78, 73,104,
            73,122, 49,146, 0,146);
        p.face(top, 0,0, 16,0, 32,16, 32,44, 45,57, 45,72, 21,48, 0,48);
        p.face(base, 0,9, 10,9, 23,22, 23,39, 0,62);
        p.face(mid, 0,9, 10,9, 23,22, 23,29, 0,52);
        p.panel(shade, 0,15, 7,15, 15,23, 15,32, 0,47);
        p.panel(team, 0,15, 7,15, 15,23, 15,25, 0,40);
        p.face(top, 0,61, 15,46, 54,85, 54,101, 45,110, 0,65);
        p.bar(rose, 17,65, 11,25);
        p.bar(pink, 17,58, 11,25);
        p.face(base, 0,81, 13,81, 34,102, 34,115, 0,115);
        p.face(top, 0,94, 8,94, 56,142, 56,179, 14,221, 0,221);
        p.face(mid, 0,125, 17,125, 42,150, 42,183, 0,225);
        p.face(base, 0,119, 7,119, 40,152, 40,165, 15,140, 0,140);
        p.face(rose, 0,134, 34,168, 0,202);
        p.face(pink, 0,134, 34,168, 24,178, 0,178);
        p.bar(base, 44,115, 6,-10);
        p.bar(rose, 31,220, 10,-20);
        p.bar(pink, 31,214, 10,-20);
        p.save(out, "lycoris");
    }

    // The two chevrons leave room for a repair cross at status-icon scale.
    static void overdrive(Path out) throws IOException {
        int gold = PlantagoSprites.gold, sun = PlantagoSprites.sun, amber = PlantagoSprites.amber;
        int white = PlantagoSprites.white, pearl = PlantagoSprites.pearl;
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
        overdrive(out);
    }
}

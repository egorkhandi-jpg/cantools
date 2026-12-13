import com.subaru.canbox.ReverseGate;
import com.subaru.canbox.ReverseGeometry;

public final class V17Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static boolean near(double a, double b, double eps) {
        return Math.abs(a - b) <= eps;
    }

    public static void main(String[] args) {
        ReverseGeometry g = new ReverseGeometry();

        ReverseGeometry.Point nearL = g.projectBehindBumper(0.0, g.bodyWidthM / 2.0, 0f);
        ReverseGeometry.Point nearR = g.projectBehindBumper(0.0, -g.bodyWidthM / 2.0, 0f);
        check(near(nearL.v, 0.91, 0.002), "straight near v=0.91, got " + nearL.v);
        check(near(nearL.u, 0.05, 0.003), "straight near left u=0.05, got " + nearL.u);
        check(near(nearR.u, 0.95, 0.003), "straight near right u=0.95, got " + nearR.u);

        double rStraight = g.turningRadiusSigned(0f);
        check(Double.isInfinite(rStraight), "zero wheel angle gives infinite radius");
        check(Double.isInfinite(g.turningRadiusSigned(1.0f)), "tiny wheel angle gives infinite radius");

        double rLeft = g.turningRadiusSigned(450f);
        double rRight = g.turningRadiusSigned(-450f);
        check(rLeft > 3.5 && rLeft < 4.8, "full-lock left rear radius ~4m, got " + rLeft);
        check(near(rLeft, -rRight, 1e-9), "left/right radius symmetric");

        ReverseGeometry.Point t05 = g.projectBehindBumper(0.5, g.bodyWidthM / 2.0, 0f);
        ReverseGeometry.Point t10 = g.projectBehindBumper(1.0, g.bodyWidthM / 2.0, 0f);
        ReverseGeometry.Point t20 = g.projectBehindBumper(2.0, g.bodyWidthM / 2.0, 0f);
        check(t05.v > t10.v && t10.v > t20.v, "distance ticks ordered near->far (0.5 lower on screen than 1.0 and 2.0)");
        check(t05.v < 0.91 && t20.v > 0.44, "ticks inside static line bounds: " + t05.v + ".." + t20.v);

        ReverseGeometry.Point farL = g.projectBehindBumper(6.68, g.bodyWidthM / 2.0, 0f);
        check(near(farL.v, 0.44, 0.01), "far end v~0.44, got " + farL.v);
        check(near(farL.u, 0.375, 0.01), "far end left u~0.375, got " + farL.u);

        for (double d = 0.0; d <= 3.5; d += 0.25) {
            ReverseGeometry.Point pl = g.projectBehindBumper(d, g.bodyWidthM / 2.0, 450f);
            ReverseGeometry.Point pr = g.projectBehindBumper(d, -g.bodyWidthM / 2.0, 450f);
            ReverseGeometry.Point prMirror = g.projectBehindBumper(d, -g.bodyWidthM / 2.0, -450f);
            check(pl.u < 0.5, "left turn shifts left at d=" + d + " u=" + pl.u);
            check(near(pl.u + prMirror.u, 1.0, 1e-5), "mirror symmetry at d=" + d);
        }

        ReverseGeometry.Point straightL1 = g.projectBehindBumper(1.0, g.bodyWidthM / 2.0, 0f);
        ReverseGeometry.Point turnL1 = g.projectBehindBumper(1.0, g.bodyWidthM / 2.0, 450f);
        ReverseGeometry.Point straightR1 = g.projectBehindBumper(1.0, -g.bodyWidthM / 2.0, 0f);
        ReverseGeometry.Point turnR1 = g.projectBehindBumper(1.0, -g.bodyWidthM / 2.0, 450f);
        double shiftL = turnL1.u - straightL1.u;
        double shiftR = turnR1.u - straightR1.u;
        check(Math.abs(shiftL) > 0.01, "left turn has measurable lateral shift at 1m: " + shiftL);
        check(shiftL < 0 && shiftR < 0, "both rear corners swing LEFT when steering wheel LEFT");
        check(Math.abs(shiftL) > Math.abs(shiftR), "inner corner swings wider than outer at same depth: " + shiftL + " vs " + shiftR);

        double[] xy0 = new double[2];
        double[] xy1 = new double[2];
        g.groundPoint(0.0, g.bodyWidthM / 2.0, rLeft, xy0);
        g.groundPoint(3.0, g.bodyWidthM / 2.0, rLeft, xy1);
        double dInner = Math.hypot(xy1[0] - 0.0, xy1[1] - rLeft);
        double[] xyOut = new double[2];
        g.groundPoint(0.0, -g.bodyWidthM / 2.0, rLeft, xyOut);
        double rIn = Math.hypot(xy0[0], xy0[1] - rLeft);
        double rOut = Math.hypot(xyOut[0], xyOut[1] - rLeft);
        check(near(rIn, Math.hypot(g.rearOverhangM, rLeft - g.bodyWidthM / 2.0), 1e-6), "inner bumper corner radius hypot(overhang, R - W/2)");
        check(near(rOut, Math.hypot(g.rearOverhangM, rLeft + g.bodyWidthM / 2.0), 1e-6), "outer bumper corner radius hypot(overhang, R + W/2)");
        check(near(dInner, rIn, 1e-6), "inner corner stays on its concentric circle");

        String enc = g.encode();
        g.maxDistM = 4.8;
        g.centerU = 0.52;
        ReverseGeometry dec = ReverseGeometry.decode(g.encode());
        check(near(dec.maxDistM, 4.8, 1e-6) && near(dec.centerU, 0.52, 1e-6), "encode/decode roundtrip");
        ReverseGeometry bad = ReverseGeometry.decode("999,1,1,1,1,1,1,1,1,1");
        check(near(bad.wheelbaseM, 2.64, 1e-6) && near(bad.centerU, 0.50, 1e-6), "out-of-range decode falls back to defaults");
        check(enc.length() > 10, "encoded string non-empty");

        ReverseGate gate = new ReverseGate();
        check(!gate.update(true, true, true, false, 1000), "entering R starts 1.5s delay, not shown yet");
        check(gate.isDelaying(1200), "gate reports delaying at +200ms");
        check(!gate.update(true, true, true, false, 2499), "not shown before 1500ms");
        check(gate.update(true, true, true, false, 2500), "shown at 1500ms");
        check(!gate.update(true, true, false, false, 2600), "leaving R to D hides immediately");
        check(!gate.update(true, true, true, false, 2700), "re-entering R restarts delay from zero");
        check(!gate.update(true, true, true, false, 4000), "still hidden at +1300ms after re-entry");
        check(gate.update(true, true, true, false, 4200), "shown again after full 1500ms");

        gate.reset();
        check(!gate.update(true, true, true, false, 5000), "brief R before D: start");
        check(!gate.update(true, true, false, false, 5400), "brief R before D: switched to D at 400ms -> never shown");
        check(!gate.update(true, true, true, false, 5500), "next R press waits full delay again");
        check(!gate.update(true, false, true, false, 8000), "stale CAN never shows lines");
        check(!gate.update(false, true, true, false, 9000), "disabled lines never show");
        check(gate.update(true, true, false, true, 9500), "test mode bypasses R delay");

        System.out.println("V17Test OK: " + checks + " checks passed");
    }
}

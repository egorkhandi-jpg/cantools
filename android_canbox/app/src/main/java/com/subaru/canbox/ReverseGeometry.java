package com.subaru.canbox;

import java.util.Locale;

public final class ReverseGeometry {
    public double wheelbaseM = 2.64;
    public double steerRatio = 14.0;
    public double bodyWidthM = 1.80;
    public double rearOverhangM = 0.90;

    public double horizonV = 0.2589;
    public double depthK = 1.6779;
    public double axisOffsetM = 2.577;
    public double lateralScale = 1.2885;
    public double centerU = 0.50;
    public double maxDistM = 3.5;

    public static final double[] TICK_DISTANCES_M = {2.0, 1.0, 0.5};

    public static final class Point {
        public float u;
        public float v;
        public double xM;
        public double yM;
        public double distM;
        public boolean valid;
    }

    public double turningRadiusSigned(float wheelDeg) {
        double clamped = Math.max(-540f, Math.min(540f, wheelDeg));
        double delta = Math.toRadians(clamped) / steerRatio;
        if (Math.abs(delta) < 2e-3) return Double.POSITIVE_INFINITY;
        return wheelbaseM / Math.tan(delta);
    }

    public void groundPoint(double s, double lateralM, double rSigned, double[] outXY) {
        if (Double.isInfinite(rSigned)) {
            outXY[0] = -rearOverhangM - s;
            outXY[1] = lateralM;
            return;
        }
        double alpha = -s / rSigned;
        double c = Math.cos(alpha);
        double sn = Math.sin(alpha);
        double x0 = -rearOverhangM;
        outXY[0] = x0 * c - (lateralM - rSigned) * sn;
        outXY[1] = rSigned + x0 * sn + (lateralM - rSigned) * c;
    }

    public double solveArcLength(double distM, double lateralM, double rSigned) {
        if (Double.isInfinite(rSigned)) return distM;
        double s = distM;
        double[] xy = new double[2];
        double[] xy2 = new double[2];
        for (int i = 0; i < 4; i++) {
            groundPoint(s, lateralM, rSigned, xy);
            double err = -xy[0] - rearOverhangM - distM;
            groundPoint(s + 0.001, lateralM, rSigned, xy2);
            double deriv = (-xy2[0] - rearOverhangM - distM - err) / 0.001;
            if (Math.abs(deriv) < 1e-6) break;
            s -= err / deriv;
            if (s < 0) s = 0;
        }
        return s;
    }

    public Point projectBehindBumper(double distM, double lateralM, float wheelDeg) {
        double rSigned = turningRadiusSigned(wheelDeg);
        double s = solveArcLength(distM, lateralM, rSigned);
        double[] xy = new double[2];
        groundPoint(s, lateralM, rSigned, xy);
        return projectGround(xy[0], xy[1]);
    }

    public Point projectGround(double xM, double yM) {
        Point p = new Point();
        p.xM = xM;
        p.yM = yM;
        p.distM = -xM - rearOverhangM;
        double denom = p.distM + axisOffsetM;
        p.valid = denom >= 0.20;
        if (denom < 0.20) denom = 0.20;
        p.v = (float) (horizonV + depthK / denom);
        p.u = (float) (centerU - lateralScale * yM / denom);
        return p;
    }

    public void copyFrom(ReverseGeometry o) {
        wheelbaseM = o.wheelbaseM;
        steerRatio = o.steerRatio;
        bodyWidthM = o.bodyWidthM;
        rearOverhangM = o.rearOverhangM;
        horizonV = o.horizonV;
        depthK = o.depthK;
        axisOffsetM = o.axisOffsetM;
        lateralScale = o.lateralScale;
        centerU = o.centerU;
        maxDistM = o.maxDistM;
    }

    public String encode() {
        return String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f",
                wheelbaseM, steerRatio, bodyWidthM, rearOverhangM,
                horizonV, depthK, axisOffsetM, lateralScale, centerU, maxDistM);
    }

    public static ReverseGeometry decode(String raw) {
        ReverseGeometry g = new ReverseGeometry();
        if (raw == null) return g;
        try {
            String[] p = raw.split(",");
            if (p.length < 10) return g;
            double wb = Double.parseDouble(p[0]);
            double sr = Double.parseDouble(p[1]);
            double bw = Double.parseDouble(p[2]);
            double ro = Double.parseDouble(p[3]);
            double hv = Double.parseDouble(p[4]);
            double dk = Double.parseDouble(p[5]);
            double ao = Double.parseDouble(p[6]);
            double ls = Double.parseDouble(p[7]);
            double cu = Double.parseDouble(p[8]);
            double md = Double.parseDouble(p[9]);
            if (wb >= 1.5 && wb <= 5.0) g.wheelbaseM = wb;
            if (sr >= 8.0 && sr <= 25.0) g.steerRatio = sr;
            if (bw >= 1.2 && bw <= 2.5) g.bodyWidthM = bw;
            if (ro >= 0.3 && ro <= 2.0) g.rearOverhangM = ro;
            if (hv >= 0.0 && hv <= 0.6) g.horizonV = hv;
            if (dk >= 0.3 && dk <= 4.0) g.depthK = dk;
            if (ao >= 0.5 && ao <= 6.0) g.axisOffsetM = ao;
            if (ls >= 0.3 && ls <= 3.0) g.lateralScale = ls;
            if (cu >= 0.3 && cu <= 0.7) g.centerU = cu;
            if (md >= 1.0 && md <= 8.0) g.maxDistM = md;
        } catch (Exception ignored) {}
        return g;
    }
}

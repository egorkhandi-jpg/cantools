import com.subaru.canbox.GlbModel;

/** Математика поворота модели по курсу и доводки угла (V34, 2026-12-28). */
public final class V34Test {
    private static int checks = 0;

    private static void ok(boolean cond, String name) {
        checks++;
        if (!cond) {
            System.out.println("FAIL: " + name);
            System.exit(1);
        }
    }

    private static void near(float a, float b, float eps, String name) {
        ok(Math.abs(a - b) <= eps, name + " (got " + a + ", want " + b + ")");
    }

    public static void main(String[] args) {
        float d90 = (float) Math.toRadians(90);

        // rotY(90°): нос (+Z) -> восток (+X); +X -> -Z
        float[] r = GlbModel.rotY(d90);
        float[] p = GlbModel.transformPoint(r, 0, 0, 1);
        near(p[0], 1, 1e-5f, "rotY90 +Z -> +X (x)");
        near(p[2], 0, 1e-5f, "rotY90 +Z -> +X (z)");
        p = GlbModel.transformPoint(r, 1, 0, 0);
        near(p[0], 0, 1e-5f, "rotY90 +X -> -Z (x)");
        near(p[2], -1, 1e-5f, "rotY90 +X -> -Z (z)");

        // rotY(0) = идентичность, rotY(180) разворачивает нос
        p = GlbModel.transformPoint(GlbModel.rotY(0), 0.3f, 0.7f, -0.2f);
        near(p[0], 0.3f, 1e-6f, "rotY0 identity x");
        near(p[2], -0.2f, 1e-6f, "rotY0 identity z");
        p = GlbModel.transformPoint(GlbModel.rotY((float) Math.toRadians(180)), 0, 0, 1);
        near(p[2], -1, 1e-5f, "rotY180 +Z -> -Z");

        // translation
        p = GlbModel.transformPoint(GlbModel.translation(2, 3, 4), 1, 1, 1);
        near(p[0], 3, 1e-6f, "translation x");
        near(p[1], 4, 1e-6f, "translation y");
        near(p[2], 5, 1e-6f, "translation z");

        // вращение вокруг центра модели (T(c)·R·T(-c)): нос на +Z от центра уходит на +X
        float[] c = {1, 0, 0};
        float[] root = GlbModel.mul(GlbModel.translation(c[0], c[1], c[2]),
                GlbModel.mul(GlbModel.rotY(d90), GlbModel.translation(-c[0], -c[1], -c[2])));
        p = GlbModel.transformPoint(root, 1, 0, 1);
        near(p[0], 2, 1e-5f, "поворот вокруг центра: x");
        near(p[2], 0, 1e-5f, "поворот вокруг центра: z");

        // доводка угла кратчайшим путём через 0/360
        float v = GlbModel.lerpAngleDeg(350, 10, 0.5f);
        ok(GlbModel.angleDeltaAbs(v, 0) < 1e-3f, "350 -> 10 (k=0.5) = 0/360");
        v = GlbModel.lerpAngleDeg(10, 350, 0.5f);
        ok(GlbModel.angleDeltaAbs(v, 0) < 1e-3f, "10 -> 350 (k=0.5) = 0/360");
        v = GlbModel.lerpAngleDeg(0, 90, 1f);
        near(v, 90, 1e-5f, "k=1 даёт цель");
        v = GlbModel.lerpAngleDeg(0, 90, 0f);
        near(v, 0, 1e-5f, "k=0 не двигает");
        v = GlbModel.lerpAngleDeg(45, 45, 0.5f);
        near(v, 45, 1e-5f, "цель достигнута — стоит");

        // angleDeltaAbs
        near(GlbModel.angleDeltaAbs(350, 10), 20, 1e-4f, "delta 350/10 = 20");
        near(GlbModel.angleDeltaAbs(0, 180), 180, 1e-4f, "delta 0/180");
        near(GlbModel.angleDeltaAbs(90, 90), 0, 1e-6f, "delta равных = 0");
        near(GlbModel.angleDeltaAbs(10, 350), 20, 1e-4f, "delta симметрична");

        // последовательная доводка сходится к цели
        float cur = 0;
        for (int i = 0; i < 60; i++) cur = GlbModel.lerpAngleDeg(cur, 170, 0.25f);
        ok(GlbModel.angleDeltaAbs(cur, 170) < 0.01f, "сходимость за 60 шагов");

        System.out.println("V34Test: " + checks + " checks PASSED");
    }
}

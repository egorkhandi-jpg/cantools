import com.subaru.canbox.GlbModel;

import java.io.FileInputStream;

public final class V31Test {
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

    public static void main(String[] args) throws Exception {
        String path = args.length > 0 ? args[0] : "app/src/main/assets/models/forester_sj5.glb";
        if (!new java.io.File(path).exists()) {
            System.out.println("V31Test: SKIPPED (нет файла модели " + path + ")");
            return;
        }
        GlbModel m;
        try (FileInputStream in = new FileInputStream(path)) {
            m = GlbModel.parse(in);
        }

        ok(m.nodes.size() == 45, "nodes=45");
        ok(m.meshes.size() == 22, "meshes=22");
        ok(m.materials.size() == 37, "materials=37");
        ok(m.images.size() == 18, "images=18");
        ok(m.sceneRoots.length == 2, "sceneRoots=2");

        int prims = 0, tris = 0, verts = 0;
        for (GlbModel.Mesh mesh : m.meshes) {
            prims += mesh.prims.size();
            for (GlbModel.Primitive p : mesh.prims) {
                if (p.idx != null) tris += p.idx.length / 3;
                else tris += p.pos.length / 9;
                verts += p.pos.length / 3;
                ok(p.pos.length >= 9 && p.pos.length % 3 == 0, "pos vec3 " + mesh.name);
            }
        }
        ok(prims == 81, "primitives=81 (got " + prims + ")");
        ok(tris == 126482, "triangles=126482 (got " + tris + ")");
        ok(verts == 114929, "vertices=114929 (got " + verts + ")");

        for (GlbModel.Image img : m.images) {
            boolean png = img.data.length > 4 && (img.data[0] & 0xFF) == 0x89 && img.data[1] == 'P';
            boolean jpg = img.data.length > 3 && (img.data[0] & 0xFF) == 0xFF && (img.data[1] & 0xFF) == 0xD8;
            ok(png || jpg, "image " + img.mime + " magic");
        }

        String[] need = {"koleso1", "koleso2", "koleso3", "koleso4",
                "door_lf_ok", "door_rf_ok", "door_lr_ok", "door_rr_ok",
                "chassis", "windscreen_ok", "boot_ok", "Subaru_Forester_SJ5_2014",
                "Door_FL_Hinge", "Door_FR_Hinge", "Door_RL_Hinge", "Door_RR_Hinge",
                "Tailgate_Hinge", "Light_Headlights", "Light_Brake_Rear", "Light_Turn_FL_Front"};
        for (String n : need) ok(m.findNode(n) != null, "node " + n);

        // передние колёса по положению (перед = +Z): koleso1 (левое), koleso2 (правое)
        int i1 = m.nodes.indexOf(m.findNode("koleso1"));
        int i2 = m.nodes.indexOf(m.findNode("koleso2"));
        ok(m.nodes.get(i1).t[2] > 0.5f, "koleso1 спереди (+Z)");
        ok(m.nodes.get(i2).t[2] > 0.5f, "koleso2 спереди (+Z)");
        ok(m.nodes.get(i1).t[0] < 0, "koleso1 слева (-X)");
        ok(m.nodes.get(i2).t[0] > 0, "koleso2 справа (+X)");

        // огибающий параллелепипед: габариты Forester SJ ~4.66 × 2.15 × 1.72 м
        float[] b = m.bounds();
        float lenX = b[3] - b[0], lenY = b[4] - b[1], lenZ = b[5] - b[2];
        ok(lenX > 1.9f && lenX < 2.5f, "ширина " + lenX);
        ok(lenY > 1.3f && lenY < 2.1f, "высота " + lenY);
        ok(lenZ > 4.2f && lenZ < 5.2f, "длина " + lenZ);

        // мировые матрицы: родитель идентичен → translation ноды = translation мировой
        float[][] w = m.worldMatrices();
        near(w[i1][12], m.nodes.get(i1).t[0], 1e-4f, "world koleso1.x");
        near(w[i1][13], m.nodes.get(i1).t[1], 1e-4f, "world koleso1.y");
        near(w[i1][14], m.nodes.get(i1).t[2], 1e-4f, "world koleso1.z");

        // математика: трансляции складываются
        float[] t1 = GlbModel.trs(new float[]{1, 2, 3}, new float[]{0, 0, 0, 1}, new float[]{1, 1, 1});
        float[] t2 = GlbModel.trs(new float[]{10, 20, 30}, new float[]{0, 0, 0, 1}, new float[]{1, 1, 1});
        float[] tc = GlbModel.mul(t1, t2);
        float[] p = GlbModel.transformPoint(tc, 0, 0, 0);
        near(p[0], 11, 1e-4f, "mul.x"); near(p[1], 22, 1e-4f, "mul.y"); near(p[2], 33, 1e-4f, "mul.z");

        // кватернион 90° вокруг Y: +Z → +X
        double s = Math.sin(Math.PI / 4);
        float[] ry = GlbModel.trs(new float[]{0, 0, 0},
                new float[]{0, (float) s, 0, (float) s}, new float[]{1, 1, 1});
        float[] pr = GlbModel.transformPoint(ry, 0, 0, 1);
        near(pr[0], 1, 1e-4f, "quatY.x"); near(pr[2], 0, 1e-4f, "quatY.z");

        // точка поверх кузова внутри bounds
        ok(b[0] < 0 && b[3] > 0 && b[2] < 0 && b[5] > 0, "bounds симметричны");

        System.out.println("V31Test: " + checks + " checks PASSED");
    }
}

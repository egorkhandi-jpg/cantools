import com.subaru.canbox.CarState;
import com.subaru.canbox.GlbModel;
import com.subaru.canbox.VehicleCommand;

import java.io.FileInputStream;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Интеграция анимированной GLB-модели (V35, 2026-12-28): 22 именованных клипа
 * по спецификации модели, маппинг VehicleCommand -> клипы, палитра command_*,
 * сэмплирование каналов, worldMatrices с pose-override.
 */
public final class V35Test {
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
        // ---------- VehicleCommand: маппинг команд -> клипы ----------
        String[] opens = {"Door_FL_Open", "Door_FR_Open", "Door_RL_Open", "Door_RR_Open",
                "Tailgate_Open", "Parking_Lights_On", "Headlights_On", "Brake_Lights_On",
                "Turn_Left", "Turn_Right"};
        String[] closes = {"Door_FL_Close", "Door_FR_Close", "Door_RL_Close", "Door_RR_Close",
                "Tailgate_Close", "Parking_Lights_Off", "Headlights_Off", "Brake_Lights_Off",
                "Turn_Left_Off", "Turn_Right_Off"};
        VehicleCommand[] cmds = VehicleCommand.values();
        ok(cmds.length == 10, "10 команд");
        for (int i = 0; i < cmds.length; i++) {
            ok(opens[i].equals(VehicleCommand.clipFor(cmds[i], true)), "clipFor " + cmds[i] + " on");
            ok(closes[i].equals(VehicleCommand.clipFor(cmds[i], false)), "clipFor " + cmds[i] + " off");
        }
        for (int i = 0; i < opens.length; i++) {
            boolean loop = VehicleCommand.isLoopClip(opens[i]);
            ok(loop == (opens[i].equals("Turn_Left") || opens[i].equals("Turn_Right")),
                    "isLoopClip " + opens[i]);
            ok(!VehicleCommand.isLoopClip(closes[i]), "isLoopClip " + closes[i] + " = false");
        }

        // ---------- fromCarState ----------
        CarState s = new CarState();
        Map<VehicleCommand, Boolean> m = VehicleCommand.fromCarState(s);
        for (VehicleCommand c : cmds) ok(!m.get(c), "пустое состояние: " + c + " = false");
        s.doorsMask = (1 << 0) | (1 << 3) | (1 << 4);
        s.parkLights = 1;
        s.nearLights = 1;
        s.brakeSwitch = 1;
        s.turnRight = 1;
        m = VehicleCommand.fromCarState(s);
        ok(m.get(VehicleCommand.DOOR_FL) && !m.get(VehicleCommand.DOOR_FR)
                && !m.get(VehicleCommand.DOOR_RL) && m.get(VehicleCommand.DOOR_RR),
                "двери по битам 0/3");
        ok(m.get(VehicleCommand.TAILGATE), "багажник по биту 4");
        ok(m.get(VehicleCommand.PARKING_LIGHTS) && m.get(VehicleCommand.HEADLIGHTS),
                "габариты и фары");
        ok(m.get(VehicleCommand.BRAKE_LIGHTS), "стоп по brakeSwitch");
        ok(!m.get(VehicleCommand.TURN_LEFT) && m.get(VehicleCommand.TURN_RIGHT),
                "правый поворотник");
        s.turnRight = 0;
        s.hazard = 1;
        m = VehicleCommand.fromCarState(s);
        ok(m.get(VehicleCommand.TURN_LEFT) && m.get(VehicleCommand.TURN_RIGHT),
                "аварийка = оба поворотника");
        s.hazard = 0;
        s.brakeSwitch = 0;
        s.brakePedalPct = 15;
        m = VehicleCommand.fromCarState(s);
        ok(m.get(VehicleCommand.BRAKE_LIGHTS), "стоп по педали > 2%");

        // ---------- sampleChannel: интерполяция ----------
        GlbModel.Channel ch = new GlbModel.Channel();
        ch.node = 0;
        ch.path = 0; // rotation
        ch.times = new float[]{0f, 1f};
        // 0° и 180° вокруг Y: (x,y,z,w) = (0,sin,0,cos)
        ch.values = new float[]{0, 0, 0, 1, 0, 1, 0, 0};
        float[] out = new float[4];
        GlbModel.sampleChannel(ch, 0f, out);
        near(out[3], 1, 1e-6f, "rot t=0 = исходный кватернион");
        GlbModel.sampleChannel(ch, 0.5f, out);
        near(Math.abs(out[1]), (float) Math.sin(Math.PI / 4), 1e-5f, "rot t=0.5 = 90° (sin)");
        near(Math.abs(out[3]), (float) Math.cos(Math.PI / 4), 1e-5f, "rot t=0.5 = 90° (cos)");
        GlbModel.sampleChannel(ch, 2f, out);
        near(Math.abs(out[1]), 1, 1e-6f, "rot за пределом = финал");
        GlbModel.Channel cs = new GlbModel.Channel();
        cs.node = 0;
        cs.path = 2; // scale
        cs.times = new float[]{0f, 1f};
        cs.values = new float[]{0.0001f, 0.0001f, 0.0001f, 1, 1, 1};
        GlbModel.sampleChannel(cs, 0.06f, out);
        near(out[0], 0.06f * 0.9999f + 0.0001f, 1e-5f, "scale линейная интерполяция");
        near(out[0], 0.060094f, 1e-4f, "scale значение");

        // ---------- реальная модель ----------
        String path = args.length > 0 ? args[0] : "app/src/main/assets/models/forester_sj5.glb";
        if (!new java.io.File(path).exists()) {
            System.out.println("(реальная модель отсутствует — проверка GLB пропущена)");
            System.out.println("V35Test: " + checks + " checks PASSED");
            return;
        }
        GlbModel model;
        try (FileInputStream in = new FileInputStream(path)) {
            model = GlbModel.parse(in);
        }

        ok(model.animations.size() == 22, "22 анимации (есть " + model.animations.size() + ")");
        Set<String> names = new HashSet<>();
        for (GlbModel.Animation a : model.animations) names.add(a.name);
        for (int i = 0; i < opens.length; i++) ok(names.contains(opens[i]), "клип " + opens[i]);
        for (int i = 0; i < closes.length; i++) ok(names.contains(closes[i]), "клип " + closes[i]);
        ok(names.contains("Doors_Open") && names.contains("Doors_Close"), "клипы всех дверей");

        for (GlbModel.Animation a : model.animations) {
            if (a.name.startsWith("Door_") || a.name.startsWith("Tailgate")
                    || a.name.startsWith("Doors_")) {
                near(a.duration, 1.4f, 0.02f, "двери/багажник 1,4 с: " + a.name);
            } else if (a.name.equals("Turn_Left") || a.name.equals("Turn_Right")) {
                near(a.duration, 1.0f, 0.02f, "поворотник 1,0 с: " + a.name);
            } else {
                near(a.duration, 0.12f, 0.02f, "световой клип 0,12 с: " + a.name);
            }
        }

        GlbModel.Animation fl = model.findAnimation("Door_FL_Open");
        ok(fl != null && fl.channels.size() == 1, "Door_FL_Open — один канал");
        ok(fl.channels.get(0).path == 0, "канал двери — rotation");
        GlbModel.Node hinge = model.nodes.get(fl.channels.get(0).node);
        ok(hinge.name.equals("Door_FL_Hinge"), "цель — Door_FL_Hinge (есть " + hinge.name + ")");
        GlbModel.Animation hl = model.findAnimation("Headlights_On");
        ok(hl != null && hl.channels.size() >= 1, "Headlights_On имеет каналы");
        ok(hl.channels.get(0).path == 2, "световые каналы — scale");

        // световые ноды дефолтно выключены (scale 0.0001), дверные — без поворота
        GlbModel.Node light = model.findNode("Light_Headlights");
        ok(light != null && Math.abs(light.s[0] - 0.0001f) < 1e-6f, "фары дефолтно выкл (scale 0.0001)");
        ok(Math.abs(hinge.r[3] - 1f) < 1e-5f && Math.abs(hinge.r[0]) < 1e-5f,
                "петля двери дефолтно закрыта");
        // лампы используют Command_*-материалы (29–36) с emissiveFactor из GLB;
        // регрессия: парсер должен читать индекс material (раньше число 0 трактовалось
        // как «нет ключа» и ВСЕ примитивы получали material=-1)
        int lampMeshes = 0;
        for (GlbModel.Node n : model.nodes) {
            if (n.name.startsWith("Light_") && n.mesh >= 0) {
                lampMeshes++;
                for (GlbModel.Primitive p : model.meshes.get(n.mesh).prims) {
                    ok(p.material >= 29 && p.material <= 36,
                            "лампа " + n.name + " использует Command-материал (есть " + p.material + ")");
                    ok(model.materials.get(p.material).emissive != null,
                            "Command-материал лампы имеет emissiveFactor");
                }
            }
        }
        ok(lampMeshes == 11, "световых нод с мешами: " + lampMeshes);
        // ни один примитив не должен остаться без материала
        for (GlbModel.Mesh mesh : model.meshes) {
            for (GlbModel.Primitive p : mesh.prims) {
                ok(p.material >= 0, "примитив " + mesh.name + " имеет материал");
            }
        }

        // палитры отменены: Command_* светятся через исходный glTF emissiveFactor
        int emissiveMats = 0;
        for (GlbModel.Material mat : model.materials) {
            if (mat.name != null && mat.name.startsWith("Command_")) {
                ok(mat.emissive != null, "Command_* имеет emissiveFactor: " + mat.name);
                emissiveMats++;
            }
        }
        ok(emissiveMats == 8, "8 Command-материалов с emissive: " + emissiveMats);

        // worldMatrices с pose-override: поворот петли меняет мировую матрицу
        float[][] def = model.worldMatrices(null);
        int hingeIdx = fl.channels.get(0).node;
        float[] pose = new float[]{hinge.t[0], hinge.t[1], hinge.t[2],
                0, 1, 0, 0, // 180° вокруг Y
                hinge.s[0], hinge.s[1], hinge.s[2]};
        java.util.Map<Integer, float[]> poses = new java.util.HashMap<>();
        poses.put(hingeIdx, pose);
        float[][] anim = model.worldMatrices(poses);
        float maxDiff = 0;
        for (int i = 0; i < 16; i++) {
            if (def[hingeIdx] != null && anim[hingeIdx] != null) {
                maxDiff = Math.max(maxDiff, Math.abs(def[hingeIdx][i] - anim[hingeIdx][i]));
            }
        }
        ok(maxDiff > 0.1f, "pose-override меняет мировую матрицу петли (diff " + maxDiff + ")");

        System.out.println("V35Test: " + checks + " checks PASSED");
    }
}

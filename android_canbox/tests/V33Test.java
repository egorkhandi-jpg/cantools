import com.subaru.canbox.GlbModel;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Материалы рендерятся ИСХОДНЫМИ glTF-значениями (V33 v2, 2026-12-28): baseColorFactor,
 * baseColorTexture, metallic/roughnessFactor, emissiveFactor, alphaMode. Никаких палитр
 * и перекраса — регрессионная защита против возврата applyPalette.
 */
public final class V33Test {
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
        // материал по умолчанию = glTF default: белый baseColorFactor, non-metal, rough
        GlbModel.Material def = new GlbModel.Material();
        GlbModel.syncRenderFields(def);
        ok(def.baseColor[0] == 1f && def.baseColor[1] == 1f && def.baseColor[2] == 1f,
                "default baseColorFactor белый (glTF default)");
        ok(!def.useTex, "default без текстуры");
        ok(def.renderMetallic == 0f && def.renderRoughness == 1f, "default met=0 rgh=1");
        ok(!def.renderGlow, "default без emissive");

        // syncRenderFields переносит исходные значения
        GlbModel.Material m = new GlbModel.Material();
        m.name = "test";
        m.baseColor[0] = 0.4f;
        m.baseColor[1] = 0.44f;
        m.baseColor[2] = 0.48f;
        m.metallic = 0.78f;
        m.roughness = 0.24f;
        m.baseTex = 2;
        m.blend = true;
        m.emissive = new float[]{1f, 0f, 0f};
        GlbModel.syncRenderFields(m);
        near(m.renderColor[1], 0.44f, 1e-6f, "renderColor = baseColorFactor");
        ok(m.useTex, "useTex при baseTex>=0");
        ok(m.renderBlend, "renderBlend = alphaMode BLEND");
        ok(m.renderGlow, "renderGlow при emissiveFactor");
        near(m.renderMetallic, 0.78f, 1e-6f, "metallic сохранён");
        near(m.renderRoughness, 0.24f, 1e-6f, "roughness сохранён");

        // синтетический GLB: парсинг сохраняет исходные значения
        GlbModel synth = GlbModel.parse(new ByteArrayInputStream(syntheticGlb()));
        GlbModel.Material sm = synth.materials.get(0);
        near(sm.baseColor[0], 0.25f, 1e-6f, "синтетика: baseColorFactor из GLB");
        near(sm.metallic, 0.6f, 1e-6f, "синтетика: metallicFactor из GLB");
        near(sm.roughness, 0.35f, 1e-6f, "синтетика: roughnessFactor из GLB");
        ok(sm.emissive != null && sm.emissive[1] == 0.5f, "синтетика: emissiveFactor из GLB");
        ok(sm.blend, "синтетика: alphaMode BLEND");
        ok(sm.useTex == (sm.baseTex >= 0), "синтетика: useTex по baseTex");

        // реальная модель: сверка исходных glTF-материалов
        String path = args.length > 0 ? args[0] : "app/src/main/assets/models/forester_sj5.glb";
        if (new java.io.File(path).exists()) {
            GlbModel real;
            try (FileInputStream in = new FileInputStream(path)) {
                real = GlbModel.parse(in);
            }
            ok(real.materials.size() == 37, "37 материалов");

            GlbModel.Material primary = null, glass = null, logo = null,
                    red = null, blue = null, cmdBrake = null;
            for (GlbModel.Material mm : real.materials) {
                if (mm.name.equals("primary")) primary = mm;
                else if (mm.name.equals("glass")) glass = mm;
                else if (mm.name.equals("subaru_logo")) logo = mm;
                else if (mm.name.equals("chassis.14")) red = mm;
                else if (mm.name.equals("chassis.15")) blue = mm;
                else if (mm.name.equals("Command_brake_forst14_brake0")) cmdBrake = mm;
            }
            ok(primary != null, "primary найден");
            near(primary.baseColor[0], 0.40f, 0.01f, "primary baseColorFactor[0]");
            near(primary.baseColor[2], 0.48f, 0.01f, "primary baseColorFactor[2]");
            near(primary.metallic, 0.78f, 0.01f, "primary metallicFactor");
            near(primary.roughness, 0.24f, 0.01f, "primary roughnessFactor");
            ok(!primary.useTex, "primary без текстуры (как в GLB)");
            ok(!primary.blend, "primary OPAQUE");

            ok(glass != null, "glass найден");
            ok(glass.baseColor[2] < 0.1f, "glass тёмный (как в GLB)");
            near(glass.metallic, 0.38f, 0.01f, "glass metallicFactor");

            ok(logo != null && logo.useTex, "logo использует встроенную текстуру");

            ok(red != null && red.baseColor[0] > 0.5f && red.baseColor[1] < 0.05f,
                    "красный элемент (chassis.14) сохранён");
            ok(blue != null && blue.baseColor[2] > 0.9f && blue.baseColor[0] < 0.05f,
                    "синий элемент (chassis.15) сохранён — это эмблема/детали Subaru");

            ok(cmdBrake != null && cmdBrake.emissive != null
                    && cmdBrake.emissive[0] >= 0.99f && cmdBrake.emissive[1] < 0.01f,
                    "Command_brake emissiveFactor красный");

            int textured = 0;
            for (GlbModel.Material mm : real.materials) if (mm.useTex) textured++;
            ok(textured == 23, "23 текстурированных материалов (есть " + textured + ")");
        } else {
            System.out.println("(реальная модель отсутствует — сверка материалов пропущена)");
        }

        System.out.println("V33Test: " + checks + " checks PASSED");
    }

    private static byte[] syntheticGlb() {
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],"
                + "\"nodes\":[{\"name\":\"n\",\"mesh\":0}],"
                + "\"meshes\":[{\"name\":\"m\",\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1,\"material\":0}]}],"
                + "\"materials\":[{\"name\":\"synth\",\"alphaMode\":\"BLEND\","
                + "\"emissiveFactor\":[0.1,0.5,0.9],"
                + "\"pbrMetallicRoughness\":{\"baseColorFactor\":[0.25,0.5,0.75,1],"
                + "\"metallicFactor\":0.6,\"roughnessFactor\":0.35}}],"
                + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
                + "{\"bufferView\":1,\"componentType\":5123,\"count\":3,\"type\":\"SCALAR\"}],"
                + "\"bufferViews\":[{\"byteOffset\":0,\"byteLength\":36},{\"byteOffset\":36,\"byteLength\":6}],"
                + "\"buffers\":[{\"byteLength\":42}],\"images\":[]}";
        byte[] bin = new byte[42];
        ByteBuffer bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);
        bb.putFloat(0).putFloat(0).putFloat(0);
        bb.putFloat(1).putFloat(0).putFloat(0);
        bb.putFloat(0).putFloat(1).putFloat(0);
        bb.putShort((short) 0).putShort((short) 1).putShort((short) 2);
        byte[] jb = json.getBytes(StandardCharsets.UTF_8);
        int jpad = (4 - jb.length % 4) % 4;
        int bpad = (4 - bin.length % 4) % 4;
        int total = 12 + 8 + jb.length + jpad + 8 + bin.length + bpad;
        ByteBuffer out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        out.put("glTF".getBytes(StandardCharsets.US_ASCII));
        out.putInt(2);
        out.putInt(total);
        out.putInt(jb.length + jpad);
        out.putInt(0x4E4F534A);
        out.put(jb);
        for (int i = 0; i < jpad; i++) out.put((byte) ' ');
        out.putInt(bin.length + bpad);
        out.putInt(0x004E4942);
        out.put(bin);
        for (int i = 0; i < bpad; i++) out.put((byte) 0);
        return out.array();
    }
}

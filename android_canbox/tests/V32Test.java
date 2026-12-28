import com.subaru.canbox.GlbModel;
import com.subaru.canbox.SpeedcamStore;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/** Аудит-фиксы 2026-12-28: снапшот SpeedcamStore, dirType=2, границы GLB, isPowerOfTwo. */
public final class V32Test {
    private static int checks = 0;

    private static void ok(boolean cond, String name) {
        checks++;
        if (!cond) {
            System.out.println("FAIL: " + name);
            System.exit(1);
        }
    }

    private static byte[] syntheticGlb() {
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],"
                + "\"nodes\":[{\"name\":\"n\",\"mesh\":0,\"translation\":[1,2,3]}],"
                + "\"meshes\":[{\"name\":\"m\",\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1,\"material\":0}]}],"
                + "\"materials\":[{\"name\":\"mat\",\"pbrMetallicRoughness\":{\"baseColorFactor\":[1,0,0,1],\"metallicFactor\":0.5,\"roughnessFactor\":0.25}}],"
                + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
                + "{\"bufferView\":1,\"componentType\":5123,\"count\":3,\"type\":\"SCALAR\"}],"
                + "\"bufferViews\":[{\"byteOffset\":0,\"byteLength\":36},{\"byteOffset\":36,\"byteLength\":6}],"
                + "\"buffers\":[{\"byteLength\":42}],\"images\":[]}";
        byte[] bin = new byte[42];
        ByteBuffer bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);
        bb.putFloat(0f).putFloat(0f).putFloat(0f);
        bb.putFloat(1f).putFloat(0f).putFloat(0f);
        bb.putFloat(0f).putFloat(1f).putFloat(0f);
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

    public static void main(String[] args) throws Exception {
        // ---------- SpeedcamStore ----------
        ok(SpeedcamStore.TYPE_MOBILE == 5, "TYPE_MOBILE=5 (mapcam)");
        ok(SpeedcamStore.TYPE_AVG_SPEED == 4, "TYPE_AVG_SPEED=4");

        SpeedcamStore st = new SpeedcamStore();
        st.load(new StringReader("1,37.6176,55.7558,1,60,2,90\n"));
        ok(st.count() == 1, "load count");
        // dirType=2: сектор в обе стороны
        ok(SpeedcamStore.inSector(90, 2, 90), "dirType2 same dir");
        ok(SpeedcamStore.inSector(270, 2, 90), "dirType2 opposite dir");
        ok(!SpeedcamStore.inSector(0, 2, 90), "dirType2 perpendicular rejected");
        ok(!SpeedcamStore.inSector(270, 1, 90), "dirType1 opposite rejected");
        SpeedcamStore.Hit both = st.nearest(55.7558, 37.6176, 270, 500);
        ok(both.index >= 0, "dirType2 hit from opposite bearing");

        // снапшот: читатель не видит полусобранное состояние при параллельной перезагрузке
        final SpeedcamStore shared = new SpeedcamStore();
        shared.load(new StringReader("1,37.6176,55.7558,1,60,0,0\n"));
        final AtomicReference<Throwable> err = new AtomicReference<>();
        final StringBuilder big = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            big.append(String.format(java.util.Locale.US, "%d,%.5f,%.5f,1,60,0,0%n",
                    i + 1, 37.5 + (i % 20) * 0.01, 55.7 + (i / 20) * 0.01));
        }
        final String bigStr = big.toString();
        Thread writer = new Thread(() -> {
            try {
                for (int k = 0; k < 200; k++) shared.load(new StringReader(bigStr));
            } catch (Throwable t) {
                err.compareAndSet(null, t);
            }
        });
        Thread reader = new Thread(() -> {
            try {
                for (int k = 0; k < 4000; k++) {
                    SpeedcamStore.Hit h = shared.nearest(55.75, 37.6, -1, 2000);
                    if (h.index >= 0 && h.distM < 0) throw new IllegalStateException("отрицательная дистанция");
                }
            } catch (Throwable t) {
                err.compareAndSet(null, t);
            }
        });
        writer.start();
        reader.start();
        writer.join();
        reader.join();
        ok(err.get() == null, "нет исключений при параллельной load/nearest: " + err.get());
        ok(shared.count() == 400, "итоговое состояние после гонок: " + shared.count());

        // ---------- GlbModel ----------
        ok(GlbModel.isPowerOfTwo(1) && GlbModel.isPowerOfTwo(2) && GlbModel.isPowerOfTwo(1024), "POT true");
        ok(!GlbModel.isPowerOfTwo(0) && !GlbModel.isPowerOfTwo(3) && !GlbModel.isPowerOfTwo(1023), "POT false");

        byte[] glb = syntheticGlb();
        GlbModel m = GlbModel.parse(new ByteArrayInputStream(glb));
        ok(m.nodes.size() == 1 && m.meshes.size() == 1 && m.materials.size() == 1, "synthetic counts");
        GlbModel.Primitive pr = m.meshes.get(0).prims.get(0);
        ok(pr.pos.length == 9, "pos 3 verts");
        ok(pr.idx != null && pr.idx.length == 3 && pr.idx[2] == 2, "indices");
        ok(m.materials.get(0).baseColor[0] == 1f && m.materials.get(0).baseColor[1] == 0f, "baseColor");
        ok(Math.abs(m.materials.get(0).roughness - 0.25f) < 1e-6, "roughness");
        ok(!m.materials.get(0).blend, "alphaMode default OPAQUE");
        float[] w = m.worldMatrices()[0];
        ok(Math.abs(w[12] - 1f) < 1e-5 && Math.abs(w[13] - 2f) < 1e-5 && Math.abs(w[14] - 3f) < 1e-5,
                "node translation in world matrix");
        float[] b = m.bounds();
        ok(Math.abs(b[0] - 1f) < 1e-5 && Math.abs(b[3] - 2f) < 1e-5, "bounds X с учётом ноды");
        ok(Math.abs(b[1] - 2f) < 1e-5 && Math.abs(b[4] - 3f) < 1e-5, "bounds Y");

        // битый/обрезанный GLB -> IOException, а не AIOOBE
        boolean io1 = false;
        try {
            GlbModel.parse(new ByteArrayInputStream(java.util.Arrays.copyOf(glb, glb.length / 2)));
        } catch (IOException e) {
            io1 = true;
        } catch (Throwable t) {
            ok(false, "обрезанный GLB дал " + t.getClass().getSimpleName() + " вместо IOException");
        }
        ok(io1, "обрезанный GLB -> IOException");

        boolean io2 = false;
        try {
            GlbModel.parse(new ByteArrayInputStream("мусор вместо glb-файла".getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            io2 = true;
        } catch (Throwable t) {
            ok(false, "мусорный GLB дал " + t.getClass().getSimpleName() + " вместо IOException");
        }
        ok(io2, "мусорный GLB -> IOException");

        // accessor вне границ BIN -> IOException
        byte[] bad = syntheticGlb();
        ByteBuffer bb = ByteBuffer.wrap(bad).order(ByteOrder.LITTLE_ENDIAN);
        int jlen = bb.getInt(12);
        int binChunkStart = 20 + jlen + 8;
        bb.putInt(binChunkStart - 4, 4); // длина BIN-чанка = 4 (меньше заявленных bufferViews)
        boolean io3 = false;
        try {
            GlbModel.parse(new ByteArrayInputStream(bad));
        } catch (IOException e) {
            io3 = true;
        } catch (Throwable t) {
            ok(false, "короткий BIN дал " + t.getClass().getSimpleName() + " вместо IOException");
        }
        ok(io3, "accessor вне BIN -> IOException");

        System.out.println("V32Test: " + checks + " checks PASSED");
    }
}

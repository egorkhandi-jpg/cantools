package com.subaru.canbox;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Минимальный парсер GLB (glTF 2.0, single binary): ноды с TRS/children,
 * меши (POSITION/NORMAL/TEXCOORD_0 + индексы), материалы (baseColor factor/texture,
 * metallic/roughness-скаляры, alphaMode), встроенные изображения.
 * Чистая Java — тестируется на JVM (V31Test). Аndroid-код только декодирует картинки в Bitmap.
 */
public final class GlbModel {
    public static final class Image {
        public final String mime;
        public final byte[] data;
        Image(String mime, byte[] data) { this.mime = mime; this.data = data; }
    }

    public static final class Material {
        public String name = "";
        public final float[] baseColor = {1, 1, 1, 1}; // glTF baseColorFactor (по умолчанию белый)
        public float metallic = 0f;                    // glTF metallicFactor
        public float roughness = 1f;                   // glTF roughnessFactor
        public int baseTex = -1;                       // glTF baseColorTexture (индекс image)
        public float[] emissive;                       // glTF emissiveFactor (RGB) или null
        public boolean blend;                          // alphaMode BLEND
        public boolean doubleSided;

        // Параметры для рендера — ИСХОДНЫЕ glTF-значения, никаких палитр/перекраса.
        public final float[] renderColor = baseColor;  // алиас: рендер читает baseColorFactor
        public boolean renderBlend;
        public float renderMetallic;
        public float renderRoughness;
        public boolean renderGlow;                     // есть emissiveFactor
        public boolean useTex;                         // baseColorTexture назначена
    }

    /**
     * Синхронизация render-полей с исходными glTF-значениями (вызывается после парсинга
     * и при создании материалов вручную). Палитры/перекраски отменены (2026-12-28).
     */
    public static void syncRenderFields(Material m) {
        m.useTex = m.baseTex >= 0;
        m.renderBlend = m.blend;
        m.renderGlow = m.emissive != null;
        m.renderMetallic = m.metallic;
        m.renderRoughness = m.roughness;
    }

    public static final class Primitive {
        public int material;
        public float[] pos;
        public float[] nrm;
        public float[] uv;
        public int[] idx;
    }

    public static final class Mesh {
        public String name = "";
        public final ArrayList<Primitive> prims = new ArrayList<>();
    }

    public static final class Node {
        public String name = "";
        public int[] children = new int[0];
        public int mesh = -1;
        public float[] t = {0, 0, 0};
        public float[] r = {0, 0, 0, 1};
        public float[] s = {1, 1, 1};
        public float[] matrix;
    }

    public final ArrayList<Node> nodes = new ArrayList<>();
    public final ArrayList<Mesh> meshes = new ArrayList<>();
    public final ArrayList<Material> materials = new ArrayList<>();
    public final ArrayList<Image> images = new ArrayList<>();
    public int[] sceneRoots = new int[0];

    public static GlbModel parse(InputStream in) throws IOException {
        byte[] glb = readAll(in);
        if (glb.length < 20 || glb[0] != 'g' || glb[1] != 'l' || glb[2] != 'T' || glb[3] != 'F') {
            throw new IOException("Не GLB-файл");
        }
        int version = u32(glb, 4);
        if (version != 2) throw new IOException("Не поддерживается glTF версии " + version);
        int jsonLen = u32(glb, 12);
        if (jsonLen < 0 || 20 + jsonLen > glb.length) {
            throw new IOException("GLB обрезан: JSON-чанк " + jsonLen + " не помещается в " + glb.length + " байт");
        }
        if (u32(glb, 16) != 0x4E4F534A) throw new IOException("Первый чанк не JSON");
        String json = new String(glb, 20, jsonLen, StandardCharsets.UTF_8);
        int binOff = 20 + jsonLen;
        byte[] bin = null;
        if (binOff + 8 > glb.length) throw new IOException("GLB обрезан: нет заголовка BIN-чанка");
        int binLen = u32(glb, binOff);
        if (u32(glb, binOff + 4) != 0x004E4942) throw new IOException("Второй чанк не BIN");
        if (binLen < 0 || binOff + 8 + binLen > glb.length) {
            throw new IOException("GLB обрезан: BIN-чанк " + binLen + " не помещается в файл");
        }
        bin = new byte[binLen];
        System.arraycopy(glb, binOff + 8, bin, 0, binLen);

        GlbJson g = new GlbJson(json);
        GlbModel m = new GlbModel();

        for (int i = 0; i < g.len("images"); i++) {
            GlbJson img = g.obj("images", i);
            int bv = img.getInt("bufferView", -1);
            String mime = img.getStr("mimeType", "");
            if (bv < 0) throw new IOException("image " + i + ": внешний файл не поддерживается");
            int off = g.bufferViewOffset(bv);
            int len = g.bufferViewLength(bv);
            if (off < 0 || len < 0 || (long) off + len > bin.length) {
                throw new IOException("image " + i + ": bufferView вне BIN");
            }
            byte[] data = new byte[len];
            System.arraycopy(bin, off, data, 0, len);
            m.images.add(new Image(mime, data));
        }

        for (int i = 0; i < g.len("materials"); i++) {
            GlbJson mt = g.obj("materials", i);
            Material mat = new Material();
            mat.name = mt.getStr("name", "");
            GlbJson pbr = mt.obj("pbrMetallicRoughness");
            if (pbr != null) {
                float[] bc = pbr.getFloatArr("baseColorFactor", null);
                if (bc != null) {
                    for (int k = 0; k < 4 && k < bc.length; k++) mat.baseColor[k] = bc[k];
                }
                mat.metallic = pbr.getFloat("metallicFactor", 0f);
                mat.roughness = pbr.getFloat("roughnessFactor", 1f);
                GlbJson bct = pbr.obj("baseColorTexture");
                if (bct != null) {
                    int ti = bct.getInt("index", -1);
                    if (ti >= 0) mat.baseTex = g.textureImage(ti);
                }
            }
            mat.blend = "BLEND".equals(mt.getStr("alphaMode", "OPAQUE"));
            mat.doubleSided = mt.getBool("doubleSided", false);
            mat.emissive = mt.getFloatArr("emissiveFactor", null);
            syncRenderFields(mat);
            m.materials.add(mat);
        }

        for (int i = 0; i < g.len("meshes"); i++) {
            GlbJson ms = g.obj("meshes", i);
            Mesh mesh = new Mesh();
            mesh.name = ms.getStr("name", "");
            for (int p = 0; p < ms.len("primitives"); p++) {
                GlbJson pr = ms.obj("primitives", p);
                Primitive prim = new Primitive();
                prim.material = pr.getInt("material", -1);
                GlbJson attrs = pr.obj("attributes");
                if (attrs == null) throw new IOException("primitive без attributes");
                prim.pos = g.accessorFloats(bin, attrs.getInt("POSITION", -1), 3);
                prim.nrm = attrs.has("NORMAL") ? g.accessorFloats(bin, attrs.getInt("NORMAL", -1), 3) : null;
                prim.uv = attrs.has("TEXCOORD_0") ? g.accessorFloats(bin, attrs.getInt("TEXCOORD_0", -1), 2) : null;
                prim.idx = pr.has("indices") ? g.accessorInts(bin, pr.getInt("indices", -1)) : null;
                mesh.prims.add(prim);
            }
            m.meshes.add(mesh);
        }

        for (int i = 0; i < g.len("nodes"); i++) {
            GlbJson nd = g.obj("nodes", i);
            Node n = new Node();
            n.name = nd.getStr("name", "");
            n.mesh = nd.getInt("mesh", -1);
            int[] ch = nd.getIntArr("children", null);
            if (ch != null) n.children = ch;
            float[] t = nd.getFloatArr("translation", null);
            if (t != null) n.t = t;
            float[] r = nd.getFloatArr("rotation", null);
            if (r != null) n.r = r;
            float[] s = nd.getFloatArr("scale", null);
            if (s != null) n.s = s;
            float[] mx = nd.getFloatArr("matrix", null);
            if (mx != null) n.matrix = mx;
            m.nodes.add(n);
        }

        for (int i = 0; i < g.len("animations"); i++) {
            GlbJson an = g.obj("animations", i);
            Animation anim = new Animation();
            anim.name = an.getStr("name", "");
            for (int c = 0; c < an.len("channels"); c++) {
                GlbJson ch = an.obj("channels", c);
                GlbJson smp = an.obj("samplers", ch.getInt("sampler", -1));
                GlbJson target = ch.obj("target");
                if (smp == null || target == null) continue;
                Channel chan = new Channel();
                chan.node = target.getInt("node", -1);
                String p = target.getStr("path", "");
                chan.path = "rotation".equals(p) ? 0 : ("translation".equals(p) ? 1 : 2);
                chan.times = g.accessorFloats(bin, smp.getInt("input", -1), 1);
                chan.values = g.accessorFloats(bin, smp.getInt("output", -1), chan.path == 0 ? 4 : 3);
                if (chan.times.length > 0 && chan.times[chan.times.length - 1] > anim.duration) {
                    anim.duration = chan.times[chan.times.length - 1];
                }
                anim.channels.add(chan);
            }
            m.animations.add(anim);
        }

        GlbJson scene = g.obj("scenes", g.getInt("scene", 0));
        if (scene != null) {
            int[] roots = scene.getIntArr("nodes", null);
            if (roots != null) m.sceneRoots = roots;
        }
        return m;
    }

    /** Мировые матрицы всех нод (column-major, OpenGL-порядок). */
    public float[][] worldMatrices() {
        float[][] world = new float[nodes.size()][];
        for (int root : sceneRoots) walk(root, ident(), world);
        return world;
    }

    private void walk(int ni, float[] parent, float[][] out) {
        Node n = nodes.get(ni);
        float[] local = n.matrix != null ? n.matrix.clone() : trs(n.t, n.r, n.s);
        float[] w = mul(parent, local);
        out[ni] = w;
        for (int c : n.children) walk(c, w, out);
    }

    /** Огибающий параллелепипед всех мешей: {minX,minY,minZ,maxX,maxY,maxZ}. */
    public float[] bounds() {
        float[][] w = worldMatrices();
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                     -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int ni = 0; ni < nodes.size(); ni++) {
            Node n = nodes.get(ni);
            if (n.mesh < 0 || w[ni] == null) continue;
            for (Primitive p : meshes.get(n.mesh).prims) {
                float[] pos = p.pos;
                for (int i = 0; i + 2 < pos.length; i += 3) {
                    float[] v = transformPoint(w[ni], pos[i], pos[i + 1], pos[i + 2]);
                    for (int k = 0; k < 3; k++) {
                        b[k] = Math.min(b[k], v[k]);
                        b[3 + k] = Math.max(b[3 + k], v[k]);
                    }
                }
            }
        }
        return b;
    }

    public Node findNode(String name) {
        for (Node n : nodes) if (n.name.equals(name)) return n;
        return null;
    }

    // ---------- анимации (glTF animation clips) ----------

    public static final class Channel {
        public int node;
        public int path; // 0 rotation, 1 translation, 2 scale
        public float[] times;
        public float[] values; // 4 float на ключ для rotation, иначе 3
    }

    public static final class Animation {
        public String name = "";
        public float duration;
        public final ArrayList<Channel> channels = new ArrayList<>();
    }

    public final ArrayList<Animation> animations = new ArrayList<>();

    public Animation findAnimation(String name) {
        for (Animation a : animations) if (a.name.equals(name)) return a;
        return null;
    }

    /**
     * Мировые матрицы с позами из анимаций: poses — nodeIndex -> float[10] (t3, r4, s3).
     * Узел без позы использует свой TRS по умолчанию.
     */
    public float[][] worldMatrices(java.util.Map<Integer, float[]> poses) {
        float[][] world = new float[nodes.size()][];
        for (int root : sceneRoots) walk(root, ident(), world, poses);
        return world;
    }

    private void walk(int ni, float[] parent, float[][] out, java.util.Map<Integer, float[]> poses) {
        Node n = nodes.get(ni);
        float[] local;
        float[] pose = poses != null ? poses.get(ni) : null;
        if (pose != null) {
            float[] t = {pose[0], pose[1], pose[2]};
            float[] r = {pose[3], pose[4], pose[5], pose[6]};
            float[] s = {pose[7], pose[8], pose[9]};
            local = trs(t, r, s);
        } else {
            local = n.matrix != null ? n.matrix.clone() : trs(n.t, n.r, n.s);
        }
        float[] w = mul(parent, local);
        out[ni] = w;
        for (int c : n.children) walk(c, w, out, poses);
    }

    /** Сэмплирование канала во времени t (сек): линейная интерполяция, кватернионы — slerp. */
    public static void sampleChannel(Channel ch, float t, float[] out) {
        float[] times = ch.times;
        int n = times.length;
        int comps = ch.path == 0 ? 4 : 3;
        if (t <= times[0]) {
            System.arraycopy(ch.values, 0, out, 0, comps);
            return;
        }
        if (t >= times[n - 1]) {
            System.arraycopy(ch.values, (n - 1) * comps, out, 0, comps);
            return;
        }
        int i = 1;
        while (i < n - 1 && times[i] < t) i++;
        float t0 = times[i - 1], t1 = times[i];
        float k = t1 > t0 ? (t - t0) / (t1 - t0) : 0f;
        int o0 = (i - 1) * comps, o1 = i * comps;
        if (ch.path == 0) {
            slerp(ch.values, o0, ch.values, o1, k, out);
        } else {
            for (int c = 0; c < comps; c++) out[c] = ch.values[o0 + c] + (ch.values[o1 + c] - ch.values[o0 + c]) * k;
        }
    }

    private static void slerp(float[] a, int oa, float[] b, int ob, float k, float[] out) {
        float ax = a[oa], ay = a[oa + 1], az = a[oa + 2], aw = a[oa + 3];
        float bx = b[ob], by = b[ob + 1], bz = b[ob + 2], bw = b[ob + 3];
        float dot = ax * bx + ay * by + az * bz + aw * bw;
        if (dot < 0) {
            bx = -bx; by = -by; bz = -bz; bw = -bw;
            dot = -dot;
        }
        float k1, k2;
        if (dot > 0.9995f) {
            k1 = 1f - k;
            k2 = k;
        } else {
            float th = (float) Math.acos(Math.min(1f, dot));
            float sinTh = (float) Math.sin(th);
            k1 = (float) (Math.sin((1 - k) * th) / sinTh);
            k2 = (float) (Math.sin(k * th) / sinTh);
        }
        out[0] = k1 * ax + k2 * bx;
        out[1] = k1 * ay + k2 * by;
        out[2] = k1 * az + k2 * bz;
        out[3] = k1 * aw + k2 * bw;
    }

    /** Степень двойки — нужно для GLES2: NPOT-текстуры не поддерживают мипмапы/REPEAT. */
    public static boolean isPowerOfTwo(int v) {
        return v > 0 && (v & (v - 1)) == 0;
    }

    /** Поворот вокруг оси Y (column-major). +Z (нос) при 90° переходит в +X. */
    public static float[] rotY(float rad) {
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);
        return new float[]{c, 0, -s, 0, 0, 1, 0, 0, s, 0, c, 0, 0, 0, 0, 1};
    }

    public static float[] translation(float x, float y, float z) {
        return new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, x, y, z, 1};
    }

    /**
     * Плавная доводка угла с учётом перехода через 0/360: из 350° в 10° крутим на +20°,
     * а не на −340°. k — доля приближения (0..1].
     */
    public static float lerpAngleDeg(float cur, float target, float k) {
        float d = ((target - cur + 540f) % 360f) - 180f;
        return cur + d * Math.max(0f, Math.min(1f, k));
    }

    /** Коротчайшая разница углов в градусах, знак не важен — только модуль. */
    public static float angleDeltaAbs(float a, float b) {
        float d = Math.abs(a - b) % 360f;
        return d > 180f ? 360f - d : d;
    }

    // ---------- матричная математика (column-major) ----------

    public static float[] ident() {
        return new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    public static float[] trs(float[] t, float[] q, float[] s) {
        float x = q[0], y = q[1], z = q[2], w = q[3];
        float x2 = x + x, y2 = y + y, z2 = z + z;
        float xx = x * x2, xy = x * y2, xz = x * z2;
        float yy = y * y2, yz = y * z2, zz = z * z2;
        float wx = w * x2, wy = w * y2, wz = w * z2;
        return new float[]{
                (1 - (yy + zz)) * s[0], (xy + wz) * s[0], (xz - wy) * s[0], 0,
                (xy - wz) * s[1], (1 - (xx + zz)) * s[1], (yz + wx) * s[1], 0,
                (xz + wy) * s[2], (yz - wx) * s[2], (1 - (xx + yy)) * s[2], 0,
                t[0], t[1], t[2], 1};
    }

    public static float[] mul(float[] a, float[] b) {
        float[] o = new float[16];
        for (int c = 0; c < 4; c++) {
            for (int r = 0; r < 4; r++) {
                float v = 0;
                for (int k = 0; k < 4; k++) v += a[k * 4 + r] * b[c * 4 + k];
                o[c * 4 + r] = v;
            }
        }
        return o;
    }

    public static float[] transformPoint(float[] m, float x, float y, float z) {
        return new float[]{
                m[0] * x + m[4] * y + m[8] * z + m[12],
                m[1] * x + m[5] * y + m[9] * z + m[13],
                m[2] * x + m[6] * y + m[10] * z + m[14]};
    }

    // ---------- служебное ----------

    private static int u32(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    /** Крошечный JSON-ридер ровно под нужды glTF (без внешних зависимостей). */
    static final class GlbJson {
        private final Object root;

        GlbJson(String text) throws IOException {
            Object[] holder = new Object[1];
            int[] pos = {0};
            parseValue(text, pos, holder);
            root = holder[0];
        }

        int len(String key) {
            Object v = ((java.util.Map<?, ?>) root).get(key);
            return v instanceof List ? ((List<?>) v).size() : 0;
        }

        boolean has(String key) { return ((java.util.Map<?, ?>) root).containsKey(key); }

        GlbJson obj(String key) {
            Object v = ((java.util.Map<?, ?>) root).get(key);
            return v instanceof java.util.Map ? new GlbJson(v) : null;
        }

        GlbJson obj(String key, int idx) {
            Object v = ((java.util.Map<?, ?>) root).get(key);
            if (v instanceof List && ((List<?>) v).size() > idx) {
                Object e = ((List<?>) v).get(idx);
                if (e instanceof java.util.Map) return new GlbJson(e);
            }
            return null;
        }

        String getStr(String key, String def) {
            Object v = ((java.util.Map<?, ?>) root).get(key);
            return v instanceof String ? (String) v : def;
        }

        int getInt(String key, int def) {
            Object v = ((java.util.Map<?, ?>) root).get(key);
            return v instanceof Number ? ((Number) v).intValue() : def;
        }

        float getFloat(String key, float def) {
            Object v = ((java.util.Map<?, ?>) root).get(key);
            return v instanceof Number ? ((Number) v).floatValue() : def;
        }

        boolean getBool(String key, boolean def) {
            Object v = ((java.util.Map<?, ?>) root).get(key);
            return v instanceof Boolean ? (Boolean) v : def;
        }

        float[] getFloatArr(String key, float[] def) {
            Object v = ((java.util.Map<?, ?>) root).get(key);
            if (v instanceof List) {
                List<?> l = (List<?>) v;
                float[] o = new float[l.size()];
                for (int i = 0; i < l.size(); i++) o[i] = ((Number) l.get(i)).floatValue();
                return o;
            }
            return def;
        }

        int[] getIntArr(String key, int[] def) {
            Object v = ((java.util.Map<?, ?>) root).get(key);
            if (v instanceof List) {
                List<?> l = (List<?>) v;
                int[] o = new int[l.size()];
                for (int i = 0; i < l.size(); i++) o[i] = ((Number) l.get(i)).intValue();
                return o;
            }
            return def;
        }

        private GlbJson(Object node) { this.root = node; }

        int bufferViewOffset(int idx) { return obj("bufferViews", idx).getInt("byteOffset", 0); }
        int bufferViewLength(int idx) { return obj("bufferViews", idx).getInt("byteLength", 0); }
        int bufferViewStride(int idx) {
            GlbJson bv = obj("bufferViews", idx);
            return bv == null ? 0 : bv.getInt("byteStride", 0);
        }

        int textureImage(int texIdx) {
            GlbJson t = obj("textures", texIdx);
            return t == null ? -1 : t.getInt("source", -1);
        }

        int accessorCount(int idx) { return obj("accessors", idx).getInt("count", 0); }
        int accessorComponentType(int idx) { return obj("accessors", idx).getInt("componentType", 0); }
        String accessorType(int idx) { return obj("accessors", idx).getStr("type", ""); }
        int accessorBufferView(int idx) { return obj("accessors", idx).getInt("bufferView", -1); }
        int accessorOffset(int idx) { return obj("accessors", idx).getInt("byteOffset", 0); }

        float[] accessorFloats(byte[] bin, int idx, int comps) throws IOException {
            if (idx < 0) throw new IOException("accessor не задан");
            int count = accessorCount(idx);
            int bv = accessorBufferView(idx);
            if (bv < 0) throw new IOException("accessor " + idx + ": нет bufferView");
            int stride = bufferViewStride(bv);
            int off = bufferViewOffset(bv) + accessorOffset(idx);
            int comp = accessorComponentType(idx);
            if (comp != 5126) throw new IOException("accessor " + idx + ": не float (componentType=" + comp + ")");
            int elem = comps * 4;
            int step = stride > 0 ? stride : elem;
            long need = (long) off + (long) Math.max(0, count - 1) * step + elem;
            if (off < 0 || need > bin.length) {
                throw new IOException("accessor " + idx + ": выход за границы BIN (" + need + " > " + bin.length + ")");
            }
            float[] out = new float[count * comps];
            for (int i = 0; i < count; i++) {
                int base = off + i * step;
                for (int c = 0; c < comps; c++) {
                    out[i * comps + c] = Float.intBitsToFloat(u32(bin, base + c * 4));
                }
            }
            return out;
        }

        int[] accessorInts(byte[] bin, int idx) throws IOException {
            if (idx < 0) return null;
            int count = accessorCount(idx);
            int bv = accessorBufferView(idx);
            if (bv < 0) throw new IOException("accessor " + idx + ": нет bufferView");
            int off = bufferViewOffset(bv) + accessorOffset(idx);
            int comp = accessorComponentType(idx);
            int elem = comp == 5123 ? 2 : (comp == 5125 ? 4 : (comp == 5121 ? 1 : 0));
            if (elem == 0) throw new IOException("accessor " + idx + ": componentType=" + comp);
            if (off < 0 || (long) off + (long) count * elem > bin.length) {
                throw new IOException("accessor " + idx + ": выход за границы BIN");
            }
            int[] out = new int[count];
            if (comp == 5123) {
                for (int i = 0; i < count; i++) {
                    int b = off + i * 2;
                    out[i] = (bin[b] & 0xFF) | ((bin[b + 1] & 0xFF) << 8);
                }
            } else if (comp == 5125) {
                for (int i = 0; i < count; i++) out[i] = u32(bin, off + i * 4);
            } else {
                for (int i = 0; i < count; i++) out[i] = bin[off + i] & 0xFF;
            }
            return out;
        }

        // --- парсер JSON ---

        private static void skipWs(String s, int[] p) {
            while (p[0] < s.length()) {
                char c = s.charAt(p[0]);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') p[0]++;
                else break;
            }
        }

        private static Object parseValue(String s, int[] p, Object[] out) throws IOException {
            skipWs(s, p);
            char c = s.charAt(p[0]);
            if (c == '{') {
                java.util.Map<String, Object> m = new java.util.HashMap<>();
                p[0]++;
                skipWs(s, p);
                if (s.charAt(p[0]) == '}') { p[0]++; out[0] = m; return m; }
                while (true) {
                    skipWs(s, p);
                    String key = (String) parseValue(s, p, out);
                    skipWs(s, p);
                    if (s.charAt(p[0]) != ':') throw new IOException("JSON: ожидалось ':'");
                    p[0]++;
                    Object val = parseValue(s, p, out);
                    m.put(key, val);
                    skipWs(s, p);
                    char sep = s.charAt(p[0]);
                    if (sep == ',') { p[0]++; continue; }
                    if (sep == '}') { p[0]++; break; }
                    throw new IOException("JSON: ожидалось ',' или '}'");
                }
                out[0] = m;
                return m;
            }
            if (c == '[') {
                List<Object> l = new ArrayList<>();
                p[0]++;
                skipWs(s, p);
                if (s.charAt(p[0]) == ']') { p[0]++; out[0] = l; return l; }
                while (true) {
                    l.add(parseValue(s, p, out));
                    skipWs(s, p);
                    char sep = s.charAt(p[0]);
                    if (sep == ',') { p[0]++; continue; }
                    if (sep == ']') { p[0]++; break; }
                    throw new IOException("JSON: ожидалось ',' или ']'");
                }
                out[0] = l;
                return l;
            }
            if (c == '"') {
                StringBuilder sb = new StringBuilder();
                p[0]++;
                while (true) {
                    char ch = s.charAt(p[0]);
                    if (ch == '"') { p[0]++; break; }
                    if (ch == '\\') {
                        p[0]++;
                        char esc = s.charAt(p[0]);
                        switch (esc) {
                            case 'n': sb.append('\n'); break;
                            case 't': sb.append('\t'); break;
                            case 'r': sb.append('\r'); break;
                            case 'u':
                                sb.append((char) Integer.parseInt(s.substring(p[0] + 1, p[0] + 5), 16));
                                p[0] += 4;
                                break;
                            default: sb.append(esc);
                        }
                        p[0]++;
                    } else {
                        sb.append(ch);
                        p[0]++;
                    }
                }
                out[0] = sb.toString();
                return sb.toString();
            }
            if (c == 't' || c == 'f') {
                boolean v = s.startsWith("true", p[0]);
                p[0] += v ? 4 : 5;
                out[0] = v;
                return v;
            }
            if (c == 'n') { p[0] += 4; out[0] = null; return null; }
            int start = p[0];
            while (p[0] < s.length() && "-+.eE0123456789".indexOf(s.charAt(p[0])) >= 0) p[0]++;
            String num = s.substring(start, p[0]);
            if (num.indexOf('.') >= 0 || num.indexOf('e') >= 0 || num.indexOf('E') >= 0) {
                Double d = Double.valueOf(num);
                out[0] = d;
                return d;
            }
            Long l = Long.valueOf(num);
            out[0] = l;
            return l;
        }
    }
}

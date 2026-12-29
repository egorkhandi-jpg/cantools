package com.subaru.canbox;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Рендерер интерактивной GLB-модели авто (GLES20). Материалы — исходные glTF
 * (baseColorFactor × baseColorTexture, metallic/roughness, emissive, alphaMode),
 * без палитр и перекраса. Освещение PBR: аналитический IBL-студия (локальная,
 * без интернета) с размытием по roughness + направленный key-light по GGX,
 * тон-маппинг Reinhard + gamma. Плеер именованных glTF-анимаций: двери/багажник
 * LoopOnce с удержанием финала (1,4 с), световые On/Off (0,12 с), поворотники
 * LoopRepeat (1 с); новая команда отменяет активные клипы на тех же целевых нодах.
 */
public final class Car3dRenderer implements GLSurfaceView.Renderer {
    private static final String TAG = "SubaruCanbox";
    private static final String VERT =
            "uniform mat4 uMVP;\n" +
            "uniform mat4 uWorld;\n" +
            "attribute vec3 aPos;\n" +
            "attribute vec3 aNrm;\n" +
            "attribute vec2 aUV;\n" +
            "varying vec3 vNrm;\n" +
            "varying vec2 vUV;\n" +
            "varying vec3 vWorld;\n" +
            "void main(){\n" +
            "  vec3 nx = uWorld[0].xyz, ny = uWorld[1].xyz, nz = uWorld[2].xyz;\n" +
            "  vNrm = nx * aNrm.x + ny * aNrm.y + nz * aNrm.z;\n" +
            "  vUV = vec2(aUV.x, 1.0 - aUV.y);\n" +
            "  vec4 wp = uWorld * vec4(aPos, 1.0);\n" +
            "  vWorld = wp.xyz;\n" +
            "  gl_Position = uMVP * vec4(aPos, 1.0);\n" +
            "}";
    private static final String FRAG =
            "precision mediump float;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform vec4 uColor;\n" +        // baseColorFactor (linear)
            "uniform float uHasTex;\n" +
            "uniform vec3 uCamPos;\n" +
            "uniform vec3 uLightDir;\n" +     // key-light
            "uniform vec3 uLightColor;\n" +
            "uniform vec3 uFillDir;\n" +      // мягкий заполняющий свет (diffuse only)
            "uniform vec3 uFillColor;\n" +
            "uniform float uMetallic;\n" +    // metallicFactor (linear)
            "uniform float uRoughness;\n" +   // roughnessFactor (linear)
            "uniform vec3 uEmissive;\n" +     // emissiveFactor (linear)
            "uniform float uGlowBoost;\n" +   // усиление emissive у ламп
            "uniform float uUnlit;\n" +       // 1 = лампа: только emissive, без PBR (ровное свечение)
            "uniform float uAlphaMul;\n" +    // множитель альфы (линзы полупрозрачны при поворотниках)
            "uniform float uAlphaMode;\n" +   // 0 OPAQUE, 1 BLEND (alpha-вырезы через discard)
            "varying vec3 vNrm;\n" +
            "varying vec2 vUV;\n" +
            "varying vec3 vWorld;\n" +
            // локальная IBL-студия: крупные мягкие источники, без резких прямоугольников —
            // металлический кузов отражает её равномерно, без пересвеченных пятен
            "vec3 studioEnv(vec3 d) {\n" +
            "  vec3 c = vec3(0.055, 0.060, 0.070);\n" +
            "  c += vec3(1.00, 0.98, 0.94) * smoothstep(-0.10, 1.00, d.y) * 0.55;\n" +
            // боковые софтбоксы: пики строго в направлениях ±X и ±Z (не полосы вокруг
            // плоскостей) — иначе отражение, направленное вдоль оси, попадает в обе
            // полосы сразу и задние панели высветляются вдвое сильнее боковых
            "  float bx = smoothstep(0.55, 0.95, abs(d.x)) * (1.0 - smoothstep(0.30, 0.85, abs(d.y)));\n" +
            "  c += vec3(0.85, 0.90, 0.98) * bx * 0.30;\n" +
            "  float bz = smoothstep(0.55, 0.95, abs(d.z)) * (1.0 - smoothstep(0.30, 0.85, abs(d.y)));\n" +
            "  c += vec3(0.80, 0.86, 0.95) * bz * 0.26;\n" +
            "  c += vec3(0.50, 0.50, 0.48) * smoothstep(0.0, 0.9, -d.y) * 0.50;\n" +
            "  return c;\n" +
            "}\n" +
            // ACES filmic tone mapping (approximation by Narkowicz)
            "vec3 aces(vec3 x) {\n" +
            "  return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);\n" +
            "}\n" +
            "void main(){\n" +
            "  vec4 base = uColor;\n" +
            "  if (uHasTex > 0.5) {\n" +
            "    vec4 tex = texture2D(uTex, vUV);\n" +
            "    tex.rgb = pow(tex.rgb, vec3(2.2));\n" + // baseColorTexture — sRGB -> linear
            "    base *= tex;\n" +
            "  }\n" +
            "  if (uHasTex > 0.5 && uAlphaMode > 0.5 && base.a < 0.04) discard;\n" +
            "  if (uUnlit > 0.5) {\n" + // лампы: ровный эмиссивный свет (клип — stencil-
            // маской линзы, модуляция текстурой даёт пятна: у ламп текстура-фото
            // с несовпадающей UV-развёрткой)
            "    vec3 glow = aces(uEmissive * uGlowBoost * 1.18);\n" +
            "    gl_FragColor = vec4(pow(glow, vec3(0.4545)), base.a * uAlphaMul);\n" +
            "    return;\n" +
            "  }\n" +
            "  vec3 N = normalize(vNrm);\n" +
            "  if (!gl_FrontFacing) N = -N;\n" + // двустороннее освещение (вывернутые нормали)
            "  vec3 V = normalize(uCamPos - vWorld);\n" +
            "  float NdotV = max(dot(N, V), 0.0);\n" +
            "  float met = uMetallic;\n" +
            "  float rgh = clamp(uRoughness, 0.05, 1.0);\n" +
            "  vec3 F0 = mix(vec3(0.04), base.rgb, met);\n" +
            // key-light: GGX (Burley D, Schlick-GGX G, Schlick F) — мягкий, невысокой интенсивности
            "  vec3 L = uLightDir;\n" +
            "  float NdotL = max(dot(N, L), 0.0);\n" +
            "  vec3 H = normalize(L + V);\n" +
            "  float NdotH = max(dot(N, H), 0.0);\n" +
            "  float VdotH = max(dot(V, H), 0.0);\n" +
            "  float a = rgh * rgh;\n" +
            "  float a2 = a * a;\n" +
            "  float den = NdotH * NdotH * (a2 - 1.0) + 1.0;\n" +
            "  float D = a2 / max(3.14159 * den * den, 1e-5);\n" +
            "  float kk = rgh + 1.0;\n" +
            "  kk = kk * kk / 8.0;\n" +
            "  float G = (NdotL / (NdotL * (1.0 - kk) + kk)) * (NdotV / (NdotV * (1.0 - kk) + kk));\n" +
            "  vec3 Fs = F0 + (vec3(1.0) - F0) * pow(1.0 - VdotH, 5.0);\n" +
            "  vec3 spec = D * G * Fs / max(4.0 * NdotV * NdotL, 1e-4);\n" +
            // IBL: отражение с размытием по roughness
            "  vec3 R = reflect(-V, N);\n" +
            "  vec3 envS = studioEnv(R);\n" +
            "  envS = mix(envS, vec3(0.30, 0.31, 0.33), rgh * 0.85);\n" +
            "  vec3 Fenv = F0 + (max(vec3(1.0 - rgh), F0) - F0) * pow(1.0 - NdotV, 5.0);\n" +
            // заполняющий свет: только диффуз, half-lambert — мягкие тени
            "  float NdotF = dot(N, uFillDir) * 0.5 + 0.5;\n" +
            "  vec3 amb = mix(vec3(0.14, 0.15, 0.17), vec3(0.26, 0.27, 0.30), N.y * 0.5 + 0.5);\n" +
            "  vec3 col = base.rgb * (1.0 - met) * (amb + uFillColor * (NdotF * NdotF) * 0.55\n" +
            "               + uLightColor * NdotL * 0.30)\n" +
            "           + spec * uLightColor * NdotL\n" +
            "           + envS * Fenv * (met * 1.15 + 0.15)\n" +
            "           + uEmissive * uGlowBoost;\n" +
            // exposure + ACES + gamma
            "  col *= 1.18;\n" +
            "  col = aces(col);\n" +
            "  col = pow(col, vec3(0.4545));\n" +
            "  gl_FragColor = vec4(col, base.a * uAlphaMul);\n" +
            "}";

    private static final float[] LIGHT_DIR = normalize(new float[]{-0.4f, 0.9f, 0.55f});
    private static final float[] LIGHT_COLOR = {0.85f, 0.82f, 0.76f};
    private static final float[] FILL_DIR = normalize(new float[]{0.65f, 0.25f, -0.6f});
    private static final float[] FILL_COLOR = {0.55f, 0.58f, 0.64f};
    private static final float[] LENS_HEAD = {0.80f, 0.88f, 1.00f};
    private static final float[] LENS_RED = {1.00f, 0.08f, 0.06f};
    private static final float[] LENS_AMBER = {1.00f, 0.50f, 0.08f};

    private final class GpuPrim {
        int vboPos, vboNrm, vboUv, ibo, nIdx, idxType, texSlot, mode, nodeIndex;
        float[] baseColor;
        float metallic, roughness, glowBoost;
        float[] emissive = new float[3];
        boolean useTex;
        boolean isLens; // линза оптики — в stencil пишется маска для клипа свечения ламп
        int lensType;   // 0 нет | 1 фара | 2 стоп | 3 поворот левый | 4 поворот правый
        int lampBlink;  // 0 нет | 1 левый поворот | 2 правый (аддитивное мигание, проход glow)
    }

    /** Активный клип: момент старта (мс) и флаг цикла. */
    private static final class ActiveClip {
        final GlbModel.Animation anim;
        final long startMs;
        final boolean loop;
        ActiveClip(GlbModel.Animation a, long start, boolean l) {
            anim = a; startMs = start; loop = l;
        }
    }

    private static GlbModel.Material defaultMaterial() {
        // glTF default: белый, non-metal, rough
        return new GlbModel.Material();
    }

    /**
     * Материал примитива. Исходные glTF-материалы используются как есть; в GLB у
     * световых нод (Light_*) материал НЕ назначен (material=-1) — им назначаем
     * emissive-материал по типу лампы (они управляются анимациями scale).
     */
    private static GlbModel.Material lampMaterial(String nodeName) {
        GlbModel.Material m = new GlbModel.Material();
        float[] c;
        if (nodeName.contains("Brake")) c = new float[]{0.85f, 0.01f, 0.02f};
        else if (nodeName.contains("Turn")) c = new float[]{1.0f, 0.35f, 0.01f};
        else if (nodeName.contains("Parking")) c = new float[]{0.9f, 0.9f, 0.8f};
        else c = new float[]{0.8f, 0.9f, 1.0f}; // фары
        m.emissive = c;
        m.roughness = 0.4f;
        GlbModel.syncRenderFields(m);
        m.renderGlow = true;
        return m;
    }

    private final ArrayList<GpuPrim> prims = new ArrayList<>();
    private final ArrayList<Integer> texIds = new ArrayList<>();
    /** Есть ли у текстуры реально прозрачные пиксели (а не просто alphaMode BLEND). */
    private final ArrayList<Boolean> texHasAlpha = new ArrayList<>();
    /** Активные клипы в порядке запуска — при конфликте нод выигрывает более поздний. */
    private final LinkedHashMap<String, ActiveClip> active = new LinkedHashMap<>();
    private Map<VehicleCommand, Boolean> desired = new LinkedHashMap<>();
    private long lastNowMs;
    // состояния света для подсветки линз (равномерный эмиссив вместо геометрии ламп)
    private boolean headOn, parkOn, brakeOn, turnLeftOn, turnRightOn;
    private GlbModel model;
    private int program;
    private int aPos, aNrm, aUV, uMVP, uWorld, uTex, uColor, uHasTex, uCamPos,
            uLightDir, uLightColor, uFillDir, uFillColor, uMetallic, uRoughness,
            uEmissive, uGlowBoost, uAlphaMode, uUnlit, uAlphaMul;
    private final float[] proj = new float[16];
    private final float[] view = new float[16];
    private final float[] vp = new float[16];
    private final float[] nodeWorld = new float[16];
    private final float[] out = new float[16];
    private float[] bounds;
    private final float[] center = new float[3];
    private final float[] camPos = new float[3];
    private float clearR = 0.086f, clearG = 0.114f, clearB = 0.161f;
    // орбитальная камера (дефолт — вид на переднюю часть)
    private volatile float camYaw = 3.55f;
    private volatile float camPitch = 0.85f;
    private volatile float camDist = 7.4f;
    // следование по курсу GPS: при появлении курса (speed > гейт) камера
    // плавно разворачивается по ходу движения, сохраняя пользовательское
    // смещение; при остановке — замораживается на последнем курсе
    private volatile float headingDeg = -1f; // <0 — курса нет
    private long headingPushMs;
    private volatile boolean follow;
    private float followOffset;   // rad, пользовательское смещение в follow
    private float followYawDeg;   // сглаженный курс, градусы
    private Runnable renderRequester;
    private volatile boolean modelReady;
    private int width = 1, height = 1;
    private Runnable firstFrameCallback;
    private boolean pixelReadDone;

    /** Фон области 3D — нейтральная тёмная студия (независимо от темы интерфейса,
     * иначе тёмный кузов и блики на белом фоне выглядят особенно контрастно). */
    public void setTheme(UiTheme t) {
        clearR = 0.043f;
        clearG = 0.051f;
        clearB = 0.066f;
    }

    public void setModel(GlbModel m) {
        model = m;
        modelReady = false;
    }

    public void setRenderRequester(Runnable r) { renderRequester = r; }

    public void setFirstFrameCallback(Runnable r) { firstFrameCallback = r; }

    public boolean isModelReady() { return modelReady; }

    /** Орбита камеры. pitch клампится (0.15–1.45 рад), dist — 3.0–14 м. */
    public void setCamera(float yaw, float pitch, float dist) {
        camYaw = yaw;
        camPitch = Math.max(0.15f, Math.min(1.45f, pitch));
        camDist = Math.max(3.0f, Math.min(14f, dist));
    }

    /** Курс движения (азимут GPS, 0 = север). <0 — курс недоступен. */
    public void setHeading(float deg) {
        headingDeg = deg;
        headingPushMs = System.currentTimeMillis();
    }

    public boolean isFollowing() { return follow; }

    /** Дополнительное смещение угла пользователем в режиме следования. */
    public void addFollowOffset(float d) { followOffset += d; }

    /** Азимут → yaw камеры: нос модели уходит «вверх экрана». Знак/смещение
     *  подобраны под ось +Z модели; при несовпадении направления поменять
     *  знак у toRadians(-h). */
    private static float headingToYaw(float hDeg) {
        return (float) Math.toRadians(-hDeg) + (float) Math.PI;
    }

    /**
     * Желаемое состояние элементов. Дифф с прошлым вызовом запускает клипы
     * (вкл/выкл) для изменившихся команд; повторные одинаковые вызовы — no-op.
     */
    public void setDesired(Map<VehicleCommand, Boolean> d, long nowMs) {
        lastNowMs = nowMs;
        for (Map.Entry<VehicleCommand, Boolean> e : d.entrySet()) {
            Boolean prev = desired.get(e.getKey());
            boolean want = Boolean.TRUE.equals(e.getValue());
            if (prev != null && prev == want) continue;
            startClip(VehicleCommand.clipFor(e.getKey(), want), nowMs);
        }
        desired = new LinkedHashMap<>(d);
        headOn = Boolean.TRUE.equals(d.get(VehicleCommand.HEADLIGHTS));
        parkOn = Boolean.TRUE.equals(d.get(VehicleCommand.PARKING_LIGHTS));
        brakeOn = Boolean.TRUE.equals(d.get(VehicleCommand.BRAKE_LIGHTS));
        turnLeftOn = Boolean.TRUE.equals(d.get(VehicleCommand.TURN_LEFT));
        turnRightOn = Boolean.TRUE.equals(d.get(VehicleCommand.TURN_RIGHT));
    }

    /** Запуск клипа: отменяет активные клипы на пересекающихся целевых нодах. */
    private void startClip(String name, long nowMs) {
        if (model == null || name == null) return;
        GlbModel.Animation a = model.findAnimation(name);
        if (a == null) return;
        for (GlbModel.Channel ch : a.channels) {
            java.util.Iterator<Map.Entry<String, ActiveClip>> it = active.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, ActiveClip> e = it.next();
                if (e.getKey().equals(name)) { it.remove(); continue; }
                for (GlbModel.Channel other : e.getValue().anim.channels) {
                    if (other.node == ch.node) { it.remove(); break; }
                }
            }
        }
        active.put(name, new ActiveClip(a, nowMs, VehicleCommand.isLoopClip(name)));
        android.util.Log.i(TAG, "3D: clip " + name);
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        program = buildProgram(VERT, FRAG);
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        aNrm = GLES20.glGetAttribLocation(program, "aNrm");
        aUV = GLES20.glGetAttribLocation(program, "aUV");
        uMVP = GLES20.glGetUniformLocation(program, "uMVP");
        uWorld = GLES20.glGetUniformLocation(program, "uWorld");
        uTex = GLES20.glGetUniformLocation(program, "uTex");
        uColor = GLES20.glGetUniformLocation(program, "uColor");
        uHasTex = GLES20.glGetUniformLocation(program, "uHasTex");
        uCamPos = GLES20.glGetUniformLocation(program, "uCamPos");
        uLightDir = GLES20.glGetUniformLocation(program, "uLightDir");
        uLightColor = GLES20.glGetUniformLocation(program, "uLightColor");
        uFillDir = GLES20.glGetUniformLocation(program, "uFillDir");
        uFillColor = GLES20.glGetUniformLocation(program, "uFillColor");
        uMetallic = GLES20.glGetUniformLocation(program, "uMetallic");
        uRoughness = GLES20.glGetUniformLocation(program, "uRoughness");
        uEmissive = GLES20.glGetUniformLocation(program, "uEmissive");
        uGlowBoost = GLES20.glGetUniformLocation(program, "uGlowBoost");
        uAlphaMode = GLES20.glGetUniformLocation(program, "uAlphaMode");
        uUnlit = GLES20.glGetUniformLocation(program, "uUnlit");
        uAlphaMul = GLES20.glGetUniformLocation(program, "uAlphaMul");
        GLES20.glClearColor(clearR, clearG, clearB, 1f);
        modelReady = false; // пересоздание контекста -> перезаливка буферов
        pixelReadDone = false;
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
        width = w;
        height = h;
        updateProjection();
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT
                | GLES20.GL_STENCIL_BUFFER_BIT);
        if (model == null || program == 0) return;
        if (!modelReady) uploadModel();
        if (!modelReady || prims.isEmpty()) return;

        GLES20.glUseProgram(program);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUniform3fv(uCamPos, 1, camPos, 0);
        GLES20.glUniform3fv(uLightDir, 1, LIGHT_DIR, 0);
        GLES20.glUniform3fv(uLightColor, 1, LIGHT_COLOR, 0);
        GLES20.glUniform3fv(uFillDir, 1, FILL_DIR, 0);
        GLES20.glUniform3fv(uFillColor, 1, FILL_COLOR, 0);
        // мигание клокаем по GL-потоку (uptimeMillis), а не по lastNowMs из
        // setDesired — иначе фаза зависит от частоты UI-обновлений
        long blinkMs = android.os.SystemClock.uptimeMillis();

        updateView();
        float[][] world = model.worldMatrices(collectPoses(blinkMs));

        for (GpuPrim p : prims) {
            float[] w = world[p.nodeIndex];
            if (w == null) continue;
            Matrix.multiplyMM(nodeWorld, 0, view, 0, w, 0);
            Matrix.multiplyMM(out, 0, proj, 0, nodeWorld, 0);
            GLES20.glUniformMatrix4fv(uMVP, 1, false, out, 0);
            GLES20.glUniformMatrix4fv(uWorld, 1, false, nodeWorld, 0);

            boolean hasTex = p.useTex && p.texSlot > 0;
            GLES20.glUniform1f(uHasTex, hasTex ? 1f : 0f);
            GLES20.glUniform4fv(uColor, 1, p.baseColor, 0);
            GLES20.glUniform1f(uMetallic, p.metallic);
            GLES20.glUniform1f(uRoughness, p.roughness);
            // линзы светятся равномерным эмиссивом по состоянию света
            float gb = p.glowBoost;
            float[] em = p.emissive;
            if (p.lensType == 1) {
                boolean on = headOn || parkOn;
                gb = on ? (headOn ? 1.35f : 0.55f) : 0f;
                em = LENS_HEAD;
            } else if (p.lensType == 2) {
                // стоп-линза: ярко от стопа, тускло от габаритов (задние габариты)
                gb = brakeOn ? 1.25f : (parkOn ? 0.4f : 0f);
                em = LENS_RED;
            } else if (p.lensType == 3) {
                gb = (turnLeftOn && (blinkMs % 1000) < 500) ? 1.25f : 0f;
                em = LENS_AMBER;
            } else if (p.lensType == 4) {
                gb = (turnRightOn && (blinkMs % 1000) < 500) ? 1.25f : 0f;
                em = LENS_AMBER;
            } else if (p.lampBlink == 1 || p.lampBlink == 2) {
                // поворотная лампа: янтарный эмиссив через прорехи линзы
                boolean on = (p.lampBlink == 1 ? turnLeftOn : turnRightOn)
                        && (blinkMs % 1000) < 500;
                gb = on ? 1.8f : 0f;
                em = LENS_AMBER;
            }
            GLES20.glUniform3fv(uEmissive, 1, em, 0);
            GLES20.glUniform1f(uGlowBoost, gb);
            // включённая линза — чистый эмиссив (без PBR-бликов)
            GLES20.glUniform1f(uUnlit, (p.mode == 2 || ((p.lensType > 0 || p.mode == 4) && gb > 0f)) ? 1f : 0f);
            GLES20.glUniform1f(uAlphaMode, (p.mode == 1 || p.mode == 3 || p.mode == 4) ? 1f : 0f);
            // при включённых поворотниках линзы оптики становятся слегка прозрачными —
            // свет ламп заливает стекло, а не только прорехи линз
            GLES20.glUniform1f(uAlphaMul,
                    (p.mode == 4 && (turnLeftOn || turnRightOn)) ? 0.85f : 1f);
            if (hasTex) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, p.texSlot);
                GLES20.glUniform1i(uTex, 0);
            }
            if (p.mode != 0) {
                GLES20.glEnable(GLES20.GL_BLEND);
                GLES20.glDepthMask(false);
                GLES20.glDisable(GLES20.GL_STENCIL_TEST); // не протекать между проходами
                if (p.mode == 2) {                    // аддитивное свечение: поворотные лампы (перед/зад) мигают без
                    // stencil-клипа (их секции частично вне маски линз), остальные
                    // лампы не светят (свет даёт эмиссив линз). polygon offset +
                    // culling + запись глубины (без неё перекрытия граней ламп
                    // давали неравномерные белые треугольники)
                    if (p.lampBlink == 0) {
                        GLES20.glEnable(GLES20.GL_STENCIL_TEST);
                        GLES20.glStencilFunc(GLES20.GL_EQUAL, 0x80, 0xFF);
                        GLES20.glStencilOp(GLES20.GL_KEEP, GLES20.GL_KEEP, GLES20.GL_KEEP);
                    }
                    GLES20.glDepthFunc(GLES20.GL_LESS);
                    GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL);
                    GLES20.glPolygonOffset(-2.0f, -2.0f);
                    if (p.lampBlink > 0) {
                        // лампы поворотников — двусторонние (windind у части граней
                        // обратный — с BACK-culling весь меш отсекается)
                        GLES20.glDisable(GLES20.GL_CULL_FACE);
                    } else {
                        GLES20.glEnable(GLES20.GL_CULL_FACE);
                        GLES20.glCullFace(GLES20.GL_BACK);
                    }
                    GLES20.glDepthMask(true);
                    GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE);
                } else if (p.mode == 4) {
                    // линзы оптики: тест глубины + небольшой offset (на фасадной
                    // плоскости) — иначе дальняя линза рисуется поверх ближнего кузова
                    GLES20.glDepthFunc(GLES20.GL_LESS);
                    GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL);
                    GLES20.glPolygonOffset(-40.0f, -40.0f);
                    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                } else if (p.mode == 3) {
                    // стёкла утоплены под оболочку кузова: тест глубины + отрицательный
                    // polygon offset (ближнее стекло выигрывает у кузова, дальнее
                    // корректно отсекается — иначе при повороте дальнее стекло
                    // заливается поверх крыши/стоек и они «просвечивают»)
                    GLES20.glDepthFunc(GLES20.GL_LESS);
                    GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL);
                    GLES20.glPolygonOffset(-1.5f, -1.5f);
                    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                } else {
                    // blend-текстуры: обычный глубинный тест (иначе перекрывают кузов)
                    GLES20.glDepthFunc(GLES20.GL_LESS);
                    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                }
            } else {
                GLES20.glDisable(GLES20.GL_BLEND);
                GLES20.glDepthMask(true);
                GLES20.glDepthFunc(GLES20.GL_LESS);
                GLES20.glDisable(GLES20.GL_CULL_FACE);
                GLES20.glDisable(GLES20.GL_STENCIL_TEST);
            }
            if (p.isLens) {
                // линза: при рисовании заполняет stencil (область допустимого свечения)
                GLES20.glEnable(GLES20.GL_STENCIL_TEST);
                GLES20.glStencilFunc(GLES20.GL_ALWAYS, 0x80, 0xFF);
                GLES20.glStencilOp(GLES20.GL_REPLACE, GLES20.GL_REPLACE, GLES20.GL_REPLACE);
            }

            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, p.vboPos);
            GLES20.glEnableVertexAttribArray(aPos);
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, 0);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, p.vboNrm);
            GLES20.glEnableVertexAttribArray(aNrm);
            GLES20.glVertexAttribPointer(aNrm, 3, GLES20.GL_FLOAT, false, 0, 0);
            if (hasTex) {
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, p.vboUv);
                GLES20.glEnableVertexAttribArray(aUV);
                GLES20.glVertexAttribPointer(aUV, 2, GLES20.GL_FLOAT, false, 0, 0);
            } else {
                GLES20.glDisableVertexAttribArray(aUV);
            }
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, p.ibo);
            if (p.mode == 2 && p.lampBlink > 0) {
                // поворотная лампа: свечение без теста глубины (лампа утоплена за
                // стоп-лампой/корпусом — GL_LESS отсекает её целиком) + препасс
                // глубиной против самоперекрытий собственных граней
                GLES20.glDepthFunc(GLES20.GL_ALWAYS);
                GLES20.glColorMask(false, false, false, false);
                GLES20.glDepthMask(true);
                GLES20.glDrawElements(GLES20.GL_TRIANGLES, p.nIdx, p.idxType, 0);
                GLES20.glColorMask(true, true, true, true);
                GLES20.glDepthMask(false);
                GLES20.glDepthFunc(GLES20.GL_LEQUAL);
            }
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, p.nIdx, p.idxType, 0);
            if (p.isLens) GLES20.glDisable(GLES20.GL_STENCIL_TEST);
        }
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDepthFunc(GLES20.GL_LESS);
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDisable(GLES20.GL_STENCIL_TEST);
        if (!pixelReadDone && width > 4 && height > 4) {
            pixelReadDone = true;
            ByteBuffer pb = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());
            GLES20.glReadPixels(width / 2, height / 2, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pb);
            CanboxService.STATE.logEvent("3D: центр кадра RGBA=" + (pb.get(0) & 0xFF) + "," + (pb.get(1) & 0xFF)
                    + "," + (pb.get(2) & 0xFF) + "," + (pb.get(3) & 0xFF));
        }
        if (firstFrameCallback != null) {
            Runnable f = firstFrameCallback;
            firstFrameCallback = null;
            f.run();
        }
        if (needsMoreFrames(lastNowMs) && renderRequester != null) renderRequester.run();
    }

    /** Позы анимированных нод: nodeIndex -> float[10] (t3, r4, s3). */
    private Map<Integer, float[]> collectPoses(long nowMs) {
        Map<Integer, float[]> poses = new LinkedHashMap<>();
        float[] tmp = new float[4];
        for (ActiveClip ac : active.values()) {
            float elapsed = (nowMs - ac.startMs) / 1000f;
            float t = ac.loop
                    ? (ac.anim.duration > 0 ? (elapsed % ac.anim.duration) : 0f)
                    : Math.min(elapsed, ac.anim.duration);
            for (GlbModel.Channel ch : ac.anim.channels) {
                GlbModel.Node n = model.nodes.get(ch.node);
                float[] pose = poses.get(ch.node);
                if (pose == null) {
                    pose = new float[]{n.t[0], n.t[1], n.t[2],
                            n.r[0], n.r[1], n.r[2], n.r[3],
                            n.s[0], n.s[1], n.s[2]};
                    poses.put(ch.node, pose);
                }
                GlbModel.sampleChannel(ch, t, tmp);
                if (ch.path == 0) {
                    System.arraycopy(tmp, 0, pose, 3, 4);
                } else if (ch.path == 1) {
                    System.arraycopy(tmp, 0, pose, 0, 3);
                } else {
                    System.arraycopy(tmp, 0, pose, 7, 3);
                }
            }
        }
        return poses;
    }

    /** Кадры нужны, пока живы циклические клипы, разыгрываются LoopOnce или
     *  камера догоняет курс. */
    private boolean needsMoreFrames(long nowMs) {
        if (follow && GlbModel.angleDeltaAbs(followYawDeg, headingDeg) > 0.3) return true;
        for (ActiveClip ac : active.values()) {
            if (ac.loop) return true;
            if ((nowMs - ac.startMs) / 1000f < ac.anim.duration) return true;
        }
        return false;
    }

    /** Заливка модели в GL (вызывать на GL-потоке). */
    private void uploadModel() {
        try {
            bounds = model.bounds();
            releaseScene();
            uploadTextures();
            int[] ids = new int[1];
            StringBuilder matLog = new StringBuilder();
            for (int ni = 0; ni < model.nodes.size(); ni++) {
                GlbModel.Node node = model.nodes.get(ni);
                if (node.mesh < 0) continue;
                for (GlbModel.Primitive src : model.meshes.get(node.mesh).prims) {
                    GpuPrim p = new GpuPrim();
                    p.nodeIndex = ni;
                    GlbModel.Material mat;
                    if (src.material >= 0 && src.material < model.materials.size()) {
                        mat = model.materials.get(src.material);
                    } else if (node.name.startsWith("Light_")) {
                        mat = lampMaterial(node.name);
                    } else {
                        mat = defaultMaterial();
                    }
                    p.baseColor = mat.renderColor;
                    boolean glass = mat.name != null
                            && (mat.name.toLowerCase().contains("glass")
                            || mat.name.toLowerCase().contains("windscreen"));
                    // режимы: 0 opaque (GL_LESS, пишет глубину) | 1 blend с реальной прозрачностью
                    // (GL_LESS, без записи глубины) | 3 стёкла утоплены под кузов -> поверх |
                    // 4 линзы оптики. Материалы ламп (Command_*, emissive) рисуются как
                    // обычные textured-oreflectors (mode 0) — их фото видно через прорехи
                    // линз; аддитивное свечение геометрии ламп отключено (свет — эмиссив
                    // линз, иначе перекрытия граней давали белые треугольники).
                    boolean realAlpha = mat.useTex && mat.baseTex >= 0
                            && mat.baseTex < texHasAlpha.size()
                            && texHasAlpha.get(mat.baseTex);
                    p.mode = glass ? 3 : ((mat.renderBlend && realAlpha) ? 1 : 0);
                    p.metallic = mat.renderMetallic;
                    p.roughness = mat.renderRoughness;
                    // геометрия ламп не светит аддитивно: поворотные лампы (перед/зад)
                    // рендерятся как обычные opaque-примитивы (mode 0) с янтарным
                    // эмиссивом — видны через штатные прорехи линз (так же, как
                    // фото-отражатель стопа), без игр с глубиной/клиппингом
                    p.glowBoost = 0f;
                    p.lampBlink = 0;
                    String noden = node.name;
                    if (noden.startsWith("Light_Turn_") && !noden.contains("Mirror")) {
                        p.lampBlink = (noden.contains("_FL") || noden.contains("_RL")) ? 1 : 2;
                    }
                    if (mat.emissive != null) System.arraycopy(mat.emissive, 0, p.emissive, 0, 3);
                    p.useTex = mat.useTex;
                    p.texSlot = mat.baseTex >= 0 && mat.baseTex < texIds.size() ? texIds.get(mat.baseTex) : -1;
                    if (glass && p.baseColor[3] > 0.95f) p.baseColor[3] = 0.92f;
                    // линзы оптики: их экранная область — маска, вне которой свечение
                    // ламп не рисуется (лампа — полоса во всю ширину за решёткой и
                    // просвечивает сквозь её прорехи белыми гранями)
                    String ln = mat.name == null ? "" : mat.name.toLowerCase();
                    p.isLens = ln.startsWith("forst14_head") || ln.startsWith("forst14_brake")
                            || ln.contains("spoilerstop") || ln.contains("turnlight");
                    if (ln.startsWith("forst14_head")) p.lensType = 1;
                    else if (ln.contains("brake") || ln.contains("spoilerstop")) p.lensType = 2;
                    else if (ln.contains("turn")) p.lensType = node.name.contains("_lf") ? 3
                            : (node.name.contains("_rf") ? 4 : 0);
                    if (p.isLens) {
                        // UV-развёртка линз в GLB рассчитана под старый запечённый скин
                        // (треугольники не совпадают с фото -> «треугольная мозаика»),
                        // поэтому фото-текстуру не используем: линза — тёмное глянцевое
                        // стекло, свет при включении даёт emissive-лампа (проход glow,
                        // клип по stencil-маске линзы). Тонировка по типу оптики.
                        p.useTex = false;
                        p.texSlot = -1;
                        if (ln.contains("brake") || ln.contains("spoilerstop")) {
                            set(p.baseColor, 0.16f, 0.02f, 0.03f, 1.0f);
                        } else if (ln.contains("turn")) {
                            set(p.baseColor, 0.18f, 0.10f, 0.02f, 1.0f);
                        } else {
                            set(p.baseColor, 0.05f, 0.06f, 0.09f, 1.0f);
                        }
                        p.metallic = 0.35f;
                        p.roughness = 0.14f;
                        p.mode = 4;
                    }
                    if (matLog.length() < 900) {
                        matLog.append(String.format(java.util.Locale.US,
                                "[%s tex=%s met=%.2f rgh=%.2f em=%s] ", mat.name,
                                p.useTex ? "Y" : "-", p.metallic, p.roughness,
                                mat.emissive != null ? "Y" : "-"));
                    }

                    GLES20.glGenBuffers(1, ids, 0);
                    p.vboPos = ids[0];
                    glBuffer(GLES20.GL_ARRAY_BUFFER, p.vboPos, src.pos);
                    GLES20.glGenBuffers(1, ids, 0);
                    p.vboNrm = ids[0];
                    // у линз — сглаженные нормалы (в GLB пер-фейсные: блик раскладывает
                    // фото-скин на треугольные грани)
                    glBuffer(GLES20.GL_ARRAY_BUFFER, p.vboNrm,
                            src.nrm != null ? (p.isLens ? smoothNormals(src) : src.nrm)
                                    : new float[src.pos.length]);
                    GLES20.glGenBuffers(1, ids, 0);
                    p.vboUv = ids[0];
                    glBuffer(GLES20.GL_ARRAY_BUFFER, p.vboUv,
                            src.uv != null ? src.uv : new float[(src.pos.length / 3) * 2]);
                    int[] idx = src.idx != null ? src.idx : sequentialIdx(src.pos.length / 3);
                    int max = 0;
                    for (int v : idx) if (v > max) max = v;
                    GLES20.glGenBuffers(1, ids, 0);
                    p.ibo = ids[0];
                    p.nIdx = idx.length;
                    if (max <= 65535) {
                        p.idxType = GLES20.GL_UNSIGNED_SHORT;
                        short[] s = new short[idx.length];
                        for (int i = 0; i < idx.length; i++) s[i] = (short) idx[i];
                        ByteBuffer bb = ByteBuffer.allocateDirect(s.length * 2).order(ByteOrder.nativeOrder());
                        bb.asShortBuffer().put(s).position(0);
                        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, p.ibo);
                        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, s.length * 2, bb, GLES20.GL_STATIC_DRAW);
                    } else {
                        p.idxType = GLES20.GL_UNSIGNED_INT; // требует ES3-контекст на части драйверов
                        ByteBuffer bb = ByteBuffer.allocateDirect(idx.length * 4).order(ByteOrder.nativeOrder());
                        bb.asIntBuffer().put(idx).position(0);
                        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, p.ibo);
                        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, idx.length * 4, bb, GLES20.GL_STATIC_DRAW);
                    }
                    prims.add(p);
                }
            }
            center[0] = (bounds[0] + bounds[3]) / 2f;
            center[1] = (bounds[1] + bounds[4]) / 2f;
            center[2] = (bounds[2] + bounds[5]) / 2f;
            // пять проходов: opaque -> blend-текстуры -> линзы оптики -> стёкла (поверх) ->
            // свечение ламп (клип по stencil-маске линз)
            ArrayList<GpuPrim> opaque = new ArrayList<>();
            ArrayList<GpuPrim> blend = new ArrayList<>();
            ArrayList<GpuPrim> lensP = new ArrayList<>();
            ArrayList<GpuPrim> glassP = new ArrayList<>();
            ArrayList<GpuPrim> glow = new ArrayList<>();
            for (GpuPrim pp : prims) {
                if (pp.mode == 2) glow.add(pp);
                else if (pp.mode == 4) lensP.add(pp);
                else if (pp.mode == 3) glassP.add(pp);
                else if (pp.mode == 1) blend.add(pp);
                else opaque.add(pp);
            }
            prims.clear();
            prims.addAll(opaque);
            prims.addAll(blend);
            prims.addAll(lensP);
            prims.addAll(glassP);
            prims.addAll(glow);
            updateProjection();
            updateView();
            modelReady = true;
            int texOk = 0;
            for (int t : texIds) if (t > 0) texOk++;
            int glowPrims = 0;
            for (GpuPrim pp : prims) if (pp.mode == 2) glowPrims++;
            String glr = GLES20.glGetString(GLES20.GL_RENDERER);
            String summary = "3D: gl=" + glr
                    + " program=" + (program != 0)
                    + " prims=" + prims.size()
                    + " anims=" + model.animations.size()
                    + " glow=" + glowPrims
                    + " tex=" + texOk + "/" + model.images.size()
                    + " err=" + GLES20.glGetError();
            CanboxService.STATE.logEvent(summary);
            CanboxService.STATE.logEvent("3D материалы: " + matLog);
            android.util.Log.i(TAG, summary);
            android.util.Log.i(TAG, "3D материалы: " + matLog);
        } catch (Throwable t) {
            releaseScene();
            modelReady = false;
            android.util.Log.e(TAG, "3D: ошибка заливки модели", t);
            CanboxService.STATE.logEvent("3D: ошибка заливки: " + t);
        }
    }

    /** true, если в альфа-канале есть пиксели < 250 (шаг 4 px — достаточно для вырезов). */
    private static boolean scanHasAlpha(Bitmap bmp) {
        if (!bmp.hasAlpha()) return false;
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        for (int y = 0; y < h; y += 4) {
            for (int x = 0; x < w; x += 4) {
                if (((px[y * w + x] >> 24) & 0xFF) < 250) return true;
            }
        }
        return false;
    }

    /**
     * Доля «синих кузовных» пикселей в фото-текстуре. Скины оптики сняты с СИНЕЙ
     * машины: вокруг фары/фонаря в текстуре осталось синее крыло — на серебристом
     * кузове оно проступает синими пятнами по краям линз.
     */
    private static float blueShare(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        int hit = 0, n = 0;
        for (int i = 0; i < px.length; i += 3) {
            int r = (px[i] >> 16) & 0xFF, g = (px[i] >> 8) & 0xFF, b = px[i] & 0xFF;
            if (b > 90 && b > r + 25 && b > g + 15) hit++;
            n++;
        }
        return (float) hit / n;
    }

    /** Перекрашивает «синее крыло» фото-текстур в нейтральный серебристый (in-place,
     *  только декодированная в памяти копия; GLB на диске не изменяется). */
    private static void recolorBlueFender(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int r = (px[i] >> 16) & 0xFF, g = (px[i] >> 8) & 0xFF, b = px[i] & 0xFF;
            if (b > 90 && b > r + 25 && b > g + 15) {
                int a = (px[i] >> 24) & 0xFF;
                px[i] = (a << 24) | (165 << 16) | (170 << 8) | 176;
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h);
    }

    /**
     * Сглаженные нормали для примитива (area-weighted, по индексам). У линз оптики
     * нормалы в GLB пер-фейсные — фото-скин «ломается» на треугольные грани в блике.
     */
    private static float[] smoothNormals(GlbModel.Primitive src) {
        float[] nrm = new float[src.pos.length];
        if (src.idx == null) return nrm;
        float[] acc = new float[src.pos.length];
        for (int t = 0; t + 2 < src.idx.length; t += 3) {
            int i0 = src.idx[t] * 3, i1 = src.idx[t + 1] * 3, i2 = src.idx[t + 2] * 3;
            float ax = src.pos[i1] - src.pos[i0], ay = src.pos[i1 + 1] - src.pos[i0 + 1],
                    az = src.pos[i1 + 2] - src.pos[i0 + 2];
            float bx = src.pos[i2] - src.pos[i0], by = src.pos[i2 + 1] - src.pos[i0 + 1],
                    bz = src.pos[i2 + 2] - src.pos[i0 + 2];
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            acc[i0] += nx; acc[i0 + 1] += ny; acc[i0 + 2] += nz;
            acc[i1] += nx; acc[i1 + 1] += ny; acc[i1 + 2] += nz;
            acc[i2] += nx; acc[i2 + 1] += ny; acc[i2 + 2] += nz;
        }
        for (int v = 0; v < src.pos.length; v += 3) {
            float nx = acc[v], ny = acc[v + 1], nz = acc[v + 2];
            float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l > 1e-8f) {
                nrm[v] = nx / l; nrm[v + 1] = ny / l; nrm[v + 2] = nz / l;
            } else {
                nrm[v + 1] = 1f;
            }
        }
        return nrm;
    }

    private void uploadTextures() {
        int[] ids = new int[1];
        for (GlbModel.Image img : model.images) {
            Bitmap bmp = BitmapFactory.decodeByteArray(img.data, 0, img.data.length);
            if (bmp == null) { texIds.add(-1); texHasAlpha.add(false); continue; }
            // скины оптики сняты с синей машины: синее крыло вокруг фары/фонаря
            // перекрашиваем в серебристый (только декодированная копия в памяти)
            if (blueShare(bmp) > 0.02f) {
                bmp = bmp.copy(Bitmap.Config.ARGB_8888, true);
                recolorBlueFender(bmp);
            }
            // реальная прозрачность: alphaMode BLEND в GLB стоит и на полностью непрозрачных
            // кузовных текстурах — рисовать такие как прозрачные (без записи глубины) нельзя:
            // панели отсекаются тестом глубины и проступает каркас («просвечивание»).
            texHasAlpha.add(scanHasAlpha(bmp));
            if (bmp.getWidth() > 1024 || bmp.getHeight() > 1024) {
                bmp = Bitmap.createScaledBitmap(bmp, bmp.getWidth() / 2, bmp.getHeight() / 2, true);
            }
            // GLES2: для NPOT-текстур недопустимы мипмапы и REPEAT → «неполная» текстура (чёрная).
            boolean pot = GlbModel.isPowerOfTwo(bmp.getWidth()) && GlbModel.isPowerOfTwo(bmp.getHeight());
            GLES20.glGenTextures(1, ids, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
            int wrap = pot ? GLES20.GL_REPEAT : GLES20.GL_CLAMP_TO_EDGE;
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                    pot ? GLES20.GL_LINEAR_MIPMAP_LINEAR : GLES20.GL_LINEAR);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
            if (pot) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
            bmp.recycle();
            texIds.add(ids[0]);
        }
    }

    private void updateProjection() {
        if (width < 2 || height < 2) return;
        float aspect = (float) width / height;
        Matrix.perspectiveM(proj, 0, 30f, aspect, 0.1f, 60f);
    }

    private void updateView() {
        // курс живём 3 с после последнего пуша
        boolean headingValid = headingDeg >= 0f
                && System.currentTimeMillis() - headingPushMs < 3000;
        float yaw = camYaw, pitch = camPitch;
        if (headingValid) {
            if (!follow) {
                // вход в следование: сохраняем текущий пользовательский угол
                follow = true;
                followYawDeg = headingDeg;
                followOffset = camYaw - headingToYaw(headingDeg);
            }
            followYawDeg = GlbModel.lerpAngleDeg(followYawDeg, headingDeg, 0.18f);
            yaw = headingToYaw(followYawDeg) + followOffset;
            pitch = Math.max(camPitch, 1.3f); // почти вид сверху в движении
        } else {
            follow = false;
        }
        float cy = yaw, cp = pitch, d = camDist;
        float ex = center[0] + d * (float) (Math.sin(cy) * Math.cos(cp));
        float ey = center[1] + d * (float) Math.sin(cp);
        float ez = center[2] + d * (float) (Math.cos(cy) * Math.cos(cp));
        camPos[0] = ex;
        camPos[1] = ey;
        camPos[2] = ez;
        Matrix.setLookAtM(view, 0, ex, ey, ez, center[0], center[1], center[2], 0f, 1f, 0f);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);
    }

    private void glBuffer(int target, int id, float[] data) {
        ByteBuffer bb = ByteBuffer.allocateDirect(data.length * 4).order(ByteOrder.nativeOrder());
        FloatBuffer fb = bb.asFloatBuffer();
        fb.put(data);
        fb.position(0);
        GLES20.glBindBuffer(target, id);
        GLES20.glBufferData(target, data.length * 4, bb, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(target, 0);
    }

    private void releaseScene() {
        for (GpuPrim p : prims) {
            int[] ids = new int[]{p.vboPos, p.vboNrm, p.vboUv, p.ibo};
            GLES20.glDeleteBuffers(4, ids, 0);
        }
        prims.clear();
        for (int t : texIds) {
            if (t > 0) GLES20.glDeleteTextures(1, new int[]{t}, 0);
        }
        texIds.clear();
        texHasAlpha.clear();
    }

    private static int[] sequentialIdx(int n) {
        int[] o = new int[n];
        for (int i = 0; i < n; i++) o[i] = i;
        return o;
    }

    private static float[] normalize(float[] v) {
        float l = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new float[]{v[0] / l, v[1] / l, v[2] / l};
    }

    private static void set(float[] a, float r, float g, float b, float al) {
        a[0] = r; a[1] = g; a[2] = b; a[3] = al;
    }

    private static int buildProgram(String vs, String fs) {
        int v = compile(GLES20.GL_VERTEX_SHADER, vs);
        int f = compile(GLES20.GL_FRAGMENT_SHADER, fs);
        if (v == 0 || f == 0) return 0;
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) return 0;
        return p;
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        return ok[0] != 0 ? s : 0;
    }
}

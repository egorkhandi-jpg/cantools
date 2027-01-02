import com.subaru.canbox.SpeedcamStore;

import java.io.StringReader;

/** Антирадар-режим SpeedCam (2027-01-02): shouldWarn — любая камера в зоне при SPEED=0. */
public final class V36Test {
    private static int checks = 0;

    private static void ok(boolean cond, String name) {
        checks++;
        if (!cond) {
            System.out.println("FAIL: " + name);
            System.exit(1);
        }
    }

    public static void main(String[] args) throws Exception {
        // ---------- shouldWarn: обычный режим (antiradar=false) ----------
        // вне зоны — никогда не предупреждаем (гейты временные/дистанционные на месте)
        ok(!SpeedcamStore.shouldWarn(false, false, 60, 1, 100), "off: out of zone silent");
        ok(!SpeedcamStore.shouldWarn(true, false, 0, 1, 100), "antiradar: out of zone still silent");

        // обычный режим: превышение лимита
        ok(!SpeedcamStore.shouldWarn(false, true, 60, 1, 50), "off: under limit silent");
        ok(SpeedcamStore.shouldWarn(false, true, 60, 1, 61), "off: exceed warns");
        ok(!SpeedcamStore.shouldWarn(false, true, 60, 1, 60), "off: at limit silent");

        // обычный режим: камера без лимита (SPEED=0) и мобильная предупреждают
        ok(SpeedcamStore.shouldWarn(false, true, 0, 1, 40), "off: no-limit stationary warns");
        ok(SpeedcamStore.shouldWarn(false, true, 0, SpeedcamStore.TYPE_MOBILE, 40), "off: mobile warns");
        ok(SpeedcamStore.shouldWarn(false, true, 0, SpeedcamStore.TYPE_AVG_SPEED, 40), "off: avg-speed no-limit warns");

        // ---------- shouldWarn: антирадар-режим (antiradar=true) ----------
        // любая камера в зоне, включ SPEED=0 и без превышения
        ok(SpeedcamStore.shouldWarn(true, true, 0, 1, 40), "antiradar: no-limit warns");
        ok(SpeedcamStore.shouldWarn(true, true, 60, 1, 50), "antiradar: under limit warns");
        ok(SpeedcamStore.shouldWarn(true, true, 60, 1, 61), "antiradar: exceed warns");
        ok(SpeedcamStore.shouldWarn(true, true, 40, SpeedcamStore.TYPE_RED_LIGHT, 20), "antiradar: red-light warns");

        // ---------- nearest находит камеру с SPEED=0 (путь алерта не отфильтровывает её) ----------
        SpeedcamStore st = new SpeedcamStore();
        st.load(new StringReader(
                "1,37.61760,55.75580,1,0,0,0\n"      // статика без лимита
                        + "2,37.61770,55.75590,1,60,0,0\n")); // с лимитом чуть дальше
        SpeedcamStore.Hit h = st.nearest(55.75580, 37.61760, -1, 700);
        ok(h.index >= 0, "no-limit camera found by nearest");
        ok(h.speed == 0, "no-limit hit has SPEED=0");
        // ближайшая без лимита ближе — nearest вернёт её, а не лимитную
        SpeedcamStore.Hit near = st.nearest(55.75582, 37.61762, -1, 700);
        ok(near.index >= 0 && near.speed == 0 && near.distM < 30, "nearest prefers closer no-limit cam");

        // зона предупреждения не изменилась (те же радиусы, что у обычных камер)
        ok(SpeedcamStore.alertRadiusM(50) == 250 && SpeedcamStore.alertRadiusM(120) == 400,
                "alert radius unchanged");

        System.out.println("V36Test: " + checks + " checks PASSED");
    }
}

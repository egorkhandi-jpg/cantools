import com.subaru.canbox.SpeedcamStore;

import java.io.StringReader;

public final class V30Test {
    private static int checks = 0;

    private static void ok(boolean cond, String name) {
        checks++;
        if (!cond) {
            System.out.println("FAIL: " + name);
            System.exit(1);
        }
    }

    private static void nearEq(double a, double b, double eps, String name) {
        ok(Math.abs(a - b) <= eps, name + " (got " + a + ", want " + b + ")");
    }

    public static void main(String[] args) throws Exception {
        // --- парсер ---
        String data = ""
                + "090912153320,127.52726,50.29134,5,60,0,0 // комментарий\n"
                + "100101000001,37.61760,55.75580,1,60,1,90\n"
                + "100101000002,37.64500,55.77200,5,0,0,0\n"
                + "\n"
                + "// только комментарий\n"
                + "bad,line\n"
                + "100101000003,200.0,55.75,1,60,0,0\n"   // долгота вне диапазона
                + "100101000004,37.62,91.0,1,60,0,0\n";   // широта вне диапазона
        SpeedcamStore st = new SpeedcamStore();
        st.load(new StringReader(data));
        ok(st.count() == 3, "count valid");
        ok(st.malformed() == 3, "malformed counted");
        ok(st.isLoaded(), "loaded");

        // --- расстояние ---
        nearEq(SpeedcamStore.distanceM(55.0, 37.0, 56.0, 37.0), 110540, 600, "1 deg lat ~110.5 km");
        nearEq(SpeedcamStore.distanceM(55.7558, 37.6176, 55.7558, 37.6276),
                111320 * Math.cos(Math.toRadians(55.7558)) * 0.01, 100, "1 deg lon at 55.7N");

        // --- углы ---
        nearEq(SpeedcamStore.angleDiff(350, 10), 20, 0.001, "angleDiff wrap");
        nearEq(SpeedcamStore.angleDiff(90, 270), 180, 0.001, "angleDiff opposite");
        ok(SpeedcamStore.inSector(0, 0, 0), "sector dirType=0 any bearing");
        ok(SpeedcamStore.inSector(359, 0, 123), "sector dirType=0 ignores dir");
        ok(SpeedcamStore.inSector(90, 1, 90), "sector exact");
        ok(SpeedcamStore.inSector(140, 1, 90), "sector edge +50");
        ok(!SpeedcamStore.inSector(200, 1, 90), "sector reject opposite");
        ok(!SpeedcamStore.inSector(159, 1, 90), "sector reject beyond 60");

        // --- зона предупреждения по скорости ---
        ok(SpeedcamStore.alertRadiusM(50) == 250, "alert 250 <=60");
        ok(SpeedcamStore.alertRadiusM(60) == 250, "alert 250 ==60");
        ok(SpeedcamStore.alertRadiusM(61) == 350, "alert 350 61..90");
        ok(SpeedcamStore.alertRadiusM(120) == 400, "alert 400 >90");

        // --- nearest: ближайшая камера, лимит поиска ---
        SpeedcamStore.Hit h = st.nearest(55.75580, 37.61760, -1, 700);
        ok(h.index >= 0, "hit found");
        ok(h.speed == 60, "hit speed");
        ok(h.type == 1, "hit type");
        ok(h.dirType == 1 && h.dir == 90, "hit direction");
        nearEq(h.distM, 0, 1, "hit same point");

        SpeedcamStore.Hit far = st.nearest(56.5, 38.5, -1, 700);
        ok(far.index < 0, "no hit beyond radius");

        // сектор: стоя на точке с bearing=270 камера с dir=90 не должна находиться
        SpeedcamStore.Hit wrongWay = st.nearest(55.75580, 37.61760, 270, 700);
        ok(wrongWay.index < 0, "sector filter rejects wrong direction");
        SpeedcamStore.Hit rightWay = st.nearest(55.75580, 37.61760, 100, 700);
        ok(rightWay.index >= 0 && rightWay.speed == 60, "sector filter accepts right direction");

        // камера в соседней ячейке grid (смещение ~0.012° ≈ 1.3 км по широте — вне 700 м)
        SpeedcamStore.Hit gap = st.nearest(55.7680, 37.61760, -1, 700);
        ok(gap.index < 0, "grid reach respected");

        // мобильная камера (type=4, speed=0) находится
        SpeedcamStore.Hit mob = st.nearest(55.77200, 37.64500, -1, 700);
        ok(mob.index >= 0 && mob.type == SpeedcamStore.TYPE_MOBILE && mob.speed == 0, "mobile found");

        // пустая база
        SpeedcamStore empty = new SpeedcamStore();
        empty.load(new StringReader(""));
        ok(empty.count() == 0 && !empty.isLoaded(), "empty store");
        ok(empty.nearest(55.7, 37.6, -1, 700).index < 0, "empty nearest none");

        // перезагрузка базы заменяет данные (без дублей)
        st.load(new StringReader("1,37.6,55.7,1,40,0,0\n"));
        ok(st.count() == 1 && st.malformed() == 0, "reload replaces");
        SpeedcamStore.Hit one = st.nearest(55.7, 37.6, -1, 700);
        ok(one.speed == 40, "reloaded value");

        System.out.println("V30Test: " + checks + " checks PASSED");
    }
}

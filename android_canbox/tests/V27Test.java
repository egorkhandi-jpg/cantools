import com.subaru.canbox.ButtonStyle;

public final class V27Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    private static int chan(int color, int shift) {
        return (color >> shift) & 0xFF;
    }

    /**
     * Эталонные пары «цвет кнопки -> цвет нижней грани» из C:\HMI\web\css\main.css (Н-27).
     * В HMI грани подобраны вручную для каждой кнопки; наш порт выводит их одним
     * коэффициентом EDGE_K, поэтому допускается отклонение до 8/255 по каналу
     * (оптимум по всем парам — k=0.59 с максимумом 7; визуально неразличимо).
     */
    private static final int[][] HMI_CSS_PAIRS = {
            {0xFF1E7A44, 0xFF134E2A},  // .btn-start
            {0xFFA33036, 0xFF5C1E22},  // .btn-stop
            {0xFF8A6D1D, 0xFF57470F},  // .btn-reset
            {0xFF2F7A6D, 0xFF1B4A40},  // .btn-mcb
            {0xFF5B7391, 0xFF2F4156},  // .btn-gcb-off
            {0xFF626E7E, 0xFF3A424D},  // .btn-mcb-off
    };

    private static final int EDGE_TOLERANCE = 8;

    public static void main(String[] args) {
        check(ButtonStyle.darken(0xFF000000, 0.6f) == 0xFF000000, "black stays black");
        check(ButtonStyle.darken(0xFFFFFFFF, 0.6f) == 0xFF999999, "white darkens to 0x999999");
        check(ButtonStyle.darken(0x80123456, 0.6f) == 0x800B1F34, "alpha preserved by darken");
        check(ButtonStyle.opaque(0x1FFF5252) == 0xFFFF5252, "opaque() forces alpha FF");

        for (int[] pair : HMI_CSS_PAIRS) {
            int got = ButtonStyle.edgeColor(pair[0]);
            for (int shift : new int[]{16, 8, 0}) {
                int d = Math.abs(chan(got, shift) - chan(pair[1], shift));
                check(d <= EDGE_TOLERANCE, String.format("edge %08X vs HMI %08X channel off by %d",
                        got, pair[1], d));
                check(chan(got, shift) < chan(pair[0], shift),
                        String.format("edge %08X must be darker than face %08X", got, pair[0]));
            }
            check((got & 0xFF000000) == 0xFF000000, "edge is always opaque");
        }

        check(ButtonStyle.HIGHLIGHT_NORMAL == 0x33FFFFFF, "highlight normal = rgba(255,255,255,.20)");
        check(ButtonStyle.HIGHLIGHT_PRESSED == 0x1AFFFFFF, "highlight pressed = rgba(255,255,255,.10)");
        check(ButtonStyle.SHADOW_NEAR == 0x26000000, "shadow near ~ rgba(0,0,0,.15)");
        check(ButtonStyle.DISABLED_ALPHA == 89, "disabled alpha = .35");
        check(ButtonStyle.EDGE_K_PRESSED > ButtonStyle.EDGE_K, "pressed edge lighter than normal");

        System.out.println("V27Test OK: " + checks + " checks passed");
    }
}

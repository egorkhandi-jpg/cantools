import com.subaru.canbox.ClimatePopupStyle;

public final class V28Test {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        int mutedDark = 0xFF8FA3BF;
        int mutedLight = 0xFF5B6B80;

        for (int kind : new int[]{ClimatePopupStyle.KIND_AC, ClimatePopupStyle.KIND_RECIRC, ClimatePopupStyle.KIND_REAR}) {
            check(ClimatePopupStyle.color(kind, false, false, mutedDark) == mutedDark, "off icon uses dark muted");
            check(ClimatePopupStyle.color(kind, true, false, mutedLight) == mutedLight, "off icon uses light muted");
            int cd = ClimatePopupStyle.color(kind, false, true, mutedDark);
            int cl = ClimatePopupStyle.color(kind, true, true, mutedLight);
            check((cd & 0xFF000000) == 0xFF000000, "active dark color opaque");
            check((cl & 0xFF000000) == 0xFF000000, "active light color opaque");
            check(cd != cl, "active color differs between themes");
            check(cd != mutedDark && cl != mutedLight, "active color differs from muted");

            int bgOn = ClimatePopupStyle.badgeBg(cd, true);
            int bgOff = ClimatePopupStyle.badgeBg(mutedDark, false);
            int stOn = ClimatePopupStyle.badgeStroke(cd, true);
            int stOff = ClimatePopupStyle.badgeStroke(mutedDark, false);
            check((bgOn & 0x00FFFFFF) == (cd & 0x00FFFFFF), "badge bg keeps rgb");
            check((stOn & 0x00FFFFFF) == (cd & 0x00FFFFFF), "badge stroke keeps rgb");
            check((bgOn >>> 24) > (bgOff >>> 24), "active badge bg stronger");
            check((stOn >>> 24) > (stOff >>> 24), "active badge stroke stronger");
            check((bgOn >>> 24) < 0x80, "badge bg stays translucent");
        }

        check(ClimatePopupStyle.color(ClimatePopupStyle.KIND_AC, false, true, mutedDark) == 0xFF40C4FF, "A/C dark icy blue");
        check(ClimatePopupStyle.color(ClimatePopupStyle.KIND_AC, true, true, mutedLight) == 0xFF0277BD, "A/C light blue");
        check(ClimatePopupStyle.color(ClimatePopupStyle.KIND_RECIRC, false, true, mutedDark) == 0xFF69F0AE, "recirc dark green");
        check(ClimatePopupStyle.color(ClimatePopupStyle.KIND_RECIRC, true, true, mutedLight) == 0xFF1B8A4A, "recirc light green");
        check(ClimatePopupStyle.color(ClimatePopupStyle.KIND_REAR, false, true, mutedDark) == 0xFFB388FF, "rear dark purple (matches defrost)");
        check(ClimatePopupStyle.color(ClimatePopupStyle.KIND_REAR, true, true, mutedLight) == 0xFF7C4DFF, "rear light purple");

        int[][] screens = {{1024, 600}, {1280, 720}, {1920, 1080}, {800, 480}, {900, 500}};
        for (int[] s : screens) {
            int[] wh = ClimatePopupStyle.popupSize(s[0], s[1]);
            int w = wh[0], h = wh[1];
            check(w > 0 && h > 0, "positive size for " + s[0] + "x" + s[1]);
            check(w <= ClimatePopupStyle.MAX_W, "width cap 880");
            check(h <= ClimatePopupStyle.MAX_H, "height cap 650");
            check(w <= s[0] - ClimatePopupStyle.MARGIN, "width fits screen with margin");
            check(h <= s[1] - ClimatePopupStyle.MARGIN, "height fits screen with margin");
            float ratio = h / (float) w;
            check(Math.abs(ratio - ClimatePopupStyle.ASPECT) < 0.01f, "aspect 352/768 preserved");
            int oldW = (int) (s[0] * 0.60f);
            if (oldW < ClimatePopupStyle.MAX_W) {
                check(w > oldW, "larger than old 60% width");
            } else {
                check(w == ClimatePopupStyle.MAX_W, "old size beyond cap clamps to 880");
            }
        }

        int[] ts10s = ClimatePopupStyle.popupSize(1024, 600);
        check(ts10s[0] == 798, "TS10S 1024: width 798 (+30%)");
        int[] big = ClimatePopupStyle.popupSize(1920, 1080);
        check(big[0] == 880, "big screen clamped to 880");

        System.out.println("V28Test OK: " + checks + " checks passed");
    }
}

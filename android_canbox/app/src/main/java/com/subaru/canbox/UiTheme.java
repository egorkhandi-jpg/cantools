package com.subaru.canbox;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

public final class UiTheme {
    public static final String MODE_DARK = "dark";
    public static final String MODE_LIGHT = "light";
    public static final String MODE_SYSTEM = "system";

    public final boolean light;
    public final int rootTop, rootBottom;
    public final int panel, panelSolid, box, border, boxBorder, divider;
    public final int txt, muted, subTxt, accent, accentBg, accentBorder;
    public final int green, amber, red, orange;
    public final int lampOffBg, lampOffIcon, lampOffTxt;
    public final int chipBg, inputBg, gearBg;
    public final int navBg, navBorder, navActiveBg;
    public final int overlayBgTop, overlayBgBottom;

    private UiTheme(boolean light) {
        this.light = light;
        if (light) {
            rootTop = 0xFFFFFFFF; rootBottom = 0xFFEEF2F7;
            panel = 0xFFFFFFFF; panelSolid = 0xFFFFFFFF;
            box = 0xFFF4F7FB; border = 0xFFD5DDE8; boxBorder = 0xFFDCE3EC; divider = 0xFFE1E7F0;
            txt = 0xFF182230; muted = 0xFF5B6B80; subTxt = 0xFF3D4F65;
            accent = 0xFF1565C0; accentBg = 0xFFE3F0FF; accentBorder = 0xFF1565C0;
            green = 0xFF1B8A4A; amber = 0xFFB26A00; red = 0xFFD81B3C; orange = 0xFFD84315;
            lampOffBg = 0xFFF4F7FB; lampOffIcon = 0xFFB0BEC5; lampOffTxt = 0xFF78909C;
            chipBg = 0xFFEEF2F7; inputBg = 0xFFFFFFFF; gearBg = 0xFFE3ECF7;
            navBg = 0xFFEEF2F7; navBorder = 0xFFD5DDE8; navActiveBg = 0xFFE3F0FF;
            overlayBgTop = 0xF7FFFFFF; overlayBgBottom = 0xF7F4F7FB;
        } else {
            rootTop = 0xFF1B2638; rootBottom = 0xFF0D1118;
            panel = 0xE6161D29; panelSolid = 0xFF161D29;
            box = 0xFF1B2432; border = 0xFF243042; boxBorder = 0xFF283548; divider = 0xFF243042;
            txt = 0xFFECEFF1; muted = 0xFF8FA3BF; subTxt = 0xFFB8C4D4;
            accent = 0xFF90CAF9; accentBg = 0x2E1E88E5; accentBorder = 0xFF1E88E5;
            green = 0xFF69F0AE; amber = 0xFFFFD740; red = 0xFFFF5252; orange = 0xFFFF8A65;
            lampOffBg = 0xFF141B26; lampOffIcon = 0xFF263244; lampOffTxt = 0xFF546E7A;
            chipBg = 0xFF263244; inputBg = 0xFF12171F; gearBg = 0xFF263244;
            navBg = 0xFF141B26; navBorder = 0xFF243042; navActiveBg = 0x2E1E88E5;
            overlayBgTop = 0xF0161C27; overlayBgBottom = 0xF00D1118;
        }
    }

    public static String getMode(Context ctx) {
        return prefs(ctx).getString("theme_mode", MODE_DARK);
    }

    public static void setMode(Context ctx, String mode) {
        prefs(ctx).edit().putString("theme_mode", mode).apply();
    }

    public static boolean isLight(Context ctx) {
        String m = getMode(ctx);
        if (MODE_LIGHT.equals(m)) return true;
        if (MODE_DARK.equals(m)) return false;
        int night = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night != Configuration.UI_MODE_NIGHT_YES;
    }

    public static UiTheme get(Context ctx) {
        return new UiTheme(isLight(ctx));
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("canbox_prefs", Context.MODE_PRIVATE);
    }

    public int fluidColor(float t) {
        if (!light) return CarDraw.fluidColorCelsius(t);
        if (t < 0) return 0xFF0277BD;
        if (t < 60) return 0xFF0277BD;
        if (t <= 98) return 0xFF1565C0;
        if (t <= 108) return 0xFFE68A00;
        return 0xFFD81B3C;
    }

    public int climateTempColor(String temp) {
        int c = CarDraw.tempColor(temp);
        if (!light) return c;
        if ("LO".equals(temp)) return 0xFF0277BD;
        if ("HI".equals(temp)) return 0xFFD81B3C;
        try {
            float t = Float.parseFloat(temp);
            if (t < 21.5f) return 0xFF0277BD;
            if (t <= 23.5f) return 0xFF182230;
            if (t <= 26.5f) return 0xFFB26A00;
            return 0xFFD81B3C;
        } catch (Exception e) {
            return txt;
        }
    }
}

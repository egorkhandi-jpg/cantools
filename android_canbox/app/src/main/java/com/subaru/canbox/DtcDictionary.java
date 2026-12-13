package com.subaru.canbox;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class DtcDictionary {
    private final Map<String, String> map = new ConcurrentHashMap<>();

    public void load(InputStream in) {
        if (in == null) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                int p = line.indexOf('|');
                if (p > 0 && p < line.length() - 1) {
                    map.put(line.substring(0, p).trim(), line.substring(p + 1).trim());
                }
            }
        } catch (Exception ignored) {}
    }

    public int size() {
        return map.size();
    }

    public String lookup(String code) {
        if (code == null) return "";
        String v = map.get(code);
        return v != null ? v : "Описание отсутствует в базе";
    }

    public static String formatDtc(int hi, int lo) {
        char prefix = "PCBU".charAt((hi >> 6) & 0x03);
        return String.format(Locale.US, "%c%02X%02X", prefix, hi & 0x3F, lo);
    }

    public static String statusText(int status) {
        if ((status & 0x01) != 0) return "Текущая";
        if ((status & 0x08) != 0) return "Подтверждена";
        if ((status & 0x04) != 0) return "Ожидает";
        if ((status & 0x40) != 0) return "История";
        return String.format(Locale.US, "Статус %02X", status);
    }
}

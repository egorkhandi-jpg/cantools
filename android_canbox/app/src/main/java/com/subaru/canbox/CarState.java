package com.subaru.canbox;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class CarState {
    public volatile String status = "Остановлено";
    public volatile String firmware = "";
    public volatile int vbattMv = -1;
    public volatile int framesTotal = 0;
    public volatile int framesPerSec = 0;

    public volatile float speedKmh = 0;
    public volatile float gpsSpeedKmh = -1;   // скорость по GPS (км/ч), -1 — нет данных
    public volatile long gpsSpeedAtMs;        // время последнего GPS-фикса скорости
    public volatile int rpm = 0;
    public volatile String gear = "?";
    public volatile int acc = -1;
    public volatile int ignition = -1;
    public volatile int nearLights = -1;
    public volatile int parkLights = -1;
    public volatile int parkBrake = -1;

    public volatile int acOn = -1;
    public volatile int autoMode = -1;
    public volatile int acRear = -1;
    public volatile int recirc = -1;
    public volatile int dual = -1;
    public volatile int acMax = -1;
    public volatile int fanSpeed = -1;
    public volatile String tempL = "?";
    public volatile String tempR = "?";
    public volatile String climateMode = "?";
    public volatile int climateModeBits = 0;
    public volatile int tempLRaw = -1;
    public volatile int tempRRaw = -1;
    public volatile String twStatus = "TW: не инициализирована";
    public volatile String twMcu = "?";
    public volatile String twDiag = "";
    public volatile float fuelLh = 0;
    public volatile boolean fuelValid = false;

    public volatile float fuelPct = 0;
    public volatile float rawFuelPct = 0;
    private final FuelSmoother fuelSmoother = new FuelSmoother();
    public volatile int ambientC = 0;
    public volatile float ambientExactC = 0;
    public volatile boolean ambientValid = false;
    public volatile int beltDriver = -1;
    public volatile int coolantTemp = 0;
    public volatile int oilTempC = 0;
    public volatile boolean oilTempValid = false;
    public volatile int cvtTempC = 0;
    public volatile boolean cvtTempValid = false;
    public volatile int cruiseOn = -1;
    public volatile int cruiseActive = -1;
    public volatile int cruiseSetSpeed = -1;
    public volatile int doorsMask = 0;
    public volatile int illumPct = 0;
    public volatile int gasPedalPct = -1;
    public volatile int brakePedalPct = -1;
    public volatile float[] wheelSpeedKmh = new float[4];
    public volatile boolean wheelSpeedValid = false;
    public volatile int turnLeft = -1;
    public volatile int turnRight = -1;
    public volatile int hazard = -1;
    public volatile int brakeSwitch = -1;
    public volatile long odometerKm = 0;
    public volatile int wheelRaw = 0;
    public volatile float wheelDeg = 0;

    public volatile double tripDistKm = 0;
    public volatile double tripFuelL = 0;
    public volatile double totalOdometerKm = 0;
    public volatile double totalMotohours = 0;
    public volatile double driveTimeSec = 0;
    public volatile float lastAvgL100 = 0;
    public volatile float tankLiters = 55.0f;

    public final TpmsProtocol.State tpms = new TpmsProtocol.State();

    // SpeedCam: состояние предупреждения (пишет CanboxService.speedcamTick, читает UI)
    public volatile boolean scActive = false;
    public volatile int scLimit = 0;
    public volatile int scDistM = -1;
    public volatile int scType = -1;
    public volatile int scExceed = 0;
    /** Курс движения по GPS (0 = север, по часовой). &lt; 0 — неизвестен. */
    public volatile float headingDeg = -1f;

    private long lastFuelNanos = 0;
    private long lastSpeedNanos = 0;
    private long lastRpmNanos = 0;

    private static final int EVENT_LOG_CAP = 500;
    private final ArrayDeque<String> eventLog = new ArrayDeque<>();
    private final SimpleDateFormat logTimeFmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private int prevDoorsMask = -1;
    private String prevClimateSig = "";
    private int prevCruiseState = -1;
    private int prevBelt = -2;
    private int prevParkBrake = -2;
    private int prevNearLights = -2;
    private String last148Raw = "";
    /** До этого момента (System.currentTimeMillis) логируются изменения байт кадра 0x148. */
    public static volatile long log148UntilMs = 0;

    public synchronized void logEvent(String msg) {
        String ts = logTimeFmt.format(new Date());
        eventLog.addLast("[" + ts + "] " + msg);
        while (eventLog.size() > EVENT_LOG_CAP) eventLog.removeFirst();
    }

    public synchronized String getEventLog() {
        StringBuilder sb = new StringBuilder();
        for (String line : eventLog) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }
        return sb.toString();
    }

    public synchronized void clearEventLog() {
        eventLog.clear();
    }

    public final long[] lastSeen = new long[0x800];
    public final Map<Integer, String> rawFrames = new HashMap<>();
    private int frameWindow = 0;
    private long windowStart = System.currentTimeMillis();

    public static String hex(byte[] d, int len) {
        StringBuilder sb = new StringBuilder();
        int n = Math.min(len, d.length);
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(Locale.US, "%02X", d[i] & 0xFF));
        }
        return sb.toString();
    }

    private static String climateTemp(int v) {
        if (v == 0x00) return "LO";
        if (v == 0xB0) return "HI";
        if (v < 0x28 || v > 0x98) return String.format(Locale.US, "?(%02X)", v);
        int code = (v - 36) / 4;
        return String.format(Locale.US, "%.1f", 18.0 + (code - 1) * 0.5);
    }

    private static String climateModeName(int b0) {
        int m = b0 & 0x1F;
        switch (m) {
            case 0x04: return "В лицо";
            case 0x08: return "Лицо+ноги";
            case 0x0C: return "Ноги";
            case 0x10: return "Ноги+лобовое";
            case 0x14:
            case 0x1C:
            case 0x34:
            case 0x3C: return "Лобовое";
            default: return String.format(Locale.US, "?(%02X)", m);
        }
    }

    public synchronized void onFrame(int id, byte[] d, int len) {
        long now = System.currentTimeMillis();
        long nanos = System.nanoTime();
        framesTotal++;
        frameWindow++;
        if (now - windowStart >= 1000) {
            framesPerSec = (int) (frameWindow * 1000L / (now - windowStart));
            frameWindow = 0;
            windowStart = now;
        }
        if (id >= 0 && id < 0x800) lastSeen[id] = now;

        switch (id) {
            case 0x002: {
                if (len >= 2) {
                    int raw = (short) (((d[0] & 0xFF) << 8) | (d[1] & 0xFF));
                    wheelRaw = raw;
                    wheelDeg = raw / 5888.0f * 450.0f;
                    rawFrames.put(id, hex(d, len));
                }
                break;
            }
            case 0x0D1: {
                if (len >= 2) {
                    if (len >= 3) brakePedalPct = Math.round((d[2] & 0xFF) * 100.0f / 255.0f);
                    int raw = (((d[1] & 0x0F) << 8) | (d[0] & 0xFF));
                    speedKmh = raw * 0.05625f;
                    if (lastSpeedNanos > 0) {
                        double dtH = (nanos - lastSpeedNanos) / 3.6e12;
                        if (dtH > 0 && dtH < 0.0005) {
                            double dKm = speedKmh * dtH;
                            tripDistKm += dKm;
                            totalOdometerKm += dKm;
                        }
                    }
                    lastSpeedNanos = nanos;
                }
                break;
            }
            case 0x0D4: {
                if (len >= 8) {
                    for (int i = 0; i < 4; i++) {
                        int raw = ((d[i * 2 + 1] & 0x0F) << 8) | (d[i * 2] & 0xFF);
                        wheelSpeedKmh[i] = raw * 0.05625f;
                    }
                    wheelSpeedValid = true;
                    rawFrames.put(id, hex(d, len));
                }
                break;
            }
            case 0x140: {
                if (len >= 1) {
                    gasPedalPct = Math.round((d[0] & 0xFF) * 100.0f / 255.0f);
                    rawFrames.put(id, hex(d, len));
                }
                break;
            }
            case 0x141: {
                if (len >= 6) {
                    rpm = ((d[5] & 0x0F) << 8) | (d[4] & 0xFF);
                    if (lastRpmNanos > 0) {
                        double dtH = (nanos - lastRpmNanos) / 3.6e12;
                        if (dtH > 0 && dtH < 0.001 && rpm > 300) {
                            totalMotohours += dtH;
                            driveTimeSec += dtH * 3600.0;
                        }
                    }
                    lastRpmNanos = nanos;
                }
                break;
            }
            case 0x148: {
                if (len >= 7) {
                    int b6 = d[6] & 0xFF;
                    int actual = b6 & 0x0F;
                    int selected = (b6 >> 4) & 0x0F;
                    boolean manual = (((d[0] >> 4) & 0x0F) != 0)
                            || (len >= 8 && (d[7] & 0x30) != 0);
                    String newGear;
                    if (actual == 0x0F || selected == 0x0F) newGear = "P";
                    else if (actual == 0x0E || selected == 0x0E) newGear = "R";
                    else if (actual == 0 && selected == 0) newGear = "N";
                    else if (actual == 7 || selected == 7) newGear = "M+";
                    else if (actual == 8 || selected == 8) newGear = "M-";
                    else {
                        int g = (selected >= 1 && selected <= 6) ? selected : actual;
                        if (g >= 1 && g <= 6) newGear = (manual ? "M" : "D") + g;
                        else newGear = String.format(Locale.US, "?(%02X)", b6);
                    }
                    String raw = hex(d, len);
                    if (!newGear.equals(gear) && newGear.startsWith("?")) {
                        logEvent("0x148 неизвестный код селектора: " + raw);
                    }
                    if (log148UntilMs > now && !raw.equals(last148Raw)) {
                        logEvent("0x148: " + raw + " → " + newGear + (manual ? " (manual)" : ""));
                    }
                    last148Raw = raw;
                    gear = newGear;
                    rawFrames.put(id, raw);
                }
                break;
            }
            case 0x152: {
                if (len >= 8) {
                    acc = (d[0] & 0x20) != 0 ? 1 : 0;
                    ignition = (d[0] & 0x40) != 0 ? 1 : 0;
                    nearLights = (d[7] & 0x08) != 0 ? 1 : 0;
                    parkLights = (d[7] & 0x04) != 0 ? 1 : 0;
                    parkBrake = (d[6] & 0x08) != 0 ? 1 : 0;
                    rawFrames.put(id, hex(d, len));
                    if (prevNearLights != -2 && nearLights != prevNearLights) {
                        logEvent("Ближний свет: " + (nearLights == 1 ? "ВКЛ" : "выкл"));
                    }
                    if (prevParkBrake != -2 && parkBrake != prevParkBrake) {
                        logEvent("Ручник: " + (parkBrake == 1 ? "ВКЛЮЧЁН" : "выключен"));
                    }
                    prevNearLights = nearLights;
                    prevParkBrake = parkBrake;
                }
                break;
            }
            case 0x281: {
                if (len >= 4) {
                    acOn = (d[1] & 0x10) != 0 ? 1 : 0;
                    autoMode = (d[1] & 0x08) != 0 ? 1 : 0;
                    acRear = (d[1] & 0x20) != 0 ? 1 : 0;
                    recirc = (d[1] & 0x40) != 0 ? 1 : 0;
                    dual = (d[1] & 0x02) != 0 ? 1 : 0;
                    acMax = (d[1] & 0x04) != 0 ? 1 : 0;
                    fanSpeed = (d[0] & 0xE0) >> 5;
                    climateModeBits = d[0] & 0x1F;
                    climateMode = climateModeName(d[0] & 0xFF);
                    tempLRaw = d[2] & 0xFF;
                    tempRRaw = d[3] & 0xFF;
                    tempL = climateTemp(tempLRaw);
                    tempR = climateTemp(tempRRaw);
                    rawFrames.put(id, hex(d, len));
                    String sig = climateMode + "|" + tempL + "|" + tempR + "|" + fanSpeed + "|" + autoMode + "|" + acOn + "|" + recirc;
                    if (!sig.equals(prevClimateSig)) {
                        if (!prevClimateSig.isEmpty()) {
                            logEvent("Климат: " + climateMode + ", L=" + tempL + "° R=" + tempR
                                    + "°, вент " + fanSpeed + (autoMode == 1 ? ", AUTO" : "")
                                    + (acOn == 1 ? ", A/C" : ""));
                        }
                        prevClimateSig = sig;
                    }
                }
                break;
            }
            case 0x360: {
                if (len >= 4) {
                    coolantTemp = (d[3] & 0xFF) - 40;
                    oilTempC = (d[2] & 0xFF) - 40;
                    oilTempValid = true;
                    int rawFuel = (d[0] & 0xFF) | ((d[1] & 0xFF) << 8);
                    fuelLh = rawFuel * 0.0036f;
                    fuelValid = true;
                    if (lastFuelNanos > 0) {
                        double dtH = (nanos - lastFuelNanos) / 3.6e12;
                        if (dtH > 0 && dtH < 0.001) {
                            tripFuelL += fuelLh * dtH;
                        }
                    }
                    lastFuelNanos = nanos;
                }
                break;
            }
            case 0x282: {
                if (len >= 6) {
                    int raw = (((d[1] & 0x0F) << 8) | (d[0] & 0xFF));
                    rawFuelPct = Math.max(0f, Math.min(100f, (0x02FF - raw) * 100.0f / 0x02FF));
                    fuelPct = fuelSmoother.addSample(rawFuelPct, now, speedKmh > 3.0f);
                    int a = d[3] & 0xFF;
                    ambientExactC = a / 2.0f - 40.0f;
                    ambientC = (a - 80) >> 1;
                    ambientValid = a != 0xFE && a != 0xFF;
                    beltDriver = (d[5] & 0x01) == 0 ? 1 : 0;
                    rawFrames.put(id, hex(d, len));
                    if (prevBelt != -2 && beltDriver != prevBelt) {
                        logEvent("Ремень водителя: " + (beltDriver == 1 ? "пристёгнут" : "НЕ ПРИСТЁГНУТ"));
                    }
                    prevBelt = beltDriver;
                }
                break;
            }
            case 0x368: {
                if (len >= 4) {
                    cvtTempC = (d[3] & 0xFF) - 40;
                    cvtTempValid = true;
                    rawFrames.put(id, hex(d, len));
                }
                break;
            }
            case 0x144: {
                if (len >= 7) {
                    cruiseOn = (d[6] & 0x01) != 0 ? 1 : 0;
                    cruiseActive = (d[6] & 0x02) != 0 ? 1 : 0;
                    rawFrames.put(id, hex(d, len));
                    int cs = cruiseActive == 1 ? 2 : (cruiseOn == 1 ? 1 : 0);
                    if (prevCruiseState != -1 && cs != prevCruiseState) {
                        logEvent("Круиз-контроль: " + (cs == 2 ? "АКТИВЕН (скорость зафиксирована)"
                                : (cs == 1 ? "включён (ожидает SET)" : "выключен")));
                    }
                    prevCruiseState = cs;
                }
                break;
            }
            case 0x374: {
                if (len >= 4) {
                    doorsMask = d[3] & 0x1F;
                    rawFrames.put(id, hex(d, len));
                    if (prevDoorsMask != -1 && doorsMask != prevDoorsMask) {
                        logEvent("Двери [ПЛ ПР ЗЛ ЗП Баг]: " + doorStr());
                    }
                    prevDoorsMask = doorsMask;
                }
                break;
            }
            case 0x376: {
                if (len >= 1) {
                    illumPct = Math.round((d[0] & 0xFF) * 100.0f / 255.0f);
                }
                break;
            }
            case 0x6D1: {
                if (len >= 4) {
                    long raw = ((long) (d[3] & 0xFF) << 24) | ((long) (d[2] & 0xFF) << 16)
                            | ((long) (d[1] & 0xFF) << 8) | (d[0] & 0xFF);
                    odometerKm = raw / 10;
                    rawFrames.put(id, hex(d, len));
                }
                break;
            }
        }
    }

    public boolean isDoorOpen(int bit) {
        return (doorsMask & (1 << bit)) != 0;
    }

    public String doorStr() {
        return String.format(Locale.US, "%d %d %d %d %d",
                isDoorOpen(0) ? 1 : 0, isDoorOpen(1) ? 1 : 0, isDoorOpen(2) ? 1 : 0,
                isDoorOpen(3) ? 1 : 0, isDoorOpen(4) ? 1 : 0);
    }

    public synchronized void resetTrip() {
        tripDistKm = 0;
        tripFuelL = 0;
        driveTimeSec = 0;
    }

    public synchronized double tripAvgL100() {
        if (tripDistKm < 0.05) return 0;
        return tripFuelL / tripDistKm * 100.0;
    }

    public synchronized int rangeKm() {
        double avg = 0;
        if (tripDistKm >= 0.3) {
            avg = tripAvgL100();
            if (avg >= 3.0 && avg < 60.0) lastAvgL100 = (float) avg;
        } else if (lastAvgL100 >= 3.0f) {
            avg = lastAvgL100;
        }
        if (avg < 3.0 || tankLiters <= 0) return -1;
        double liters = tankLiters * fuelPct / 100.0;
        return (int) Math.round((liters / avg * 100.0) / 5.0) * 5;
    }

    public synchronized String tripText() {
        if (tripDistKm < 0.05) return "—";
        return String.format(Locale.US, "%.1f км / %.2f л → %.1f л/100км", tripDistKm, tripFuelL, tripAvgL100());
    }

    public synchronized String rangeText() {
        int r = rangeKm();
        return r < 0 ? "—" : ("~" + r + " км");
    }

    public synchronized String ambientText() {
        if (!ambientValid) return "?";
        return String.format(Locale.US, "%d°C (%.1f°)", ambientC, ambientExactC);
    }

    public synchronized String snapshot() {
        return String.format(Locale.US,
                "Скорость: %.1f км/ч   Обороты: %d   АКПП: %s\n" +
                        "Бортсеть (OBD 16): %s\n" +
                        "Наружная темп.: %s   ОЖ: %d°C\n" +
                        "Масло ДВС: %s   Масло CVT: %s\n" +
                        "Круиз-контроль: %s\n" +
                        "Зажигание: %s  ACC: %s  Ручник: %s  Ремень: %s\n" +
                        "Свет: ближний=%s  габариты=%s  (0x152: %s)\n" +
                        "Двери [ПЛ ПР ЗЛ ЗП Баг]: %d%d%d%d%d  (0x374: %s)\n" +
                        "Климат: L=%s R=%s | Вент=%d AUTO=%s A/C=%s Рецирк=%s\n" +
                        "Обдув: %s (0x281: %s)\n" +
                        "Расход сейчас: %s\n" +
                        "Топливо: %.0f%% (сырое %.0f%%, бак %.0f л)   Запас хода: %s\n" +
                        "Поездка: %s\n" +
                        "%s\n" +
                        "Газ: %s | Тормоз: %s\n" +
                        "Колёса [ПЛ ПР ЗЛ ЗП]: %.1f / %.1f / %.1f / %.1f км/ч\n" +
                        "Поворотники [Л П]: %d %d | Аварийка: %d | Стоп: %d (BIU)\n" +
                        "Руль: %+.1f° | Подсветка: %d%%\n" +
                        "Пробег всего: %.1f км | Моточасы: %.1f ч | Поездка: %.0f с\n" +
                        "TW-шина: %s | MCU: %s\n" +
                        "TW-диагностика: %s\n" +
                        "CAN: %d кадр/с (всего %d) | %s",
                speedKmh, rpm, gear,
                vbattMv >= 0 ? String.format(Locale.US, "%.2f В", vbattMv / 1000.0) : "?",
                ambientText(), coolantTemp,
                oilTempValid ? oilTempC + "°C" : "?",
                cvtTempValid ? cvtTempC + "°C" : "?",
                cruiseActive == 1 ? "АКТИВЕН (удерживает скорость)" : (cruiseOn == 1 ? "включён (ожидает SET)" : (cruiseOn == 0 ? "выключен" : "?")),
                yn(ignition), yn(acc), yn(parkBrake),
                beltDriver < 0 ? "?" : (beltDriver == 1 ? "пристёгнут" : "НЕ ПРИСТЁГНУТ"),
                yn(nearLights), yn(parkLights),
                rawFrames.containsKey(0x152) ? rawFrames.get(0x152) : "—",
                isDoorOpen(0) ? 1 : 0, isDoorOpen(1) ? 1 : 0, isDoorOpen(2) ? 1 : 0,
                isDoorOpen(3) ? 1 : 0, isDoorOpen(4) ? 1 : 0,
                rawFrames.containsKey(0x374) ? rawFrames.get(0x374) : "—",
                tempL, tempR, fanSpeed, yn(autoMode), yn(acOn), yn(recirc),
                climateMode, rawFrames.containsKey(0x281) ? rawFrames.get(0x281) : "—",
                fuelText(), fuelPct, rawFuelPct, tankLiters, rangeText(),
                tripText(), tpms.detailText(),
                gasPedalPct >= 0 ? gasPedalPct + "%" : "?",
                brakePedalPct >= 0 ? brakePedalPct + "%" : "?",
                wheelSpeedKmh[0], wheelSpeedKmh[1], wheelSpeedKmh[2], wheelSpeedKmh[3],
                turnLeft, turnRight, hazard, brakeSwitch,
                wheelDeg, illumPct,
                totalOdometerKm, totalMotohours, driveTimeSec,
                twStatus, twMcu, twDiag,
                framesPerSec, framesTotal, status);
    }

    public String fuelText() {
        if (!fuelValid) return "?";
        if (speedKmh > 3.0f) {
            return String.format(Locale.US, "%.2f л/ч (%.1f л/100км)", fuelLh, fuelLh / speedKmh * 100.0f);
        }
        return String.format(Locale.US, "%.2f л/ч", fuelLh);
    }

    private static String yn(int v) {
        return v < 0 ? "?" : (v == 1 ? "да" : "нет");
    }
}

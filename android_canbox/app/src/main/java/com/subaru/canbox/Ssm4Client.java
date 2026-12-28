package com.subaru.canbox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class Ssm4Client {
    public interface Transport {
        void sendCan(int id, byte[] data, int len);
    }

    public static final class DtcEntry {
        public String code;
        public int hi;
        public int lo;
        public int status;
        public String block;

        public DtcEntry(String block, int hi, int lo, int status) {
            this.block = block;
            this.hi = hi;
            this.lo = lo;
            this.status = status;
            this.code = DtcDictionary.formatDtc(hi, lo);
        }
    }

    private static final class Param {
        final String block;
        final int txId, rxId;
        final int[] dids;
        final String[] labels;
        final String unit;
        int didIdx = 0;
        int unsupportedMask = 0;
        boolean relockTried = false;
        volatile String value = "—";
        volatile String error = "";
        volatile long updatedAt = 0;

        Param(String block, int txId, int rxId, int[] dids, String[] labels, String unit) {
            this.block = block;
            this.txId = txId;
            this.rxId = rxId;
            this.dids = dids;
            this.labels = labels;
            this.unit = unit;
        }

        int did() {
            return dids[didIdx];
        }

        String label() {
            return labels[didIdx];
        }

        boolean isFixedPid() {
            return did() == 0x10D2;
        }

        void markUnsupported(String err) {
            unsupportedMask |= (1 << didIdx);
            if (unsupportedMask != (1 << dids.length) - 1) {
                for (int k = 1; k <= dids.length; k++) {
                    int nxt = (didIdx + k) % dids.length;
                    if ((unsupportedMask & (1 << nxt)) == 0) {
                        didIdx = nxt;
                        value = "—";
                        error = "";
                        return;
                    }
                }
            }
            error = err;
        }
    }

    private static final Param[] PARAMS = {
            new Param("ЭБУ", 0x7E0, 0x7E8, new int[]{0x1114}, new String[]{"Коррекция детонации"}, "°"),
            new Param("ЭБУ", 0x7E0, 0x7E8, new int[]{0x1135}, new String[]{"Ток АКБ"}, "А"),
            new Param("ЭБУ", 0x7E0, 0x7E8, new int[]{0x1136}, new String[]{"Температура АКБ"}, "°C"),
            new Param("ЭБУ", 0x7E0, 0x7E8, new int[]{0x10E7}, new String[]{"Температура масла"}, "°C"),
            new Param("ЭБУ", 0x7E0, 0x7E8, new int[]{0x0006}, new String[]{"Краткоср. коррекция B1"}, "%"),
            new Param("ЭБУ", 0x7E0, 0x7E8, new int[]{0x0007}, new String[]{"Долгоср. коррекция B1"}, "%"),
            new Param("CVT", 0x7E1, 0x7E9, new int[]{0x113A, 0x1141, 0x12B1},
                    new String[]{"Давление шкива (вторичное)", "Давление шкива (первичное)", "Давление магистрали"}, "МПа"),
            new Param("CVT", 0x7E1, 0x7E9, new int[]{0x10D2}, new String[]{"Температура ATF (CVT)"}, "°C"),
            new Param("CVT", 0x7E1, 0x7E9, new int[]{0x10C6}, new String[]{"Включённая передача"}, ""),
    };

    private static final int KIND_POLL = 0;
    private static final int KIND_DTC_UDS = 1;
    private static final int KIND_DTC_OBD3 = 2;
    private static final int KIND_DTC_OBD7 = 3;
    private static final int KIND_FREEZE_UDS = 4;
    private static final int KIND_FREEZE_OBD = 5;
    private static final int KIND_CLEAR_UDS = 6;
    private static final int KIND_CLEAR_OBD = 7;
    private static final int KIND_SESSION_EXT = 8;
    private static final int KIND_SEC_VERSION = 9;
    private static final int KIND_SEC_SEED = 10;
    private static final int KIND_SEC_KEY = 11;
    private static final int KIND_TCM_SESSION = 12;
    private static final int KIND_TCM_KEEPALIVE = 13;
    private static final int KIND_SEC_METHOD = 14;

    private static final long TCM_SESSION_TTL_MS = 15000;
    private static final long TCM_KEEPALIVE_MS = 1500;
    private static final long TCM_UNLOCK_RETRY_MS = 4000;
    private static final int TCM_UNLOCK_MAX_FAILS = 3;
    private static final long TCM_UNLOCK_GIVEUP_MS = 60000;
    private static final long LIGHT_TIMEOUT_MS = 350;
    private static final long LIGHT_BACKOFF_MS = 2500;

    public interface LogSink {
        void log(String msg);
    }

    private static final class Job {
        int kind;
        int txId, rxId, did;
        byte[] payload;
        int retries = 0;
        Param param;
        Job retryJob;
    }

    private final Transport transport;
    private final IsoTp iso = new IsoTp();
    private final IsoTpTx txIso;
    private final byte[] rxMsg = new byte[4096];
    private final List<Job> urgent = new ArrayList<>();
    private final List<DtcEntry> dtcs = new ArrayList<>();
    private final StringBuilder freezeSb = new StringBuilder();

    public static final int BIU_TX = 0x752;
    public static final int BIU_RX = 0x75A;
    private static final int[] LIGHT_DIDS = {0x10A5, 0x10A6, 0x1169, 0x1045};

    public volatile int[] biuLights = {-1, -1, -1, -1};
    public volatile int cruiseSetSpeed = -1;

    private Job active = null;
    private long deadlineMs = 0;
    private long nextPollAt = 0;
    private int pollIdx = 0;
    private int lightCursor = 0;
    private int schedTick = 0;
    private long tcmUnlockedAt = 0;
    private long lastTcmTxAt = 0;
    private long tcmUnlockCooldownUntil = 0;
    private boolean tcmSessionActive = false;
    private int tcmUnlockFails = 0;
    private int secDelayRetries = 0;
    private long lastNowMs = 0;
    private final long[] lightBackoffUntil = new long[LIGHT_DIDS.length];
    private final int[] lightFailCount = new int[LIGHT_DIDS.length];
    private byte[] tcmCryptKey = Ssm4Security.TCM_KEY_V1;
    private volatile boolean pollingEnabled = false;
    private volatile boolean lightsEnabled = false;
    private volatile boolean cruiseEnabled = false;
    private long nextCruisePollAt = 0;
    private volatile String status = "Опрос выключен";
    private volatile String freezeText = "";
    private volatile String clearResult = "";
    private volatile boolean dtcScanComplete = false;
    private boolean clearAfterSession = false;
    private volatile LogSink logSink;

    public Ssm4Client(Transport t) {
        this.transport = t;
        this.txIso = new IsoTpTx(t);
    }

    public void setLogSink(LogSink sink) {
        this.logSink = sink;
    }

    private void log(String msg) {
        LogSink s = logSink;
        if (s != null) s.log(msg);
    }

    private static String blockName(int txId) {
        if (txId == 0x7E0) return "ЭБУ";
        if (txId == 0x7E1) return "CVT";
        if (txId == BIU_TX) return "BIU";
        return "Блок " + Integer.toHexString(txId);
    }

    public synchronized void setLightsPolling(boolean en) {
        lightsEnabled = en;
    }

    public synchronized void setCruisePolling(boolean en) {
        cruiseEnabled = en;
        if (!en) {
            cruiseSetSpeed = -1;
            nextCruisePollAt = 0;
        }
    }

    public synchronized void setPolling(boolean en) {
        pollingEnabled = en;
        if (!en && active != null && (active.kind == KIND_POLL || (active.kind >= KIND_SEC_VERSION && active.kind <= KIND_SEC_METHOD)) && active.txId != BIU_TX) {
            active = null;
            iso.reset();
            txIso.reset();
        }
        if (!en) status = "Опрос выключен";
    }

    public boolean isPolling() {
        return pollingEnabled;
    }

    public synchronized void requestReadDtcs() {
        urgent.clear();
        dtcs.clear();
        dtcScanComplete = false;
        urgent.add(makeJob(KIND_DTC_UDS, 0x7E0, 0x7E8, 0, new byte[]{0x19, 0x02, (byte) 0xFF}));
        urgent.add(makeJob(KIND_DTC_UDS, 0x7E1, 0x7E9, 0, new byte[]{0x19, 0x02, (byte) 0xFF}));
        urgent.add(makeJob(KIND_DTC_UDS, BIU_TX, BIU_RX, 0, new byte[]{0x19, 0x02, (byte) 0xFF}));
        status = "Чтение ошибок ЭБУ, CVT и BIU...";
    }

    public synchronized void requestFreezeFrame(DtcEntry e) {
        freezeSb.setLength(0);
        freezeText = "Чтение стоп-кадра " + e.code + "...";
        int tx = "ЭБУ".equals(e.block) ? 0x7E0 : ("CVT".equals(e.block) ? 0x7E1 : BIU_TX);
        int rx = tx == 0x7E0 ? 0x7E8 : (tx == 0x7E1 ? 0x7E9 : BIU_RX);
        urgent.add(0, makeJob(KIND_FREEZE_UDS, tx, rx, 0,
                new byte[]{0x19, 0x04, (byte) e.hi, (byte) e.lo, (byte) 0x00}));
    }

    public synchronized void requestClearDtcs() {
        clearResult = "Сброс ошибок...";
        clearAfterSession = false;
        urgent.add(makeJob(KIND_CLEAR_UDS, 0x7E0, 0x7E8, 0, new byte[]{0x14, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}));
        urgent.add(makeJob(KIND_CLEAR_UDS, 0x7E1, 0x7E9, 0, new byte[]{0x14, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}));
        urgent.add(makeJob(KIND_CLEAR_UDS, BIU_TX, BIU_RX, 0, new byte[]{0x14, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}));
    }

    private static Job makeJob(int kind, int txId, int rxId, int did, byte[] payload) {
        Job j = new Job();
        j.kind = kind;
        j.txId = txId;
        j.rxId = rxId;
        j.did = did;
        j.payload = payload;
        return j;
    }

    public synchronized boolean isBusy() {
        return active != null || !urgent.isEmpty();
    }

    public synchronized String getStatus() {
        return status;
    }

    public synchronized String getFreezeText() {
        return freezeText;
    }

    public synchronized String getClearResult() {
        return clearResult;
    }

    public synchronized boolean isDtcScanComplete() {
        return dtcScanComplete;
    }

    public synchronized List<DtcEntry> getDtcs() {
        return new ArrayList<>(dtcs);
    }

    public synchronized List<String[]> getParamRows() {
        List<String[]> rows = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Param p : PARAMS) {
            boolean stale = p.updatedAt != 0 && (now - p.updatedAt) > 5000;
            String age = p.updatedAt == 0 || stale ? "" : String.format(Locale.US, " (%d с)", (now - p.updatedAt) / 1000);
            String val = p.value;
            if (!p.error.isEmpty() && (p.updatedAt == 0 || stale)) {
                val = p.error;
                age = "";
            }
            boolean plain = "—".equals(val) || val.equals(p.error) || p.unit.isEmpty();
            rows.add(new String[]{p.block, p.label(), val + (plain ? "" : " " + p.unit), age});
        }
        return rows;
    }

    private boolean needsTcmUnlock(Param p, long nowMs) {
        if (p.txId != 0x7E1 || p.isFixedPid()) return false;
        if (p.unsupportedMask == (1 << p.dids.length) - 1) return false;
        if (nowMs < tcmUnlockCooldownUntil) return false;
        if (!tcmSessionActive) return true;
        return nowMs - tcmUnlockedAt > TCM_SESSION_TTL_MS;
    }

    private int nextLightIndex(long nowMs) {
        for (int k = 0; k < LIGHT_DIDS.length; k++) {
            int idx = (lightCursor + k) % LIGHT_DIDS.length;
            if (nowMs >= lightBackoffUntil[idx]) {
                lightCursor = (idx + 1) % LIGHT_DIDS.length;
                return idx;
            }
        }
        return -1;
    }

    private static int lightIndexOfDid(int did) {
        for (int i = 0; i < LIGHT_DIDS.length; i++) {
            if (LIGHT_DIDS[i] == did) return i;
        }
        return -1;
    }

    private long responseTimeoutFor(Job j) {
        if (j.kind == KIND_TCM_KEEPALIVE) return 60;
        if (j.kind == KIND_POLL && j.txId == BIU_TX) return LIGHT_TIMEOUT_MS;
        return j.payload.length > 7 ? 1200 : 900;
    }

    public synchronized void onTxIdle() {
        if (active != null) {
            if (active.kind == KIND_TCM_KEEPALIVE) {
                finishKeepalive(lastNowMs);
            } else {
                deadlineMs = Math.max(deadlineMs, lastNowMs + responseTimeoutFor(active));
            }
        }
    }

    public synchronized void onTxError(String error) {
        if (active == null) return;
        Job failed = active;
        active = null;
        iso.reset();
        txIso.reset();
        onJobFailed(failed, "ошибка TX", lastNowMs);
        nextPollAt = lastNowMs + 200;
    }

    private void finishKeepalive(long nowMs) {
        Job next = active.retryJob;
        lastTcmTxAt = nowMs;
        active = null;
        if (next != null) {
            active = next;
            sendActive(nowMs);
        } else {
            nextPollAt = nowMs + 60;
        }
    }

    public synchronized void tick(long nowMs, boolean canTxAllowed) {
        lastNowMs = nowMs;
        if (active != null) {
            if (txIso.isActive()) {
                int st = txIso.tick(active.txId, nowMs);
                if (st == IsoTpTx.ERROR) {
                    Job failed = active;
                    active = null;
                    txIso.reset();
                    onJobFailed(failed, "ошибка Flow Control", nowMs);
                    nextPollAt = nowMs + 200;
                    return;
                }
            }
            if (nowMs > deadlineMs) {
                if (active.kind == KIND_TCM_KEEPALIVE) {
                    finishKeepalive(nowMs);
                    return;
                }
                boolean wasUrgent = active.kind != KIND_POLL && (active.kind < KIND_SEC_VERSION || active.kind > KIND_SEC_METHOD);
                if (active.retries < 1 && wasUrgent) {
                    active.retries++;
                    sendActive(nowMs);
                    return;
                }
                Job failed = active;
                active = null;
                iso.reset();
                txIso.reset();
                onJobFailed(failed, "таймаут ответа", nowMs);
                nextPollAt = nowMs + (failed.txId == BIU_TX ? 80 : 200);
            }
            return;
        }
        if (!canTxAllowed) return;
        if (!urgent.isEmpty()) {
            active = urgent.remove(0);
            sendActive(nowMs);
            return;
        }
        if (nowMs < nextPollAt) return;
        if (cruiseEnabled && nowMs >= nextCruisePollAt) {
            nextCruisePollAt = nowMs + 2000;
            active = makeJob(KIND_POLL, 0x7E0, 0x7E8, 0x10E3,
                    new byte[]{0x22, 0x10, (byte) 0xE3});
            sendActive(nowMs);
            return;
        }
        schedTick++;
        if (lightsEnabled && (!pollingEnabled || (schedTick & 1) == 1)) {
            int idx = nextLightIndex(nowMs);
            if (idx >= 0) {
                int did = LIGHT_DIDS[idx];
                active = makeJob(KIND_POLL, BIU_TX, BIU_RX, did,
                        new byte[]{0x22, (byte) (did >> 8), (byte) (did & 0xFF)});
                sendActive(nowMs);
                return;
            }
            if (!pollingEnabled) return;
        }
        if (pollingEnabled) {
            Param p = PARAMS[pollIdx];
            pollIdx = (pollIdx + 1) % PARAMS.length;
            int did = p.did();
            Job pollJob = makeJob(KIND_POLL, p.txId, p.rxId, did,
                    new byte[]{0x22, (byte) (did >> 8), (byte) (did & 0xFF)});
            pollJob.param = p;
            if (needsTcmUnlock(p, nowMs)) {
                Job sess = makeJob(KIND_TCM_SESSION, 0x7E1, 0x7E9, 0, new byte[]{0x10, 0x03});
                sess.param = p;
                sess.retryJob = pollJob;
                active = sess;
                log("TCM: разблокировка перед $" + String.format(Locale.US, "%04X", did));
            } else if (p.txId == 0x7E1 && !p.isFixedPid() && tcmSessionActive
                    && nowMs - lastTcmTxAt >= TCM_KEEPALIVE_MS) {
                Job ka = makeJob(KIND_TCM_KEEPALIVE, 0x7E1, 0x7E9, 0, new byte[]{0x3E, (byte) 0x80});
                ka.retryJob = pollJob;
                active = ka;
            } else {
                active = pollJob;
            }
            sendActive(nowMs);
        }
    }

    private void sendActive(long nowMs) {
        iso.reset();
        txIso.reset();
        deadlineMs = nowMs + responseTimeoutFor(active);
        if (active.txId == 0x7E1) lastTcmTxAt = nowMs;
        if (active.kind != KIND_POLL) {
            status = describeJob(active) + "...";
        }
        txIso.start(active.txId, active.payload, nowMs);
    }

    private static String describeJob(Job j) {
        switch (j.kind) {
            case KIND_DTC_UDS: return "Чтение ошибок " + blockName(j.txId);
            case KIND_DTC_OBD3: return "OBD-чтение ошибок ЭБУ";
            case KIND_FREEZE_UDS: return "Стоп-кадр " + IsoTp.hex(j.payload, j.payload.length);
            case KIND_CLEAR_UDS: return "Сброс ошибок " + blockName(j.txId);
            case KIND_SESSION_EXT: return "Расширенная сессия";
            case KIND_TCM_KEEPALIVE: return "TCM TesterPresent";
            case KIND_SEC_VERSION:
            case KIND_SEC_SEED:
            case KIND_SEC_KEY:
            case KIND_SEC_METHOD:
            case KIND_TCM_SESSION: return "Разблокировка TCM (SSM4)";
            default: return "Опрос SSM4";
        }
    }

    public synchronized void onCanFrame(int id, byte[] data, int len, long nowMs) {
        lastNowMs = nowMs;
        if (active == null || id != active.rxId) return;
        if (txIso.isActive()) {
            int st = txIso.onFrame(active.txId, data, len, nowMs);
            if (st == IsoTpTx.WAIT_FC || st == IsoTpTx.SENDING_CF) {
                deadlineMs = nowMs + 1200;
                return;
            }
            if (st == IsoTpTx.ERROR) {
                Job failed = active;
                active = null;
                txIso.reset();
                onJobFailed(failed, "отказ Flow Control", nowMs);
                nextPollAt = nowMs + 200;
                return;
            }
            if (st == IsoTpTx.DONE) {
                deadlineMs = nowMs + 1200;
            }
        }
        byte[] fcOut = new byte[8];
        int r = iso.feed(id, data, len, active.rxId, rxMsg);
        if (r == IsoTp.NEED_FLOW_CONTROL) {
            System.arraycopy(IsoTp.flowControl(), 0, fcOut, 0, 8);
            transport.sendCan(active.txId, fcOut, 8);
            deadlineMs = nowMs + 2000;
            return;
        }
        if (r == IsoTp.ERROR) {
            Job failed = active;
            active = null;
            iso.reset();
            txIso.reset();
            onJobFailed(failed, "ошибка ISO-TP", nowMs);
            nextPollAt = nowMs + 150;
            return;
        }
        if (r != IsoTp.COMPLETE) return;
        int n = iso.getLastRxLen();
        if (n < 1) return;

        if ((rxMsg[0] & 0xFF) == 0x7F && n >= 3) {
            int nrc = rxMsg[2] & 0xFF;
            if (nrc == 0x78) {
                deadlineMs = nowMs + 2000;
                return;
            }
            Job done = active;
            handleNegative(done, rxMsg[1] & 0xFF, nrc, nowMs);
            return;
        }

        Job done = active;
        active = null;
        nextPollAt = nowMs + (done.kind == KIND_POLL ? 180 : 100);

        if (done.kind == KIND_POLL) {
            if ((rxMsg[0] & 0xFF) == 0x62 && n >= 4) {
                int did = ((rxMsg[1] & 0xFF) << 8) | (rxMsg[2] & 0xFF);
                if (done.txId == BIU_TX) {
                    int li = lightIndexOfDid(did);
                    if (li >= 0) {
                        biuLights[li] = (rxMsg[3] & 0xFF) != 0 ? 1 : 0;
                        if (lightFailCount[li] >= 2) {
                            log("BIU: связь восстановлена ($" + String.format(Locale.US, "%04X", did) + ")");
                        }
                        lightFailCount[li] = 0;
                        lightBackoffUntil[li] = 0;
                    }
                } else {
                    if (done.txId == 0x7E0 && did == 0x10E3 && n >= 4) {
                        int v = rxMsg[3] & 0xFF;
                        cruiseSetSpeed = (v >= 1 && v <= 254) ? v : -1;
                    }
                    if (did == done.did && done.param != null) {
                        Param p = done.param;
                        p.value = formatParam(p.did(), rxMsg, n);
                        p.error = "";
                        p.relockTried = false;
                        p.unsupportedMask = 0;
                        p.updatedAt = nowMs;
                        if (p.txId == 0x7E1 && !p.isFixedPid()) {
                            tcmUnlockedAt = nowMs;
                            tcmSessionActive = true;
                            tcmUnlockFails = 0;
                        }
                    }
                    status = "SSM4 опрос активен";
                }
            }
            return;
        }

        switch (done.kind) {
            case KIND_TCM_SESSION:
                startTcmMethod(done, nowMs);
                break;
            case KIND_SEC_METHOD:
                if ((rxMsg[0] & 0xFF) == 0x62 && n >= 4 && (rxMsg[3] & 0xFF) != 0) {
                    log("TCM: SecurityMethod=$" + String.format(Locale.US, "%02X", rxMsg[3] & 0xFF) + " (AES)");
                    startTcmKeyVersion(done, nowMs);
                } else {
                    log("TCM: SecurityMethod=0 (legacy 4-байтный seed)");
                    startTcmSeed(done, nowMs);
                }
                break;
            case KIND_SEC_VERSION:
                if ((rxMsg[0] & 0xFF) == 0x62 && n >= 4) {
                    int ver = n >= 6 && rxMsg[3] == 0 && rxMsg[4] == 1 ? (rxMsg[5] & 0xFF) : (rxMsg[3] & 0xFF);
                    tcmCryptKey = ver == 0xC2 ? Ssm4Security.TCM_KEY_V194 : Ssm4Security.TCM_KEY_V1;
                }
                startTcmSeed(done, nowMs);
                break;
            case KIND_SEC_SEED:
                if ((rxMsg[0] & 0xFF) == 0x67 && n >= 6) {
                    int seedLen = n >= 18 ? 16 : 4;
                    byte[] seed = new byte[seedLen];
                    System.arraycopy(rxMsg, 2, seed, 0, seedLen);
                    boolean allZero = true;
                    for (byte b : seed) {
                        if (b != 0) {
                            allZero = false;
                            break;
                        }
                    }
                    if (allZero) {
                        tcmUnlockedAt = nowMs;
                        tcmSessionActive = true;
                        tcmUnlockCooldownUntil = 0;
                        tcmUnlockFails = 0;
                        secDelayRetries = 0;
                        log("TCM: сессия уже разблокирована (нулевой seed)");
                        resumeAfterUnlock(done, nowMs);
                    } else {
                        byte[] payload;
                        if (seedLen == 16) {
                            byte[] key = Ssm4Security.computeKey(tcmCryptKey, seed);
                            payload = new byte[18];
                            payload[0] = 0x27;
                            payload[1] = 0x04;
                            System.arraycopy(key, 0, payload, 2, 16);
                        } else {
                            byte[] key = Ssm4Security.computeLegacyKey(3, seed);
                            payload = new byte[6];
                            payload[0] = 0x27;
                            payload[1] = 0x04;
                            System.arraycopy(key, 0, payload, 2, 4);
                        }
                        Job k = makeJob(KIND_SEC_KEY, 0x7E1, 0x7E9, 0, payload);
                        k.param = done.param;
                        k.retryJob = done.retryJob;
                        active = k;
                        sendActive(nowMs);
                    }
                } else {
                    failTcmUnlock(done, "Неверный формат seed TCM (" + n + " б)", nowMs);
                }
                break;
            case KIND_SEC_KEY:
                if ((rxMsg[0] & 0xFF) == 0x67 && n >= 2 && (rxMsg[1] & 0xFF) == 0x04) {
                    tcmUnlockedAt = nowMs;
                    tcmSessionActive = true;
                    tcmUnlockCooldownUntil = 0;
                    tcmUnlockFails = 0;
                    secDelayRetries = 0;
                    log("TCM: разблокирован (Security $03)");
                    resumeAfterUnlock(done, nowMs);
                } else {
                    failTcmUnlock(done, "Неверный ответ ключа TCM", nowMs);
                }
                break;
            case KIND_DTC_UDS:
                if ((rxMsg[0] & 0xFF) == 0x59 && n >= 3 && (rxMsg[1] & 0xFF) == 0x02) {
                    String block = blockName(done.txId);
                    for (int i = 3; i + 2 < n; i += 3) {
                        dtcs.add(new DtcEntry(block, rxMsg[i] & 0xFF, rxMsg[i + 1] & 0xFF, rxMsg[i + 2] & 0xFF));
                    }
                    finishDtcJobIfLast(done);
                } else {
                    handleNegative(done, rxMsg[0] & 0xFF, 0x11, nowMs);
                }
                break;
            case KIND_DTC_OBD3:
            case KIND_DTC_OBD7: {
                int want = done.kind == KIND_DTC_OBD3 ? 0x43 : 0x47;
                if ((rxMsg[0] & 0xFF) == want && n >= 2) {
                    int cnt = rxMsg[1] & 0xFF;
                    for (int i = 0; i < cnt && 2 + i * 2 + 1 < n; i++) {
                        int hi = rxMsg[2 + i * 2] & 0xFF, lo = rxMsg[3 + i * 2] & 0xFF;
                        dtcs.add(new DtcEntry("ЭБУ", hi, lo, done.kind == KIND_DTC_OBD3 ? 0x09 : 0x04));
                    }
                    finishDtcJobIfLast(done);
                }
                break;
            }
            case KIND_FREEZE_UDS:
                if ((rxMsg[0] & 0xFF) == 0x59 && n >= 6) {
                    freezeText = "Стоп-кадр " + DtcDictionary.formatDtc(rxMsg[2] & 0xFF, rxMsg[3] & 0xFF)
                            + ": " + IsoTp.hex(rxMsg, n);
                } else {
                    freezeText = "Стоп-кадр недоступен (NRC)";
                }
                break;
            case KIND_CLEAR_UDS:
                if ((rxMsg[0] & 0xFF) == 0x54) {
                    clearResult = blockName(done.txId) + ": ошибки сброшены";
                    if (done.txId == BIU_TX) {
                        clearResult = "ЭБУ, CVT и BIU: ошибки сброшены";
                        dtcs.clear();
                        requestReadDtcsQuiet();
                    } else {
                        clearResult += " (продолжаю...)";
                    }
                }
                break;
            case KIND_CLEAR_OBD:
                if ((rxMsg[0] & 0xFF) == 0x44) {
                    clearResult = "ЭБУ: ошибки сброшены (OBD)";
                    dtcs.clear();
                    requestReadDtcsQuiet();
                }
                break;
            case KIND_SESSION_EXT:
                if ((rxMsg[0] & 0xFF) == 0x50) {
                    clearAfterSession = true;
                    urgent.add(0, makeJob(KIND_CLEAR_UDS, done.txId, done.rxId, 0,
                            new byte[]{0x14, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}));
                }
                break;
            default:
                break;
        }
    }

    private void startTcmMethod(Job from, long nowMs) {
        Job m = makeJob(KIND_SEC_METHOD, 0x7E1, 0x7E9, 0x0250,
                new byte[]{0x22, 0x02, 0x50});
        m.param = from.param;
        m.retryJob = from.retryJob;
        active = m;
        sendActive(nowMs);
    }

    private void startTcmKeyVersion(Job from, long nowMs) {
        Job v = makeJob(KIND_SEC_VERSION, 0x7E1, 0x7E9, 0x0251,
                new byte[]{0x22, 0x02, 0x51, 0x00, 0x01});
        v.param = from.param;
        v.retryJob = from.retryJob;
        active = v;
        sendActive(nowMs);
    }

    private void startTcmSeed(Job from, long nowMs) {
        Job seed = makeJob(KIND_SEC_SEED, 0x7E1, 0x7E9, 0, new byte[]{0x27, 0x03});
        seed.param = from.param;
        seed.retryJob = from.retryJob;
        active = seed;
        sendActive(nowMs);
    }

    private void resumeAfterUnlock(Job done, long nowMs) {
        status = "TCM разблокирован (SSM4)";
        if (done.retryJob != null && pollingEnabled) {
            active = done.retryJob;
            sendActive(nowMs);
        } else {
            active = null;
            nextPollAt = nowMs + 100;
        }
    }

    private void failTcmUnlock(Job done, String why, long nowMs) {
        active = null;
        iso.reset();
        txIso.reset();
        tcmUnlockedAt = 0;
        tcmSessionActive = false;
        secDelayRetries = 0;
        tcmUnlockFails++;
        if (tcmUnlockFails >= TCM_UNLOCK_MAX_FAILS) {
            // кап попыток: иначе tick() вечно гоняет Method→Version→Seed→Key
            // и статус крутится «Разблокировка TCM…» без терминального состояния
            tcmUnlockFails = 0;
            tcmUnlockCooldownUntil = nowMs + TCM_UNLOCK_GIVEUP_MS;
            for (Param p : PARAMS) {
                if (p.txId == 0x7E1 && !p.isFixedPid() && p.updatedAt == 0) {
                    p.unsupportedMask = (1 << p.dids.length) - 1;
                    p.value = "—";
                    p.error = "TCM: доступ не получен";
                }
            }
            status = "TCM: разблокировка не удалась — пауза 60 с";
            log("TCM: " + TCM_UNLOCK_MAX_FAILS + " неудачные разблокировки — опрос CVT приостановлен на 60 с");
            nextPollAt = nowMs + 200;
            return;
        }
        tcmUnlockCooldownUntil = nowMs + TCM_UNLOCK_RETRY_MS;
        for (Param p : PARAMS) {
            if (p.txId == 0x7E1 && !p.isFixedPid() && p.updatedAt == 0) p.error = why;
        }
        status = why;
        log("TCM: ошибка разблокировки — " + why);
        nextPollAt = nowMs + 200;
    }

    private void noteBiuLightFailure(Job j, long nowMs, String why) {
        if (j.txId != BIU_TX) return;
        int li = lightIndexOfDid(j.did);
        if (li < 0) return;
        lightFailCount[li]++;
        if (lightFailCount[li] >= 2) {
            if (lightFailCount[li] == 2) {
                log("BIU: $" + String.format(Locale.US, "%04X", j.did) + " " + why + " — пауза опроса 2,5 с");
            }
            lightBackoffUntil[li] = nowMs + LIGHT_BACKOFF_MS;
        }
    }

    private void requestReadDtcsQuiet() {
        urgent.add(makeJob(KIND_DTC_UDS, 0x7E0, 0x7E8, 0, new byte[]{0x19, 0x02, (byte) 0xFF}));
        urgent.add(makeJob(KIND_DTC_UDS, 0x7E1, 0x7E9, 0, new byte[]{0x19, 0x02, (byte) 0xFF}));
        urgent.add(makeJob(KIND_DTC_UDS, BIU_TX, BIU_RX, 0, new byte[]{0x19, 0x02, (byte) 0xFF}));
    }

    private void finishDtcJobIfLast(Job done) {
        if (done.txId == BIU_TX || urgent.stream().noneMatch(j -> j.kind == KIND_DTC_UDS || j.kind == KIND_DTC_OBD3 || j.kind == KIND_DTC_OBD7)) {
            dtcScanComplete = true;
            status = "Сканирование завершено: " + dtcs.size() + " ошибок";
        } else {
            status = "Чтение ошибок CVT...";
        }
    }

    private void handleNegative(Job j, int sid, int nrc, long nowMs) {
        active = null;
        iso.reset();
        txIso.reset();
        nextPollAt = nowMs + 250;
        if (j.kind == KIND_TCM_SESSION) {
            startTcmMethod(j, nowMs);
            return;
        }
        if (j.kind == KIND_SEC_METHOD) {
            startTcmSeed(j, nowMs);
            return;
        }
        if (j.kind == KIND_SEC_VERSION) {
            tcmCryptKey = Ssm4Security.TCM_KEY_V1;
            startTcmSeed(j, nowMs);
            return;
        }
        if (j.kind == KIND_SEC_SEED && nrc == 0x37 && secDelayRetries < 2) {
            secDelayRetries++;
            log("TCM: NRC 37 (задержка seed) — повтор " + secDelayRetries);
            active = j;
            sendActive(nowMs);
            return;
        }
        if (j.kind == KIND_SEC_SEED || j.kind == KIND_SEC_KEY) {
            failTcmUnlock(j, String.format(Locale.US, "TCM доступ NRC %02X", nrc), nowMs);
            return;
        }
        if (j.kind == KIND_POLL) {
            if (j.txId == BIU_TX) {
                noteBiuLightFailure(j, nowMs, String.format(Locale.US, "NRC %02X", nrc));
                return;
            }
            if (j.param != null) {
                Param p = j.param;
                String err = nrc == 0x22 ? "недоступно (условия)"
                        : String.format(Locale.US, "NRC %02X", nrc);
                if (p.txId == 0x7E1 && !p.isFixedPid()
                        && (nrc == 0x12 || nrc == 0x31 || nrc == 0x33 || nrc == 0x7F || nrc == 0x11)) {
                    if (tcmSessionActive && !p.relockTried) {
                        p.relockTried = true;
                        tcmSessionActive = false;
                        tcmUnlockedAt = 0;
                        p.error = err + " (сессия)";
                        log("TCM: $" + String.format(Locale.US, "%04X", j.did) + " " + err + " — повторная разблокировка");
                        nextPollAt = nowMs + 120;
                        return;
                    }
                    if (tcmSessionActive) {
                        p.markUnsupported(err);
                        log("TCM: $" + String.format(Locale.US, "%04X", j.did) + " не поддерживается (" + err + ")");
                        return;
                    }
                    if (nowMs >= tcmUnlockCooldownUntil) {
                        tcmUnlockedAt = 0;
                        p.error = err + " (сессия)";
                        nextPollAt = nowMs + 120;
                        return;
                    }
                    p.error = err;
                    return;
                }
                p.error = err;
            }
            return;
        }

        if (j.kind == KIND_DTC_UDS && j.txId == 0x7E0) {
            urgent.add(0, makeJob(KIND_DTC_OBD3, 0x7E0, 0x7E8, 0, new byte[]{0x03, 0x00, 0x00, 0x00, 0x00}));
            urgent.add(1, makeJob(KIND_DTC_OBD7, 0x7E0, 0x7E8, 0, new byte[]{0x07, 0x00, 0x00, 0x00, 0x00}));
            return;
        }
        if (j.kind == KIND_DTC_UDS) {
            finishDtcJobIfLast(j);
            return;
        }
        if (j.kind == KIND_FREEZE_UDS) {
            freezeText = String.format(Locale.US, "Стоп-кадр недоступен (NRC %02X)", nrc);
            return;
        }
        if (j.kind == KIND_CLEAR_UDS) {
            if ((nrc == 0x7E || nrc == 0x7F) && !clearAfterSession) {
                clearAfterSession = true;
                urgent.add(0, makeJob(KIND_SESSION_EXT, j.txId, j.rxId, 0, new byte[]{0x10, 0x03}));
                return;
            }
            if (j.txId == 0x7E0) {
                urgent.add(0, makeJob(KIND_CLEAR_OBD, 0x7E0, 0x7E8, 0, new byte[]{0x04, 0x00, 0x00, 0x00, 0x00}));
            } else {
                clearResult = String.format(Locale.US, "CVT: отказ сброса (NRC %02X)", nrc);
            }
            return;
        }
        if (j.kind == KIND_CLEAR_OBD) {
            clearResult = String.format(Locale.US, "Ошибка сброса (NRC %02X)", nrc);
        }
    }

    private void onJobFailed(Job j, String why, long nowMs) {
        if (j.kind == KIND_TCM_SESSION) {
            startTcmMethod(j, nowMs);
            return;
        }
        if (j.kind == KIND_SEC_METHOD) {
            startTcmSeed(j, nowMs);
            return;
        }
        if (j.kind == KIND_SEC_VERSION) {
            tcmCryptKey = Ssm4Security.TCM_KEY_V1;
            startTcmSeed(j, nowMs);
            return;
        }
        if (j.kind == KIND_SEC_SEED || j.kind == KIND_SEC_KEY) {
            failTcmUnlock(j, "TCM: " + why, nowMs);
            return;
        }
        if (j.kind == KIND_POLL) {
            if (j.txId == BIU_TX) {
                noteBiuLightFailure(j, nowMs, why);
                return;
            }
            if (j.txId == 0x7E0 && j.did == 0x10E3) {
                nextCruisePollAt = nowMs + 4000;
                return;
            }
            if (j.param != null) {
                j.param.error = why;
                if (j.txId == 0x7E1 && !j.param.isFixedPid()) {
                    tcmSessionActive = false;
                    tcmUnlockedAt = 0;
                }
            }
            return;
        }
        if (j.kind == KIND_DTC_UDS && j.txId == 0x7E0) {
            urgent.add(0, makeJob(KIND_DTC_OBD3, 0x7E0, 0x7E8, 0, new byte[]{0x03, 0x00, 0x00, 0x00, 0x00}));
            return;
        }
        if (j.kind == KIND_DTC_UDS || j.kind == KIND_DTC_OBD3 || j.kind == KIND_DTC_OBD7) {
            finishDtcJobIfLast(j);
            status = "Ошибка связи (" + why + ")";
        } else if (j.kind == KIND_FREEZE_UDS) {
            freezeText = "Нет ответа на запрос стоп-кадра";
        } else if (j.kind == KIND_CLEAR_UDS || j.kind == KIND_CLEAR_OBD) {
            clearResult = "Нет ответа на сброс (" + why + ")";
        }
    }

    private static String formatParam(int did, byte[] b, int n) {
        int raw = n >= 4 ? (b[3] & 0xFF) : 0;
        int raw16 = n >= 5 ? (((b[3] & 0xFF) << 8) | (b[4] & 0xFF)) : raw;
        switch (did) {
            case 0x1114: return String.format(Locale.US, "%+.1f", raw * 0.25 - 32.0);
            case 0x1135: return String.format(Locale.US, "%+d", raw - 128);
            case 0x1136: return String.format(Locale.US, "%d", raw - 40);
            case 0x10E7: return String.format(Locale.US, "%d", raw - 40);
            case 0x0006:
            case 0x0007: return String.format(Locale.US, "%+.1f", raw * 0.78125 - 100.0);
            case 0x113A:
            case 0x1141: return String.format(Locale.US, "%.2f", raw16 * 5.0 / 128.0);
            case 0x12B1: return String.format(Locale.US, "%.2f", raw16 * 10.0 / 256.0);
            case 0x10D2: return String.format(Locale.US, "%d", raw - 50);
            case 0x10C6: return raw == 0 || raw == 0xFF ? "—" : String.format(Locale.US, "%d", raw);
            default: return String.format(Locale.US, "%d", raw);
        }
    }
}

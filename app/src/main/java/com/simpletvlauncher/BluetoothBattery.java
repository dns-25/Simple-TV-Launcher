package com.simpletvlauncher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.os.ParcelUuid;
import android.util.SparseArray;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Заряд Bluetooth-устройств из источников, которые не требуют скрытых методов системы:
 *  - событие, которое система присылает сама (наушники сообщают заряд при подключении и при изменении);
 *  - события гарнитуры (Apple IPHONEACCEV и Plantronics XEVENT) — так заряд отдают многие наушники;
 *  - стандартная служба батареи BLE (0x180F): так его отдают пульты и геймпады. Читается коротким подключением,
 *    только пока открыто меню Bluetooth.
 * Приёмник спит, пока система не пришлёт сообщение, а без значка Bluetooth в капсуле он вообще не включается.
 */
final class BluetoothBattery {
    private static final String ACTION = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final int APPLE = 0x004C, PLANTRONICS = 0x0055;
    private static final UUID BATTERY_SERVICE = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID BATTERY_LEVEL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    private static final long RETRY_MS = 60000, TIMEOUT_MS = 12000;

    private static final Map<String, Integer> LEVEL = new ConcurrentHashMap<>();
    private static final Map<String, Long> TRIED = new ConcurrentHashMap<>();
    private static BroadcastReceiver receiver;
    private static volatile boolean probing;

    private static final ParcelUuid FAST_PAIR = ParcelUuid.fromString("0000fe2c-0000-1000-8000-00805f9b34fb");
    private static final Map<String, String> ADV = new ConcurrentHashMap<>();
    private static long advLast;
    private static volatile boolean advBusy;

    private BluetoothBattery() {}

    /** Что устройство передавало в радиообъявлениях (для разбора неизвестных наушников). */
    static String advInfo(String address) {
        String s = ADV.get(address);
        return why + " n" + seen + " m" + matched + " " + (s == null ? "-" : s);
    }

    private static volatile String why = "нет";       // что случилось с последним прослушиванием
    private static volatile int seen, matched;

    /**
     * Наушники без роли гарнитуры на ТВ заряд системе не отдают, зато многие сообщают его в радиообъявлениях BLE:
     * Google Fast Pair (служба 0xFE2C, раздел «батарея») и, у некоторых, стандартная служба батареи 0x180F.
     * Слушаем эфир несколько секунд, не чаще раза в минуту, и только объявления сопряжённых устройств из списка.
     */
    static void scanAdv(Context c, BluetoothAdapter bt, Handler main, Map<String, String> wanted, Runnable done) {
        if (advBusy) { why = "идёт"; return; }
        if (bt == null || wanted.isEmpty()) { why = "пусто"; return; }
        String perm = Build.VERSION.SDK_INT >= 31 ? "android.permission.BLUETOOTH_SCAN" : "android.permission.ACCESS_FINE_LOCATION";
        if (c.checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) { why = "права"; return; }
        long now = android.os.SystemClock.elapsedRealtime();
        if (advLast != 0 && now - advLast < RETRY_MS) return;
        advLast = now;
        final BluetoothLeScanner scanner;
        try { scanner = bt.getBluetoothLeScanner(); } catch (RuntimeException e) { why = "ошибка"; return; }
        if (scanner == null) { why = "нет сканера"; return; }
        advBusy = true;
        seen = 0; matched = 0; why = "слушаю";
        final ScanCallback cb = new ScanCallback() {
            @Override public void onScanFailed(int errorCode) { why = "сбой" + errorCode; advBusy = false; main.post(done); }
            @Override public void onBatchScanResults(java.util.List<ScanResult> list) { for (ScanResult r : list) onScanResult(0, r); }
            @Override public void onScanResult(int type, ScanResult r) {
                try {
                    seen++;
                    String address = r.getDevice().getAddress();
                    ScanRecord rec = r.getScanRecord();
                    if (rec == null) return;
                    if (!wanted.containsKey(address)) {         // адрес в объявлении может быть временным: тогда ищем по имени
                        String n = rec.getDeviceName();
                        address = null;
                        if (n != null) for (Map.Entry<String, String> w : wanted.entrySet())
                            if (w.getValue() != null && !w.getValue().isEmpty() && n.toLowerCase(java.util.Locale.ROOT).contains(w.getValue())) address = w.getKey();
                        if (address == null) return;
                    }
                    matched++;
                    StringBuilder info = new StringBuilder("adv");
                    byte[] fp = rec.getServiceData(FAST_PAIR);
                    if (fp != null) {
                        info.append(" fp:").append(hex(fp, 14));
                        put(address, fastPairBattery(fp));
                    }
                    byte[] bas = rec.getServiceData(ParcelUuid.fromString("0000180f-0000-1000-8000-00805f9b34fb"));
                    if (bas != null && bas.length > 0) { info.append(" bas:").append(hex(bas, 2)); put(address, bas[0] & 0xFF); }
                    SparseArray<byte[]> mfr = rec.getManufacturerSpecificData();
                    for (int i = 0; mfr != null && i < mfr.size() && i < 2; i++) info.append(" m").append(Integer.toHexString(mfr.keyAt(i))).append(':').append(hex(mfr.valueAt(i), 10));
                    ADV.put(address, info.toString());
                    if (get(address) >= 0) main.post(done);
                } catch (RuntimeException ignored) {}
            }
        };
        final Runnable stop = new Runnable() {
            @Override public void run() {
                if (!advBusy) return;
                advBusy = false;
                if ("слушаю".equals(why)) why = "готово";
                try { scanner.stopScan(cb); } catch (RuntimeException ignored) {}
                main.post(done);
            }
        };
        try {
            scanner.startScan(null, scanSettings(), cb);
            main.postDelayed(stop, 9000);
        } catch (RuntimeException e) { advBusy = false; why = "не запущено"; }
    }

    /**
     * Fast Pair, объявление после сопряжения: байт версии, затем поля «длина/тип»: фильтр ключей (тип 0 или 2), соль (1) и
     * заряд (3 или 4): левый наушник, правый, футляр. Бит 7 — идёт зарядка, младшие 7 бит — процент (0x7F — неизвестно).
     */
    static int fastPairBattery(byte[] d) {
        if (d == null || d.length <= 3) return -1;      // три байта — это просто код модели
        int i = 1;
        while (i < d.length) {
            int header = d[i] & 0xFF, len = header >> 4, type = header & 0xF;
            i++;
            if (type == 3 || type == 4) {
                int best = -1;
                for (int k = 0; k < len && i + k < d.length; k++) {
                    int v = d[i + k] & 0x7F;
                    if (v > 100) continue;
                    if (k < 2) best = best < 0 ? v : Math.min(best, v);       // наушники: показываем меньший из двух
                    else if (best < 0) best = v;                              // иначе — футляр
                }
                return best;
            }
            i += len;
        }
        return -1;
    }

    private static ScanSettings scanSettings() {
        ScanSettings.Builder s = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY);
        if (Build.VERSION.SDK_INT >= 26) s.setLegacy(false);        // и обычные, и расширенные объявления
        return s.build();
    }

    // ------------------------------------------------------------ поток сообщений Google Fast Pair (RFCOMM)
    // Наушники с Fast Pair сами присылают по этой службе код модели, адрес и заряд: сообщение «группа, код, длина (2 байта), данные».
    // Группа 3 («сведения об устройстве»), код 3 — заряд левого, правого и футляра (бит 7 — идёт зарядка, 0x7F — неизвестно).
    private static final UUID MESSAGE_STREAM = UUID.fromString("df21fe2c-2515-4fdb-8886-f12c4d67927c");
    private static final Map<String, Long> STREAM_TRIED = new ConcurrentHashMap<>();
    private static final Map<String, String> STREAM_INFO = new ConcurrentHashMap<>();
    private static final long STREAM_MS = 8000;
    private static volatile boolean streamBusy;
    private static final Map<String, int[]> PARTS = new ConcurrentHashMap<>();      // левый, правый, футляр; -1 — неизвестно

    /** Заряд по частям (левый, правый, футляр), если устройство его так сообщило; иначе null. */
    static int[] parts(String address) { return PARTS.get(address); }

    /** Устройство подключилось или отключилось: прежние значения устарели, спрашиваем заново. */
    static void forget(String address) {
        LEVEL.remove(address);
        PARTS.remove(address);
        TRIED.remove(address);
        STREAM_TRIED.remove(address);
    }

    /** Что наушники прислали по потоку сообщений в последний раз (для разбора неизвестных наушников). */
    static String streamInfo(String address) {
        String s = STREAM_INFO.get(address);
        return s == null ? "-" : s;
    }

    /**
     * Короткое подключение к потоку сообщений наушников: слушаем до 8 с, не чаще раза в минуту, по одному устройству за раз.
     * Ничего не отправляем. Если пришло сообщение о заряде, запоминаем его; когда подключение закрыто, вызываем {@code done}.
     */
    static void stream(final Context c, final BluetoothDevice d, final Handler main, final Runnable done) {
        if (streamBusy || d.getBondState() != BluetoothDevice.BOND_BONDED) return;
        if (Build.VERSION.SDK_INT >= 31 && c.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        final String address = d.getAddress();
        long now = android.os.SystemClock.elapsedRealtime();
        Long last = STREAM_TRIED.get(address);
        if (last != null && now - last < RETRY_MS) return;         // раньше, чем спрашивать систему о службах устройства
        boolean has = false;
        ParcelUuid[] ids = d.getUuids();
        if (ids != null) for (ParcelUuid p : ids) if (MESSAGE_STREAM.equals(p.getUuid())) has = true;
        STREAM_TRIED.put(address, now);         // и у устройств без такой службы: повторно спрашивать систему о ней раньше чем через минуту незачем
        if (!has) return;
        streamBusy = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final android.bluetooth.BluetoothSocket[] sock = new android.bluetooth.BluetoothSocket[1];
                final Runnable kill = new Runnable() {
                    @Override public void run() { try { if (sock[0] != null) sock[0].close(); } catch (Exception ignored) {} }
                };
                StringBuilder log = new StringBuilder();
                try {
                    sock[0] = d.createInsecureRfcommSocketToServiceRecord(MESSAGE_STREAM);
                    main.postDelayed(kill, 15000);              // подключение не отвечает — закрываем
                    sock[0].connect();
                    java.io.InputStream in = sock[0].getInputStream();
                    byte[] acc = new byte[512];
                    int len = 0;
                    long end = android.os.SystemClock.elapsedRealtime() + STREAM_MS;
                    while (android.os.SystemClock.elapsedRealtime() < end && len < acc.length) {
                        if (in.available() > 0) {
                            int n = in.read(acc, len, acc.length - len);
                            if (n < 0) break;
                            len += n;
                            if (parseStream(acc, len, address, log)) break;
                        } else Thread.sleep(100);
                    }
                    if (log.length() == 0) log.append("тихо");
                } catch (Exception e) {
                    String m = e.getMessage();
                    log.append("ошибка ").append(m == null ? e.getClass().getSimpleName() : m.substring(0, Math.min(18, m.length())));
                } finally {
                    main.removeCallbacks(kill);
                    kill.run();
                    streamBusy = false;
                    STREAM_INFO.put(address, log.toString());
                    main.post(done);
                }
            }
        }, "fp-stream").start();
    }

    /** Разбирает накопленные сообщения; true, если среди них найден заряд. */
    private static boolean parseStream(byte[] b, int n, String address, StringBuilder log) {
        log.setLength(0);
        boolean found = false;
        int i = 0;
        while (i + 4 <= n) {
            int group = b[i] & 0xFF, code = b[i + 1] & 0xFF, len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
            if (i + 4 + len > n) break;
            log.append('g').append(group).append('c').append(code);
            if (group == 3 && code == 3 && len >= 3) {          // заряд: левый, правый, футляр
                int l = b[i + 4] & 0x7F, r = b[i + 5] & 0x7F, cs = b[i + 6] & 0x7F;
                log.append('=').append(l).append(',').append(r).append(',').append(cs);
                int level = l <= 100 && r <= 100 ? Math.min(l, r) : l <= 100 ? l : r <= 100 ? r : cs <= 100 ? cs : -1;
                PARTS.put(address, new int[]{l <= 100 ? l : -1, r <= 100 ? r : -1, cs <= 100 ? cs : -1});
                if (level >= 0) put(address, level); else LEVEL.remove(address);
                found = true;
            }
            log.append(' ');
            i += 4 + len;
        }
        return found;
    }

    private static String hex(byte[] b, int max) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length && i < max; i++) s.append(String.format("%02x", b[i] & 0xFF));
        return s.toString();
    }

    /** Последний известный заряд в процентах или -1. */
    static int get(String address) {
        Integer v = LEVEL.get(address);
        return v == null ? -1 : v;
    }

    /** Включает приёмник, если он нужен, и выключает вместе со значком Bluetooth. */
    static synchronized void sync(Context c, boolean wanted) {
        Context app = c.getApplicationContext();
        if (wanted && receiver == null) {
            receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) {
                    BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if (d == null) return;
                    String action = i.getAction();
                    if (ACTION.equals(action)) {
                        put(d.getAddress(), i.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1));
                    } else if (BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT.equals(action)) {
                        vendorEvent(d, i);
                    } else forget(d.getAddress());          // подключилось или отключилось: прежний заряд уже не показываем
                }
            };
            IntentFilter f = new IntentFilter(ACTION);
            f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
            f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
            IntentFilter v = new IntentFilter(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT);
            v.addCategory(BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY + "." + APPLE);
            v.addCategory(BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY + "." + PLANTRONICS);
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    app.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED);
                    app.registerReceiver(receiver, v, Context.RECEIVER_EXPORTED);
                } else {
                    app.registerReceiver(receiver, f);
                    app.registerReceiver(receiver, v);
                }
            } catch (RuntimeException e) { receiver = null; }
        } else if (!wanted && receiver != null) {
            try { app.unregisterReceiver(receiver); } catch (RuntimeException ignored) {}
            receiver = null;
            LEVEL.clear();
        }
    }

    private static void put(String address, int level) {
        if (level >= 0 && level <= 100) LEVEL.put(address, level);
    }

    /** +IPHONEACCEV: число пар, затем пары «ключ, значение»; ключ 1 — заряд 0…9. +XEVENT BATTERY: заряд и максимум. */
    private static void vendorEvent(BluetoothDevice d, Intent i) {
        try {
            String cmd = i.getStringExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD);
            Object[] args = (Object[]) i.getSerializableExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS);
            if (cmd == null || args == null) return;
            if (cmd.startsWith("+IPHONEACCEV")) {
                for (int k = 1; k + 1 < args.length; k += 2)
                    if (((Number) args[k]).intValue() == 1) put(d.getAddress(), (((Number) args[k + 1]).intValue() + 1) * 10);
            } else if (cmd.startsWith("+XEVENT") && args.length >= 3 && "BATTERY".equalsIgnoreCase(String.valueOf(args[0]))) {
                int max = ((Number) args[2]).intValue();
                if (max > 0) put(d.getAddress(), Math.round(100f * ((Number) args[1]).intValue() / max));
            }
        } catch (RuntimeException ignored) {}
    }

    /**
     * Читает заряд по стандартной службе батареи BLE. Подключение короткое (до 12 с), одно за раз, не чаще раза в минуту
     * для одного устройства. Когда прочитано, вызывает {@code done} в главном потоке.
     */
    static void probe(Context c, BluetoothDevice d, Handler main, Runnable done) {
        if (probing) return;
        if (Build.VERSION.SDK_INT >= 31 && c.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        long now = android.os.SystemClock.elapsedRealtime();
        Long last = TRIED.get(d.getAddress());
        if (last != null && now - last < RETRY_MS) return;
        TRIED.put(d.getAddress(), now);
        probing = true;
        final BluetoothGatt[] gatt = new BluetoothGatt[1];
        final Runnable stop = new Runnable() {
            @Override public void run() {
                if (!probing) return;
                probing = false;
                BluetoothGatt g = gatt[0];
                try { if (g != null) { g.disconnect(); g.close(); } } catch (RuntimeException ignored) {}
            }
        };
        BluetoothGattCallback cb = new BluetoothGattCallback() {
            @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
                try {
                    if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) g.discoverServices();
                    else if (state == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) main.post(stop);
                } catch (RuntimeException e) { main.post(stop); }
            }
            @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
                try {
                    BluetoothGattService s = g.getService(BATTERY_SERVICE);
                    BluetoothGattCharacteristic ch = s == null ? null : s.getCharacteristic(BATTERY_LEVEL);
                    if (ch == null || !g.readCharacteristic(ch)) main.post(stop);
                } catch (RuntimeException e) { main.post(stop); }
            }
            @SuppressWarnings("deprecation")
            @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic ch, int status) {
                try {
                    byte[] v = ch.getValue();
                    if (status == BluetoothGatt.GATT_SUCCESS && v != null && v.length > 0) {
                        put(d.getAddress(), v[0] & 0xFF);
                        main.post(done);
                    }
                } catch (RuntimeException ignored) {}
                main.post(stop);
            }
        };
        main.postDelayed(stop, TIMEOUT_MS);
        try {
            gatt[0] = Build.VERSION.SDK_INT >= 26 ? d.connectGatt(c, false, cb, BluetoothDevice.TRANSPORT_LE)
                    : d.connectGatt(c, false, cb);
            if (gatt[0] == null) main.post(stop);
        } catch (RuntimeException e) { main.post(stop); }
    }
}

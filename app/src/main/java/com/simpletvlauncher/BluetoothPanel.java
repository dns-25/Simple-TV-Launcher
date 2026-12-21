package com.simpletvlauncher;

import android.app.Activity;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.input.InputManager;
import android.os.*;
import android.view.InputDevice;
import android.widget.Toast;
import java.util.*;

/**
 * Своё стеклянное меню. Сверху все сопряжённые устройства (как в настройках системы), под кнопкой поиска — найденные новые.
 * Радиопоиск идёт только по кнопке.
 */
final class BluetoothPanel {
    private static final class Entry {
        final BluetoothDevice device;
        String advertised;
        int appearance, battery = -1, pending;      // pending: 1 подключаем, 2 отключаем
        boolean hid, retried, fromMemo;        // fromMemo: battery взят из запомненного, а не получен только что
        long since, batteryAt;
        // ответы системы (каждый — обращение к службе Bluetooth) на несколько секунд запоминаются: иначе каждая перерисовка тянет их заново
        String nameV; long nameAt, nameEpoch;
        int kindV; long kindAt, kindEpoch;
        boolean onV; long onAt, onEpoch;
        Entry(BluetoothDevice d) { device = d; }
    }

    private static final int HID_HOST = 4, LE_AUDIO = 22;       // HID_HOST в SDK не объявлен

    private final Activity a;
    private final Runnable changed;
    private final BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Map<String, Entry> entries = new HashMap<>();
    private final Set<String> found = new LinkedHashSet<>();          // новые устройства текущего поиска
    private final Map<Integer, BluetoothProfile> profiles = new HashMap<>();
    private final List<GlassDialog> children = new ArrayList<>();
    private final SharedPreferences prefs;
    private List<Entry> shown = new ArrayList<>();
    private GlassDialog dialog;
    private boolean registered, closed, scanning, searched, paused;
    private BluetoothLeScanner le;

    private final Runnable redraw = this::render, endSearch = this::stopSearch;
    private long epoch = 1;             // растёт при любом событии Bluetooth и ввода: кэш устройств с прежним номером устарел
    private static final long KEEP_MS = 3000;
    private boolean waitingBattery;     // у подключённого устройства заряда пока нет: система отдаёт его не сразу, спросим ещё раз
    private int lateTries;
    /** Пока идёт поиск или ждём подключения — перерисовываемся сами: проверка результата. */
    private final Runnable tick = new Runnable() {
        public void run() {
            checkCommands();
            render();
        }
    };

    private final ScanCallback scan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            if (!scanning || closed) return;
            Entry e = entry(result.getDevice());
            // одно устройство объявляется десятки раз в секунду: перерисовываем только когда о нём узнали что-то новое
            boolean news = found.add(e.device.getAddress());
            ScanRecord record = result.getScanRecord();
            if (record != null) {
                if (record.getDeviceName() != null && !record.getDeviceName().equals(e.advertised)) { e.advertised = record.getDeviceName(); news = true; }
                int appearance = appearance(record.getBytes());
                if (appearance != 0 && appearance != e.appearance) { e.appearance = appearance; news = true; }
                if (!e.hid && hasService(record.getServiceUuids(), 0x1812)) { e.hid = true; news = true; }
            }
            if (news) { epoch++; refresh(); }
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String action = i.getAction();
            epoch++;
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) stopSearch();
            if (d != null) {
                Entry e = entry(d);
                if (BluetoothDevice.ACTION_FOUND.equals(action) && scanning) found.add(d.getAddress());
                if ("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED".equals(action))
                    { e.battery = i.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1); e.fromMemo = false; }
                if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action) || BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                    e.battery = -1; e.fromMemo = false;         // другой наушник из пары или другое подключение: прежний заряд устарел
                    prefs.edit().remove("battery:" + d.getAddress()).apply();
                    BluetoothBattery.forget(d.getAddress());
                }
                if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) bondChanged(e,
                        i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE),
                        i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE));
            }
            if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action) || BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) changed.run();
            refresh();
        }
    };

    private final BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
        public void onServiceConnected(int type, BluetoothProfile p) {
            if (closed) { try { bt.closeProfileProxy(type, p); } catch (RuntimeException ignored) {} }
            else { profiles.put(type, p); refresh(); }
        }
        public void onServiceDisconnected(int type) { if (!closed) { profiles.remove(type); refresh(); } }
    };

    private final InputManager.InputDeviceListener inputs = new InputManager.InputDeviceListener() {
        public void onInputDeviceAdded(int id) { inputsAt = 0; epoch++; refresh(); }
        public void onInputDeviceRemoved(int id) { inputsAt = 0; epoch++; refresh(); }
        public void onInputDeviceChanged(int id) { inputsAt = 0; epoch++; refresh(); }
    };

    BluetoothPanel(Activity activity, Runnable changed) {
        a = activity;
        this.changed = changed;
        prefs = activity.getSharedPreferences("bluetooth", Context.MODE_PRIVATE);
    }

    private boolean allowed(String permission) { return a.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }
    private boolean connectAllowed() { return Build.VERSION.SDK_INT < 31 || allowed("android.permission.BLUETOOTH_CONNECT"); }
    private static String scanPermission() { return Build.VERSION.SDK_INT >= 31 ? "android.permission.BLUETOOTH_SCAN" : "android.permission.ACCESS_FINE_LOCATION"; }
    private boolean enabled() { try { return bt != null && connectAllowed() && bt.isEnabled(); } catch (RuntimeException e) { return false; } }
    private void toast(String text) { Toast.makeText(a, L.t(text), Toast.LENGTH_LONG).show(); }

    private void present(GlassDialog d) {
        if (d != dialog) { children.add(d); d.setOnDismissListener(x -> children.remove(d)); }
        d.showIn(a);
        if (a instanceof MainActivity) ((MainActivity) a).hideHomeHighlight();
    }

    void show() {
        dialog = GlassDialog.menuIcons(a, L.t("Bluetooth-устройства"), new String[]{L.t("Найти устройства")}, new int[]{Icons.SEARCH}, i -> {});
        dialog.nudgeTitle(12);      // первым в списке стоит пульт: заголовок по левому краю его значка
        dialog.mover = mover;
        dialog.onCarryEnd = this::refresh;
        // удержание OK на сопряжённом устройстве открывает то же меню, что и обычное нажатие
        dialog.longPick = i -> {
            if (i < shown.size() && shown.get(i) != null && shown.get(i).device.getBondState() == BluetoothDevice.BOND_BONDED) select(shown.get(i));
        };
        dialog.setOnDismissListener(d -> {
            close();
            if (!a.isFinishing() && !a.isDestroyed()) changed.run();
        });
        if (bt != null && connectAllowed()) {
            IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_FOUND);
            for (String action : new String[]{BluetoothDevice.ACTION_BOND_STATE_CHANGED, BluetoothDevice.ACTION_ACL_CONNECTED,
                    BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothDevice.ACTION_NAME_CHANGED, BluetoothDevice.ACTION_CLASS_CHANGED,
                    "android.bluetooth.device.action.ALIAS_CHANGED", "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED",
                    BluetoothAdapter.ACTION_STATE_CHANGED, BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                    BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED, "android.bluetooth.input.profile.action.CONNECTION_STATE_CHANGED"}) f.addAction(action);
            try {
                if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED);
                else a.registerReceiver(receiver, f);
                registered = true;
                for (int type : new int[]{BluetoothProfile.A2DP, BluetoothProfile.HEADSET, HID_HOST}) bt.getProfileProxy(a, listener, type);
                if (Build.VERSION.SDK_INT >= 33) bt.getProfileProxy(a, listener, LE_AUDIO);
                ((InputManager) a.getSystemService(Context.INPUT_SERVICE)).registerInputDeviceListener(inputs, h);
            } catch (RuntimeException ignored) {}
        }
        lateTries = 0;
        render();
        present(dialog);
        h.postDelayed(slow, 60000);                 // заряд читается при каждой перерисовке: при открытии меню и дальше раз в минуту
    }

    private Entry entry(BluetoothDevice d) {
        Entry e = entries.get(d.getAddress());
        if (e == null) entries.put(d.getAddress(), e = new Entry(d));
        return e;
    }

    private void refresh() {
        if (closed || paused) return;
        h.removeCallbacks(redraw);
        h.postDelayed(redraw, scanning ? 500 : 180);
    }

    private static final Map<String, java.lang.reflect.Method> METHODS = new HashMap<>();
    private static final java.lang.reflect.Method MISSING;
    static { java.lang.reflect.Method m = null; try { m = Object.class.getMethod("hashCode"); } catch (Exception ignored) {} MISSING = m; }

    /** Скрытый метод по имени. Найденный (или отсутствующий) метод запоминается: поиск по имени — самая дорогая часть перерисовки. */
    private static Object read(Object target, String method) {
        try {
            String key = target.getClass().getName() + "#" + method;
            java.lang.reflect.Method m = METHODS.get(key);
            if (m == null) {
                try { m = target.getClass().getMethod(method); } catch (NoSuchMethodException ex) { m = MISSING; }
                METHODS.put(key, m);
            }
            return m == MISSING ? null : m.invoke(target);
        } catch (Exception e) { return null; }
    }

    // ------------------------------------------------------------ имя, тип и состояние

    private static boolean completeName(String s) {
        if (s == null || s.trim().isEmpty() || BluetoothAdapter.checkBluetoothAddress(s.trim().toUpperCase(Locale.ROOT))) return false;
        String n = s.toLowerCase(Locale.ROOT);
        return !n.startsWith("ota") && !n.startsWith("dfu") && !n.contains("bootloader");     // служебные имена режима прошивки
    }

    private String alias(BluetoothDevice d) {
        return Build.VERSION.SDK_INT >= 30 ? d.getAlias() : (String) read(d, "getAliasName");
    }

    /** Имя, как в настройках системы; своё переименование хранится отдельно (label:). Пустая строка — имя ещё неизвестно. */
    private String systemName(Entry e) {
        long now = SystemClock.elapsedRealtime();
        if (e.nameV != null && e.nameEpoch == epoch && now - e.nameAt < KEEP_MS) return e.nameV;
        String v = readSystemName(e);
        e.nameV = v; e.nameAt = now; e.nameEpoch = epoch;
        return v;
    }

    private String readSystemName(Entry e) {
        String alias = alias(e.device), name = e.device.getName(), key = "name:" + e.device.getAddress();
        for (String s : new String[]{Objects.equals(alias, name) ? null : alias, name, e.advertised}) {
            if (!completeName(s)) continue;
            if (!s.equals(prefs.getString(key, null))) prefs.edit().putString(key, s).apply();
            return s.trim();
        }
        return prefs.getString(key, "");
    }

    private String name(Entry e) {
        String n = prefs.getString("label:" + e.device.getAddress(), systemName(e));
        return n.isEmpty() ? e.device.getAddress() : n;
    }

    /**
     * Тип устройства. Подключённое устройство ввода говорит о себе точнее всего: всё с кнопками, что не геймпад и не
     * буквенная клавиатура, — пульт. Распознанный тип запоминается, чтобы отключённый пульт не потерял значок и защиту.
     */
    private int kind(Entry e) {
        long now = SystemClock.elapsedRealtime();
        if (e.kindAt != 0 && e.kindEpoch == epoch && now - e.kindAt < KEEP_MS) return e.kindV;
        int v = readKind(e);
        e.kindV = v; e.kindAt = now; e.kindEpoch = epoch;
        return v;
    }

    private int readKind(Entry e) {
        BluetoothClass cl = e.device.getBluetoothClass();
        int icon = deviceIcon(cl == null ? 0 : cl.getDeviceClass());
        if (icon == Icons.BT_SPEAKER || icon == Icons.BT_HEADPHONES) return icon;
        // название важнее всего: пульт может выдавать себя за геймпад и классом, и набором кнопок
        if (BluetoothStatus.remoteName(systemName(e))) return Icons.BT_REMOTE;
        String key = "kind2:" + e.device.getAddress();
        int sources = 0, keyboard = 0;
        boolean sticks = false;
        for (InputDevice in : inputsOf(e.device)) {
            sticks |= BluetoothStatus.gamepad(in);
            sources |= in.getSources();
            keyboard = Math.max(keyboard, in.getKeyboardType());
        }
        if (sources != 0) {
            int k = sticks || icon == Icons.BT_GAMEPAD ? Icons.BT_GAMEPAD
                    : keyboard == InputDevice.KEYBOARD_TYPE_ALPHABETIC ? Icons.BT_KEYBOARD
                    : has(sources, InputDevice.SOURCE_MOUSE) && !has(sources, InputDevice.SOURCE_KEYBOARD) ? Icons.BT_MOUSE : Icons.BT_REMOTE;
            if (prefs.getInt(key, 0) != k) prefs.edit().putInt(key, k).apply();
            return k;
        }
        if (icon == Icons.BT_GAMEPAD) return icon;
        int saved = prefs.getInt(key, 0);
        if (saved != 0) return saved;
        int a = appearanceIcon(e.appearance);
        if (a != 0) return a;
        if (icon != 0) return icon;
        ParcelUuid[] services = e.device.getUuids();
        if (services != null) {
            List<ParcelUuid> list = Arrays.asList(services);
            if (hasService(list, 0x110B) || hasService(list, 0x1108) || hasService(list, 0x111E)) return Icons.BT_HEADPHONES;
        }
        return 0;
    }

    private static boolean has(int sources, int source) { return (sources & source) == source; }

    // список устройств ввода и их Bluetooth-адреса: на каждую перерисовку нужен не один раз на устройство, а один раз на всех
    private long inputsAt;
    private final List<InputDevice> inputList = new ArrayList<>();
    private final List<Object> inputAddress = new ArrayList<>();

    private void snapshotInputs() {
        long now = SystemClock.elapsedRealtime();
        if (inputsAt != 0 && now - inputsAt < 1500) return;
        inputsAt = now;
        inputList.clear();
        inputAddress.clear();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice in = InputDevice.getDevice(id);
            if (in == null || in.isVirtual()) continue;
            inputList.add(in);
            inputAddress.add(read(in, "getBluetoothAddress"));      // есть не на всех прошивках, тогда сверяем имена
        }
    }

    private List<InputDevice> inputsOf(BluetoothDevice d) {
        List<InputDevice> out = new ArrayList<>();
        snapshotInputs();
        String name = d.getName(), alias = alias(d);
        for (int i = 0; i < inputList.size(); i++) {
            InputDevice in = inputList.get(i);
            Object address = inputAddress.get(i);
            if (address != null ? d.getAddress().equals(address) : sameName(in.getName(), name) || sameName(in.getName(), alias)) out.add(in);
        }
        return out;
    }

    /** Одно устройство может заводить несколько устройств ввода: «Имя», «Имя Keyboard», «Имя Consumer Control». */
    private static boolean sameName(String input, String device) {
        if (device == null || device.isEmpty()) return false;
        return input.equalsIgnoreCase(device) || input.regionMatches(true, 0, device + " ", 0, device.length() + 1);
    }

    private boolean connected(BluetoothDevice d) {
        Entry e = entries.get(d.getAddress());
        long now = SystemClock.elapsedRealtime();
        // пока команда в пути, состояние проверяется напрямую; в остальное время хватает запомненного (его сбрасывают события)
        if (e == null || e.pending != 0) return readConnected(d);
        if (e.onAt != 0 && e.onEpoch == epoch && now - e.onAt < KEEP_MS) return e.onV;
        boolean v = readConnected(d);
        e.onV = v; e.onAt = now; e.onEpoch = epoch;
        return v;
    }

    private boolean readConnected(BluetoothDevice d) {
        if (d.getBondState() != BluetoothDevice.BOND_BONDED) return false;
        if (Boolean.TRUE.equals(read(d, "isConnected"))) return true;
        for (BluetoothProfile p : profiles.values()) try {
            if (p.getConnectionState(d) == BluetoothProfile.STATE_CONNECTED) return true;
        } catch (RuntimeException ignored) {}
        return !inputsOf(d).isEmpty();
    }

    private String status(Entry e) {
        long now = SystemClock.elapsedRealtime();
        if (now - e.batteryAt > 2000) {         // перерисовок при поиске много, а заряд за две секунды не меняется
            e.batteryAt = now;
            if (e.fromMemo) { e.battery = -1; e.fromMemo = false; }       // запомненное значение не должно сойти за свежий ответ системы
            Object level = read(e.device, "getBatteryLevel");
            if (level instanceof Integer && (Integer) level >= 0) e.battery = (Integer) level;
            int fromInput = inputBattery(e.device);
            if (fromInput >= 0) e.battery = fromInput;
        }
        int cached = BluetoothBattery.get(e.device.getAddress());       // то, что система прислала сама, пока меню было закрыто
        if (cached >= 0) { e.battery = cached; e.fromMemo = false; }
        int bond = e.device.getBondState();
        boolean on = connected(e.device);
        // система то знает заряд, то нет (устройство спит): последнее известное значение запоминаем и показываем, пока устройство подключено
        String memo = "battery:" + e.device.getAddress();
        boolean live = e.battery >= 0 && e.battery <= 100 && !e.fromMemo;
        if (live) {
            if (prefs.getInt(memo, -1) != e.battery) prefs.edit().putInt(memo, e.battery).putLong(memo + "At", System.currentTimeMillis()).apply();
        } else if (on) {
            // запомненное значение живёт не дольше 12 часов (без отметки времени — устарело): иначе после замены батареек пульт вечно показывал бы старый процент
            long at = prefs.getLong(memo + "At", 0);
            int old = prefs.getInt(memo, -1);
            if (old >= 0 && at != 0 && System.currentTimeMillis() - at < 12L * 3600 * 1000) { e.battery = old; e.fromMemo = true; }
            else { e.battery = -1; e.fromMemo = false; if (old >= 0) prefs.edit().remove(memo).remove(memo + "At").apply(); }
        }
        // свежего значения нет (даже если на экране запомненное): спрашиваем службу батареи BLE (пульты, геймпады); ответ перерисует список
        if (on && !live) waitingBattery = true;
        if (on && bond == BluetoothDevice.BOND_BONDED && !scanning && e.pending == 0) {
            BluetoothBattery.stream(a, e.device, h, this::refresh);         // наушники с Fast Pair присылают заряд сами (и обновляем его раз в минуту)
            if (!live) BluetoothBattery.probe(a, e.device, h, this::refresh);
        }
        String s = L.t(bond == BluetoothDevice.BOND_BONDING ? "Сопряжение…" : e.pending == 1 && !on ? "Подключение…"
                : on ? "Подключено" : bond == BluetoothDevice.BOND_BONDED ? "Сопряжено" : "Доступно");
        // заряд слева от статуса: правый край статуса у всех строк на одном месте
        if (!on) return s;
        String parts = partsText(BluetoothBattery.parts(e.device.getAddress()));
        if (parts != null) return parts + " · " + s;
        return e.battery >= 0 && e.battery <= 100 ? e.battery + " % · " + s : s;
    }

    /** «Л 100 · П 80 · К 60 %»: заряд по частям, как его сообщили наушники; неизвестные части пропускаются. */
    private static String partsText(int[] p) {
        if (p == null) return null;
        String[] names = L.en() ? new String[]{"L", "R", "C"} : new String[]{"Л", "П", "К"};
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 3; i++) if (p[i] >= 0) out.append(out.length() == 0 ? "" : " · ").append(names[i]).append(' ').append(p[i]);
        return out.length() == 0 ? null : out.append(" %").toString();
    }

    // ------------------------------------------------------------ заряд
    // Пульты и геймпады отдают заряд системе как устройство ввода: на Android 12+ он читается через InputDevice.getBatteryState().
    // Так он показан у пульта и у геймпада. Для наушников остаются скрытый запрос системы и её событие об изменении заряда.

    private final Runnable slow = new Runnable() {
        public void run() {
            if (closed) return;
            if (!paused) render();
            h.postDelayed(this, 60000);        // пока меню открыто — раз в минуту; закрытое меню ничего не опрашивает
        }
    };

    private int inputBattery(BluetoothDevice d) {
        if (Build.VERSION.SDK_INT < 31) return -1;
        for (InputDevice in : inputsOf(d)) try {
            android.hardware.BatteryState bs = in.getBatteryState();
            if (bs != null && bs.isPresent() && !Float.isNaN(bs.getCapacity())) return Math.round(bs.getCapacity() * 100);
        } catch (RuntimeException ignored) {}
        return -1;
    }

    // ------------------------------------------------------------ список

    private void render() {
        if (closed) return;
        h.removeCallbacks(redraw);
        // строку несут стрелками — список не трогаем; человек только что нажал клавишу — перерисуем, когда он отпустит
        long idle = SystemClock.uptimeMillis() - GlassDialog.keyAt;
        if (dialog != null && (dialog.carrying() || idle < 400)) {
            if (!paused) h.postDelayed(redraw, dialog.carrying() ? 600 : 420 - idle);
            return;
        }
        h.removeCallbacks(tick);
        waitingBattery = false;
        List<String> names = new ArrayList<>(), keys = new ArrayList<>(), values = new ArrayList<>();
        List<Integer> icons = new ArrayList<>();
        shown = new ArrayList<>();
        String problem = bt == null ? "Bluetooth недоступен" : !connectAllowed() ? "Разрешить доступ к Bluetooth" : !enabled() ? "Bluetooth выключен" : null;
        String message = null;
        boolean below = false;
        if (problem != null) {
            names.add(L.t(problem)); values.add(null); icons.add(Icons.BLUETOOTH); keys.add("@action"); shown.add(null);
        } else {
            try {
                for (BluetoothDevice d : ordered(bt.getBondedDevices())) add(entry(d), kind(entry(d)), names, values, icons, keys);
                if (shown.isEmpty() && !searched) message = L.t("Сопряжённых устройств нет");
                names.add(L.t(scanning ? "Остановить поиск" : "Найти устройства"));
                values.add(null); icons.add(Icons.SEARCH); keys.add("@search"); shown.add(null);
                int before = shown.size();
                for (String address : found) {
                    Entry e = entries.get(address);
                    if (e.device.getBondState() == BluetoothDevice.BOND_BONDED || systemName(e).isEmpty()) continue;
                    int icon = kind(e);
                    if (icon != 0 || e.hid) add(e, icon, names, values, icons, keys);       // телефоны, телевизоры и прочее не предлагаем
                }
                if (searched && !scanning && shown.size() == before) { message = L.t("Устройства не найдены"); below = true; }
            } catch (RuntimeException ex) {
                message = L.t("Bluetooth недоступен");
            }
        }
        int[] kinds = new int[icons.size()];
        for (int i = 0; i < kinds.length; i++) kinds[i] = icons.get(i);
        dialog.setMenuMessage(message, below);
        dialog.setMenuBusy(scanning && problem == null);
        dialog.updateMenuIcons(names.toArray(new String[0]), values.toArray(new String[0]), kinds, keys.toArray(new String[0]), i -> {
            if (!connectAllowed() && bt != null) a.requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"}, 85);
            else if (!enabled()) toast(bt == null ? "Bluetooth недоступен" : "Включите Bluetooth в настройках устройства");
            else if (i >= shown.size()) return;
            else if (shown.get(i) != null) select(shown.get(i));
            else if (scanning) stopSearch();
            else search();
        });
        if (!paused && (scanning || pending())) h.postDelayed(tick, pending() ? 500 : 1500);
        // сразу после открытия меню система ещё не успела отдать заряд: несколько повторов с паузой, дальше — раз в минуту
        if (!paused && waitingBattery && lateTries++ < 6) h.postDelayed(redraw, 2500);
        // наушники заряд системе не отдают: слушаем радиообъявления (не во время поиска, он сам занимает радио)
        if (!paused && waitingBattery && !scanning && !pending() && problem == null) {
            Map<String, String> wanted = new HashMap<>();       // адрес -> имя (для объявлений с временным адресом)
            for (Entry e : shown) if (e != null && e.device.getBondState() == BluetoothDevice.BOND_BONDED) {
                String n = e.device.getName();
                wanted.put(e.device.getAddress(), n == null ? "" : n.toLowerCase(Locale.ROOT));
            }
            BluetoothBattery.scanAdv(a, bt, h, wanted, this::refresh);
        }
    }

    // ------------------------------------------------------------ порядок сопряжённых устройств

    private List<String> order() {
        String s = prefs.getString("order", "");
        return s.isEmpty() ? new ArrayList<String>() : new ArrayList<>(Arrays.asList(s.split(",")));
    }

    /** Сопряжённые устройства в порядке, который выбрал человек; новые встают в конец. */
    private List<BluetoothDevice> ordered(Set<BluetoothDevice> bonded) {
        final List<String> order = order();
        List<BluetoothDevice> out = new ArrayList<>(bonded);
        Collections.sort(out, (x, y) -> {
            int i = order.indexOf(x.getAddress()), j = order.indexOf(y.getAddress());
            return Integer.compare(i < 0 ? Integer.MAX_VALUE : i, j < 0 ? Integer.MAX_VALUE : j);
        });
        return out;
    }

    private final GlassDialog.Mover mover = new GlassDialog.Mover() {
        @Override public boolean movable(Object tag) {
            Entry e = tag instanceof String ? entries.get(tag) : null;
            return e != null && e.device.getBondState() == BluetoothDevice.BOND_BONDED && shown.contains(e);
        }
        @Override public void moved(List<String> now) {
            // показанные устройства переставлены; остальные сопряжённые (их нет в списке) сохраняют своё место в конце
            List<String> all = new ArrayList<>(now);
            for (String x : order()) if (!all.contains(x)) all.add(x);
            StringBuilder sb = new StringBuilder();
            for (String x : all) sb.append(sb.length() == 0 ? "" : ",").append(x);
            prefs.edit().putString("order", sb.toString()).apply();
            // порядок показанных записей совпадает с новым порядком строк
            List<Entry> re = new ArrayList<>();
            for (String x : now) re.add(entries.get(x));
            int at = 0;
            for (int k = 0; k < shown.size(); k++) if (shown.get(k) != null && re.contains(shown.get(k))) shown.set(k, re.get(at++));
        }
    };

    private void add(Entry e, int icon, List<String> names, List<String> values, List<Integer> icons, List<String> keys) {
        try {
            String status = status(e), name = name(e);      // оба значения считаются до записи в списки: сбой не оставит половину строки
            names.add(name);
            values.add(status);
            icons.add(icon == 0 ? Icons.BLUETOOTH : icon);
            keys.add(e.device.getAddress());
            shown.add(e);
        } catch (RuntimeException ignored) {}       // один неполный OEM-объект не должен скрывать остальные
    }

    // ------------------------------------------------------------ поиск

    void searchResult() { if (allowed(scanPermission())) search(); else toast("Нет разрешения на поиск устройств"); }

    private void search() {
        if (closed || !enabled()) return;
        if (!allowed(scanPermission())) {
            if (Build.VERSION.SDK_INT >= 31) a.requestPermissions(new String[]{scanPermission()}, 86);
            else present(GlassDialog.info(a, L.t("Найти устройства"), L.t("На Android 7–11 поиск Bluetooth требует разрешения «Местоположение». Город погоды остаётся выбранным вручную."),
                    new String[]{L.t("Продолжить"), L.t("Отмена")}, i -> { if (i == 0) a.requestPermissions(new String[]{scanPermission()}, 86); }));
            return;
        }
        found.clear();
        boolean classic = false;
        try {
            classic = bt.startDiscovery();
            le = bt.getBluetoothLeScanner();
            if (le != null) le.startScan(scan);
            scanning = classic || le != null;
        } catch (RuntimeException e) { scanning = classic; le = null; }
        if (scanning) {
            searched = true;
            h.removeCallbacks(endSearch);
            h.postDelayed(endSearch, 20000);
        } else toast("Не удалось начать поиск. Проверьте Bluetooth и разрешения");
        render();
    }

    private void stopSearch() {
        h.removeCallbacks(endSearch);
        if (scanning) {
            try { bt.cancelDiscovery(); } catch (RuntimeException ignored) {}
            try { if (le != null) le.stopScan(scan); } catch (RuntimeException ignored) {}
        }
        le = null;
        scanning = false;
        refresh();
    }

    // ------------------------------------------------------------ действия

    private boolean pending() {
        for (Entry e : entries.values()) if (e.pending != 0 || e.device.getBondState() == BluetoothDevice.BOND_BONDING) return true;
        return false;
    }

    private void bondChanged(Entry e, int state, int previous) {
        if (state == BluetoothDevice.BOND_BONDED && previous != state) {
            // После сопряжения Android сам подключает устройство; наша команда понадобится, только если он этого не сделал
            e.pending = 1; e.retried = false; e.since = SystemClock.elapsedRealtime();
        } else if (state == BluetoothDevice.BOND_NONE) {
            e.pending = 0;
            prefs.edit().remove("kind2:" + e.device.getAddress()).apply();
            found.remove(e.device.getAddress());
            if (previous == BluetoothDevice.BOND_BONDING) toast("Не удалось выполнить сопряжение");
        }
    }

    private void checkCommands() {
        long now = SystemClock.elapsedRealtime();
        for (Entry e : new ArrayList<>(entries.values())) {
            if (e.pending == 0) continue;
            boolean on = connected(e.device);
            if (e.pending == 1 ? on : !on) { e.pending = 0; changed.run(); }
            else if (e.pending == 1 && !e.retried && now - e.since > 4000) { e.retried = true; send(e, "connect"); }
            else if (now - e.since > 15000) { e.pending = 0; help(e); }
        }
    }

    /** Команда профилям этого устройства. Это скрытые методы Android: часть прошивок и версий их приложениям не даёт. */
    private boolean send(Entry e, String method) {
        int icon = kind(e);
        boolean audio = icon == Icons.BT_HEADPHONES || icon == Icons.BT_SPEAKER, sent = false;
        for (Map.Entry<Integer, BluetoothProfile> p : profiles.entrySet()) {
            int type = p.getKey();
            if (icon != 0 && audio == (type == HID_HOST)) continue;
            try {
                BluetoothProfile proxy = p.getValue();
                sent |= Boolean.TRUE.equals(proxy.getClass().getMethod(method, BluetoothDevice.class).invoke(proxy, e.device));
            } catch (Exception ex) {
                android.util.Log.w("SimpleTV.Bluetooth", method + " " + type + ": " + (ex.getCause() == null ? ex : ex.getCause()));
            }
        }
        if (!sent) {
            Object r = read(e.device, method);
            sent = Boolean.TRUE.equals(r) || Integer.valueOf(0).equals(r);
        }
        return sent;
    }

    private void command(Entry e, int pending) {
        stopSearch();
        if (send(e, pending == 1 ? "connect" : "disconnect")) {
            e.pending = pending; e.retried = false; e.since = SystemClock.elapsedRealtime();
            render();
        } else help(e);
    }

    /** Системе приложение управлять не дали — объясняем и предлагаем штатные настройки. */
    private void help(Entry e) {
        explain(e, "Android не позволил лаунчеру выполнить это действие. Включите устройство — сопряжённые устройства обычно подключаются сами — или воспользуйтесь настройками Bluetooth.", 0);
    }

    /** Пояснение по устройству с переходом в настройки Bluetooth; def — выбранная при открытии кнопка. */
    private void explain(Entry e, String text, int def) {
        if (closed || paused) return;
        present(GlassDialog.info(a, name(e), L.t(text), new String[]{L.t("Настройки Bluetooth"), L.t("Закрыть")}, def, i -> {
            if (i != 0) return;
            try { a.startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)); }
            catch (RuntimeException ex) { SystemSettings.open(a); }
        }));
    }

    private void select(Entry e) {
        stopSearch();
        BluetoothDevice d = e.device;
        if (d.getBondState() == BluetoothDevice.BOND_BONDING) return;
        if (d.getBondState() != BluetoothDevice.BOND_BONDED) {
            boolean started = false;
            try { started = d.createBond(); } catch (RuntimeException ignored) {}
            if (!started) toast("Не удалось начать сопряжение");
            refresh();
            return;
        }
        boolean on = connected(d);
        // пульт из лаунчера не отключить и не забыть (система не даёт), поэтому этих кнопок у него нет
        boolean remote = kind(e) == Icons.BT_REMOTE;
        List<String> items = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        if (!remote || !on) { items.add(L.t(on ? "Отключить" : "Подключить")); ids.add(0); }
        items.add(L.t("Переместить")); ids.add(4);
        items.add(L.t("Переименовать")); ids.add(1);
        if (!remote) { items.add(L.t("Забыть устройство")); ids.add(2); }
        items.add(L.t("Отмена")); ids.add(3);
        present(GlassDialog.menu(a, name(e), items.toArray(new String[0]), i -> {
            int id = ids.get(i);
            // геймпад Android из лаунчера отключить не даёт: сразу говорим, как это сделать
            if (id == 0 && on && kind(e) == Icons.BT_GAMEPAD)
                explain(e, "Проще всего отключить геймпад удержанием кнопки на нём самом. Иначе — только из системных настроек.", 1);
            else if (id == 0) command(e, on ? 2 : 1);
            else if (id == 1) rename(e);
            else if (id == 4) h.post(() -> {
                if (closed || dialog == null) return;
                dialog.startCarry(e.device.getAddress());
            });
            else if (id == 2) {
                Runnable forget = () -> {
                    if (!Boolean.TRUE.equals(read(e.device, "removeBond"))) help(e);
                    refresh();
                };
                present(GlassDialog.menu(a, L.t("Забыть устройство") + ": " + name(e),
                        new String[]{L.t("Забыть устройство"), L.t("Отмена")}, 1, j -> { if (j == 0) forget.run(); }));
            }
        }));
    }

    private void rename(Entry e) {
        String key = "label:" + e.device.getAddress(), system = systemName(e);
        present(GlassDialog.input(a, L.t("Переименовать"), system, prefs.getString(key, system), text -> {
            String n = text.trim();
            if (n.isEmpty()) prefs.edit().remove(key).apply(); else prefs.edit().putString(key, n).apply();
            refresh();
        }));
    }

    // ------------------------------------------------------------ разбор типов

    private static int deviceIcon(int c) {
        int major = c & 0x1F00, minor = c & 0xFC;
        if (major == 0x0400) {
            if (minor == 0x14 || minor == 0x1C || minor == 0x28) return Icons.BT_SPEAKER;
            if (minor == 0x04 || minor == 0x08 || minor == 0x18) return Icons.BT_HEADPHONES;
        }
        if (major == 0x0500) {
            if (BluetoothStatus.gameClass(c)) return Icons.BT_GAMEPAD;
            if (minor == 0x0C) return Icons.BT_REMOTE;
            if ((c & 0x40) != 0) return Icons.BT_KEYBOARD;
            if ((c & 0x80) != 0) return Icons.BT_MOUSE;
        }
        return 0;
    }

    private static int appearance(byte[] ad) {
        if (ad != null) for (int i = 0; i < ad.length;) {
            int length = ad[i] & 255;
            if (length == 0 || i + length >= ad.length) break;
            if (length >= 3 && (ad[i + 1] & 255) == 0x19) return (ad[i + 2] & 255) | (ad[i + 3] & 255) << 8;
            i += length + 1;
        }
        return 0;
    }

    private static int appearanceIcon(int n) {
        if (n >= 0x0940 && n <= 0x0944) return Icons.BT_HEADPHONES;
        if (n >= 0x0840 && n <= 0x0845) return Icons.BT_SPEAKER;
        switch (n) {
            case 0x0180: case 0x03CA: return Icons.BT_REMOTE;
            case 0x03C1: return Icons.BT_KEYBOARD;
            case 0x03C2: return Icons.BT_MOUSE;
            case 0x03C3: case 0x03C4: return Icons.BT_GAMEPAD;
            default: return 0;
        }
    }

    private static boolean hasService(List<ParcelUuid> services, int id) {
        if (services != null) for (ParcelUuid s : services) {
            UUID u = s.getUuid();
            if (u.getLeastSignificantBits() == 0x800000805F9B34FBL && u.getMostSignificantBits() == ((long) id << 32 | 0x1000)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------ окно

    void pause() { paused = true; stopSearch(); h.removeCallbacks(redraw); h.removeCallbacks(tick); }
    void resume() { paused = false; refresh(); }
    boolean isShowing() { return dialog != null && dialog.isShowing(); }

    boolean back() {
        if (!isShowing()) return false;
        if (children.isEmpty() && dialog.carrying()) { dialog.endCarry(); refresh(); return true; }
        if (children.isEmpty()) dialog.dismiss(); else children.get(children.size() - 1).dismiss();
        return true;
    }

    void close() {
        if (closed) return;
        stopSearch();
        closed = true;
        h.removeCallbacksAndMessages(null);
        if (registered) { try { a.unregisterReceiver(receiver); } catch (RuntimeException ignored) {} registered = false; }
        ((InputManager) a.getSystemService(Context.INPUT_SERVICE)).unregisterInputDeviceListener(inputs);
        // копия: closeProfileProxy может тут же вызвать onServiceDisconnected и изменить карту
        Map<Integer, BluetoothProfile> closing = new HashMap<>(profiles);
        profiles.clear();
        for (Map.Entry<Integer, BluetoothProfile> p : closing.entrySet()) try { bt.closeProfileProxy(p.getKey(), p.getValue()); } catch (RuntimeException ignored) {}
        List<GlassDialog> stack = new ArrayList<>(children);
        Collections.reverse(stack);
        for (GlassDialog child : stack) child.dismiss();
        children.clear();
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
    }
}

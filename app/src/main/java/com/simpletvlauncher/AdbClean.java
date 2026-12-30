package com.simpletvlauncher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.util.Base64;

import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Встроенная очистка памяти. Обычному приложению нельзя останавливать чужие, поэтому лаунчер подключается по ADB к самому
 * устройству (127.0.0.1:5555, «отладка по сети») и выполняет те же команды, что и приложение TVCleanup.
 * Отличие одно: сам лаунчер, приложения с VPN-службой, со спецвозможностями и клавиатуры не трогаются совсем.
 */
final class AdbClean {
    private AdbClean() {}

    /** Значение «провайдера очистки» в настройках вместо имени пакета. */
    static final String ID = "builtin.adbclean";

    static boolean available() { return Build.VERSION.SDK_INT >= 28; }      // команды cmd activity — как в исходном приложении, Android 9+

    static final class Result { int count; long ramBefore, ramAfter, diskBefore, diskAfter; }

    private static final String KEEP_SYSTEM = "android|system|com.android.systemui|com.android.phone|com.android.bluetooth|com.android.networkstack*"
            + "|com.android.providers.*|com.android.settings|com.android.tv*|com.android.inputmethod.latin|com.google.android.inputmethod.latin"
            + "|com.google.android.gms|com.google.android.gsf|com.google.android.ext.services|com.google.android.tvlauncher*"
            + "|com.google.android.apps.tv.launcherx*|com.google.android.tvrecommendations|com.google.android.katniss*|com.mitv.tvhome*"
            + "|com.xiaomi.tv.launcher*|com.mitv.remote|com.tcl.*|com.sony.dtv.*|org.droidtv.*|com.hisense.*|com.tv.cleanup|com.spocky.projengmenu"
            + "|com.wolf.firelauncher|ca.dstudio.atvlauncher.pro|ca.dstudio.atvlauncher.free|me.efesser.flauncher|dev.vodik7.tvquickactions"
            + "|dev.vodik7.tvquickactions.free|flar2.homebutton|com.fluxii.android.mousetoggle";

    private static final String[] AFTER = {
            "timeout 2 cmd activity kill-all >/dev/null 2>&1; timeout 2 am kill-all >/dev/null 2>&1",
            "timeout 3 pm trim-caches 999999999999 >/dev/null 2>&1",
            "rm -rf /sdcard/Android/data/*/cache/* /sdcard/Android/data/*/code_cache/* /sdcard/Android/data/com.android.vending/cache/*"
                    + " /sdcard/Android/data/com.android.vending/code_cache/* /sdcard/Android/data/com.google.android.webview/cache/*"
                    + " /sdcard/Android/data/com.google.android.webview/code_cache/* /sdcard/Android/data/com.android.webview/cache/*"
                    + " /sdcard/Android/data/com.android.webview/code_cache/* /data/local/tmp/* /sdcard/DCIM/.thumbnails/*"
                    + " /sdcard/Pictures/.thumbnails/* /sdcard/Movies/.thumbnails/* /sdcard/Android/data/com.android.providers.media/cache/*"
                    + " /sdcard/.Trash* >/dev/null 2>&1",
            "logcat -c >/dev/null 2>&1",
            "timeout 1 cmd graphicsstats reset >/dev/null 2>&1",
            "sync && sleep 0.2"
    };

    /**
     * Что не трогать вовсе: сам лаунчер (обе версии), все приложения со службой VPN, спецвозможностей или клавиатуры
     * (после принудительной остановки Android отключает их, и пришлось бы включать заново) и выбранный в лаунчере VPN-клиент.
     */
    private static String own(Context c) {
        Set<String> keep = new LinkedHashSet<>();
        keep.add(c.getPackageName());
        keep.add("com.simpletvlauncher*");
        for (String service : new String[]{"android.net.VpnService", "android.accessibilityservice.AccessibilityService", "android.view.InputMethod"})
            for (ResolveInfo ri : c.getPackageManager().queryIntentServices(new Intent(service), 0)) keep.add(ri.serviceInfo.packageName);
        String vpn = new Prefs(c).vpnPkg();
        if (vpn.matches("[A-Za-z0-9_.]+")) keep.add(vpn);
        return android.text.TextUtils.join("|", keep);
    }

    private static String stopScript(Context c) {
        return "c=0; running=$( (ps -A -o NAME 2>/dev/null || ps -A 2>/dev/null | awk '{print $NF}') | cut -d: -f1 | grep '\\.' | sort -u ); "
                + "valid=$(pm list packages | cut -d: -f2); for p in $running; do case \"$p\" in "
                + own(c) + ") ;; "
                + KEEP_SYSTEM + ") timeout 1 cmd activity send-trim-memory \"$p\" COMPLETE >/dev/null 2>&1 & ;; "
                + "*) if printf '%s\\n' \"$valid\" | grep -qx \"$p\"; then c=$((c+1)); (timeout 2 cmd activity force-stop --user 0 \"$p\"; "
                + "timeout 1 am set-inactive \"$p\" true) >/dev/null 2>&1 & fi ;; esac; done; wait; echo \"CNT:$c\"";
    }

    private static long ram(Context c) {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        return m.availMem >> 20;
    }

    private static long disk() { return new StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes() >> 20; }

    /** Долгая операция: вызывать не из главного потока. */
    static Result run(Context c) throws IOException, GeneralSecurityException {
        Result r = new Result();
        r.ramBefore = ram(c);
        r.diskBefore = disk();
        try (Adb adb = new Adb(c.getFilesDir())) {
            String out = adb.shell(stopScript(c));
            int at = out.lastIndexOf("CNT:");
            if (at >= 0) {
                String n = out.substring(at + 4).trim();
                if (n.matches("\\d+")) r.count = Integer.parseInt(n);
            }
            for (String cmd : AFTER) adb.shell(cmd);
        }
        r.ramAfter = ram(c);
        r.diskAfter = disk();
        return r;
    }

    /** Минимальный клиент протокола ADB: подключение, вход по ключу и команды shell. */
    private static final class Adb implements AutoCloseable {
        private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f, CLSE = 0x45534c43, WRTE = 0x45545257;

        private final Socket socket = new Socket();
        private final DataInputStream in;
        private final OutputStream out;
        private int stream, cmd, arg0, arg1;
        private byte[] data;

        Adb(File dir) throws IOException, GeneralSecurityException {
            try {
                socket.connect(new InetSocketAddress("127.0.0.1", 5555), 3000);
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(15000);
                in = new DataInputStream(socket.getInputStream());
                out = socket.getOutputStream();
                login(dir);
                socket.setSoTimeout(40000);
            } catch (IOException | GeneralSecurityException e) {
                socket.close();
                throw e;
            }
        }

        private void login(File dir) throws IOException, GeneralSecurityException {
            File priv = new File(dir, "adbkey"), pub = new File(dir, "adbkey.pub");
            if (!priv.exists() || !pub.exists()) {
                KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
                g.initialize(2048);
                KeyPair k = g.generateKeyPair();
                write(priv, k.getPrivate().getEncoded());
                write(pub, k.getPublic().getEncoded());
            }
            KeyFactory f = KeyFactory.getInstance("RSA");
            PrivateKey key = f.generatePrivate(new PKCS8EncodedKeySpec(read(priv)));
            send(CNXN, 0x01000000, 4096, "host::\0".getBytes(StandardCharsets.UTF_8));
            boolean signed = false, offered = false;
            while (true) {
                recv();
                if (cmd == CNXN) return;
                if (cmd != AUTH || arg0 != 1) throw new IOException("ADB: " + Integer.toHexString(cmd));
                if (!signed) {
                    signed = true;
                    Signature s = Signature.getInstance("NONEwithRSA");
                    s.initSign(key);
                    s.update(new byte[]{0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14});      // заголовок SHA-1
                    s.update(data);
                    send(AUTH, 2, 0, s.sign());
                } else if (!offered) {
                    offered = true;
                    RSAPublicKey p = (RSAPublicKey) f.generatePublic(new X509EncodedKeySpec(read(pub)));
                    socket.setSoTimeout(60000);         // система показывает «Разрешить отладку?» — ждём ответа
                    send(AUTH, 3, 0, (Base64.encodeToString(androidKey(p.getModulus(), p.getPublicExponent()), Base64.NO_WRAP)
                            + " SimpleTVLauncher\0").getBytes(StandardCharsets.UTF_8));
                } else throw new IOException("ADB: отладка не разрешена");
            }
        }

        String shell(String command) throws IOException {
            int local = ++stream;
            send(OPEN, local, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));
            java.io.ByteArrayOutputStream res = new java.io.ByteArrayOutputStream();
            while (true) {
                recv();
                if (arg1 != local) continue;        // запоздавший ответ прошлой команды
                if (cmd == WRTE) {
                    res.write(data);
                    send(OKAY, local, arg0, new byte[0]);
                } else if (cmd == CLSE) {
                    send(CLSE, local, arg0, new byte[0]);
                    return res.toString("UTF-8");
                }
            }
        }

        private void send(int c, int a0, int a1, byte[] d) throws IOException {
            int sum = 0;
            for (byte b : d) sum += b & 255;
            ByteBuffer m = ByteBuffer.allocate(24 + d.length).order(ByteOrder.LITTLE_ENDIAN);
            m.putInt(c).putInt(a0).putInt(a1).putInt(d.length).putInt(sum).putInt(~c).put(d);
            out.write(m.array());
            out.flush();
        }

        private void recv() throws IOException {
            byte[] h = new byte[24];
            in.readFully(h);
            ByteBuffer m = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            cmd = m.getInt();
            arg0 = m.getInt();
            arg1 = m.getInt();
            int n = m.getInt();
            if (n < 0 || n > 1 << 20) throw new IOException("ADB: длина " + n);
            data = new byte[n];
            in.readFully(data);
        }

        @Override public void close() throws IOException { socket.close(); }
    }

    /** Открытый ключ в том виде, в каком его ждёт adbd: длина в словах, -1/n[0], модуль, R² mod n, экспонента; всё little-endian. */
    static byte[] androidKey(BigInteger n, BigInteger e) {
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        BigInteger word = BigInteger.ONE.shiftLeft(32);
        b.putInt(64);
        b.putInt(word.subtract(n.mod(word).modInverse(word)).intValue());
        b.put(little(n));
        b.put(little(BigInteger.ONE.shiftLeft(4096).mod(n)));
        b.putInt(e.intValue());
        return b.array();
    }

    private static byte[] little(BigInteger v) {
        byte[] big = v.toByteArray(), r = new byte[256];
        for (int i = 0; i < 256 && i < big.length; i++) r[i] = big[big.length - 1 - i];
        return r;
    }

    private static void write(File f, byte[] b) throws IOException {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(b); }
    }

    private static byte[] read(File f) throws IOException {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[(int) r.length()];
            r.readFully(b);
            return b;
        }
    }
}

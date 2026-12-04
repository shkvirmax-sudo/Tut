package com.flipperphone;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.hardware.ConsumerIrManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.usb.UsbDevice;
import android.net.wifi.WifiManager;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.IsoDep;
import android.nfc.tech.MifareClassic;
import android.nfc.tech.MifareUltralight;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.nfc.tech.NfcA;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Розділи режиму «телефон»: лише те, що справді вміє апаратна частина телефона. */
final class PhoneScreens {
    private PhoneScreens() {}

    static List<Screen> all() {
        return Arrays.asList(Screen.sep("Працює"), nfc(), ir(), ble(), wifi(), usb(), sensors(),
                Screen.sep("Недоступно на телефоні"), unavailable());
    }

    static String hex(byte[] b) {
        if (b == null) return "—";
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02X", x));
        return sb.toString();
    }

    private static View unsupported(MainActivity a, String what, String how) {
        LinearLayout c = Ui.card(a, null);
        c.addView(Ui.text(a, "❌ " + what, 15, Ui.TXT, false));
        Ui.add(c, Ui.warn(a, how), 6);
        return c;
    }

    private static void vibrate(MainActivity a, long ms) {
        Vibrator v = (Vibrator) a.getSystemService(Context.VIBRATOR_SERVICE);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    // ---------- NFC ----------
    static Screen nfc() {
        return new Screen("nfc", "📶", "NFC", "Справжнє NFC телефона: UID, тип мітки, NDEF, дамп MIFARE Ultralight та MIFARE Classic (лише зі стандартними ключами), запис тексту. Клонувати захищені картки (банківські, проїзні) не можна.") {
            @Override View build(MainActivity a) {
                final NfcAdapter ad = NfcAdapter.getDefaultAdapter(a);
                if (ad == null) return unsupported(a, "На цьому пристрої немає NFC.", "Спробуйте інший телефон або режим Flipper Zero.");
                LinearLayout root = Ui.col(a);
                if (!ad.isEnabled()) {
                    LinearLayout c = Ui.card(a, null);
                    c.addView(Ui.text(a, "NFC вимкнено в налаштуваннях телефона.", 15, Ui.TXT, false));
                    Ui.addWrap(c, Ui.button(a, "Відкрити налаштування NFC", true, v -> a.startActivity(new Intent(Settings.ACTION_NFC_SETTINGS))), 8);
                    Ui.add(root, c, 0);
                    return root;
                }
                final Ui.Out out = Ui.out(a, 300);
                final TextView st = Ui.text(a, "Піднесіть мітку до задньої панелі телефона…", 14, Ui.MUT, false);
                final EditText text = Ui.input(a, "текст", "Привіт, Flipper Phone!");
                final CheckBox wm = Ui.check(a, "Режим запису: записати текст на наступну мітку");
                final boolean[] write = {false};
                final String[] txt = {text.getText().toString()};
                wm.setOnCheckedChangeListener((b, on) -> write[0] = on);
                text.addTextChangedListener(new TextWatcher() {
                    public void beforeTextChanged(CharSequence s, int i, int c, int d) {}
                    public void onTextChanged(CharSequence s, int i, int b, int c) { txt[0] = s.toString(); }
                    public void afterTextChanged(Editable e) {}
                });
                Bundle opts = new Bundle();
                opts.putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250);
                ad.enableReaderMode(a, tag -> {
                    final String res = write[0] ? writeText(tag, txt[0]) : describe(tag);
                    a.log("NFC: " + hex(tag.getId()));
                    a.ui(() -> { out.add(res + "\n" + "—".repeat(20) + "\n"); st.setText(write[0] ? "Запис завершено" : "Мітку прочитано"); vibrate(a, 60); });
                }, NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V, opts);
                onLeave = () -> { try { ad.disableReaderMode(a); } catch (Exception ignored) {} };
                LinearLayout c1 = Ui.card(a, "Читання");
                Ui.add(c1, st, 0);
                Ui.add(c1, out, 8);
                Ui.add(root, c1, 0);
                LinearLayout c2 = Ui.card(a, "Запис тексту (NDEF)");
                Ui.add(c2, text, 6);
                Ui.add(c2, wm, 4);
                Ui.add(c2, Ui.warn(a, "Запис перезаписує дані на мітці. Використовуйте власні NTAG/Ultralight."), 4);
                Ui.add(root, c2, 12);
                return root;
            }
        };
    }

    static String describe(Tag tag) {
        StringBuilder sb = new StringBuilder();
        sb.append("UID: ").append(hex(tag.getId())).append('\n');
        List<String> techs = new ArrayList<>();
        for (String t : tag.getTechList()) techs.add(t.replace("android.nfc.tech.", ""));
        sb.append("Технології: ").append(techs).append('\n');
        NfcA na = NfcA.get(tag);
        if (na != null) sb.append("ATQA: ").append(hex(na.getAtqa())).append("  SAK: ").append(String.format("0x%02X", na.getSak())).append('\n');
        IsoDep id = IsoDep.get(tag);
        if (id != null) sb.append("IsoDep: historical=").append(hex(id.getHistoricalBytes())).append(" hiLayer=").append(hex(id.getHiLayerResponse())).append('\n');
        Ndef nd = Ndef.get(tag);
        if (nd != null) {
            try {
                nd.connect();
                sb.append("NDEF: ").append(nd.getType()).append(", ").append(nd.getMaxSize()).append(" Б, ").append(nd.isWritable() ? "записувана" : "лише читання").append('\n');
                NdefMessage m = nd.getNdefMessage();
                if (m != null) for (NdefRecord r : m.getRecords()) sb.append("  • ").append(describeRecord(r)).append('\n');
                else sb.append("  (порожньо)\n");
            } catch (Exception e) { sb.append("NDEF: помилка ").append(e.getMessage()).append('\n'); }
            finally { try { nd.close(); } catch (Exception ignored) {} }
        }
        MifareUltralight mu = MifareUltralight.get(tag);
        if (mu != null) {
            try {
                mu.connect();
                sb.append("MIFARE Ultralight, дамп сторінок:\n");
                for (int p = 0; p < 64; p += 4) {
                    byte[] d;
                    try { d = mu.readPages(p); } catch (Exception e) { break; }
                    for (int i = 0; i + 3 < d.length && p + i / 4 < 64; i += 4) sb.append(String.format(Locale.ROOT, "  %02d: %s%n", p + i / 4, hex(Arrays.copyOfRange(d, i, i + 4))));
                }
            } catch (Exception e) { sb.append("Ultralight: ").append(e.getMessage()).append('\n'); }
            finally { try { mu.close(); } catch (Exception ignored) {} }
        }
        MifareClassic mc = MifareClassic.get(tag);
        if (mc != null) {
            try {
                mc.connect();
                sb.append("MIFARE Classic ").append(mc.getSize()).append(" Б, секторів: ").append(mc.getSectorCount()).append('\n');
                byte[][] keys = {MifareClassic.KEY_DEFAULT, MifareClassic.KEY_MIFARE_APPLICATION_DIRECTORY, MifareClassic.KEY_NFC_FORUM};
                for (int s = 0; s < mc.getSectorCount(); s++) {
                    boolean ok = false;
                    for (byte[] k : keys) { if (mc.authenticateSectorWithKeyA(s, k)) { ok = true; break; } }
                    if (!ok) { sb.append("  сектор ").append(s).append(": стандартні ключі не підійшли (захищено)\n"); continue; }
                    int b0 = mc.sectorToBlock(s);
                    for (int b = 0; b < mc.getBlockCountInSector(s); b++) sb.append(String.format(Locale.ROOT, "  %02d: %s%n", b0 + b, hex(mc.readBlock(b0 + b))));
                }
            } catch (Exception e) { sb.append("Classic: ").append(e.getMessage()).append('\n'); }
            finally { try { mc.close(); } catch (Exception ignored) {} }
        }
        return sb.toString().trim();
    }

    static String describeRecord(NdefRecord r) {
        byte[] pl = r.getPayload();
        try {
            if (r.getTnf() == NdefRecord.TNF_WELL_KNOWN && Arrays.equals(r.getType(), NdefRecord.RTD_TEXT) && pl.length > 0) {
                int lang = pl[0] & 0x3F;
                Charset cs = (pl[0] & 0x80) == 0 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16;
                return "text: " + new String(pl, 1 + lang, pl.length - 1 - lang, cs);
            }
            if (r.getTnf() == NdefRecord.TNF_WELL_KNOWN && Arrays.equals(r.getType(), NdefRecord.RTD_URI)) return "url: " + r.toUri();
        } catch (Exception ignored) {}
        return "тип " + new String(r.getType(), StandardCharsets.US_ASCII) + ", " + pl.length + " Б";
    }

    static String writeText(Tag tag, String text) {
        try {
            NdefMessage msg = new NdefMessage(NdefRecord.createTextRecord("uk", text));
            Ndef nd = Ndef.get(tag);
            if (nd != null) {
                nd.connect();
                try {
                    if (!nd.isWritable()) return "Мітка лише для читання.";
                    if (msg.toByteArray().length > nd.getMaxSize()) return "Текст не вміщається в мітку (" + nd.getMaxSize() + " Б).";
                    nd.writeNdefMessage(msg);
                } finally { nd.close(); }
                return "Записано ✓ «" + text + "»";
            }
            NdefFormatable nf = NdefFormatable.get(tag);
            if (nf != null) {
                nf.connect();
                try { nf.format(msg); } finally { nf.close(); }
                return "Мітку відформатовано й записано ✓ «" + text + "»";
            }
            return "Ця мітка не підтримує NDEF.";
        } catch (Exception e) { return "Помилка запису: " + e.getMessage(); }
    }

    // ---------- ІЧ ----------
    static Screen ir() {
        return new Screen("ir", "🔆", "Інфрачервоний", "ІЧ-передавач телефона (є не в усіх моделях). Приймати/запам’ятовувати сигнали телефон не може — немає ІЧ-приймача.") {
            @Override View build(MainActivity a) {
                final ConsumerIrManager ir = (ConsumerIrManager) a.getSystemService(Context.CONSUMER_IR_SERVICE);
                if (ir == null || !ir.hasIrEmitter())
                    return unsupported(a, "У цьому телефоні немає ІЧ-передавача.", "Він є, наприклад, у деяких Xiaomi, Huawei/Honor та старіших Samsung. Альтернатива — режим Flipper Zero.");
                LinearLayout root = Ui.col(a);
                final Ui.Out out = Ui.out(a, 120);
                final Spinner proto = FlipperScreens.spinner(a, Arrays.asList(IrEncoder.PROTOCOLS));
                final EditText addr = Ui.input(a, "hex", "04"), cmd = Ui.input(a, "hex", "08");
                java.util.function.BiConsumer<String, int[]> send = (p, ac) -> {
                    try {
                        IrEncoder.Signal s = IrEncoder.encode(p, ac[0], ac[1]);
                        ir.transmit(s.freq, s.pattern);
                        out.add("TX " + p + " addr=0x" + Integer.toHexString(ac[0]).toUpperCase() + " cmd=0x" + Integer.toHexString(ac[1]).toUpperCase() + " @" + s.freq + " Гц\n");
                        a.log("IR " + p + " " + Integer.toHexString(ac[0]) + "/" + Integer.toHexString(ac[1]));
                    } catch (IllegalArgumentException e) { out.add("Помилка: " + e.getMessage() + "\n"); }
                };
                LinearLayout c1 = Ui.card(a, "Передати команду");
                Ui.add(c1, Ui.flow(a, FlipperScreens.labeled(a, "Протокол", proto), FlipperScreens.labeled(a, "Адреса (hex)", addr), FlipperScreens.labeled(a, "Команда (hex)", cmd),
                        Ui.button(a, "Передати", true, v -> {
                            try {
                                send.accept((String) proto.getSelectedItem(), new int[]{Integer.parseInt(addr.getText().toString().trim(), 16), Integer.parseInt(cmd.getText().toString().trim(), 16)});
                            } catch (NumberFormatException e) { out.add("Адреса й команда — числа в hex.\n"); }
                        })), 8);
                Ui.add(root, c1, 0);
                final Object[][] presets = {
                        {"LG: Power", "NEC", 0x04, 0x08}, {"LG: Vol+", "NEC", 0x04, 0x02}, {"LG: Vol−", "NEC", 0x04, 0x03}, {"LG: Mute", "NEC", 0x04, 0x09},
                        {"Samsung: Power", "Samsung32", 0x07, 0x02}, {"Samsung: Vol+", "Samsung32", 0x07, 0x07}, {"Samsung: Vol−", "Samsung32", 0x07, 0x0B}, {"Samsung: Mute", "Samsung32", 0x07, 0x0F},
                        {"Sony: Power", "SIRC12", 0x01, 0x15}, {"Sony: Vol+", "SIRC12", 0x01, 0x12}, {"Sony: Vol−", "SIRC12", 0x01, 0x13}, {"Sony: Mute", "SIRC12", 0x01, 0x14},
                        {"Philips: Power", "RC5", 0x00, 0x0C}, {"Philips: Vol+", "RC5", 0x00, 0x10}, {"Philips: Vol−", "RC5", 0x00, 0x11}, {"Philips: Mute", "RC5", 0x00, 0x0D}};
                Ui.Flow chips = new Ui.Flow(a);
                for (Object[] pr : presets)
                    chips.addView(FlipperScreens.chip(a, (String) pr[0], v -> send.accept((String) pr[1], new int[]{(Integer) pr[2], (Integer) pr[3]})), new ViewGroup.LayoutParams(-2, -2));
                LinearLayout c2 = Ui.card(a, "Типові коди ТВ");
                Ui.add(c2, Ui.warn(a, "Коди залежать від моделі: на деяких телевізорах вони не спрацюють."), 4);
                Ui.add(c2, chips, 8);
                Ui.add(root, c2, 12);
                LinearLayout c3 = Ui.card(a, "Журнал передачі");
                Ui.add(c3, out, 6);
                Ui.add(root, c3, 12);
                return root;
            }
        };
    }

    // ---------- Bluetooth LE ----------
    static Screen ble() {
        return new Screen("ble", "🔷", "Bluetooth LE", "Фонове сканування BLE-пристроїв поруч: назва, адреса, сила сигналу, виробник, сервіси.") {
            @Override View build(MainActivity a) {
                BluetoothManager bm = (BluetoothManager) a.getSystemService(Context.BLUETOOTH_SERVICE);
                final BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
                if (ad == null) return unsupported(a, "У цьому пристрої немає Bluetooth.", "");
                LinearLayout root = Ui.col(a);
                if (!ad.isEnabled()) { Ui.add(root, unsupported(a, "Bluetooth вимкнено.", "Увімкніть його в налаштуваннях і поверніться."), 0); return root; }
                final Ui.Out out = Ui.out(a, 420);
                final Map<String, String[]> devs = new HashMap<>();     // адреса -> {рядок опису, rssi}
                final Handler h = new Handler(Looper.getMainLooper());
                final boolean[] scanning = {false};
                final ScanCallback cb = new ScanCallback() {
                    @Override public void onScanResult(int type, ScanResult r) {
                        ScanRecord rec = r.getScanRecord();
                        String name = rec != null && rec.getDeviceName() != null ? rec.getDeviceName() : "(без імені)";
                        StringBuilder sb = new StringBuilder();
                        sb.append(name).append("  ").append(r.getDevice().getAddress()).append("  ").append(r.getRssi()).append(" dBm");
                        if (rec != null) {
                            SparseArray<byte[]> md = rec.getManufacturerSpecificData();
                            if (md != null && md.size() > 0) sb.append("\n    виробник: ").append(company(md.keyAt(0))).append(" (0x").append(Integer.toHexString(md.keyAt(0))).append(")");
                            if (rec.getServiceUuids() != null && !rec.getServiceUuids().isEmpty()) sb.append("\n    сервіси: ").append(rec.getServiceUuids());
                        }
                        devs.put(r.getDevice().getAddress(), new String[]{sb.toString(), String.valueOf(r.getRssi())});
                    }
                };
                final Runnable refresh = new Runnable() {
                    @Override public void run() {
                        List<String[]> l = new ArrayList<>(devs.values());
                        Collections.sort(l, (x, y) -> Integer.parseInt(y[1]) - Integer.parseInt(x[1]));
                        StringBuilder sb = new StringBuilder("Знайдено: " + l.size() + "\n\n");
                        for (String[] e : l) sb.append(e[0]).append("\n");
                        out.set(sb.toString());
                        if (scanning[0]) h.postDelayed(this, 800);
                    }
                };
                final Runnable stop = () -> {
                    if (!scanning[0]) return;
                    scanning[0] = false;
                    try { BluetoothLeScanner s = ad.getBluetoothLeScanner(); if (s != null) s.stopScan(cb); } catch (SecurityException ignored) {}
                };
                onLeave = () -> { stop.run(); h.removeCallbacksAndMessages(null); };
                final String[] perms = Build.VERSION.SDK_INT >= 31 ? new String[]{Manifest.permission.BLUETOOTH_SCAN} : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
                LinearLayout c = Ui.card(a, null);
                Ui.add(c, Ui.flow(a,
                        Ui.button(a, "Сканувати", true, v -> a.requestPerms(perms, () -> {
                            if (scanning[0]) return;
                            BluetoothLeScanner s = ad.getBluetoothLeScanner();
                            if (s == null) { out.set("Сканер BLE недоступний."); return; }
                            devs.clear(); scanning[0] = true;
                            try { s.startScan(cb); } catch (SecurityException e) { scanning[0] = false; out.set("Немає дозволу: " + e.getMessage()); return; }
                            a.log("BLE: сканування");
                            refresh.run();
                        })),
                        Ui.button(a, "Стоп", false, v -> stop.run())), 0);
                Ui.add(c, Ui.warn(a, "На Android до 12 для сканування потрібні дозвіл «Місцезнаходження» та увімкнені служби геолокації."), 8);
                Ui.add(c, out, 8);
                Ui.add(root, c, 0);
                return root;
            }
        };
    }

    static String company(int id) {
        switch (id) {
            case 0x004C: return "Apple";
            case 0x0006: return "Microsoft";
            case 0x00E0: return "Google";
            case 0x0075: return "Samsung";
            case 0x0059: return "Nordic Semiconductor";
            case 0x02E5: return "Espressif";
            case 0x0157: return "Huami/Xiaomi";
            case 0x0087: return "Garmin";
            default: return "невідомо";
        }
    }

    // ---------- Wi-Fi ----------
    static Screen wifi() {
        return new Screen("wifi", "📶", "Wi-Fi сканер", "Мережі поруч: назва, BSSID, канал, сила сигналу, захист. Android обмежує частоту сканування (кілька разів на 2 хвилини).") {
            @Override View build(MainActivity a) {
                final WifiManager wm = (WifiManager) a.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm == null) return unsupported(a, "Wi-Fi недоступний.", "");
                LinearLayout root = Ui.col(a);
                final Ui.Out out = Ui.out(a, 420);
                final BroadcastReceiver rx = new BroadcastReceiver() {
                    @Override public void onReceive(Context c, Intent i) { show(wm, out); }
                };
                IntentFilter f = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
                if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED); else a.registerReceiver(rx, f);
                onLeave = () -> { try { a.unregisterReceiver(rx); } catch (Exception ignored) {} };
                LinearLayout c = Ui.card(a, null);
                Ui.addWrap(c, Ui.button(a, "Сканувати", true, v -> a.requestPerms(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, () -> {
                    if (!wm.isWifiEnabled()) { out.set("Wi-Fi вимкнено."); return; }
                    boolean started = wm.startScan();
                    a.log("Wi-Fi: сканування " + (started ? "запущено" : "відхилено системою (ліміт)"));
                    show(wm, out);
                    if (!started) out.add("\n(Система обмежила нове сканування — показано останні результати.)");
                })), 0);
                Ui.add(c, Ui.warn(a, "Потрібні дозвіл «Місцезнаходження» та увімкнені служби геолокації."), 8);
                Ui.add(c, out, 8);
                Ui.add(root, c, 0);
                return root;
            }
        };
    }

    static void show(WifiManager wm, Ui.Out out) {
        List<android.net.wifi.ScanResult> l;
        try { l = new ArrayList<>(wm.getScanResults()); } catch (SecurityException e) { out.set("Немає дозволу на геолокацію."); return; }
        Collections.sort(l, (x, y) -> y.level - x.level);
        StringBuilder sb = new StringBuilder("Мереж: " + l.size() + "\n\n");
        for (android.net.wifi.ScanResult r : l) {
            int ch = r.frequency >= 5000 ? (r.frequency - 5000) / 5 : r.frequency == 2484 ? 14 : (r.frequency - 2407) / 5;
            sb.append(r.SSID == null || r.SSID.isEmpty() ? "<прихована>" : r.SSID).append("\n    ")
                    .append(r.BSSID).append("  ").append(r.level).append(" dBm  ").append(r.frequency).append(" МГц (к. ").append(ch).append(")\n    ")
                    .append(r.capabilities).append('\n');
        }
        out.set(sb.toString());
    }

    // ---------- USB-Serial ----------
    static Screen usb() {
        return new Screen("ser", "🔌", "USB-Serial", "Підключіть через USB (OTG) плату з нативним USB (Arduino Leonardo/Uno R4, RP2040, ESP32-S2/S3 тощо) і спілкуйтесь із нею. Так телефон отримує «GPIO» та додаткове залізо. Плати з мостами CP210x/CH340/FTDI не підтримуються.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                final Ui.Out out = Ui.out(a, 320);
                final TextView st = Ui.text(a, "Відключено", 14, Ui.MUT, false);
                final Spinner baud = FlipperScreens.spinner(a, Arrays.asList("9600", "19200", "57600", "115200", "230400", "921600"));
                baud.setSelection(3);
                final Ui.Flow devChips = new Ui.Flow(a);
                final UsbSerial ser = a.rawSerial;
                ser.listener = new UsbSerial.Listener() {
                    @Override public void onData(String s) { a.ui(() -> out.add(s)); }
                    @Override public void onLost() { a.ui(() -> { st.setText("Відключено (пристрій зник)"); st.setTextColor(Ui.BAD); }); }
                };
                Runnable scan = () -> {
                    devChips.removeAllViews();
                    List<UsbDevice> ds = UsbSerial.cdcDevices(a);
                    if (ds.isEmpty()) devChips.addView(Ui.muted(a, "CDC-пристроїв не знайдено. Підключіть плату через OTG."), new ViewGroup.LayoutParams(-2, -2));
                    for (UsbDevice d : ds) {
                        String name = String.format(Locale.ROOT, "%04X:%04X %s", d.getVendorId(), d.getProductId(), d.getProductName() == null ? "" : d.getProductName());
                        devChips.addView(FlipperScreens.chip(a, name, v -> a.requestUsb(d, ok -> {
                            if (!ok) { st.setText("Дозвіл USB відхилено"); st.setTextColor(Ui.BAD); return; }
                            new Thread(() -> {
                                try {
                                    ser.open(d, Integer.parseInt((String) baud.getSelectedItem()));
                                    a.ui(() -> { st.setText("Підключено: " + name); st.setTextColor(Ui.OK); });
                                    a.log("Serial: підключено " + name);
                                } catch (Exception e) { a.ui(() -> { st.setText("Помилка: " + e.getMessage()); st.setTextColor(Ui.BAD); }); }
                            }).start();
                        })), new ViewGroup.LayoutParams(-2, -2));
                    }
                };
                final EditText inp = Ui.input(a, "надіслати…", "");
                final Spinner nl = FlipperScreens.spinner(a, Arrays.asList("\\n", "\\r\\n", "\\r", "без"));
                Runnable send = () -> {
                    String t = inp.getText().toString();
                    String end = new String[]{"\n", "\r\n", "\r", ""}[nl.getSelectedItemPosition()];
                    if (!ser.isOpen()) { st.setText("Спершу підключіть порт"); return; }
                    new Thread(() -> {
                        try { ser.write(t + end); a.ui(() -> { out.add("» " + t + "\n"); inp.setText(""); }); }
                        catch (Exception e) { a.ui(() -> st.setText("Помилка запису: " + e.getMessage())); }
                    }).start();
                };
                onLeave = () -> { ser.listener = null; ser.close(); };
                LinearLayout c1 = Ui.card(a, "Порт");
                Ui.add(c1, Ui.flow(a, FlipperScreens.labeled(a, "Швидкість", baud), Ui.button(a, "Оновити список", false, v -> scan.run()),
                        Ui.button(a, "Відключити", false, v -> { ser.close(); st.setText("Відключено"); st.setTextColor(Ui.MUT); })), 8);
                Ui.add(c1, devChips, 8);
                Ui.add(c1, st, 8);
                Ui.add(root, c1, 0);
                LinearLayout c2 = Ui.card(a, "Термінал");
                Ui.add(c2, out, 6);
                LinearLayout line = new LinearLayout(a);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.addView(inp, new LinearLayout.LayoutParams(0, -2, 1));
                line.addView(nl);
                line.addView(Ui.button(a, "Надіслати", true, v -> send.run()));
                Ui.add(c2, line, 8);
                Ui.add(root, c2, 12);
                scan.run();
                return root;
            }
        };
    }

    // ---------- Датчики ----------
    static final class MagChart extends View {
        private final float[] hist = new float[120];
        private int n;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        MagChart(Context c) {
            super(c);
            p.setColor(Ui.ACC); p.setStrokeWidth(Ui.dp(c, 2)); p.setStyle(Paint.Style.STROKE);
            setBackground(Ui.box(c, 0xFF0B0C0E, Ui.LINE, 8));
        }

        void push(float v) {
            if (n < hist.length) hist[n++] = v;
            else { System.arraycopy(hist, 1, hist, 0, hist.length - 1); hist[hist.length - 1] = v; }
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            if (n < 2) return;
            float max = 120;
            for (int i = 0; i < n; i++) max = Math.max(max, hist[i]);
            float w = getWidth(), h = getHeight();
            for (int i = 1; i < n; i++)
                c.drawLine((i - 1) * w / (hist.length - 1), h - 6 - hist[i - 1] / max * (h - 12), i * w / (hist.length - 1), h - 6 - hist[i] / max * (h - 12), p);
        }
    }

    static Screen sensors() {
        return new Screen("sens", "🧲", "Магнітометр і вібро", "Справжній датчик магнітного поля телефона: реагує на метал, магніти, електроніку поруч. Норма ≈ 25–65 мкТл.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                final SensorManager sm = (SensorManager) a.getSystemService(Context.SENSOR_SERVICE);
                final Sensor mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
                final TextView val = Ui.text(a, "— мкТл", 24, Ui.TXT, true);
                final MagChart chart = new MagChart(a);
                LinearLayout c1 = Ui.card(a, "Магнітне поле");
                if (mag == null) {
                    Ui.add(c1, Ui.warn(a, "У телефоні немає магнітометра."), 4);
                } else {
                    final SensorEventListener l = new SensorEventListener() {
                        @Override public void onSensorChanged(SensorEvent e) {
                            float m = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
                            val.setText(String.format(Locale.ROOT, "%.1f мкТл", m));
                            chart.push(m);
                        }
                        @Override public void onAccuracyChanged(Sensor s, int acc) {}
                    };
                    sm.registerListener(l, mag, SensorManager.SENSOR_DELAY_UI);
                    onLeave = () -> sm.unregisterListener(l);
                    Ui.add(c1, val, 4);
                    Ui.add(c1, chart, 8);
                    c1.getChildAt(c1.getChildCount() - 1).setLayoutParams(Ui.lp(-1, Ui.dp(a, 130), 8, a));
                }
                Ui.add(root, c1, 0);
                LinearLayout c2 = Ui.card(a, "Вібро");
                Ui.addWrap(c2, Ui.button(a, "Вібрувати", false, v -> {
                    Vibrator vb = (Vibrator) a.getSystemService(Context.VIBRATOR_SERVICE);
                    if (vb == null || !vb.hasVibrator()) { a.log("Вібромотора немає"); return; }
                    vb.vibrate(VibrationEffect.createWaveform(new long[]{0, 200, 100, 200}, -1));
                }), 8);
                Ui.add(root, c2, 12);
                return root;
            }
        };
    }

    // ---------- Що недоступно ----------
    static Screen unavailable() {
        return new Screen("na", "🚫", "Чого немає", "Це не «демо» — це реальні фізичні й системні межі телефона. Що робити замість:") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                String[][] rows = {
                        {"Sub-GHz радіо", "У телефоні немає приймача-передавача на 300–928 МГц.", "Режим «Flipper Zero» або RTL-SDR (прийом) через ПК."},
                        {"RFID 125 кГц", "Немає відповідної антени.", "Flipper Zero або USB-зчитувач."},
                        {"iButton / 1-Wire", "Немає контактів зчитування.", "Flipper Zero."},
                        {"ІЧ-приймач", "Телефони не мають ІЧ-приймача (лише передавач, і не всі), тому навчання пультів неможливе.", "Flipper Zero."},
                        {"GPIO-виводи", "Немає виводів.", "Плата з нативним USB — розділ «USB-Serial»."},
                        {"Емуляція чужих карток", "ОС не дозволяє підміняти UID, а захищені картки шифровані. Читання захищених секторів без ключів неможливе.", "Flipper (лише для власних карток)."},
                        {"Wi-Fi монітор / ін’єкції", "Драйвери телефонів не дають цього режиму.", "Окрема плата (ESP32) через «USB-Serial»."}};
                LinearLayout c = Ui.card(a, null);
                for (String[] r : rows) {
                    c.addView(Ui.text(a, r[0], 15, Ui.TXT, true), Ui.lp(-1, -2, 10, a));
                    c.addView(Ui.muted(a, r[1]));
                    c.addView(Ui.warn(a, "→ " + r[2]));
                }
                Ui.add(root, c, 0);
                Ui.addWrap(root, Ui.button(a, "Перейти в режим Flipper Zero", true, v -> a.setMode("flipper")), 12);
                return root;
            }
        };
    }
}

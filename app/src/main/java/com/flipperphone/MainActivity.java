package com.flipperphone;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public class MainActivity extends Activity {
    static final String ACTION_USB_PERMISSION = "com.flipperphone.USB_PERMISSION";
    static final int REQ_PERMS = 77;

    UsbSerial flipperSerial;
    FlipperCli cli;
    UsbSerial rawSerial;

    private SharedPreferences prefs;
    private String mode;
    private Screen current;
    private List<Screen> screens = new ArrayList<>();

    private LinearLayout root, nav, content_;
    private FrameLayout content;
    private Ui.Out logOut;
    private TextView modeBadge, linkBadge;
    private Button btnLink, btnMode;
    private LinearLayout startView, appView;

    private Consumer<Boolean> usbCb;
    private Runnable permOk;

    private final BroadcastReceiver usbRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String act = i.getAction();
            UsbDevice d = i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (ACTION_USB_PERMISSION.equals(act)) {
                boolean g = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                Consumer<Boolean> cb = usbCb; usbCb = null;
                if (cb != null) cb.accept(g);
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(act) && d != null) {
                if (flipperSerial != null && flipperSerial.device != null && flipperSerial.device.getDeviceName().equals(d.getDeviceName())) onFlipperLost();
                if (rawSerial != null && rawSerial.device != null && rawSerial.device.getDeviceName().equals(d.getDeviceName())) { rawSerial.close(); log("USB-порт відключено"); }
            }
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("fp", MODE_PRIVATE);
        mode = prefs.getString("mode", null);
        rawSerial = new UsbSerial(this);
        IntentFilter f = new IntentFilter();
        f.addAction(ACTION_USB_PERMISSION);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbRx, f, Context.RECEIVER_NOT_EXPORTED); else registerReceiver(usbRx, f);
        buildFrame();
        render();
        handleIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handleIntent(i); }

    private void handleIntent(Intent i) {
        if (i != null && UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(i.getAction()) && "flipper".equals(mode) && !flipperConnected()) connectFlipper(null);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(usbRx); } catch (Exception ignored) {}
        if (current != null && current.onLeave != null) current.onLeave.run();
        if (cli != null) cli.shutdown();
        if (flipperSerial != null) flipperSerial.close();
        rawSerial.close();
    }

    // ---------- допоміжне ----------
    void ui(Runnable r) { runOnUiThread(r); }

    void log(String m) {
        final String line = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date()) + "  " + m + "\n";
        ui(() -> { if (logOut != null) logOut.add(line); });
    }

    boolean flipperConnected() { return cli != null && cli.isOpen(); }

    void requestPerms(String[] perms, Runnable ok) {
        List<String> need = new ArrayList<>();
        for (String p : perms) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        if (need.isEmpty()) { ok.run(); return; }
        permOk = ok;
        requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code != REQ_PERMS) return;
        boolean all = res.length > 0;
        for (int r : res) if (r != PackageManager.PERMISSION_GRANTED) all = false;
        Runnable r = permOk; permOk = null;
        if (all && r != null) r.run(); else log("Дозвіл не надано — функція недоступна");
    }

    void requestUsb(UsbDevice d, Consumer<Boolean> cb) {
        UsbManager m = (UsbManager) getSystemService(USB_SERVICE);
        if (m.hasPermission(d)) { cb.accept(true); return; }
        usbCb = cb;
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        Intent in = new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName());
        m.requestPermission(d, PendingIntent.getBroadcast(this, 0, in, flags));
    }

    // ---------- Flipper ----------
    void connectFlipper(Runnable done) {
        UsbDevice d = UsbSerial.findFlipper(this);
        if (d == null) { log("Flipper не знайдено. Підключіть його USB-кабелем (на телефоні — через OTG)."); if (done != null) done.run(); return; }
        requestUsb(d, granted -> {
            if (!granted) { log("Дозвіл USB відхилено"); if (done != null) done.run(); return; }
            new Thread(() -> {
                try {
                    if (cli != null) cli.shutdown();
                    if (flipperSerial != null) flipperSerial.close();
                    flipperSerial = new UsbSerial(this);
                    flipperSerial.open(d, 230400);
                    final FlipperCli c = new FlipperCli(flipperSerial);
                    cli = c;
                    c.onLost = this::onFlipperLost;
                    final boolean[] ok = {false};
                    final Object w = new Object();
                    c.submit(() -> { ok[0] = c.handshake(); synchronized (w) { w.notifyAll(); } });
                    synchronized (w) { w.wait(6000); }
                    if (!ok[0]) {
                        log("Flipper не відповів. Закрийте qFlipper/lab.flipper.net, відкрийте головний екран Flipper і спробуйте знову.");
                        c.shutdown(); flipperSerial.close(); cli = null;
                    } else log("Flipper підключено");
                } catch (Exception e) {
                    log("Підключення: " + e.getMessage());
                    cli = null;
                }
                ui(() -> { updateLink(); reopen(); if (done != null) done.run(); });
            }, "flipper-connect").start();
        });
    }

    void disconnectFlipper() {
        if (cli != null) cli.shutdown();
        if (flipperSerial != null) flipperSerial.close();
        cli = null;
        log("Flipper відключено");
        updateLink(); reopen();
    }

    private void onFlipperLost() {
        log("Flipper: з’єднання втрачено");
        cli = null;
        ui(() -> { updateLink(); reopen(); });
    }

    // ---------- інтерфейс ----------
    private void buildFrame() {
        root = Ui.col(this);
        root.setBackgroundColor(Ui.BG);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        TextView logo = Ui.text(this, "Flipper Phone", 18, Ui.TXT, true);
        top.addView(logo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        btnLink = Ui.button(this, "Підключити", true, v -> { if (flipperConnected()) disconnectFlipper(); else connectFlipper(null); });
        btnMode = Ui.button(this, "Режим", false, v -> { setMode(null); });
        top.addView(btnLink); Ui.addWrap(top, btnMode, 0);
        ((LinearLayout.LayoutParams) btnMode.getLayoutParams()).leftMargin = Ui.dp(this, 8);

        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 6));
        modeBadge = Ui.text(this, "", 12, Ui.ACC, false);
        linkBadge = Ui.text(this, "", 12, Ui.MUT, false);
        badges.addView(modeBadge); Ui.addWrap(badges, linkBadge, 0);
        ((LinearLayout.LayoutParams) linkBadge.getLayoutParams()).leftMargin = Ui.dp(this, 12);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), Ui.dp(this, 6));
        hs.addView(nav);

        content = new FrameLayout(this);
        logOut = Ui.out(this, 90);

        root.addView(top);
        root.addView(badges);
        root.addView(hs);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 8));
        root.addView(logOut, lp);
        setContentView(root);
    }

    void setMode(String m) {
        if (current != null && current.onLeave != null) current.onLeave.run();
        current = null;
        mode = m;
        prefs.edit().putString("mode", m).apply();
        if (m == null) { if (cli != null) disconnectFlipper(); rawSerial.close(); }
        render();
    }

    private void render() {
        boolean start = mode == null;
        nav.removeAllViews();
        content.removeAllViews();
        btnLink.setVisibility(!start && "flipper".equals(mode) ? View.VISIBLE : View.GONE);
        btnMode.setVisibility(start ? View.GONE : View.VISIBLE);
        modeBadge.setText(start ? "" : ("flipper".equals(mode) ? "Режим: Flipper Zero" : "Режим: телефон"));
        linkBadge.setVisibility("flipper".equals(mode) ? View.VISIBLE : View.GONE);
        if (start) { content.addView(buildStart()); return; }
        screens = "flipper".equals(mode) ? FlipperScreens.all() : PhoneScreens.all();
        updateLink();
        for (final Screen s : screens) {
            if (s.id == null) continue;
            Button b = Ui.button(this, s.icon + " " + s.title, false, v -> open(s));
            b.setTag(s.id);
            nav.addView(b);
            ((LinearLayout.LayoutParams) b.getLayoutParams()).rightMargin = Ui.dp(this, 6);
        }
        for (Screen s : screens) if (s.id != null) { open(s); break; }
    }

    private void updateLink() {
        boolean c = flipperConnected();
        linkBadge.setText(c ? "Flipper: підключено" : "Flipper: не підключено");
        linkBadge.setTextColor(c ? Ui.OK : Ui.MUT);
        btnLink.setText(c ? "Відключити" : "Підключити Flipper");
    }

    /** Перемалювати поточний розділ (наприклад, після підключення Flipper). */
    void reopen() { if (current != null && mode != null) open(current); }

    void open(Screen s) {
        if (current != null && current.onLeave != null) { current.onLeave.run(); current.onLeave = null; }
        current = s;
        for (int i = 0; i < nav.getChildCount(); i++) {
            View v = nav.getChildAt(i);
            boolean on = s.id != null && s.id.equals(v.getTag());
            ((Button) v).setBackground(Ui.box(this, on ? 0xFF2E2A22 : Ui.BTN, on ? Ui.ACC : 0xFF373A42, 10));
            ((Button) v).setTextColor(on ? Ui.ACC : Ui.TXT);
        }
        LinearLayout page = Ui.col(this);
        page.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 16));
        page.addView(Ui.text(this, s.icon + " " + s.title, 20, Ui.TXT, true));
        if (s.sub != null && !s.sub.isEmpty()) Ui.add(page, Ui.muted(this, s.sub), 4);
        View body = s.build(this);
        if (body != null) Ui.add(page, body, 12);
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(false);
        sv.addView(page);
        content.removeAllViews();
        content.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Показує карточку «підключіть Flipper», якщо його немає. true — можна працювати. */
    boolean requireFlipper(LinearLayout parent) {
        if (flipperConnected()) return true;
        LinearLayout c = Ui.card(this, null);
        c.addView(Ui.text(this, "Спершу підключіть Flipper Zero USB-кабелем (кабель має передавати дані). На телефоні потрібен OTG-перехідник.", 15, Ui.TXT, false));
        Ui.addWrap(c, Ui.button(this, "Підключити Flipper", true, v -> connectFlipper(null)), 10);
        Ui.add(c, Ui.warn(this, "Закрийте qFlipper та lab.flipper.net — вони займають порт. Якщо Flipper не відповідає, закрийте на ньому додаток, що використовує USB."), 8);
        Ui.add(parent, c, 0);
        return false;
    }

    private View buildStart() {
        LinearLayout v = Ui.col(this);
        v.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        v.addView(Ui.text(this, "Оберіть режим", 24, Ui.TXT, true));
        Ui.add(v, Ui.muted(this, "Тут немає демо-імітацій: кожна кнопка або виконує справжню дію, або чесно пише, що в цьому режимі її неможливо виконати."), 4);
        Ui.add(v, modeCard("🐬  У мене є Flipper Zero",
                "Підключаєте Flipper USB-кабелем — застосунок стає його розширенням.\n• Інформація про пристрій і батарею\n• Дистанційне керування й запуск додатків\n• Sub-GHz, ІЧ, RFID 125 кГц, 1-Wire, GPIO\n• Файли на SD-карті, термінал CLI", "flipper"), 16);
        Ui.add(v, modeCard("📱  Flipper немає — лише телефон",
                "Тільки те, що реально вміє цей телефон.\n• NFC: читання/запис міток, дамп MIFARE зі стандартними ключами\n• ІЧ-передавач (якщо є в телефоні)\n• Bluetooth LE та Wi-Fi сканери\n• USB-Serial, магнітометр, вібро", "phone"), 12);
        return v;
    }

    private View modeCard(String title, String body, final String m) {
        LinearLayout c = Ui.card(this, null);
        c.addView(Ui.text(this, title, 19, Ui.TXT, true));
        Ui.add(c, Ui.muted(this, body), 8);
        Ui.addWrap(c, Ui.button(this, "Обрати →", true, v -> setMode(m)), 10);
        return c;
    }
}

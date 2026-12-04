package com.flipperphone;

import android.content.Context;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** USB CDC-ACM (віртуальний COM-порт): Flipper Zero, Arduino Leonardo/Uno R4, RP2040, ESP32-S2/S3 тощо. */
final class UsbSerial implements SerialPort {
    interface Listener { void onData(String s); void onLost(); }

    static final int FLIPPER_VID = 0x0483, FLIPPER_PID = 0x5740;

    private final UsbManager mgr;
    private UsbDeviceConnection conn;
    private UsbInterface ctrlIf, dataIf;
    private UsbEndpoint in, out;
    private volatile boolean running;
    private Thread reader;
    volatile Listener listener;
    UsbDevice device;

    UsbSerial(Context c) { mgr = (UsbManager) c.getSystemService(Context.USB_SERVICE); }

    static boolean isCdc(UsbDevice d) {
        for (int i = 0; i < d.getInterfaceCount(); i++) if (d.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA) return true;
        return false;
    }

    static List<UsbDevice> cdcDevices(Context c) {
        UsbManager m = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        List<UsbDevice> r = new ArrayList<>();
        for (UsbDevice d : m.getDeviceList().values()) if (isCdc(d)) r.add(d);
        return r;
    }

    static UsbDevice findFlipper(Context c) {
        UsbManager m = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        for (UsbDevice d : m.getDeviceList().values()) if (d.getVendorId() == FLIPPER_VID && d.getProductId() == FLIPPER_PID) return d;
        return null;
    }

    @Override public boolean isOpen() { return conn != null && running; }
    @Override public void setListener(Listener l) { listener = l; }

    void open(UsbDevice d, int baud) throws IOException {
        close();
        UsbInterface c = null, dt = null;
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface it = d.getInterface(i);
            if (it.getInterfaceClass() == UsbConstants.USB_CLASS_COMM) c = it;
            else if (it.getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA) dt = it;
        }
        if (dt == null) throw new IOException("Пристрій не є USB CDC-ACM (віртуальним COM-портом)");
        UsbEndpoint ei = null, eo = null;
        for (int i = 0; i < dt.getEndpointCount(); i++) {
            UsbEndpoint e = dt.getEndpoint(i);
            if (e.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (e.getDirection() == UsbConstants.USB_DIR_IN) ei = e; else eo = e;
        }
        if (ei == null || eo == null) throw new IOException("Не знайдено bulk-ендпоінти");
        UsbDeviceConnection cn = mgr.openDevice(d);
        if (cn == null) throw new IOException("Не вдалося відкрити пристрій (немає дозволу?)");
        if (c != null) cn.claimInterface(c, true);
        if (!cn.claimInterface(dt, true)) { cn.close(); throw new IOException("Інтерфейс зайнятий іншою програмою"); }
        int ci = c != null ? c.getId() : 0;
        byte[] lc = new byte[]{(byte) baud, (byte) (baud >> 8), (byte) (baud >> 16), (byte) (baud >> 24), 0, 0, 8};
        cn.controlTransfer(0x21, 0x20, 0, ci, lc, 7, 500);   // SET_LINE_CODING
        cn.controlTransfer(0x21, 0x22, 0x03, ci, null, 0, 500); // SET_CONTROL_LINE_STATE: DTR+RTS
        conn = cn; ctrlIf = c; dataIf = dt; in = ei; out = eo; device = d;
        running = true;
        final UsbDeviceConnection fc = cn; final UsbEndpoint fin = ei;
        reader = new Thread(() -> readLoop(fc, fin), "usb-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private void readLoop(UsbDeviceConnection cn, UsbEndpoint ep) {
        byte[] buf = new byte[4096];
        ByteBuffer carry = ByteBuffer.allocate(8192);
        CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE);
        int failures = 0;
        while (running) {
            int n = cn.bulkTransfer(ep, buf, buf.length, 200);
            if (n > 0) {
                failures = 0;
                carry.put(buf, 0, n); carry.flip();
                CharBuffer cb = CharBuffer.allocate(n * 2 + 8);
                dec.decode(carry, cb, false);
                carry.compact();
                cb.flip();
                Listener l = listener;
                if (l != null && cb.length() > 0) l.onData(cb.toString());
            } else if (n < 0) {
                // таймаут теж повертає -1; перевіряємо, чи пристрій ще живий
                if (++failures > 25 && mgr.getDeviceList().get(device.getDeviceName()) == null) break;
            }
        }
        boolean wasRunning = running;
        running = false;
        if (wasRunning) { Listener l = listener; if (l != null) l.onLost(); }
    }

    @Override public void write(String s) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        UsbDeviceConnection cn = conn; UsbEndpoint o = out;
        if (cn == null || o == null) throw new IOException("Порт закритий");
        int off = 0;
        while (off < b.length) {
            int len = Math.min(b.length - off, 512);
            byte[] chunk = new byte[len];
            System.arraycopy(b, off, chunk, 0, len);
            int w = cn.bulkTransfer(o, chunk, len, 2000);
            if (w < 0) throw new IOException("Помилка запису в USB");
            off += len;
        }
    }

    void close() {
        running = false;
        UsbDeviceConnection cn = conn;
        conn = null;
        if (cn != null) {
            try { if (ctrlIf != null) cn.releaseInterface(ctrlIf); } catch (Exception ignored) {}
            try { if (dataIf != null) cn.releaseInterface(dataIf); } catch (Exception ignored) {}
            cn.close();
        }
    }
}

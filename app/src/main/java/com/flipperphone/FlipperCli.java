package com.flipperphone;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Робота з консоллю (CLI) Flipper Zero через USB CDC. Підказка консолі: ">: ". */
final class FlipperCli implements UsbSerial.Listener {

    static final class Result {
        final String text; final boolean ok, denied;
        Result(String t, boolean ok, boolean denied) { this.text = t; this.ok = ok; this.denied = denied; }
    }

    interface Stream { void stop(); }

    private static final Pattern ANSI = Pattern.compile("\u001b\\[[0-9;?]*[A-Za-z]|\u001b[()][A-Z0-9]");
    private static final Pattern PROMPT = Pattern.compile("(^|\\n)>: ?$");
    private static final Pattern YN = Pattern.compile("\\(y/n\\)\\?\\s*$", Pattern.CASE_INSENSITIVE);

    private final SerialPort ser;
    private final ExecutorService ex = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "flipper-cli"); t.setDaemon(true); return t; });
    private final Object lock = new Object();
    private StringBuilder buf = new StringBuilder();
    private boolean capturing, answered, denied;
    private Consumer<String> chunk;
    volatile Runnable onLost;

    FlipperCli(SerialPort ser) { this.ser = ser; ser.setListener(this); }

    boolean isOpen() { return ser.isOpen(); }

    /** Поставити завдання в чергу (команди виконуються строго по черзі). */
    void submit(Runnable r) { ex.execute(r); }

    @Override public void onData(String s) {
        String c = ANSI.matcher(s).replaceAll("");
        synchronized (lock) {
            if (!capturing) return;
            buf.append(c);
            if (chunk != null) chunk.accept(c);
            lock.notifyAll();
        }
    }

    @Override public void onLost() { Runnable r = onLost; if (r != null) r.run(); }

    private void begin(Consumer<String> ch) {
        synchronized (lock) { buf = new StringBuilder(); capturing = true; answered = false; denied = false; chunk = ch; }
    }

    private void end() { synchronized (lock) { capturing = false; chunk = null; } }

    private boolean waitPrompt(long ms) {
        long until = System.currentTimeMillis() + ms;
        synchronized (lock) {
            while (true) {
                String s = buf.toString().replace("\r", "");
                if (PROMPT.matcher(s).find()) return true;
                if (!answered && YN.matcher(s).find()) {
                    answered = true; denied = true;
                    try { ser.write("n"); } catch (IOException ignored) {}
                }
                long left = until - System.currentTimeMillis();
                if (left <= 0) return false;
                try { lock.wait(Math.min(left, 50)); } catch (InterruptedException e) { return false; }
            }
        }
    }

    /** Надіслати Enter і дочекатися підказки. Викликати з потоку черги. */
    boolean handshake() {
        begin(null);
        try { ser.write("\r"); } catch (IOException e) { end(); return false; }
        boolean ok = waitPrompt(3500);
        end();
        return ok;
    }

    /** Виконати команду. Викликати з потоку черги (через submit). */
    Result exec(String cmd, int timeoutMs) {
        begin(null);
        try { ser.write(cmd + "\r"); } catch (IOException e) { end(); return new Result("Помилка запису: " + e.getMessage(), false, false); }
        boolean ok = waitPrompt(timeoutMs);
        String raw; boolean den;
        synchronized (lock) { raw = buf.toString(); den = denied; }
        end();
        String[] lines = raw.replace("\r", "").split("\n", -1);
        int start = (lines.length > 0 && lines[0].trim().equals(cmd.trim())) ? 1 : 0;
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < lines.length; i++) { if (i > start) sb.append('\n'); sb.append(lines[i]); }
        String text = sb.toString().replaceAll("\\n?>: ?$", "").trim();
        return new Result(text, ok, den);
    }

    /** Потокова команда (rx, rfid read…). Ставить у чергу завдання, що працює до stop(). */
    Stream stream(String cmd, Consumer<String> onText) {
        final CountDownLatch gate = new CountDownLatch(1);
        submit(() -> {
            final boolean[] started = {false};
            final StringBuilder pending = new StringBuilder();
            begin(c -> {
                String t = c;
                if (!started[0]) {
                    pending.append(t);
                    int i = pending.indexOf("\n");
                    if (i < 0) return;
                    started[0] = true;
                    t = pending.substring(i + 1);
                }
                t = t.replace("\r", "").replaceAll("(^|\\n)>: ?$", "");
                if (!t.isEmpty()) onText.accept(t);
            });
            try {
                ser.write(cmd + "\r");
                gate.await();
                ser.write("\u0003");
                waitPrompt(3000);
            } catch (IOException | InterruptedException ignored) {
            } finally { end(); }
        });
        return gate::countDown;
    }

    void shutdown() { ex.shutdownNow(); ser.setListener(null); }
}

package com.flipperphone;

import java.util.ArrayList;
import java.util.List;

/** Кодування популярних ІЧ-протоколів у послідовність імпульсів (мкс) для ConsumerIrManager. */
final class IrEncoder {
    static final class Signal {
        final int freq; final int[] pattern;
        Signal(int f, List<Integer> p) { freq = f; pattern = new int[p.size()]; for (int i = 0; i < pattern.length; i++) pattern[i] = p.get(i); }
    }

    static final String[] PROTOCOLS = {"NEC", "NECext", "Samsung32", "SIRC12", "SIRC15", "SIRC20", "RC5"};
    private static boolean rc5Toggle;

    private IrEncoder() {}

    private static void range(String what, int v, int max) {
        if (v < 0 || v > max) throw new IllegalArgumentException(what + " має бути від 0 до " + max + " (hex " + Integer.toHexString(max).toUpperCase() + ")");
    }

    private static void bitsLsb(List<Integer> p, int value, int n, int mark, int zero, int one) {
        for (int i = 0; i < n; i++) {
            p.add(mark);
            p.add(((value >> i) & 1) == 1 ? one : zero);
        }
    }

    static Signal encode(String proto, int addr, int cmd) {
        List<Integer> p = new ArrayList<>();
        switch (proto) {
            case "NEC": {
                range("Адреса", addr, 0xFF); range("Команда", cmd, 0xFF);
                p.add(9000); p.add(4500);
                bitsLsb(p, addr, 8, 560, 560, 1690); bitsLsb(p, ~addr & 0xFF, 8, 560, 560, 1690);
                bitsLsb(p, cmd, 8, 560, 560, 1690); bitsLsb(p, ~cmd & 0xFF, 8, 560, 560, 1690);
                p.add(560);
                return new Signal(38000, p);
            }
            case "NECext": {
                range("Адреса", addr, 0xFFFF); range("Команда", cmd, 0xFF);
                p.add(9000); p.add(4500);
                bitsLsb(p, addr & 0xFF, 8, 560, 560, 1690); bitsLsb(p, (addr >> 8) & 0xFF, 8, 560, 560, 1690);
                bitsLsb(p, cmd, 8, 560, 560, 1690); bitsLsb(p, ~cmd & 0xFF, 8, 560, 560, 1690);
                p.add(560);
                return new Signal(38000, p);
            }
            case "Samsung32": {
                range("Адреса", addr, 0xFF); range("Команда", cmd, 0xFF);
                p.add(4500); p.add(4500);
                bitsLsb(p, addr, 8, 560, 560, 1690); bitsLsb(p, addr, 8, 560, 560, 1690);
                bitsLsb(p, cmd, 8, 560, 560, 1690); bitsLsb(p, ~cmd & 0xFF, 8, 560, 560, 1690);
                p.add(560);
                return new Signal(38000, p);
            }
            case "SIRC12": case "SIRC15": case "SIRC20": {
                int total = proto.equals("SIRC12") ? 12 : proto.equals("SIRC15") ? 15 : 20;
                int addrBits = total - 7;
                range("Адреса", addr, (1 << addrBits) - 1); range("Команда", cmd, 0x7F);
                for (int rep = 0; rep < 3; rep++) {          // Sony повторює кадр 3 рази з періодом 45 мс
                    List<Integer> f = new ArrayList<>();
                    f.add(2400); f.add(600);
                    for (int i = 0; i < 7; i++) { f.add(((cmd >> i) & 1) == 1 ? 1200 : 600); f.add(600); }
                    for (int i = 0; i < addrBits; i++) { f.add(((addr >> i) & 1) == 1 ? 1200 : 600); f.add(600); }
                    int sum = 0; for (int v : f) sum += v;
                    if (rep < 2) { f.set(f.size() - 1, Math.max(600, 45000 - (sum - 600))); }
                    else f.remove(f.size() - 1);
                    p.addAll(f);
                }
                return new Signal(40000, p);
            }
            case "RC5": {
                range("Адреса", addr, 0x1F); range("Команда", cmd, 0x7F);
                rc5Toggle = !rc5Toggle;
                List<Integer> bits = new ArrayList<>();
                bits.add(1); bits.add(((cmd >> 6) & 1) == 1 ? 0 : 1); bits.add(rc5Toggle ? 1 : 0);
                for (int i = 4; i >= 0; i--) bits.add((addr >> i) & 1);
                for (int i = 5; i >= 0; i--) bits.add((cmd >> i) & 1);
                List<Boolean> half = new ArrayList<>();         // true = несуча увімкнена
                for (int b : bits) { half.add(b == 0); half.add(b == 1); }
                int i = 0;
                while (i < half.size() && !half.get(i)) i++;      // відкинути початкову паузу
                boolean level = true; int run = 0;
                for (; i < half.size(); i++) {
                    if (half.get(i) == level) run += 889;
                    else { p.add(run); level = half.get(i); run = 889; }
                }
                p.add(run);
                return new Signal(36000, p);
            }
            default:
                throw new IllegalArgumentException("Невідомий протокол: " + proto);
        }
    }
}

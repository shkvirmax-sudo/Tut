package com.flipperphone;

import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Розділи режиму «Flipper Zero». Усі дії — справжні команди CLI, що виконуються на самому Flipper. */
final class FlipperScreens {
    private FlipperScreens() {}

    static List<Screen> all() {
        return Arrays.asList(
                Screen.sep("Пристрій"), device(), remote(),
                Screen.sep("Радіо та мітки"), subghz(), ir(), rfid(), onewire(), gpio(),
                Screen.sep("Дані"), files(), terminal());
    }

    // ---------- спільні помічники ----------
    static void enable(Button b, boolean on) { b.setEnabled(on); b.setAlpha(on ? 1f : 0.45f); }

    static void run(MainActivity a, String cmd, Ui.Out out, int timeout, Consumer<FlipperCli.Result> then) {
        out.set("> " + cmd + "\n");
        final FlipperCli cli = a.cli;
        if (cli == null || !cli.isOpen()) { out.add("Flipper не підключено"); return; }
        cli.submit(() -> {
            FlipperCli.Result r = cli.exec(cmd, timeout);
            a.log(cmd + (r.ok ? "" : " (таймаут)"));
            a.ui(() -> {
                out.add(r.text.isEmpty() ? "(порожня відповідь)" : r.text);
                if (r.denied) out.add("\n[Flipper просив підтвердження для небезпечної дії — автоматично скасовано]");
                else if (!r.ok) out.add("\n[таймаут: Flipper не повернув підказку]");
                if (then != null) then.accept(r);
            });
        });
    }

    /** Кнопки «Старт/Стоп» для потокових команд (subghz rx, ir rx, rfid read). */
    static final class StreamCtl {
        final Button go, stop;
        private FlipperCli.Stream s;

        StreamCtl(MainActivity a, Ui.Out out, Supplier<String> cmd) {
            go = Ui.button(a, "Старт", true, null);
            stop = Ui.button(a, "Стоп", false, null);
            go.setOnClickListener(v -> {
                if (s != null || a.cli == null) return;
                String c;
                try { c = cmd.get(); } catch (IllegalArgumentException e) { out.set(e.getMessage()); return; }
                out.set("> " + c + "\n(зупинити: кнопка «Стоп»)\n");
                a.log(c);
                s = a.cli.stream(c, t -> a.ui(() -> out.add(t)));
                enable(go, false); enable(stop, true);
            });
            stop.setOnClickListener(v -> { if (s != null) { stopNow(); out.add("\n[зупинено]\n"); } });
            enable(stop, false);
        }

        void stopNow() {
            if (s != null) { s.stop(); s = null; }
            enable(go, true); enable(stop, false);
        }
    }

    static Map<String, String> kv(String text) {
        Map<String, String> m = new LinkedHashMap<>();
        Pattern p = Pattern.compile("^\\s*([\\w.]+)\\s*:\\s*(.*)$", Pattern.MULTILINE);
        Matcher mt = p.matcher(text.replace("\r", ""));
        while (mt.find()) m.put(mt.group(1).replace('.', '_'), mt.group(2).trim());
        return m;
    }

    static Spinner spinner(MainActivity a, List<String> items) {
        Spinner s = new Spinner(a);
        s.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, new ArrayList<>(items)));
        return s;
    }

    static Button chip(MainActivity a, String t, View.OnClickListener l) {
        Button b = Ui.button(a, t, false, l);
        b.setTextSize(13);
        b.setPadding(Ui.dp(a, 11), Ui.dp(a, 5), Ui.dp(a, 11), Ui.dp(a, 5));
        return b;
    }

    static LinearLayout labeled(MainActivity a, String label, View v) {
        LinearLayout l = Ui.col(a);
        l.addView(Ui.text(a, label, 12, Ui.MUT, false));
        l.addView(v);
        return l;
    }

    // ---------- Пристрій ----------
    static Screen device() {
        return new Screen("dev", "🐬", "Пристрій", "Версія прошивки, регіон, батарея, вібро та світлодіод.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                if (!a.requireFlipper(root)) return root;
                final TextView info = Ui.text(a, "", 15, Ui.TXT, false);
                final Ui.Out full = Ui.out(a, 200), ctl = Ui.out(a, 90);
                final long[] arm = {0};
                final String[][] pick = {{"Модель", "hardware_model"}, {"Ім’я", "hardware_name"}, {"Регіон", "hardware_region_provisioned"},
                        {"Прошивка", "firmware_version"}, {"Гілка", "firmware_branch"}, {"Коміт", "firmware_commit_hash"},
                        {"Заряд, %", "charge_level"}, {"Напруга", "battery_voltage"}, {"Стан зарядки", "charge_state"}};
                Runnable load = () -> {
                    full.set("Читаю…");
                    final FlipperCli cli = a.cli;
                    cli.submit(() -> {
                        FlipperCli.Result r1 = cli.exec("device_info", 6000);
                        FlipperCli.Result p = cli.exec("info power", 4000);
                        String pl = p.text.toLowerCase(Locale.ROOT);
                        if (!p.ok || !p.text.contains(":") || pl.contains("usage") || pl.contains("unknown") || pl.contains("not found")) p = cli.exec("power_info", 4000);
                        Map<String, String> m = kv(r1.text);
                        m.putAll(kv(p.text));
                        StringBuilder sb = new StringBuilder();
                        for (String[] pk : pick) if (m.containsKey(pk[1])) sb.append(pk[0]).append(": ").append(m.get(pk[1])).append('\n');
                        final String shown = sb.length() == 0 ? "Не вдалося розпізнати відповідь — дивіться нижче." : sb.toString().trim();
                        final String raw = (r1.text + "\n\n" + p.text).trim();
                        a.log("Прочитано device_info");
                        a.ui(() -> { info.setText(shown); full.set(raw); });
                    });
                };
                LinearLayout c1 = Ui.card(a, "Основне");
                Ui.addWrap(c1, Ui.button(a, "Оновити", true, v -> load.run()), 8);
                Ui.add(c1, info, 8);
                Ui.add(root, c1, 0);
                LinearLayout c2 = Ui.card(a, "Повна відповідь");
                Ui.add(c2, full, 8);
                Ui.add(root, c2, 12);
                LinearLayout c3 = Ui.card(a, "Вібро та світлодіод");
                Ui.add(c3, Ui.flow(a,
                        Ui.button(a, "Вібро 0,5 с", false, v -> a.cli.submit(() -> {
                            a.cli.exec("vibro 1", 3000);
                            try { Thread.sleep(500); } catch (InterruptedException ignored) {}
                            a.cli.exec("vibro 0", 3000);
                            a.log("vibro");
                        })),
                        Ui.button(a, "Червоний", false, v -> run(a, "led r 255", ctl, 3000, null)),
                        Ui.button(a, "Зелений", false, v -> run(a, "led g 255", ctl, 3000, null)),
                        Ui.button(a, "Синій", false, v -> run(a, "led b 255", ctl, 3000, null)),
                        Ui.button(a, "Вимкнути LED", false, v -> a.cli.submit(() -> {
                            for (String ch : new String[]{"r", "g", "b"}) a.cli.exec("led " + ch + " 0", 3000);
                            a.log("LED вимкнено");
                        }))), 8);
                Ui.add(c3, ctl, 8);
                Ui.add(root, c3, 12);
                LinearLayout c4 = Ui.card(a, "Живлення");
                final Button reboot = Ui.button(a, "Перезавантажити Flipper", false, null);
                reboot.setOnClickListener(v -> {
                    if (System.currentTimeMillis() - arm[0] > 3000) {
                        arm[0] = System.currentTimeMillis();
                        reboot.setText("Натисніть ще раз для підтвердження");
                        reboot.postDelayed(() -> reboot.setText("Перезавантажити Flipper"), 3000);
                        return;
                    }
                    reboot.setText("Перезавантажити Flipper");
                    run(a, "power reboot", ctl, 1500, null);
                });
                Ui.addWrap(c4, reboot, 8);
                Ui.add(root, c4, 12);
                load.run();
                return root;
            }
        };
    }

    // ---------- Пульт і додатки ----------
    static Screen remote() {
        return new Screen("rc", "🎮", "Пульт і додатки", "Натискайте кнопки Flipper віддалено й запускайте додатки (NFC, Sub-GHz, Bad USB тощо) на самому пристрої.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                if (!a.requireFlipper(root)) return root;
                final Ui.Out out = Ui.out(a, 160);
                final CheckBox lng = Ui.check(a, "довге натискання");
                Consumer<String> send = k -> run(a, "input send " + k + " " + (lng.isChecked() ? "long" : "short"), out, 4000, null);
                LinearLayout pad = Ui.col(a);
                pad.addView(padRow(a, send, new String[][]{{"▲", "up"}}));
                pad.addView(padRow(a, send, new String[][]{{"◀", "left"}, {"OK", "ok"}, {"▶", "right"}}));
                pad.addView(padRow(a, send, new String[][]{{"▼", "down"}}));
                LinearLayout c1 = Ui.card(a, "Кнопки");
                Ui.add(c1, pad, 8);
                Ui.add(c1, Ui.flow(a, Ui.button(a, "↩ Назад", false, v -> send.accept("back")), lng), 8);
                Ui.add(root, c1, 0);

                final Ui.Flow chips = new Ui.Flow(a);
                LinearLayout c2 = Ui.card(a, "Додатки Flipper");
                Ui.add(c2, Ui.flow(a,
                        Ui.button(a, "Завантажити список", true, v -> {
                            out.set("> loader list\n");
                            final FlipperCli cli = a.cli;
                            cli.submit(() -> {
                                FlipperCli.Result r = cli.exec("loader list", 5000);
                                List<String> names = new ArrayList<>();
                                for (String l : r.text.split("\n")) {
                                    String t = l.trim();
                                    if (!t.isEmpty() && !t.endsWith(":")) names.add(t);
                                }
                                a.log("loader list: " + names.size() + " додатків");
                                a.ui(() -> {
                                    chips.removeAllViews();
                                    if (names.isEmpty()) out.add("Список порожній. Відповідь: " + r.text);
                                    for (String n : names) chips.addView(chip(a, n, x -> run(a, "loader open " + (n.contains(" ") ? "\"" + n + "\"" : n), out, 5000, null)),
                                            new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                                });
                            });
                        }),
                        Ui.button(a, "Закрити поточний", false, v -> run(a, "loader close", out, 4000, null)),
                        Ui.button(a, "Стан", false, v -> run(a, "loader info", out, 4000, null))), 8);
                Ui.add(c2, chips, 8);
                Ui.add(root, c2, 12);
                LinearLayout c3 = Ui.card(a, "Відповідь");
                Ui.add(c3, out, 8);
                Ui.add(root, c3, 12);
                return root;
            }
        };
    }

    private static View padRow(MainActivity a, Consumer<String> send, String[][] keys) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        for (String[] k : keys) {
            Button b = Ui.button(a, k[0], false, v -> send.accept(k[1]));
            b.setTextSize(20);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(a, 76), Ui.dp(a, 56));
            p.setMargins(Ui.dp(a, 3), Ui.dp(a, 3), Ui.dp(a, 3), Ui.dp(a, 3));
            r.addView(b, p);
        }
        return r;
    }

    // ---------- Sub-GHz ----------
    static Screen subghz() {
        return new Screen("sub", "📡", "Sub-GHz", "Прийом і передача на радіомодулі Flipper (CC1101). Регіональні обмеження частот перевіряє сама прошивка.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                if (!a.requireFlipper(root)) return root;
                final EditText freq = Ui.input(a, "МГц", "433.92");
                freq.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
                Supplier<Long> hz = () -> {
                    double f;
                    try { f = Double.parseDouble(freq.getText().toString().replace(',', '.')); } catch (NumberFormatException e) { throw new IllegalArgumentException("Введіть частоту числом, МГц."); }
                    if (!(f >= 300 && f <= 928)) throw new IllegalArgumentException("Частота має бути 300–928 МГц");
                    return Math.round(f * 1e6);
                };
                final Ui.Out out = Ui.out(a, 220), out2 = Ui.out(a, 120);
                final StreamCtl sc = new StreamCtl(a, out, () -> "subghz rx " + hz.get() + " 0");
                onLeave = sc::stopNow;
                LinearLayout c1 = Ui.card(a, "Прийом");
                Ui.add(c1, Ui.flow(a, labeled(a, "Частота, МГц", freq), sc.go, sc.stop), 8);
                Ui.Flow presets = new Ui.Flow(a);
                for (double f : new double[]{315, 433.92, 868.35, 915}) {
                    final String t = (f == Math.floor(f)) ? String.valueOf((int) f) : String.valueOf(f);
                    presets.addView(chip(a, t + " МГц", v -> freq.setText(t)), new ViewGroup.LayoutParams(-2, -2));
                }
                Ui.add(c1, presets, 8);
                Ui.add(c1, Ui.warn(a, "Flipper виводить розпізнані пакети (протокол, ключ)."), 6);
                Ui.add(c1, out, 8);
                Ui.add(root, c1, 0);

                final EditText key = Ui.input(a, "00AABB", ""), te = Ui.input(a, "Te", "403"), rep = Ui.input(a, "n", "10");
                final CheckBox ok = Ui.check(a, "Передаю лише на своєму обладнанні або з дозволу власника");
                LinearLayout c2 = Ui.card(a, "Передача 3-байтного ключа");
                Ui.add(c2, Ui.flow(a, labeled(a, "Ключ (hex, 6 символів)", key), labeled(a, "Te, мкс", te), labeled(a, "Повторів", rep)), 8);
                Ui.add(c2, ok, 4);
                Ui.addWrap(c2, Ui.button(a, "Передати", true, v -> {
                    if (!ok.isChecked()) { out2.set("Поставте галочку підтвердження."); return; }
                    if (!key.getText().toString().matches("[0-9a-fA-F]{6}")) { out2.set("Ключ — рівно 6 hex-символів."); return; }
                    long f;
                    try { f = hz.get(); } catch (IllegalArgumentException e) { out2.set(e.getMessage()); return; }
                    int t, r;
                    try { t = Integer.parseInt(te.getText().toString().trim()); r = Integer.parseInt(rep.getText().toString().trim()); } catch (NumberFormatException e) { t = 403; r = 10; }
                    run(a, "subghz tx " + key.getText().toString().trim() + " " + f + " " + t + " " + r + " 0", out2, 15000, null);
                }), 8);
                Ui.add(c2, out2, 8);
                Ui.add(root, c2, 12);
                return root;
            }
        };
    }

    // ---------- Інфрачервоний ----------
    static Screen ir() {
        return new Screen("ir", "🔆", "Інфрачервоний", "Приймайте сигнали пультів і передавайте їх ІЧ-діодом Flipper, або користуйтесь вбудованими універсальними пультами.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                if (!a.requireFlipper(root)) return root;
                final Ui.Out out = Ui.out(a, 200), out2 = Ui.out(a, 90), out3 = Ui.out(a, 140);
                final StreamCtl sc = new StreamCtl(a, out, () -> "ir rx");
                onLeave = sc::stopNow;
                LinearLayout c1 = Ui.card(a, "Прийом");
                Ui.add(c1, Ui.flow(a, sc.go, sc.stop), 8);
                Ui.add(c1, Ui.warn(a, "Направте пульт на Flipper і натисніть кнопку пульта."), 6);
                Ui.add(c1, out, 8);
                Ui.add(root, c1, 0);

                final Spinner proto = spinner(a, Arrays.asList("NEC", "NECext", "NEC42", "NEC42ext", "Samsung32", "RC5", "RC5X", "RC6", "SIRC", "SIRC15", "SIRC20", "Kaseikyo", "RCA", "Pioneer"));
                final EditText addr = Ui.input(a, "hex", "04"), cmd = Ui.input(a, "hex", "08");
                LinearLayout c2 = Ui.card(a, "Передати команду");
                Ui.add(c2, Ui.flow(a, labeled(a, "Протокол", proto), labeled(a, "Адреса (hex)", addr), labeled(a, "Команда (hex)", cmd),
                        Ui.button(a, "Передати", true, v -> run(a, "ir tx " + proto.getSelectedItem() + " " + addr.getText().toString().trim() + " " + cmd.getText().toString().trim(), out2, 5000, null))), 8);
                Ui.add(c2, out2, 8);
                Ui.add(root, c2, 12);

                final Spinner remotes = spinner(a, new ArrayList<>());
                final EditText sig = Ui.input(a, "назва сигналу", "");
                final Ui.Flow chips = new Ui.Flow(a);
                Runnable loadRemotes = () -> {
                    out3.set("> ir\n");
                    final FlipperCli cli = a.cli;
                    cli.submit(() -> {
                        FlipperCli.Result r = cli.exec("ir", 4000);
                        Matcher m = Pattern.compile("Available universal remotes:\\s*([^\\n]+)", Pattern.CASE_INSENSITIVE).matcher(r.text);
                        final List<String> names = new ArrayList<>();
                        if (m.find()) for (String n : m.group(1).trim().split("\\s+")) if (!n.isEmpty()) names.add(n);
                        a.ui(() -> {
                            remotes.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, names));
                            out3.add(names.isEmpty() ? "Не вдалося отримати список:\n" + r.text : "Знайдено пульти: " + names + "\n");
                        });
                    });
                };
                LinearLayout c3 = Ui.card(a, "Універсальні пульти");
                Ui.add(c3, Ui.flow(a, Ui.button(a, "Завантажити пульти", false, v -> loadRemotes.run()), labeled(a, "Пульт", remotes),
                        Ui.button(a, "Показати сигнали", false, v -> {
                            if (remotes.getSelectedItem() == null) { out3.set("Спершу завантажте пульти."); return; }
                            run(a, "ir universal list " + remotes.getSelectedItem(), out3, 6000, r -> {
                                chips.removeAllViews();
                                String[] lines = r.text.split("\n");
                                StringBuilder sb = new StringBuilder();
                                for (int i = Math.max(0, lines.length - 12); i < lines.length; i++) {
                                    String l = lines[i];
                                    int ci = l.lastIndexOf(':');
                                    sb.append(ci >= 0 ? l.substring(ci + 1) : l).append(' ');
                                }
                                java.util.Set<String> seen = new java.util.LinkedHashSet<>();
                                for (String t : sb.toString().trim().split("\\s+")) if (t.matches("[\\w+\\-]{2,32}")) seen.add(t);
                                for (String t : seen) chips.addView(chip(a, t, x -> sig.setText(t)), new ViewGroup.LayoutParams(-2, -2));
                            });
                        })), 8);
                Ui.add(c3, chips, 8);
                Ui.add(c3, Ui.flow(a, labeled(a, "Сигнал", sig), Ui.button(a, "Надіслати", true, v -> {
                    if (remotes.getSelectedItem() == null || sig.getText().toString().trim().isEmpty()) { out3.set("Оберіть пульт і вкажіть сигнал."); return; }
                    run(a, "ir universal " + remotes.getSelectedItem() + " " + sig.getText().toString().trim(), out3, 6000, null);
                })), 8);
                Ui.add(c3, out3, 8);
                Ui.add(root, c3, 12);
                return root;
            }
        };
    }

    // ---------- RFID 125 кГц ----------
    static Screen rfid() {
        return new Screen("rfid", "💳", "RFID 125 кГц", "Читання, емуляція та запис низькочастотних міток (EM4100, HID, Indala…) своїх карток.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                if (!a.requireFlipper(root)) return root;
                final Ui.Out out = Ui.out(a, 200), out2 = Ui.out(a, 160);
                final StreamCtl rd = new StreamCtl(a, out, () -> "rfid read");
                final FlipperCli.Stream[] cur = {null};
                final EditText type = Ui.input(a, "EM4100", "EM4100"), data = Ui.input(a, "hex-дані, напр. 1A2B3C4D5E", "");
                final Button stop2 = Ui.button(a, "Стоп", false, null);
                enable(stop2, false);
                stop2.setOnClickListener(v -> { if (cur[0] != null) { cur[0].stop(); cur[0] = null; out2.add("\n[зупинено]\n"); enable(stop2, false); } });
                onLeave = () -> { rd.stopNow(); if (cur[0] != null) { cur[0].stop(); cur[0] = null; } };
                java.util.function.Function<String, View.OnClickListener> act = verb -> v -> {
                    if (cur[0] != null) return;
                    String d = data.getText().toString().trim();
                    if (!d.matches("[0-9a-fA-F]+")) { out2.set("Введіть дані в hex."); return; }
                    String c = "rfid " + verb + " " + type.getText().toString().trim() + " " + d;
                    out2.set("> " + c + "\n(Стоп — щоб завершити)\n");
                    a.log(c);
                    cur[0] = a.cli.stream(c, t -> a.ui(() -> out2.add(t)));
                    enable(stop2, true);
                };
                LinearLayout c1 = Ui.card(a, "Читати мітку");
                Ui.add(c1, Ui.flow(a, rd.go, rd.stop), 8);
                Ui.add(c1, Ui.warn(a, "Прикладіть картку до задньої частини Flipper."), 6);
                Ui.add(c1, out, 8);
                Ui.add(root, c1, 0);
                LinearLayout c2 = Ui.card(a, "Емуляція / запис");
                Ui.add(c2, Ui.flow(a, labeled(a, "Тип", type), labeled(a, "Дані", data)), 8);
                Ui.add(c2, Ui.flow(a, Ui.button(a, "Емулювати", true, act.apply("emulate")), Ui.button(a, "Записати на T5577", false, act.apply("write")), stop2,
                        Ui.button(a, "Довідка (типи)", false, v -> run(a, "rfid", out2, 4000, null))), 8);
                Ui.add(c2, out2, 8);
                Ui.add(root, c2, 12);
                return root;
            }
        };
    }

    // ---------- iButton / 1-Wire ----------
    static Screen onewire() {
        return new Screen("ow", "🔘", "iButton / 1-Wire", "Пошук пристроїв 1-Wire (ключі iButton) на контакті Flipper.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                if (!a.requireFlipper(root)) return root;
                final Ui.Out out = Ui.out(a, 160);
                LinearLayout c = Ui.card(a, null);
                Ui.addWrap(c, Ui.button(a, "Шукати (onewire search)", true, v -> run(a, "onewire search", out, 8000, null)), 0);
                Ui.add(c, Ui.warn(a, "Прикладіть ключ iButton до контактів у верхній частині Flipper. Повне читання й емуляцію виконує додаток iButton: відкрийте його у «Пульт і додатки»."), 8);
                Ui.add(c, out, 8);
                Ui.add(root, c, 0);
                return root;
            }
        };
    }

    // ---------- GPIO ----------
    static Screen gpio() {
        return new Screen("gpio", "🔌", "GPIO", "Керування виводами Flipper. Використовуйте лише безпечні схеми 3,3 В.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                if (!a.requireFlipper(root)) return root;
                final Ui.Out out = Ui.out(a, 120);
                final Spinner pin = spinner(a, Arrays.asList("PC3", "PC1", "PC0", "PB2", "PB3", "PA4", "PA6", "PA7"));
                Function3 cmd = (verb, val) -> run(a, "gpio " + verb + " " + pin.getSelectedItem() + (val == null ? "" : " " + val), out, 4000, null);
                LinearLayout c = Ui.card(a, null);
                Ui.add(c, Ui.flow(a, labeled(a, "Пін", pin),
                        Ui.button(a, "Вхід", false, v -> cmd.go("mode", "0")), Ui.button(a, "Вихід", false, v -> cmd.go("mode", "1")),
                        Ui.button(a, "LOW", false, v -> cmd.go("set", "0")), Ui.button(a, "HIGH", false, v -> cmd.go("set", "1")),
                        Ui.button(a, "Прочитати", true, v -> cmd.go("read", null))), 4);
                Ui.add(c, Ui.warn(a, "Спершу виставте режим: «Вихід» для set, «Вхід» для read. Максимум 3,3 В і кілька мА на пін."), 8);
                Ui.add(c, out, 8);
                Ui.add(root, c, 0);
                return root;
            }
        };
    }

    private interface Function3 { void go(String verb, String val); }

    // ---------- Файли ----------
    static Screen files() {
        return new Screen("fs", "📁", "Файли", "Огляд SD-карти й внутрішньої пам’яті Flipper, перегляд невеликих файлів (до 64 КБ).") {
            @Override View build(final MainActivity a) {
                final LinearLayout root = Ui.col(a);
                if (!a.requireFlipper(root)) return root;
                final TextView pathTv = Ui.text(a, "/ext", 14, Ui.ACC, false);
                final LinearLayout list = Ui.col(a);
                final Ui.Out out = Ui.out(a, 260);
                final Pattern row = Pattern.compile("^\\s*\\[(D|F)\\]\\s+(.+?)(?:\\s+(\\d+)b)?\\s*$");
                final class Browser {
                    void ls(final String p) {
                        final FlipperCli cli = a.cli;
                        cli.submit(() -> {
                            FlipperCli.Result r = cli.exec("storage list \"" + p + "\"", 6000);
                            a.log("storage list " + p);
                            a.ui(() -> {
                                pathTv.setText(p);
                                list.removeAllViews();
                                if (!p.equals("/ext") && !p.equals("/int") && !p.equals("/")) {
                                    String up = p.replaceAll("/[^/]+$", "");
                                    final String upf = up.isEmpty() ? "/" : up;
                                    list.addView(item("⬆ ..", "", x -> ls(upf)));
                                }
                                int n = 0;
                                for (String line : r.text.split("\n")) {
                                    Matcher m = row.matcher(line.replace("\r", ""));
                                    if (!m.matches()) continue;
                                    n++;
                                    final boolean dir = m.group(1).equals("D");
                                    final String name = m.group(2), full = (p.equals("/") ? "" : p) + "/" + name;
                                    final long size = m.group(3) == null ? 0 : Long.parseLong(m.group(3));
                                    list.addView(item((dir ? "📁 " : "📄 ") + name, m.group(3) == null ? "" : size + " Б", x -> { if (dir) ls(full); else cat(full, size); }));
                                }
                                if (n == 0) list.addView(Ui.muted(a, r.text.isEmpty() ? "Порожньо" : r.text));
                            });
                        });
                    }

                    void cat(final String f, long size) {
                        if (size > 65536) { out.set(f + ": " + size + " Б — завеликий для перегляду (ліміт 64 КБ)."); return; }
                        out.set("Читаю " + f + "…");
                        final FlipperCli cli = a.cli;
                        cli.submit(() -> {
                            FlipperCli.Result r = cli.exec("storage read \"" + f + "\"", 10000);
                            a.log("storage read " + f);
                            a.ui(() -> out.set(f + "\n\n" + (r.text.length() > 12000 ? r.text.substring(0, 12000) : r.text)));
                        });
                    }

                    View item(String l, String rgt, View.OnClickListener c) {
                        LinearLayout r = new LinearLayout(a);
                        r.setOrientation(LinearLayout.HORIZONTAL);
                        r.setPadding(Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10));
                        r.addView(Ui.text(a, l, 15, Ui.TXT, false), new LinearLayout.LayoutParams(0, -2, 1));
                        r.addView(Ui.text(a, rgt, 12, Ui.MUT, false));
                        r.setOnClickListener(c);
                        return r;
                    }
                }
                final Browser br = new Browser();
                LinearLayout c1 = Ui.card(a, null);
                Ui.add(c1, Ui.flow(a, Ui.button(a, "/ext (SD)", true, v -> br.ls("/ext")), Ui.button(a, "/int", false, v -> br.ls("/int")),
                        Ui.button(a, "Інфо про SD", false, v -> run(a, "storage info /ext", out, 6000, null))), 0);
                Ui.add(c1, pathTv, 8);
                Ui.add(c1, list, 4);
                Ui.add(root, c1, 0);
                LinearLayout c2 = Ui.card(a, "Вміст / відповідь");
                Ui.add(c2, out, 8);
                Ui.add(root, c2, 12);
                br.ls("/ext");
                return root;
            }
        };
    }

    // ---------- Термінал ----------
    static Screen terminal() {
        return new Screen("term", "⌨️", "Термінал", "Будь-які команди CLI Flipper Zero. Введіть help, щоб побачити список.") {
            @Override View build(MainActivity a) {
                LinearLayout root = Ui.col(a);
                if (!a.requireFlipper(root)) return root;
                final Ui.Out out = Ui.out(a, 340);
                final EditText inp = Ui.input(a, "команда…", "");
                final List<String> hist = new ArrayList<>();
                final int[] hi = {0};
                Runnable go = () -> {
                    final String c = inp.getText().toString().trim();
                    if (c.isEmpty()) return;
                    hist.add(c); hi[0] = hist.size(); inp.setText("");
                    final FlipperCli cli = a.cli;
                    cli.submit(() -> {
                        FlipperCli.Result r = cli.exec(c, 8000);
                        a.log(c);
                        a.ui(() -> out.add(">: " + c + "\n" + r.text + (r.ok ? "" : "\n[таймаут]") + "\n"));
                    });
                };
                inp.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
                inp.setOnEditorActionListener((tv, id, ev) -> { go.run(); return true; });
                LinearLayout c = Ui.card(a, null);
                LinearLayout line = new LinearLayout(a);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.addView(inp, new LinearLayout.LayoutParams(0, -2, 1));
                Ui.addWrap(line, Ui.button(a, "↑", false, v -> { if (hi[0] > 0) { hi[0]--; inp.setText(hist.get(hi[0])); } }), 0);
                Ui.addWrap(line, Ui.button(a, "Надіслати", true, v -> go.run()), 0);
                Ui.add(c, line, 0);
                Ui.Flow chips = new Ui.Flow(a);
                for (String s : new String[]{"help", "device_info", "uptime", "date", "free", "top"})
                    chips.addView(chip(a, s, v -> { inp.setText(s); go.run(); }), new ViewGroup.LayoutParams(-2, -2));
                Ui.add(c, chips, 8);
                Ui.add(c, Ui.warn(a, "Потокові команди (subghz rx, ir rx, rfid read) запускайте у відповідних розділах — там є кнопка «Стоп»."), 8);
                Ui.add(c, out, 8);
                Ui.add(root, c, 0);
                return root;
            }
        };
    }
}

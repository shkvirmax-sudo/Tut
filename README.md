# Flipper Web

Веб-застосунок із двома режимами (без демо-імітацій):

1. **У мене є Flipper Zero** — підключення по USB (Web Serial, CLI Flipper): інформація про пристрій, пульт і запуск додатків,
   Sub-GHz, ІЧ, RFID 125 кГц, 1-Wire, GPIO, файли SD, термінал.
2. **Flipper немає (телефон/ПК)** — тільки те, що реально дає браузер: NFC-мітки (Android), Bluetooth LE, USB-Serial
   (ESP32/Arduino), магнітометр, вібро. Усе, чого фізично немає (Sub-GHz, RFID, iButton, ІЧ, GPIO), позначено як недоступне.

## Запуск

Потрібен HTTPS або `localhost`, і Chrome/Edge:

```
python3 -m http.server 8000
# http://localhost:8000
```

Або викладіть файли на GitHub Pages / Netlify. Закрийте qFlipper і lab.flipper.net перед підключенням.
Safari на iPhone не підтримує Web Serial, Web Bluetooth та Web NFC.

## Перевірка

Команди CLI звірені з вихідним кодом прошивки (`flipperzero-firmware`, гілка `dev`).
Логіку протестовано на імітації Flipper; **на справжньому пристрої ще не перевірялось** — повідомляйте про розбіжності.

package com.flipperphone;

import java.io.IOException;

/** Мінімальний інтерфейс послідовного порту (дозволяє тестувати логіку без телефона). */
interface SerialPort {
    void write(String s) throws IOException;
    boolean isOpen();
    void setListener(UsbSerial.Listener l);
}

package com.flipperphone;

import android.view.View;

/** Один розділ застосунку. id == null означає заголовок групи в меню. */
abstract class Screen {
    final String id, icon, title, sub;
    /** Викликається при виході з розділу: зупинити потоки, датчики, NFC. */
    Runnable onLeave;

    Screen(String id, String icon, String title, String sub) {
        this.id = id; this.icon = icon; this.title = title; this.sub = sub;
    }

    static Screen sep(String title) {
        return new Screen(null, "", title, "") { @Override View build(MainActivity a) { return null; } };
    }

    abstract View build(MainActivity a);
}

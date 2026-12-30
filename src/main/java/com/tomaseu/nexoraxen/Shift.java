package com.tomaseu.nexoraxen;

import java.util.LinkedHashMap;
import java.util.Map;

/** Pixel spacing characters, the thing custom GUIs and HUDs use to move images left and right. */
final class Shift {
    /** Private use characters for 1, 2, 4 ... 1024 pixels. Glyph characters never use these. */
    private static final int NEGATIVE = 0xF801, POSITIVE = 0xF821, STEPS = 11;

    private Shift() {}

    static String of(int pixels) {
        StringBuilder out = new StringBuilder();
        int base = pixels < 0 ? NEGATIVE : POSITIVE;
        int left = Math.min(Math.abs(pixels), 8192);
        while (left > 0) {
            int step = Math.min(31 - Integer.numberOfLeadingZeros(left), STEPS - 1);
            out.appendCodePoint(base + step);
            left -= 1 << step;
        }
        return out.toString();
    }

    /** Character to width, for the font's space provider. */
    static Map<String, Integer> advances() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < STEPS; i++) {
            out.put(Character.toString(NEGATIVE + i), -(1 << i));
            out.put(Character.toString(POSITIVE + i), 1 << i);
        }
        return out;
    }
}

package dev.dtxconv.dtx;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Chips of one channel in one measure, at reduced fractional positions. */
final class MeasureLine {
    private record Chip(int num, int den, String id) {}

    private final Map<Long, Chip> chips = new HashMap<>();

    void put(int num, int den, String id) {
        int g = gcd(num, den);
        chips.put(((long) (num / g) << 32) | (den / g), new Chip(num / g, den / g, id));
    }

    String render() {
        int res = 1;
        for (Chip c : chips.values()) res = res / gcd(res, c.den) * c.den;
        String[] slots = new String[res];
        Arrays.fill(slots, "00");
        for (Chip c : chips.values()) slots[c.num * (res / c.den)] = c.id;
        return String.join("", slots);
    }

    static int gcd(int a, int b) {
        return b == 0 ? Math.max(1, a) : gcd(b, a % b);
    }
}

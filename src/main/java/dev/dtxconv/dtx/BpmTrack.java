package dev.dtxconv.dtx;

import dev.dtxconv.rhythm.TempoMap;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Per-beat BPM changes (channel 08) with rounding error carried forward so chart time never drifts. */
final class BpmTrack {
    final String initial;
    final Map<String, String> ids = new LinkedHashMap<>();
    final Map<Integer, String> changes = new TreeMap<>();

    BpmTrack(TempoMap map) {
        initial = format(map.bpm(0), 3);
        if (map.fixed()) {
            String main = format(map.bpm(map.leadBeats()), 3);
            if (!main.equals(initial)) changes.put(map.leadBeats(), id(main));
            return;
        }
        for (int decimals = 2; decimals >= 0; decimals--) {
            ids.clear();
            changes.clear();
            if (build(map, decimals)) return;
        }
        throw new IllegalStateException("Too many distinct BPM values");
    }

    private boolean build(TempoMap map, int decimals) {
        String prev = initial;
        double carry = 0;
        for (int b = map.leadBeats(); b < map.beats(); b++) {
            double target = map.beatLength(b);
            String bpm = format(60 / Math.max(1e-3, target - carry), decimals);
            carry += 60 / Double.parseDouble(bpm) - target;
            if (bpm.equals(prev)) continue;
            prev = bpm;
            if (!ids.containsKey(bpm) && ids.size() >= Base36.MAX) return false;
            changes.put(b, id(bpm));
        }
        return true;
    }

    private String id(String bpm) {
        return ids.computeIfAbsent(bpm, v -> Base36.of(ids.size() + 1));
    }

    static String format(double v, int decimals) {
        return BigDecimal.valueOf(v).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}

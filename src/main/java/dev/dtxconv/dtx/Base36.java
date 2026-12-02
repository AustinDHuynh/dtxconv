package dev.dtxconv.dtx;

public final class Base36 {
    public static final int MAX = 36 * 36 - 1;
    private static final String DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private Base36() {}

    public static String of(int n) {
        if (n < 0 || n > MAX) throw new IllegalArgumentException("Out of 00-ZZ range: " + n);
        return "" + DIGITS.charAt(n / 36) + DIGITS.charAt(n % 36);
    }

    public static int parse(String s) {
        return DIGITS.indexOf(Character.toUpperCase(s.charAt(0))) * 36 + DIGITS.indexOf(Character.toUpperCase(s.charAt(1)));
    }
}

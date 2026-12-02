package dev.dtxconv.transcribe;

import java.util.Arrays;
import java.util.Comparator;
import java.util.stream.IntStream;

/** Small k-means over feature rows; seeds are spread along the first feature. */
final class Cluster {
    record Result(double[][] centers, int[] labels, int[] sizes) {}

    private Cluster() {}

    static Result kmeans(double[][] x, int k) {
        k = Math.max(1, Math.min(k, x.length));
        Integer[] order = IntStream.range(0, x.length).boxed().sorted(Comparator.comparingDouble(i -> x[i][0])).toArray(Integer[]::new);
        double[][] c = new double[k][];
        for (int j = 0; j < k; j++) c[j] = x[order[(int) ((j + 0.5) * x.length / k)]].clone();
        int[] labels = new int[x.length], sizes = new int[k];
        for (int iter = 0; iter < 30; iter++) {
            double[][] sum = new double[k][x.length == 0 ? 0 : x[0].length];
            Arrays.fill(sizes, 0);
            for (int i = 0; i < x.length; i++) {
                labels[i] = nearest(c, x[i]);
                sizes[labels[i]]++;
                for (int d = 0; d < x[i].length; d++) sum[labels[i]][d] += x[i][d];
            }
            for (int j = 0; j < k; j++)
                if (sizes[j] > 0) for (int d = 0; d < sum[j].length; d++) c[j][d] = sum[j][d] / sizes[j];
        }
        return new Result(c, labels, sizes);
    }

    static int nearest(double[][] centers, double[] x) {
        int best = 0;
        for (int j = 1; j < centers.length; j++) if (dist(centers[j], x) < dist(centers[best], x)) best = j;
        return best;
    }

    static double dist(double[] a, double[] b) {
        double s = 0;
        for (int d = 0; d < a.length; d++) s += (a[d] - b[d]) * (a[d] - b[d]);
        return Math.sqrt(s);
    }

    /** Divides each column by its unit (the smallest difference that matters); NaNs become the column mean. */
    static double[][] scale(double[][] x, double... units) {
        double[][] out = new double[x.length][units.length];
        for (int d = 0; d < units.length; d++) {
            final int col = d;
            double mean = Arrays.stream(x).mapToDouble(r -> r[col]).filter(Double::isFinite).average().orElse(0);
            for (int i = 0; i < x.length; i++) out[i][d] = (Double.isFinite(x[i][d]) ? x[i][d] : mean) / units[d];
        }
        return out;
    }

    /** Center distance divided by the mean point-to-own-center distance: large only for tight, separate groups. */
    static double separation(double[][] x, Result r) {
        double within = 1e-9;
        for (int i = 0; i < x.length; i++) within += dist(x[i], r.centers()[r.labels()[i]]) / x.length;
        return dist(r.centers()[0], r.centers()[1]) / within;
    }
}

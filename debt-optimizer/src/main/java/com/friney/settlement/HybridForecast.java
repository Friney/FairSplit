package com.friney.settlement;

import com.friney.debtoptimizer.*;
import com.google.gson.Gson;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

import static com.friney.settlement.Settlement.*;

/** Снимок опыта 5. Загружается при создании опций, вне бюджета solve. */
final class HybridForecast {
    private record Timing(double median, double p95) {}
    private record Balance(String id, BigDecimal decimal) {}
    private record Sample(List<Balance> balances) {}
    private record Probe(Sample sample, double refNs) {}
    private static final NavigableMap<Integer, Timing> TABLE = load();
    private static final Calibration OFF = new Calibration(1, "DISABLED", 0, 0);

    private static BufferedReader resource(String name) throws IOException {
        var stream = HybridForecast.class.getResourceAsStream(name);
        if (stream == null) throw new FileNotFoundException(name);
        return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }

    private static NavigableMap<Integer, Timing> load() {
        var table = new TreeMap<Integer, Timing>();
        try (var in = resource("reference.csv")) {
            var columns = Arrays.asList(in.readLine().split(","));
            int median = columns.indexOf("medianNs"), p95 = columns.indexOf("p95Ns");
            for (String line; (line = in.readLine()) != null;) {
                String[] row = line.split(",");
                var t = new Timing(Double.parseDouble(row[median]), Double.parseDouble(row[p95]));
                if (!(t.median > 0 && t.p95 >= t.median && Double.isFinite(t.p95)))
                    throw new IOException("Invalid reference time");
                table.put(Integer.parseInt(row[0]), t);
            }
            if (table.isEmpty()) throw new IOException("Empty reference");
            return Collections.unmodifiableNavigableMap(table);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static OptionalLong predict(int r, double k) {
        if (r < 0) throw new IllegalArgumentException("Negative residual size");
        var t = TABLE.get(Math.max(TABLE.firstKey(), r));
        return t == null ? OptionalLong.empty() :
                OptionalLong.of((long) Math.ceil(k * t.p95));
    }

    private static final class Once {
        static final Calibration VALUE = measure();
    }

    static Calibration calibration(boolean enabled) { return enabled ? Once.VALUE : OFF; }
    static void initialize(boolean enabled) { calibration(enabled); }

    private static List<OriginalDebt> materialize(List<Balance> values) {
        Map<String,BigDecimal> b = new TreeMap<>();
        for (var v : values) b.put(v.id, v.decimal);
        var debts = new ArrayList<OriginalDebt>();
        while (!b.isEmpty()) {
            // При равенстве min/max сохраняют первый ID из TreeMap.
            var d = Collections.min(b.entrySet(), Map.Entry.comparingByValue());
            var c = Collections.max(b.entrySet(), Map.Entry.comparingByValue());
            String from = d.getKey(), to = c.getKey();
            var x = d.getValue().negate().min(c.getValue());
            if (x.signum() <= 0) throw new IllegalArgumentException("Unbalanced preset");
            debts.add(new OriginalDebt(from, to, x));
            if (b.merge(from, x, BigDecimal::add).signum() == 0) b.remove(from);
            if (b.merge(to, x.negate(), BigDecimal::add).signum() == 0) b.remove(to);
        }
        return debts;
    }

    private static double median(List<Double> values) {
        values.sort(null);
        int n = values.size();
        return (values.get((n-1)/2) + values.get(n/2)) / 2;
    }

    static Calibration measure() {
        long start = System.nanoTime();
        long limit = Duration.ofSeconds(2).toNanos();
        int coverage = 0;
        try (var in = resource("calibration-inputs.json")) {
            var probes = new Gson().fromJson(in, Probe[].class);
            if (probes.length != 4) throw new IOException("Expected four presets");
            long[] last = new long[probes.length];
            var samples = new ArrayList<List<Double>>();
            for (var p : probes) samples.add(new ArrayList<>());
            outer: for (int round = 0; round <= 7; round++) {
                for (int i = 0; i < probes.length; i++) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Interrupted");
                    long elapsed = System.nanoTime() - start;
                    if (elapsed >= limit || round > 1 && elapsed + last[i] > 900_000_000L) break outer;
                    var p = probes[i];
                    var people = p.sample.balances.stream().map(b -> new Participant(b.id)).toList();
                    var debts = materialize(p.sample.balances);
                    long t = System.nanoTime();
                    long available = Math.min(600_000_000L, limit - (t-start) - 1_000_000L);
                    if (available <= 0 || available < last[i] * .8) break outer;
                    var r = Settlement.solve(new Request(people, debts, new Bnb(), 50001L,
                            Duration.ofNanos(available), () -> false, false));
                    last[i] = System.nanoTime() - t;
                    if (r.stop() != Stop.COMPLETED || !r.optimal() || r.diagnostics().nodes() == 0)
                        throw new IOException("BNB " + r.stop() + " at r=" + people.size());
                    if (round > 0) {
                        if (samples.get(i).isEmpty()) coverage++;
                        samples.get(i).add((double) last[i]);
                    }
                }
            }
            if (coverage != probes.length) throw new IOException("Incomplete calibration");
            var ratios = new ArrayList<Double>();
            for (int i = 0; i < probes.length; i++)
                ratios.add(median(samples.get(i)) / probes[i].refNs);
            double k = median(ratios);
            if (!Double.isFinite(k) || k <= 0) throw new IOException("Invalid K");
            long elapsed = System.nanoTime() - start;
            if (elapsed > limit) throw new IOException("Calibration deadline");
            return new Calibration(k, "OK", elapsed, coverage);
        } catch (IOException | RuntimeException | LinkageError e) {
            return new Calibration(1, "FALLBACK: " + e, System.nanoTime()-start, coverage);
        }
    }
}

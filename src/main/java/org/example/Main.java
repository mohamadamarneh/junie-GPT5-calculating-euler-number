package org.example;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class Main {

    private static final int DEFAULT_DIGITS = 50000;

    // Trusted reference digits of e (decimal point removed). Used only for accuracy checks.
    private static final String E_REFERENCE_DIGITS =
            "27182818284590452353602874713526624977572470936999595749669676277240766303535475945713821785251664274"
                    + "27466391932003059921817413596629043572900334295260595630738132328627943490763233829880753195251019011"
                    + "57383418793070215408914993488416750924476146066808226480016847741185374234544243710753907774499206955"
                    + "17027618386062613313845830007520449338265602976067371132007093287091274437470472306969772093101416928"
                    + "36819025515108657463772111252389784425056953696770785449969967946864454905987931636889230098793127736"
                    + "17821542499922957635148220826989519366803318252886939849646510582093923982948879332036250944311730123"
                    + "81870676353721112004742723069697720931014169283681902551510865746377211125238978442505695369677078544"
                    + "99699679468644549059879316368892300987931277361782154249992295763514822082698951936680331825288693984";

    private interface EModel {
        String name();

        ComputationResult compute(int digits) throws Exception;
    }

    private static class ComputationResult {
        private final String modelName;
        private final BigDecimal value;
        private final long totalNanos;
        private final int termsUsed;
        private final List<String> stepLogs;
        private int matchingDigits;

        private ComputationResult(String modelName, BigDecimal value, long totalNanos, int termsUsed, List<String> stepLogs) {
            this.modelName = modelName;
            this.value = value;
            this.totalNanos = totalNanos;
            this.termsUsed = termsUsed;
            this.stepLogs = stepLogs;
        }
    }

    private static class SequentialTaylorModel implements EModel {
        @Override
        public String name() {
            return "Taylor-Sequential";
        }

        @Override
        public ComputationResult compute(int digits) {
            int scale = digits + 15;
            MathContext mc = new MathContext(scale, RoundingMode.HALF_UP);
            List<String> logs = new ArrayList<>();
            long start = System.nanoTime();

            BigDecimal sum = BigDecimal.ONE;
            BigDecimal term = BigDecimal.ONE;
            int n = 1;

            int logEach = Math.max(10, digits / 10);

            while (term.compareTo(BigDecimal.ZERO) > 0) {
                term = term.divide(BigDecimal.valueOf(n), mc);
                sum = sum.add(term, mc);

                if (n % logEach == 0) {
                    logs.add(String.format("[%s] iter=%d term=%s partial=%s", name(), n,
                            shortDecimal(term), shortDecimal(sum)));
                }

                if (term.scale() >= digits + 5 && term.compareTo(BigDecimal.ONE.scaleByPowerOfTen(-digits - 5)) < 0) {
                    break;
                }
                n++;

                if (n > digits * 5 + 100) {
                    break;
                }
            }

            BigDecimal rounded = sum.setScale(digits, RoundingMode.HALF_UP);
            long total = System.nanoTime() - start;
            logs.add(String.format("[%s] completed terms=%d", name(), n));

            return new ComputationResult(name(), rounded, total, n, logs);
        }
    }

    private static class ParallelChunkedFactorialModel implements EModel {
        @Override
        public String name() {
            return "Parallel-Chunked-Factorial";
        }

        @Override
        public ComputationResult compute(int digits) throws InterruptedException, ExecutionException {
            int scale = digits + 15;
            MathContext mc = new MathContext(scale, RoundingMode.HALF_UP);
            List<String> logs = Collections.synchronizedList(new ArrayList<String>());
            long start = System.nanoTime();

            int threads = Math.max(2, Runtime.getRuntime().availableProcessors());
            int maxN = estimateRequiredTerms(digits);
            int chunkSize = Math.max(10, maxN / (threads * 2));

            logs.add(String.format("[%s] threads=%d maxTerms=%d chunkSize=%d", name(), threads, maxN, chunkSize));

            ExecutorService executor = Executors.newFixedThreadPool(threads);
            List<Future<ChunkResult>> futures = new ArrayList<>();

            for (int startN = 0; startN <= maxN; startN += chunkSize) {
                int endN = Math.min(maxN, startN + chunkSize - 1);
                futures.add(executor.submit(new ChunkTask(startN, endN, scale, name())));
            }

            BigDecimal sum = BigDecimal.ZERO;
            int totalTerms = 0;

            for (Future<ChunkResult> f : futures) {
                ChunkResult chunk = f.get();
                sum = sum.add(chunk.chunkSum, mc);
                totalTerms += chunk.terms;
                logs.add(chunk.log);
            }

            executor.shutdown();

            BigDecimal rounded = sum.setScale(digits, RoundingMode.HALF_UP);
            long total = System.nanoTime() - start;
            logs.add(String.format("[%s] completed chunks=%d terms=%d", name(), futures.size(), totalTerms));
            return new ComputationResult(name(), rounded, total, totalTerms, logs);
        }
    }

    private static class ChunkTask implements Callable<ChunkResult> {
        private final int startN;
        private final int endN;
        private final int scale;
        private final String modelName;

        private ChunkTask(int startN, int endN, int scale, String modelName) {
            this.startN = startN;
            this.endN = endN;
            this.scale = scale;
            this.modelName = modelName;
        }

        @Override
        public ChunkResult call() {
            MathContext mc = new MathContext(scale, RoundingMode.HALF_UP);
            BigDecimal chunkSum = BigDecimal.ZERO;

            BigInteger factorial = factorial(startN);
            for (int n = startN; n <= endN; n++) {
                if (n > startN) {
                    factorial = factorial.multiply(BigInteger.valueOf(n));
                }
                BigDecimal term = BigDecimal.ONE.divide(new BigDecimal(factorial), mc);
                chunkSum = chunkSum.add(term, mc);
            }

            String threadName = Thread.currentThread().getName();
            String log = String.format("[%s][%s] chunk=%d..%d partial=%s", modelName, threadName, startN, endN,
                    shortDecimal(chunkSum));
            return new ChunkResult(chunkSum, Math.max(0, endN - startN + 1), log);
        }
    }

    private static class ChunkResult {
        private final BigDecimal chunkSum;
        private final int terms;
        private final String log;

        private ChunkResult(BigDecimal chunkSum, int terms, String log) {
            this.chunkSum = chunkSum;
            this.terms = terms;
            this.log = log;
        }
    }

    public static void main(String[] args) {
        int digits = parseDigits(args);
        log("Requested precision: " + digits + " digits");

        List<EModel> models = Arrays.asList(
                new SequentialTaylorModel(),
                new ParallelChunkedFactorialModel()
        );

        List<ComputationResult> results = new ArrayList<>();

        for (EModel model : models) {
            log("Running model: " + model.name());
            try {
                ComputationResult result = model.compute(digits);
                result.matchingDigits = matchingDigits(result.value, digits);
                results.add(result);
                printModelLog(result, digits);
            } catch (Exception e) {
                log("ERROR in model " + model.name() + ": " + e.getMessage());
                e.printStackTrace(System.out);
            }
        }

        printBenchmarkSummary(results, digits);
    }

    private static int parseDigits(String[] args) {
        if (args == null || args.length == 0) {
            return DEFAULT_DIGITS;
        }
        try {
            int value = Integer.parseInt(args[0]);
            if (value <= 0) {
                log("Invalid precision (<=0), using default: " + DEFAULT_DIGITS);
                return DEFAULT_DIGITS;
            }
            return value;
        } catch (NumberFormatException ex) {
            log("Invalid precision format, using default: " + DEFAULT_DIGITS);
            return DEFAULT_DIGITS;
        }
    }

    private static int estimateRequiredTerms(int digits) {
        return Math.max(20, digits + 15);
    }

    private static void printModelLog(ComputationResult result, int digits) {
        log("---- Model Report: " + result.modelName + " ----");
        for (String step : result.stepLogs) {
            log(step);
        }
        log("Time: " + formatNanos(result.totalNanos));
        log("Terms used: " + result.termsUsed);
        log("Estimated matching digits: " + result.matchingDigits + " / " + digits);
        log("Computed e: " + result.value.toPlainString());
    }

    private static void printBenchmarkSummary(List<ComputationResult> results, int digits) {
        if (results.isEmpty()) {
            log("No successful model runs.");
            return;
        }

        results.sort((a, b) -> Long.compare(a.totalNanos, b.totalNanos));
        ComputationResult bestBySpeed = results.get(0);

        ComputationResult bestByAccuracy = results.get(0);
        for (ComputationResult result : results) {
            if (result.matchingDigits > bestByAccuracy.matchingDigits) {
                bestByAccuracy = result;
            }
        }

        log("==== BENCHMARK SUMMARY ====");
        for (ComputationResult result : results) {
            log(String.format("%s | time=%s | terms=%d | matchingDigits=%d/%d",
                    result.modelName,
                    formatNanos(result.totalNanos),
                    result.termsUsed,
                    result.matchingDigits,
                    digits));
        }

        log("Best by speed: " + bestBySpeed.modelName);
        log("Best by accuracy: " + bestByAccuracy.modelName);
        log("Final selected result: " + bestByAccuracy.value.toPlainString());
    }

    private static int matchingDigits(BigDecimal computed, int digits) {
        String value = computed.setScale(digits, RoundingMode.HALF_UP).toPlainString().replace(".", "");
        String reference = E_REFERENCE_DIGITS;

        int max = Math.min(value.length(), reference.length());
        int count = 0;
        for (int i = 0; i < max; i++) {
            if (value.charAt(i) == reference.charAt(i)) {
                count++;
            } else {
                break;
            }
        }
        return count;
    }

    private static BigInteger factorial(int n) {
        BigInteger result = BigInteger.ONE;
        for (int i = 2; i <= n; i++) {
            result = result.multiply(BigInteger.valueOf(i));
        }
        return result;
    }

    private static String shortDecimal(BigDecimal value) {
        String s = value.toPlainString();
        if (s.length() <= 24) {
            return s;
        }
        return s.substring(0, 24) + "...";
    }

    private static String formatNanos(long nanos) {
        double millis = nanos / 1_000_000.0;
        return String.format("%.3f ms", millis);
    }

    private static void log(String msg) {
        System.out.println("[LOG] " + msg);
    }
}
package com.friney.settlement;

import static com.friney.settlement.Settlement.Stop;

final class Units {
    private Units() {}

    static long available(int memoryMB) {
        Runtime rt = Runtime.getRuntime();
        long free = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory());
        return Math.min((long) memoryMB << 20, Math.max(0, free - Math.max(16L << 20, free / 4)));
    }

    // Сумма положительной стороны ограничивает модуль любой суммы подмножества.
    static long[] balances(Run run, Problem problem) {
        int scale = 0;
        for (var a : problem.accounts()) {
            run.check();
            scale = Math.max(scale, a.balance().stripTrailingZeros().scale());
        }
        long[] net = new long[problem.accounts().size()];
        long positive = 0, negative = 0;
        try {
            for (int i = 0; i < net.length; i++) {
                run.check();
                long value = problem.accounts().get(i).balance().movePointRight(scale).longValueExact();
                net[i] = value;
                if (value > 0) positive = Math.addExact(positive, value);
                else negative = Math.addExact(negative, Math.negateExact(value));
            }
        } catch (ArithmeticException ex) {
            throw new Run.Halt(Stop.NUMERIC_LIMIT, "Сумма стороны в точном масштабе не помещается в long");
        }
        if (negative != positive) throw new IllegalStateException("Несбалансированный вход");
        return net;
    }
}

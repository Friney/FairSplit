package com.friney.settlement;

import com.friney.debtoptimizer.Transfer;
import java.util.ArrayList;
import static com.friney.settlement.Settlement.*;

final class MaskSearch {
    static Stop solve(Run run, Problem problem, Dp options) {
        int k = problem.accounts().size();
        if (k > 30) {
            throw new Run.Halt(Stop.MEMORY_LIMIT, "k=" + k + ", 9 × 2^" + k + " байт, маска превышает размер массива");
        }
        long states = 1L << k;
        long estimate = Math.addExact(65536L, Math.multiplyExact(9L, states));
        run.estimatedBytes = estimate;
        long available = Units.available(options.memoryMB());
        if (states > Integer.MAX_VALUE - 8 || estimate > available)
            throw new Run.Halt(Stop.MEMORY_LIMIT, "DP: нужно " + estimate + " байт, доступно " + available);
        long[] net = Units.balances(run, problem);
        int size = Math.toIntExact(states);
        run.begin();
        long[] sums = new long[size];
        run.check();
        byte[] dp = new byte[size];
        run.check();
        for (int mask = 1; mask < size; mask++) {
            if ((mask & 1023) == 0) run.check();
            sums[mask] = Math.addExact(sums[mask & (mask - 1)], net[Integer.numberOfTrailingZeros(mask)]);
            int best = 0;
            for (int bits = mask; bits != 0; bits &= bits - 1) {
                best = Math.max(best, dp[mask ^ Integer.lowestOneBit(bits)]);
                run.transitions++;
            }
            dp[mask] = (byte) (best + (sums[mask] == 0 ? 1 : 0));
            run.masks++;
        }
        run.check();
        int[] order = new int[k];
        int mask = size - 1;
        for (int slot = k - 1; slot >= 0; slot--) {
            run.check();
            int target = dp[mask] - (sums[mask] == 0 ? 1 : 0);
            int bits = mask;
            while (dp[mask ^ Integer.lowestOneBit(bits)] != target) bits &= bits - 1;
            order[slot] = Integer.numberOfTrailingZeros(bits);
            mask ^= Integer.lowestOneBit(bits);
        }
        var pay = new ArrayList<Problem.Account>();
        var get = new ArrayList<Problem.Account>();
        var plan = new ArrayList<Transfer>();
        for (int i : order) {
            run.check();
            (net[i] < 0 ? pay : get).add(problem.accounts().get(i));
            mask |= 1 << i;
            if (sums[mask] == 0) {
                plan.addAll(Problem.settle(pay, get));
                pay.clear();
                get.clear();
            }
        }
        if (plan.size() != k - dp[size - 1]) throw new Run.Halt(Stop.INVALID_PLAN, "DP: число переводов не совпало");
        run.check();
        run.candidate(plan);
        run.certificate = Proof.DP_COMPLETE;
        return Stop.COMPLETED;
    }
}

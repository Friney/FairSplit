package com.friney.settlement;

import java.util.*;
import static com.friney.settlement.Settlement.*;

final class AnnealingSearch {
    static boolean accept(int delta, double temperature, double uniform) {
        return delta <= 0 || (temperature > 0 && uniform < Math.exp(-delta / temperature));
    }

    static double cool(double temperature, int steps, Sa options) {
        return steps % options.interval() == 0 ? temperature * options.cooling() : temperature;
    }

    record Swap(List<Problem.Account> side, int first, int second) {
        void apply() { Collections.swap(side, first, second); }
    }

    static Swap neighbor(List<Problem.Account> pay, List<Problem.Account> receive, Random random) {
        var side = receive.size() == 1 || (pay.size() > 1 && random.nextBoolean()) ? pay : receive;
        int i = random.nextInt(side.size()), j = random.nextInt(side.size() - 1);
        return new Swap(side, i, j >= i ? j + 1 : j);
    }

    static Stop solve(Run run, Problem p, Sa options) {
        run.begin();
        Random random = run.random;
        var pay = new ArrayList<>(p.debtors());
        var receive = new ArrayList<>(p.creditors());
        Collections.shuffle(pay, random);
        Collections.shuffle(receive, random);
        var initial = Problem.settle(pay, receive);
        run.candidate(initial);
        if (pay.size() == 1 && receive.size() == 1) return Stop.COMPLETED;
        int current = initial.size(), best = current;
        double temperature = options.initialTemperature();
        while (run.iterations < options.iterations()) {
            run.check();
            Swap move = neighbor(pay, receive, random);
            move.apply();
            var plan = Problem.settle(pay, receive);
            int delta = plan.size() - current;
            if (accept(delta, temperature, delta > 0 ? random.nextDouble() : 0)) {
                current = plan.size();
                if (current < best) {
                    best = current;
                    run.candidate(plan);
                }
            } else {
                move.apply();
            }
            run.iterations++;
            temperature = cool(temperature, run.iterations, options);
        }
        return Stop.ITERATIONS;
    }
}

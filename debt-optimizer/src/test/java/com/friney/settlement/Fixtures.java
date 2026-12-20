package com.friney.settlement;

import com.friney.debtoptimizer.*;
import java.math.BigDecimal;
import java.util.*;
import static com.friney.settlement.Settlement.*;

final class Fixtures {
    static final long SEED = 20261220L;
    static final List<Options> METHODS = List.of(new Greedy(), new Exact(), new Ga(4),
            new Sa(1, .95, 20, 100), new Bnb(), new Dp());
    static OriginalDebt debt(String a, String b, String value) {
        return new OriginalDebt(a, b, new BigDecimal(value));
    }
    static Request request(Options options, OriginalDebt... debts) {
        var people = new TreeSet<String>();
        for (var d : debts) {
            people.add(d.getDebtorId());
            people.add(d.getCreditorId());
        }
        return new Request(people.stream().map(Participant::new).toList(), List.of(debts), options, SEED);
    }
    static Request regression(Options options) {
        return request(options, debt("A","E","8"), debt("B","D","7"), debt("C","D","5"));
    }
    static Request balances(Options options, int... amounts) {
        List<OriginalDebt> debts = new ArrayList<>();
        if (Arrays.stream(amounts).sum() != 0) throw new IllegalArgumentException();
        for (int i = 1; i < amounts.length; i++) {
            String id = Integer.toString(i);
            if (amounts[i] < 0) debts.add(debt(id, "0", Integer.toString(-amounts[i])));
            if (amounts[i] > 0) debts.add(debt("0", id, Integer.toString(amounts[i])));
        }
        return request(options, debts.toArray(OriginalDebt[]::new));
    }
    static List<String> plan(Result result) {
        return result.plan().orElseThrow().stream()
                .map(t -> t.getFromId() + ">" + t.getToId() + "=" + t.getAmount().toPlainString()).toList();
    }
}

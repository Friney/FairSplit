package com.friney.settlement;

import com.friney.debtoptimizer.*;
import java.math.BigDecimal;
import java.util.*;
import static com.friney.settlement.Settlement.*;

record Problem(List<Account> accounts, List<Account> debtors, List<Account> creditors) {
    record Account(String id, BigDecimal balance) {}

    Bounds bounds() {
        return new Bounds(Math.max(debtors.size(), creditors.size()), Math.max(0, accounts.size() - 1));
    }

    static Problem prepare(Run run) {
        Map<String, BigDecimal> net = new LinkedHashMap<>();
        for (Participant p : run.request.participants()) {
            run.check();
            if (net.put(p.getId(), BigDecimal.ZERO) != null)
                throw new IllegalArgumentException("Duplicate participant");
        }
        for (OriginalDebt d : run.request.debts()) {
            run.check();
            if (!net.containsKey(d.getDebtorId()) || !net.containsKey(d.getCreditorId()))
                throw new IllegalArgumentException("Unknown participant");
            BigDecimal amount = d.getAmount();
            // Ограничиваем и отрицательный scale до выравнивания разрядов BigDecimal.
            if (Math.abs((long) amount.scale()) > 1000 || amount.precision() > 1000)
                throw new Run.Halt(Stop.NUMERIC_LIMIT, "Decimal scale or precision exceeds 1000");
            net.merge(d.getDebtorId(), amount.negate(), BigDecimal::add);
            net.merge(d.getCreditorId(), amount, BigDecimal::add);
        }
        List<Account> all = new ArrayList<>(), minus = new ArrayList<>(), plus = new ArrayList<>();
        net.forEach((id, value) -> {
            run.check();
            if (value.signum() == 0) return;
            Account a = new Account(id, value);
            all.add(a);
            (value.signum() < 0 ? minus : plus).add(a);
        });
        return new Problem(List.copyOf(all), List.copyOf(minus), List.copyOf(plus));
    }

    /** Сохраняет порядок очередей. Каждая пара появляется не более одного раза. */
    static List<Transfer> settle(List<Account> pay, List<Account> receive) {
        var plan = new ArrayList<Transfer>();
        int i = 0, j = 0;
        BigDecimal due = BigDecimal.ZERO, claim = BigDecimal.ZERO;
        while (i < pay.size() && j < receive.size()) {
            Account from = pay.get(i), to = receive.get(j);
            if (due.signum() == 0) due = from.balance.negate();
            if (claim.signum() == 0) claim = to.balance;
            BigDecimal x = due.min(claim);
            plan.add(new Transfer(from.id, to.id, x));
            due = due.subtract(x);
            claim = claim.subtract(x);
            if (due.signum() == 0) i++;
            if (claim.signum() == 0) j++;
        }
        if (i != pay.size() || j != receive.size()) throw new IllegalStateException("Unbalanced group");
        return plan;
    }
}

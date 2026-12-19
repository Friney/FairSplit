package com.friney.debtoptimizer;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DebtValidatorTest {
    private final List<Participant> people = List.of(new Participant("c"), new Participant("a"),
            new Participant("b"), new Participant("d"));
    private final List<OriginalDebt> source = List.of(new OriginalDebt("a","d",BigDecimal.TEN),
            new OriginalDebt("b","c",BigDecimal.TEN));

    private Transfer t(String a, String b, int amount) {
        return new Transfer(a,b,BigDecimal.valueOf(amount));
    }

    @Test void independentRejections() {
        for (List<Transfer> plan : List.of(
                List.of(t("a","d",5), t("a","d",5),t("b","c",10)),
                List.of(t("a","b",10),t("b","d",10),t("b","c",10)),
                List.of(t("a","d",10),t("b","c",10),t("a","a",0)),
                List.of(t("a","d",10),t("b","x",10)),
                List.of(t("a","d",9),t("b","c",11)),
                List.of(t("a","d",10),t("b","c",-10)))) {
            assertFalse(DebtValidator.validate(people,source,plan).isValid());
        }
        assertTrue(DebtValidator.validate(people,source,List.of(t("a","c",10),t("b","d",10))).isValid());
        assertFalse(DebtValidator.validate(List.of(new Participant("a")),source,List.of()).isValid());
        assertFalse(DebtValidator.validate(List.of(new Participant("a"),new Participant("a")),
                List.of(),List.of()).isValid());
    }

    @Test void legacyApiUsesLexicographicIdsForTies() {
        var optimizer = new DebtOptimizer();
        var result = optimizer.optimizeGreedy(people,source);
        var first = result.getTransfers().get(0);
        assertEquals("a",first.getFromId());
        assertEquals("c",first.getToId());
        assertTrue(optimizer.validate(people,source,result).isValid());
    }
}

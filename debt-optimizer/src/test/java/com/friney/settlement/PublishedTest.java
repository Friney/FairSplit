package com.friney.settlement;

import com.friney.debtoptimizer.OriginalDebt;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.friney.settlement.Settlement.*;
import static com.friney.settlement.Fixtures.*;

class PublishedTest {
    @Test void patcas2011ExampleOne() {
        for (Options method : List.of(new Greedy(),new Exact(),new Ga(),new Sa())) {
            var input = request(method, debt("1","2","10"),debt("2","3","5"),debt("3","1","5"),
                    debt("1","4","5"),debt("4","5","10"));
            var r = OracleTest.checked(input);
            assertEquals(2, OracleTest.optimum(input));
            if (method instanceof Exact || method instanceof Greedy) {
                assertEquals(Set.of("1>5=10","4>2=5"),new HashSet<>(plan(r)));
            }
            System.out.println(method.method() + " Example 1 " + plan(r) + " " + r.proof());
        }
    }

    @Test void reconstructedPreliminaryCases() {
        List<OriginalDebt> path = new ArrayList<>(), consecutive = new ArrayList<>();
        List<OriginalDebt> triples = new ArrayList<>(), pairs = new ArrayList<>();
        for (int i=1; i<=19; i++) {
            path.add(edge(i,i+1,1));
            consecutive.add(edge(i,i+1,i));
        }
        List<OriginalDebt> cycle = new ArrayList<>(path);
        cycle.add(edge(20,1,1));
        for (int i=1; i<=10; i++) {
            pairs.add(edge(i,i+10,99));
            if (i <= 5) {
                triples.add(edge(i,9+2*i,1));
                triples.add(edge(i,i == 5 ? 20 : 10+2*i,1));
            } else triples.add(edge(i,20,2));
        }
        verify(1,path,1);
        verify(2,cycle,0);
        verify(5,triples,15);
        verify(6,pairs,10);
        verify(13,consecutive,19);
    }

    private OriginalDebt edge(int i, int j, int value) {
        return debt(Integer.toString(i),Integer.toString(j),Integer.toString(value));
    }

    private void verify(int number, List<OriginalDebt> source, int published) {
        Request r = request(new Ga(),source.toArray(OriginalDebt[]::new));
        assertEquals(20,r.participants().size());
        var result = solve(r);
        assertTrue(result.validation().orElseThrow().isValid());
        assertTrue(result.count().orElseThrow() >= published);
        if (result.optimal()) assertEquals(published,result.count().orElseThrow());
        System.out.println("GA case " + number + " transfers=" + result.count().orElseThrow()
                + " " + result.detail() + " " + result.proof());
    }
}

package com.friney.settlement;

import java.util.*;
import org.junit.jupiter.api.Test;
import static com.friney.settlement.GeneticSearch.*;
import static com.friney.settlement.Settlement.*;
import static com.friney.settlement.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class OperatorsTest {
    @Test void journalPages147And149() {
        var accounts = Problem.prepare(new Run(balances(new Ga(), -3,2,1,-5,5))).accounts();
        var a = evaluate(new int[]{0,1,2,3,4}, accounts);
        var b = evaluate(new int[]{1,2,4,3,0}, accounts);
        assertEquals(2, a.fitness());
        assertEquals(1, b.fitness());
        assertEquals(3, decode(a, accounts).size());
        assertArrayEquals(a.genes(), recombine(a,b));
        assertArrayEquals(new int[]{0,1,2,4,3}, recombine(b,a));
        var copy = a.genes().clone();
        invert(copy, 1,4);
        assertArrayEquals(new int[]{0,4,3,2,1}, copy);
        assertSame(a, select(List.of(a,b),0));
        assertSame(a, select(List.of(a,b),1));
        assertSame(b, select(List.of(a,b),2));
    }

    @Test void everyContainedBlockAndStableRemainder() {
        var accounts = Problem.prepare(new Run(balances(new Ga(), -1,1,-2,2,-4,4))).accounts();
        var donor = evaluate(new int[]{0,1,2,3,4,5}, accounts);
        var recipient = evaluate(new int[]{5,3,1,0,2,4}, accounts);
        assertEquals(1, recipient.fitness());
        int[] child = recombine(recipient, donor);
        assertArrayEquals(new int[]{0,1,2,3,5,4}, child);
        assertArrayEquals(new int[]{5,3,1,0,2,4}, recipient.genes());
        assertEquals(3, evaluate(child, accounts).fitness());
    }

    @Test void fitnessIsNotActualCostAndIdsAreDistinct() {
        var accounts = Problem.prepare(new Run(balances(new Ga(), -2,-2,2,2))).accounts();
        var individual = evaluate(new int[]{0,1,2,3}, accounts);
        assertEquals(1, individual.fitness());
        assertEquals(2, decode(individual, accounts).size());
        var other = evaluate(new int[]{1,2,0,3}, accounts);
        assertArrayEquals(new int[]{1,2,0,3}, recombine(individual,other));
    }

    @Test void eliteSurvivesAndAllChildrenArePermutations() {
        Run run = new Run(balances(new Ga(),-2,2,-2,2,-1,1));
        var p = Problem.prepare(run);
        int[] ids = {0,1,2,3,4,5};
        List<Individual> population = new ArrayList<>();
        for (int i=0; i<100; i++) population.add(evaluate(ids.clone(),p.accounts()));
        for (int step=0; step<12; step++) {
            var next = generation(population,p,run);
            assertEquals(100, next.size());
            for (int i=0; i<5; i++) assertSame(population.get(i),next.get(i));
            for (var c : next) assertArrayEquals(ids,Arrays.stream(c.genes()).sorted().toArray());
            next.sort(Comparator.comparingInt(Individual::fitness).reversed());
            population = next;
        }
    }

    @Test void swapWithinOneQueueIsReversible() {
        var p = Problem.prepare(new Run(regression(new Sa())));
        var pay = new ArrayList<>(p.debtors());
        var receive = new ArrayList<>(p.creditors());
        assertEquals(4, Problem.settle(pay,receive).size());
        var controlled = new Random() {
            @Override public boolean nextBoolean() { return false; }
            @Override public int nextInt(int bound) { return 0; }
        };
        var move = AnnealingSearch.neighbor(pay,receive,controlled);
        move.apply();
        assertEquals(p.debtors(),pay);
        assertEquals(p.creditors().reversed(),receive);
        assertEquals(3, Problem.settle(pay,receive).size());
        move.apply();
        assertEquals(p.creditors(),receive);
        assertEquals(4, Problem.settle(pay,receive).size());
    }

    @Test void metropolisAndCooling() {
        assertTrue(AnnealingSearch.accept(1,1,0.36));
        assertFalse(AnnealingSearch.accept(1,1,0.37));
        assertFalse(AnnealingSearch.accept(1,1,Math.exp(-1)));
        assertTrue(AnnealingSearch.accept(0,0,.99));
        assertTrue(AnnealingSearch.accept(-2,1,.99));
        assertFalse(AnnealingSearch.accept(1,0,0));
        assertEquals(1, AnnealingSearch.cool(1,99,new Sa()));
        assertEquals(.95, AnnealingSearch.cool(1,100,new Sa()));
        assertEquals(.5, AnnealingSearch.cool(2,3,new Sa(2,.25,3,30)));
    }

    @Test void annealingReturnsBestEvenAfterAcceptedWorsening() {
        // With two unequal matched pairs, each swap toggles the cost between 2 and 3.
        // At this test temperature exp(-1/T) rounds to one, so every step is accepted.
        for (int steps : List.of(1,2)) {
            var r = OracleTest.checked(balances(new Sa(1e30,.95,100,steps),-5,-3,3,5));
            assertEquals(steps,r.iterations());
            assertEquals(2,r.count().orElseThrow());
        }
    }
}

package com.friney.settlement;

import com.friney.debtoptimizer.Transfer;
import java.math.BigDecimal;
import java.util.*;
import static com.friney.settlement.Settlement.*;

final class GeneticSearch {
    static final int SIZE = 100, ELITE = 5;
    static final double MUTATION = 0.5;

    // Each block is a zero-sum segment of the permutation, identified by participant index.
    record Individual(int[] genes, List<int[]> blocks) {
        int fitness() { return blocks.size(); }
    }

    static Individual evaluate(int[] genes, List<Problem.Account> accounts) {
        List<int[]> blocks = new ArrayList<>();
        int start = 0;
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = 0; i < genes.length; i++) {
            sum = sum.add(accounts.get(genes[i]).balance());
            if (sum.signum() == 0) {
                blocks.add(Arrays.copyOfRange(genes, start, i + 1));
                start = i + 1;
            }
        }
        if (start != genes.length) throw new IllegalStateException("Nonzero final sum");
        return new Individual(genes, blocks);
    }

    static int[] recombine(Individual recipient, Individual donor) {
        int n = recipient.genes.length;
        int[] owner = new int[n], remaining = new int[recipient.fitness()];
        int[] cursor = new int[recipient.fitness()], child = new int[n];
        boolean[] moved = new boolean[n];
        int offset = 0;
        for (int i = 0; i < recipient.fitness(); i++) {
            int[] block = recipient.blocks.get(i);
            cursor[i] = offset;
            remaining[i] = block.length;
            offset += block.length;
            for (int gene : block) owner[gene] = i;
        }
        // Process every donor block. A whole remainder stays in recipient order (p. 149).
        nextBlock:
        for (int[] block : donor.blocks) {
            int group = owner[block[0]];
            if (block.length >= remaining[group]) continue;
            for (int gene : block) if (owner[gene] != group) continue nextBlock;
            for (int gene : block) {
                child[cursor[group]++] = gene;
                moved[gene] = true;
            }
            remaining[group] -= block.length;
        }
        for (int gene : recipient.genes) if (!moved[gene]) child[cursor[owner[gene]]++] = gene;
        return child;
    }

    static void invert(int[] genes, int left, int right) {
        while (left < right) {
            int tmp = genes[left];
            genes[left++] = genes[right];
            genes[right--] = tmp;
        }
    }

    static Individual select(List<Individual> population, long ticket) {
        for (Individual individual : population) {
            ticket -= individual.fitness();
            if (ticket < 0) return individual;
        }
        throw new IllegalArgumentException("Invalid roulette ticket");
    }

    private static int[] shuffled(int n, Random random) {
        int[] genes = new int[n];
        for (int i = 0; i < n; i++) {
            int j = random.nextInt(i + 1);
            genes[i] = genes[j];
            genes[j] = i;
        }
        return genes;
    }

    static List<Transfer> decode(Individual individual, List<Problem.Account> accounts) {
        List<Transfer> plan = new ArrayList<>();
        for (int[] block : individual.blocks) {
            List<Problem.Account> pay = new ArrayList<>(), receive = new ArrayList<>();
            for (int gene : block) {
                var a = accounts.get(gene);
                (a.balance().signum() < 0 ? pay : receive).add(a);
            }
            plan.addAll(Problem.settle(pay, receive));
        }
        return plan;
    }

    static List<Individual> generation(List<Individual> sorted, Problem problem, Run run) {
        var next = new ArrayList<>(sorted.subList(0, ELITE));
        long weight = sorted.stream().mapToLong(Individual::fitness).sum();
        Random rng = run.random;
        while (next.size() < SIZE) {
            run.check();
            Individual a = select(sorted, rng.nextLong(weight));
            Individual b = select(sorted, rng.nextLong(weight));
            for (int i = 0; i < 2 && next.size() < SIZE; i++) {
                int[] child = i == 0 ? recombine(a, b) : recombine(b, a);
                if (rng.nextDouble() < MUTATION) {
                    int x = rng.nextInt(child.length), y = rng.nextInt(child.length - 1);
                    if (y >= x) y++;
                    invert(child, Math.min(x, y), Math.max(x, y));
                }
                next.add(evaluate(child, problem.accounts()));
            }
        }
        return next;
    }

    static Stop solve(Run run, Problem p, Ga options) {
        run.begin();
        List<Individual> population = new ArrayList<>(SIZE);
        for (int i = 0; i < SIZE; i++) {
            run.check();
            population.add(evaluate(shuffled(p.accounts().size(), run.random), p.accounts()));
        }
        Comparator<Individual> bestFirst = Comparator.comparingInt(Individual::fitness).reversed();
        population.sort(bestFirst);
        Individual best = population.getFirst();
        run.candidate(decode(best, p.accounts()));
        while (run.iterations < options.generations()) {
            population = generation(population, p, run);
            population.sort(bestFirst);
            run.iterations++;
            if (population.getFirst().fitness() > best.fitness()) {
                best = population.getFirst();
                run.candidate(decode(best, p.accounts()));
            }
        }
        run.detail = "fitness=" + best.fitness();
        return Stop.ITERATIONS;
    }
}

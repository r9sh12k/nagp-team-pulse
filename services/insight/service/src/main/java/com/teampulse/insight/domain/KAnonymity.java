package com.teampulse.insight.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Privacy rule P2 (ADR-006): any figure derived from other people's data needs at least k distinct
 * contributors, otherwise it is suppressed.
 *
 * <p><b>Complementary suppression</b> for breakdowns: if exactly one child cell is suppressed while the
 * parent total is visible, the hidden value could be recovered by subtraction. In that case the next
 * smallest visible cell is suppressed as well (P5.3).
 */
public final class KAnonymity {

    private KAnonymity() {
    }

    /** Raw aggregate of one cell (node × period × type). */
    public record Cell(String key, BigDecimal sum, long events, long participants) {
        public static Cell empty(String key) {
            return new Cell(key, BigDecimal.ZERO, 0, 0);
        }
    }

    /**
     * What may be shown for a cell. When {@code suppressed}, every number is {@code null} — not even the
     * participant count is disclosed.
     */
    public record ShownCell(String key, BigDecimal sum, Long events, Long participants, boolean suppressed) {
        static ShownCell visible(Cell c) {
            return new ShownCell(c.key(), c.sum(), c.events(), c.participants(), false);
        }

        static ShownCell hidden(Cell c) {
            return new ShownCell(c.key(), null, null, null, true);
        }
    }

    /** A single figure (trend point, team-goal progress): shown only with ≥ k participants. */
    public static ShownCell single(Cell cell, int k) {
        requireValidK(k);
        return cell.participants() >= k ? ShownCell.visible(cell) : ShownCell.hidden(cell);
    }

    /** A breakdown of sibling cells under a visible parent: k-anonymity + complementary suppression. */
    public static List<ShownCell> breakdown(List<Cell> cells, int k) {
        requireValidK(k);
        List<Cell> visible = new ArrayList<>();
        int suppressedCount = 0;
        for (Cell c : cells) {
            if (c.participants() >= k) {
                visible.add(c);
            } else {
                suppressedCount++;
            }
        }
        Optional<Cell> complementary = Optional.empty();
        if (suppressedCount == 1 && !visible.isEmpty()) {
            complementary = visible.stream()
                    .min(Comparator.comparingLong(Cell::participants).thenComparing(Cell::sum).thenComparing(Cell::key));
        }
        List<ShownCell> shown = new ArrayList<>(cells.size());
        for (Cell c : cells) {
            boolean hide = c.participants() < k || complementary.map(x -> x.key().equals(c.key())).orElse(false);
            shown.add(hide ? ShownCell.hidden(c) : ShownCell.visible(c));
        }
        return shown;
    }

    private static void requireValidK(int k) {
        if (k < 2) {
            throw new IllegalArgumentException("k must be at least 2");
        }
    }
}

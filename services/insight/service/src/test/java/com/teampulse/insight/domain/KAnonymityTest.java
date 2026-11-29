package com.teampulse.insight.domain;

import com.teampulse.insight.domain.KAnonymity.Cell;
import com.teampulse.insight.domain.KAnonymity.ShownCell;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Privacy rule P2 and complementary suppression (P5.3). */
class KAnonymityTest {

    private static final int K = 5;

    @Test
    void kMinusOneParticipantsAreSuppressedAndKAreShown() {
        assertThat(KAnonymity.single(cell("a", "1000", 4), K).suppressed()).isTrue();
        ShownCell shown = KAnonymity.single(cell("a", "1000", 5), K);
        assertThat(shown.suppressed()).isFalse();
        assertThat(shown.sum()).isEqualByComparingTo("1000");
    }

    @Test
    void suppressedCellsDiscloseNothingNotEvenTheParticipantCount() {
        ShownCell hidden = KAnonymity.single(cell("a", "1000", 1), K);

        assertThat(hidden.sum()).isNull();
        assertThat(hidden.events()).isNull();
        assertThat(hidden.participants()).isNull();
    }

    @Test
    void aSingleSuppressedChildForcesComplementarySuppressionOfTheNextSmallest() {
        List<ShownCell> shown = KAnonymity.breakdown(List.of(
                cell("small", "100", 3),     // below k
                cell("medium", "900", 6),    // next smallest -> complementary suppression
                cell("large", "5000", 40)), K);

        assertThat(shown).extracting(ShownCell::key, ShownCell::suppressed)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("small", true),
                        org.assertj.core.groups.Tuple.tuple("medium", true),
                        org.assertj.core.groups.Tuple.tuple("large", false));
    }

    @Test
    void twoOrMoreSuppressedChildrenNeedNoComplementaryCell() {
        List<ShownCell> shown = KAnonymity.breakdown(List.of(
                cell("a", "100", 2), cell("b", "200", 3), cell("c", "5000", 40)), K);

        assertThat(shown).filteredOn(ShownCell::suppressed).hasSize(2);
        assertThat(shown.get(2).suppressed()).isFalse();
    }

    @Test
    void allVisibleWhenEveryChildReachesK() {
        assertThat(KAnonymity.breakdown(List.of(cell("a", "1", 5), cell("b", "2", 9)), K))
                .noneMatch(ShownCell::suppressed);
    }

    @Test
    void rejectsADegenerateK() {
        assertThatThrownBy(() -> KAnonymity.single(cell("a", "1", 1), 1)).isInstanceOf(IllegalArgumentException.class);
    }

    private static Cell cell(String key, String sum, long participants) {
        return new Cell(key, new BigDecimal(sum), participants * 3, participants);
    }
}

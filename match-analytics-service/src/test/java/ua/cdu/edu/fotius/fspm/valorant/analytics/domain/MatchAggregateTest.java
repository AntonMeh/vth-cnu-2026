package ua.cdu.edu.fotius.fspm.valorant.analytics.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.DeltaRR;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchResult;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerPerformance;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RosterId;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Pure Domain Unit Tests: Match Aggregate & Value Objects")
class MatchAggregateTest {

    @Test
    @DisplayName("GIVEN MatchId, RosterId, PlayerId WHEN null or blank THEN throws DomainException")
    void shouldValidateIdentifiers() {
        DomainException matchIdEx = assertThrows(DomainException.class, () -> new MatchId("  "));
        assertEquals("INVALID_MATCH_ID", matchIdEx.getCode());

        DomainException rosterIdEx = assertThrows(DomainException.class, () -> new RosterId(null));
        assertEquals("INVALID_ROSTER_ID", rosterIdEx.getCode());

        DomainException playerIdEx = assertThrows(DomainException.class, () -> new PlayerId(""));
        assertEquals("INVALID_PLAYER_ID", playerIdEx.getCode());
    }

    @Test
    @DisplayName("GIVEN identifiers with surrounding whitespace WHEN compared THEN trimmed and equal by value")
    void shouldTrimAndCompareIdentifiersByValue() {
        assertEquals(new MatchId("m-1"), new MatchId("  m-1 "));
        assertEquals(new RosterId("r-101"), new RosterId(" r-101 "));
        assertEquals(new PlayerId("p-001"), new PlayerId(" p-001 "));
    }

    @Test
    @DisplayName("GIVEN PlayerPerformance WHEN any stat is negative THEN throws corresponding DomainException")
    void shouldRejectNegativePerformanceMetrics() {
        DomainException killsEx = assertThrows(DomainException.class, () -> new PlayerPerformance(-1, 10, 5, 250));
        assertEquals("INVALID_KILLS", killsEx.getCode());

        DomainException deathsEx = assertThrows(DomainException.class, () -> new PlayerPerformance(15, -1, 5, 250));
        assertEquals("INVALID_DEATHS", deathsEx.getCode());

        DomainException assistsEx = assertThrows(DomainException.class, () -> new PlayerPerformance(15, 10, -2, 250));
        assertEquals("INVALID_ASSISTS", assistsEx.getCode());

        DomainException acsEx = assertThrows(DomainException.class, () -> new PlayerPerformance(15, 10, 5, -10));
        assertEquals("INVALID_COMBAT_SCORE", acsEx.getCode());
    }

    @Test
    @DisplayName("GIVEN all zero stats WHEN creating PlayerPerformance THEN valid boundary value")
    void shouldAcceptZeroPerformanceMetrics() {
        assertDoesNotThrow(() -> new PlayerPerformance(0, 0, 0, 0));
    }

    @Test
    @DisplayName("GIVEN two identical PlayerPerformance instances WHEN compared THEN are equal by value")
    void shouldComparePlayerPerformanceByValue() {
        var perf1 = new PlayerPerformance(22, 12, 5, 310);
        var perf2 = new PlayerPerformance(22, 12, 5, 310);
        assertEquals(perf1, perf2);
        assertEquals(perf1.hashCode(), perf2.hashCode());
    }

    @Test
    @DisplayName("GIVEN DeltaRR WHEN tierStatus is blank THEN throws INVALID_TIER_STATUS and accepts negative delta")
    void shouldValidateDeltaRR() {
        DomainException ex = assertThrows(DomainException.class, () -> new DeltaRR(20, "  "));
        assertEquals("INVALID_TIER_STATUS", ex.getCode());

        var demoted = new DeltaRR(-18, " DEMOTED ");
        var same = new DeltaRR(-18, "DEMOTED");
        assertEquals(-18, demoted.value());
        assertEquals("DEMOTED", demoted.tierStatus());
        assertEquals(demoted, same);
    }

    @Test
    @DisplayName("GIVEN valid inputs WHEN Match.record is called THEN creates Match with generated MatchId and trimmed map")
    void shouldRecordValidMatch() {
        Match match = Match.record(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            " Ascent ",
            MatchResult.fromWin(true),
            5,
            new PlayerPerformance(22, 12, 5, 310),
            new DeltaRR(25, "PROMOTED")
        );

        assertNotNull(match.getId());
        assertFalse(match.getId().value().isBlank());
        assertEquals("Ascent", match.getMapName());
        assertEquals(MatchResult.WIN, match.getResult());
        assertTrue(match.getResult().isWin());
        assertEquals(5, match.getRoundMargin());
    }

    @Test
    @DisplayName("GIVEN two recorded matches WHEN created THEN generated MatchIds are unique")
    void shouldGenerateUniqueMatchIds() {
        Match first = Match.record(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "Ascent",
            MatchResult.WIN,
            0,
            new PlayerPerformance(10, 10, 5, 200),
            new DeltaRR(12, "MAINTAINED")
        );
        Match second = Match.record(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "Ascent",
            MatchResult.LOSS,
            0,
            new PlayerPerformance(10, 10, 5, 200),
            new DeltaRR(-12, "MAINTAINED")
        );

        assertNotEquals(first.getId(), second.getId());
        assertFalse(second.getResult().isWin());
    }

    @Test
    @DisplayName("GIVEN blank mapName or negative roundMargin WHEN recording Match THEN throws DomainException")
    void shouldRejectInvalidMatchDetails() {
        DomainException mapEx = assertThrows(DomainException.class, () -> Match.record(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "  ",
            MatchResult.WIN,
            5,
            new PlayerPerformance(20, 10, 5, 300),
            new DeltaRR(20, "MAINTAINED")
        ));
        assertEquals("INVALID_MAP_NAME", mapEx.getCode());

        DomainException marginEx = assertThrows(DomainException.class, () -> Match.record(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "Bind",
            MatchResult.LOSS,
            -3,
            new PlayerPerformance(10, 18, 2, 150),
            new DeltaRR(-15, "MAINTAINED")
        ));
        assertEquals("INVALID_ROUND_MARGIN", marginEx.getCode());
    }
}

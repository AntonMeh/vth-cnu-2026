package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.DeltaRR;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchResult;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerPerformance;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RosterId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Application Unit Tests: MatchApplicationService")
class MatchApplicationServiceTest {

    private MatchRepository matchRepository;
    private RankCalculatorClient rankClient;
    private RosterServiceClient rosterClient;
    private MatchApplicationService service;

    @BeforeEach
    void setUp() {
        matchRepository = Mockito.mock(MatchRepository.class);
        rankClient = Mockito.mock(RankCalculatorClient.class);
        rosterClient = Mockito.mock(RosterServiceClient.class);
        service = new MatchApplicationService(matchRepository, rankClient, rosterClient);
    }

    @Test
    @DisplayName("GIVEN LOCKED roster WHEN submitMatch THEN orchestrates verification, rating, archiving, and persistence in order")
    void shouldOrchestrateMatchSubmissionInOrder() {
        String token = "Bearer test-jwt";
        when(rosterClient.getRoster("r-101", token))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", "LOCKED", null, null));
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));

        Match match = service.submitMatch(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "Ascent",
            MatchResult.WIN,
            5,
            new PlayerPerformance(22, 12, 5, 310),
            false,
            token
        );

        assertEquals(25, match.getDeltaRR().value());
        assertEquals("PROMOTED", match.getDeltaRR().tierStatus());

        InOrder inOrder = Mockito.inOrder(rosterClient, rankClient, matchRepository);
        inOrder.verify(rosterClient).getRoster("r-101", token);
        inOrder.verify(rankClient).calculateRating(any());
        inOrder.verify(rosterClient).archiveRoster("r-101", token);
        inOrder.verify(matchRepository).save(match);
        verify(rosterClient, never()).unarchiveRoster(any(), any());
    }

    @Test
    @DisplayName("GIVEN persistence failure after archiving WHEN submitMatch THEN compensates with unarchiveRoster and throws MatchPersistenceException")
    void shouldCompensateWithUnarchiveWhenPersistenceFails() {
        String token = "Bearer test-jwt";
        when(rosterClient.getRoster("r-101", token))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", "LOCKED", null, null));
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(20, "MAINTAINED"));
        doThrow(new RuntimeException("DB down")).when(matchRepository).save(any(Match.class));

        assertThrows(MatchPersistenceException.class, () -> service.submitMatch(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "Ascent",
            MatchResult.WIN,
            4,
            new PlayerPerformance(20, 14, 4, 280),
            false,
            token
        ));

        verify(rosterClient).archiveRoster("r-101", token);
        verify(rosterClient).unarchiveRoster("r-101", token);
    }

    @Test
    @DisplayName("GIVEN DRAFT roster WHEN submitMatch THEN fails fast with ROSTER_NOT_LOCKED and skips rank/archive/save")
    void shouldFailFastWhenRosterIsDraft() {
        String token = "Bearer test-jwt";
        when(rosterClient.getRoster("r-101", token))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", "DRAFT", null, null));

        DomainException ex = assertThrows(DomainException.class, () -> service.submitMatch(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "Ascent",
            MatchResult.WIN,
            4,
            new PlayerPerformance(20, 14, 4, 280),
            false,
            token
        ));

        assertEquals("ROSTER_NOT_LOCKED", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
        verify(rosterClient, never()).archiveRoster(any(), any());
    }

    @Test
    @DisplayName("GIVEN ARCHIVED roster WHEN submitMatch THEN fails fast with MATCH_ALREADY_SUBMITTED and skips rank/archive/save")
    void shouldFailFastWhenRosterIsArchived() {
        String token = "Bearer test-jwt";
        when(rosterClient.getRoster("r-101", token))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", "ARCHIVED", null, null));

        DomainException ex = assertThrows(DomainException.class, () -> service.submitMatch(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "Ascent",
            MatchResult.WIN,
            4,
            new PlayerPerformance(20, 14, 4, 280),
            false,
            token
        ));

        assertEquals("MATCH_ALREADY_SUBMITTED", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
        verify(rosterClient, never()).archiveRoster(any(), any());
    }

    @Test
    @DisplayName("GIVEN playerId WHEN getMatchHistory THEN delegates to MatchRepository")
    void shouldDelegateMatchHistoryToRepository() {
        PlayerId playerId = new PlayerId("p-001");
        Match expected = new Match(
            new MatchId("m-1"),
            new RosterId("r-101"),
            playerId,
            "Ascent",
            MatchResult.WIN,
            5,
            new PlayerPerformance(20, 10, 6, 300),
            new DeltaRR(24, "PROMOTED")
        );
        when(matchRepository.findByPlayerId(playerId)).thenReturn(List.of(expected));

        List<Match> actual = service.getMatchHistory(playerId);

        assertEquals(List.of(expected), actual);
        verify(matchRepository).findByPlayerId(playerId);
    }
}

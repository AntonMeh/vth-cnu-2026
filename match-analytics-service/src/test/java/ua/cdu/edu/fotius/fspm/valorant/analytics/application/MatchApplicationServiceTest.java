package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;
import ua.cdu.edu.fotius.fspm.valorant.analytics.application.MatchApplicationService.SubmitMatchCommand;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.DeltaRR;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryEntry;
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

    private static final String TOKEN = "Bearer test-jwt";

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
        stubRosterStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));

        Match match = service.submitMatch(validCommand(), TOKEN);

        assertEquals(25, match.getDeltaRR().value());
        assertEquals("PROMOTED", match.getDeltaRR().tierStatus());

        InOrder inOrder = Mockito.inOrder(rosterClient, rankClient, matchRepository);
        inOrder.verify(rosterClient).getRoster("r-101", TOKEN);
        inOrder.verify(rankClient).calculateRating(any());
        inOrder.verify(rosterClient).archiveRoster("r-101", TOKEN);
        inOrder.verify(matchRepository).save(match);
        verify(rosterClient, never()).unarchiveRoster(any(), any());
    }

    @Test
    @DisplayName("GIVEN SubmitMatchCommand WHEN submitMatch THEN passes exact stats to RankCalculatorClient")
    void shouldPassAllMetricsToRankCalculator() {
        stubRosterStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(20, "MAINTAINED"));

        service.submitMatch(validCommand(), TOKEN);

        ArgumentCaptor<RankCalculatorClient.RankCalculationRequest> captor =
            ArgumentCaptor.forClass(RankCalculatorClient.RankCalculationRequest.class);
        verify(rankClient).calculateRating(captor.capture());

        var sent = captor.getValue();
        assertTrue(sent.isWin());
        assertEquals(5, sent.roundMargin());
        assertEquals(22, sent.kills());
        assertEquals(12, sent.deaths());
        assertEquals(5, sent.assists());
        assertEquals(310, sent.combatScore());
        assertFalse(sent.isAfk());
    }

    @Test
    @DisplayName("GIVEN blank mapName WHEN submitMatch THEN fails fast before calling external services")
    void shouldFailFastBeforeExternalCallsWhenMapNameIsBlank() {
        var invalidCommand = new SubmitMatchCommand(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "   ",
            MatchResult.WIN,
            5,
            new PlayerPerformance(20, 10, 5, 300),
            false
        );

        DomainException ex = assertThrows(DomainException.class, () -> service.submitMatch(invalidCommand, TOKEN));

        assertEquals("INVALID_MAP_NAME", ex.getCode());
        verifyNoInteractions(rosterClient, rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN persistence failure after archiving WHEN submitMatch THEN compensates with unarchiveRoster and throws MatchPersistenceException")
    void shouldCompensateWithUnarchiveWhenPersistenceFails() {
        stubRosterStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(20, "MAINTAINED"));
        doThrow(new RuntimeException("DB down")).when(matchRepository).save(any(Match.class));

        assertThrows(MatchPersistenceException.class, () -> service.submitMatch(validCommand(), TOKEN));

        verify(rosterClient).archiveRoster("r-101", TOKEN);
        verify(rosterClient).unarchiveRoster("r-101", TOKEN);
    }

    @Test
    @DisplayName("GIVEN compensation itself fails WHEN persistence fails THEN still throws MatchPersistenceException without hiding original error")
    void shouldNotHideOriginalPersistenceErrorWhenCompensationFails() {
        stubRosterStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(20, "MAINTAINED"));
        doThrow(new RuntimeException("DB down")).when(matchRepository).save(any(Match.class));
        doThrow(new RuntimeException("Roster service down")).when(rosterClient).unarchiveRoster("r-101", TOKEN);

        MatchPersistenceException ex = assertThrows(MatchPersistenceException.class,
            () -> service.submitMatch(validCommand(), TOKEN));

        assertTrue(ex.getMessage().contains("DB down"));
        verify(rosterClient).unarchiveRoster("r-101", TOKEN);
    }

    @Test
    @DisplayName("GIVEN DRAFT roster WHEN submitMatch THEN fails fast with ROSTER_NOT_LOCKED and skips rank/archive/save")
    void shouldFailFastWhenRosterIsDraft() {
        stubRosterStatus("DRAFT");

        DomainException ex = assertThrows(DomainException.class, () -> service.submitMatch(validCommand(), TOKEN));

        assertEquals("ROSTER_NOT_LOCKED", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
        verify(rosterClient, never()).archiveRoster(any(), any());
    }

    @Test
    @DisplayName("GIVEN ARCHIVED roster WHEN submitMatch THEN fails fast with MATCH_ALREADY_SUBMITTED and skips rank/archive/save")
    void shouldFailFastWhenRosterIsArchived() {
        stubRosterStatus("ARCHIVED");

        DomainException ex = assertThrows(DomainException.class, () -> service.submitMatch(validCommand(), TOKEN));

        assertEquals("MATCH_ALREADY_SUBMITTED", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
        verify(rosterClient, never()).archiveRoster(any(), any());
    }

    @Test
    @DisplayName("GIVEN roster-service returns 404 WHEN submitMatch THEN throws ROSTER_NOT_FOUND")
    void shouldRejectWithRosterNotFoundWhenRosterServiceReturns404() {
        doThrow(httpError(HttpStatus.NOT_FOUND)).when(rosterClient).getRoster("r-101", TOKEN);

        DomainException ex = assertThrows(DomainException.class, () -> service.submitMatch(validCommand(), TOKEN));

        assertEquals("ROSTER_NOT_FOUND", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN roster-service returns 500 WHEN submitMatch THEN throws ROSTER_VERIFICATION_FAILED")
    void shouldRejectWithRosterVerificationFailedWhenRosterServiceReturns500() {
        doThrow(httpError(HttpStatus.INTERNAL_SERVER_ERROR)).when(rosterClient).getRoster("r-101", TOKEN);

        DomainException ex = assertThrows(DomainException.class, () -> service.submitMatch(validCommand(), TOKEN));

        assertEquals("ROSTER_VERIFICATION_FAILED", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN archive returns 409 (race condition) WHEN submitMatch THEN throws MATCH_ALREADY_SUBMITTED and never saves")
    void shouldRejectWithMatchAlreadySubmittedWhenArchiveReturns409() {
        stubRosterStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(httpError(HttpStatus.CONFLICT)).when(rosterClient).archiveRoster("r-101", TOKEN);

        DomainException ex = assertThrows(DomainException.class, () -> service.submitMatch(validCommand(), TOKEN));

        assertEquals("MATCH_ALREADY_SUBMITTED", ex.getCode());
        verify(matchRepository, never()).save(any());
    }

    @Test
    @DisplayName("GIVEN playerId WHEN getMatchHistory THEN delegates to MatchRepository")
    void shouldDelegateMatchHistoryToRepository() {
        PlayerId playerId = new PlayerId("p-001");
        MatchHistoryEntry expected = new MatchHistoryEntry(
            new MatchId("m-1"),
            "Ascent",
            MatchResult.WIN,
            new DeltaRR(24, "PROMOTED")
        );
        when(matchRepository.findHistoryByPlayerId(playerId)).thenReturn(List.of(expected));

        List<MatchHistoryEntry> actual = service.getMatchHistory(playerId);

        assertEquals(List.of(expected), actual);
        verify(matchRepository).findHistoryByPlayerId(playerId);
    }

    private SubmitMatchCommand validCommand() {
        return new SubmitMatchCommand(
            new RosterId("r-101"),
            new PlayerId("p-001"),
            "Ascent",
            MatchResult.WIN,
            5,
            new PlayerPerformance(22, 12, 5, 310),
            false
        );
    }

    private void stubRosterStatus(String status) {
        when(rosterClient.getRoster("r-101", TOKEN))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", status, null, null));
    }

    private HttpClientResponseException httpError(HttpStatus status) {
        HttpClientResponseException ex = mock(HttpClientResponseException.class);
        when(ex.getStatus()).thenReturn(status);
        when(ex.getMessage()).thenReturn(status.getReason());
        return ex;
    }
}

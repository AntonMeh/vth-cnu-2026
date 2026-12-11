package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import io.micronaut.http.client.exceptions.HttpClientResponseException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.DeltaRR;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryEntry;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchResult;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerPerformance;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RosterId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

import java.util.List;

@Singleton
public class MatchApplicationService {

    private static final Logger log = LoggerFactory.getLogger(MatchApplicationService.class);

    public record SubmitMatchCommand(
        RosterId rosterId,
        PlayerId playerId,
        String mapName,
        MatchResult result,
        int roundMargin,
        PlayerPerformance performance,
        boolean isAfk
    ) {}

    private final MatchRepository matchRepository;
    private final RankCalculatorClient rankClient;
    private final RosterServiceClient rosterClient;

    @Inject
    public MatchApplicationService(MatchRepository matchRepository,
                                   RankCalculatorClient rankClient,
                                   RosterServiceClient rosterClient) {
        this.matchRepository = matchRepository;
        this.rankClient = rankClient;
        this.rosterClient = rosterClient;
    }

    public Match submitMatch(SubmitMatchCommand command, String authToken) {
        // 1. Fail-fast domain validation before any external service call
        Match.validateDetails(command.mapName(), command.roundMargin());

        // 2. Check roster status (fail-fast)
        verifyRosterLocked(command.rosterId(), authToken);

        // 3. Calculate rating
        var rankRes = rankClient.calculateRating(new RankCalculatorClient.RankCalculationRequest(
            command.result().isWin(),
            command.roundMargin(),
            command.performance().kills(),
            command.performance().deaths(),
            command.performance().assists(),
            command.performance().combatScore(),
            command.isAfk()
        ));
        log.info("submitMatch - rank calc: deltaRR={}, tierStatus={}", rankRes.deltaRR(), rankRes.tierStatus());

        DeltaRR deltaRR = new DeltaRR(rankRes.deltaRR(), rankRes.tierStatus());
        Match match = Match.record(
            command.rosterId(),
            command.playerId(),
            command.mapName(),
            command.result(),
            command.roundMargin(),
            command.performance(),
            deltaRR
        );

        // 4. Archive roster FIRST (outside DB transaction)
        //    If archive fails, no match is persisted — atomicity preserved
        archiveRoster(command.rosterId(), authToken);

        // 5. Persist match in DB transaction with Saga compensation on failure
        try {
            matchRepository.save(match);
        } catch (Exception e) {
            try {
                rosterClient.unarchiveRoster(command.rosterId().value(), authToken);
                log.info("submitMatch - compensated: roster {} unarchived", command.rosterId().value());
            } catch (Exception ignored) {
                log.warn("submitMatch - compensation failed for roster {}: {}", command.rosterId().value(), ignored.getMessage());
            }
            throw new MatchPersistenceException("Failed to persist match: " + e.getMessage(), e);
        }

        log.info("submitMatch - match recorded: matchId={}", match.getId().value());
        return match;
    }

    public List<MatchHistoryEntry> getMatchHistory(PlayerId playerId) {
        return matchRepository.findHistoryByPlayerId(playerId);
    }

    private void verifyRosterLocked(RosterId rosterId, String authToken) {
        try {
            var roster = rosterClient.getRoster(rosterId.value(), authToken);
            if ("ARCHIVED".equals(roster.status())) {
                log.warn("submitMatch - roster {} is ARCHIVED (already submitted), rejecting", rosterId.value());
                throw new DomainException(
                    "MATCH_ALREADY_SUBMITTED",
                    "Match already submitted for roster " + rosterId.value()
                );
            }
            if (!"LOCKED".equals(roster.status())) {
                log.warn("submitMatch - roster {} is {} (not LOCKED), rejecting", rosterId.value(), roster.status());
                throw new DomainException(
                    "ROSTER_NOT_LOCKED",
                    "Roster must be LOCKED before match submission (current status: " + roster.status() + ")"
                );
            }
        } catch (DomainException e) {
            throw e;
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 404) {
                throw new DomainException(
                    "ROSTER_NOT_FOUND",
                    "Roster not found for roster " + rosterId.value()
                );
            }
            throw new DomainException(
                "ROSTER_VERIFICATION_FAILED",
                "Could not verify roster status for roster " + rosterId.value() + ": " + e.getMessage()
            );
        } catch (Exception e) {
            throw new DomainException(
                "ROSTER_VERIFICATION_FAILED",
                "Could not verify roster status for roster " + rosterId.value() + ": " + e.getMessage()
            );
        }
    }

    private void archiveRoster(RosterId rosterId, String authToken) {
        try {
            rosterClient.archiveRoster(rosterId.value(), authToken);
            log.info("submitMatch - roster {} archived", rosterId.value());
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 409) {
                log.warn("submitMatch - roster {} already archived (409), client inconsistent", rosterId.value());
                throw new DomainException(
                    "MATCH_ALREADY_SUBMITTED",
                    "Match already submitted for roster " + rosterId.value()
                );
            }
            log.warn("submitMatch - failed to archive roster {}: {}", rosterId.value(), e.getMessage());
            throw new DomainException(
                "ROSTER_ARCHIVE_FAILED",
                "Failed to archive roster " + rosterId.value() + ": " + e.getMessage()
            );
        } catch (Exception e) {
            log.warn("submitMatch - failed to archive roster {}: {}", rosterId.value(), e.getMessage());
            throw new DomainException(
                "ROSTER_ARCHIVE_FAILED",
                "Failed to archive roster " + rosterId.value() + ": " + e.getMessage()
            );
        }
    }
}

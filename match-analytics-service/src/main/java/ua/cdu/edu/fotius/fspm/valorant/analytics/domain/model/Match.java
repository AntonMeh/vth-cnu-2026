package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

import java.util.Objects;

public class Match {
    private final MatchId id;
    private final RosterId rosterId;
    private final PlayerId playerId;
    private final String mapName;
    private final MatchResult result;
    private final int roundMargin;
    private final PlayerPerformance performance;
    private final DeltaRR deltaRR;

    public static void validateDetails(String mapName, int roundMargin) {
        if (mapName == null || mapName.isBlank()) {
            throw new DomainException("INVALID_MAP_NAME", "Map name is required");
        }
        if (roundMargin < 0) {
            throw new DomainException("INVALID_ROUND_MARGIN", "Round margin cannot be negative");
        }
    }

    public Match(MatchId id,
                 RosterId rosterId,
                 PlayerId playerId,
                 String mapName,
                 MatchResult result,
                 int roundMargin,
                 PlayerPerformance performance,
                 DeltaRR deltaRR) {
        validateDetails(mapName, roundMargin);
        this.id = Objects.requireNonNull(id, "MatchId cannot be null");
        this.rosterId = Objects.requireNonNull(rosterId, "RosterId cannot be null");
        this.playerId = Objects.requireNonNull(playerId, "PlayerId cannot be null");
        this.mapName = mapName.trim();
        this.result = Objects.requireNonNull(result, "MatchResult cannot be null");
        this.roundMargin = roundMargin;
        this.performance = Objects.requireNonNull(performance, "PlayerPerformance cannot be null");
        this.deltaRR = Objects.requireNonNull(deltaRR, "DeltaRR cannot be null");
    }

    public static Match record(RosterId rosterId,
                               PlayerId playerId,
                               String mapName,
                               MatchResult result,
                               int roundMargin,
                               PlayerPerformance performance,
                               DeltaRR deltaRR) {
        return new Match(MatchId.generate(), rosterId, playerId, mapName, result, roundMargin, performance, deltaRR);
    }

    public MatchId getId() { return id; }
    public RosterId getRosterId() { return rosterId; }
    public PlayerId getPlayerId() { return playerId; }
    public String getMapName() { return mapName; }
    public MatchResult getResult() { return result; }
    public int getRoundMargin() { return roundMargin; }
    public PlayerPerformance getPerformance() { return performance; }
    public DeltaRR getDeltaRR() { return deltaRR; }
}

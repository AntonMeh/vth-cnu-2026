package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import java.util.Objects;

public record MatchHistoryEntry(
    MatchId matchId,
    String mapName,
    MatchResult result,
    DeltaRR deltaRR
) {
    public MatchHistoryEntry {
        Objects.requireNonNull(matchId, "MatchId cannot be null");
        Objects.requireNonNull(mapName, "Map name cannot be null");
        Objects.requireNonNull(result, "MatchResult cannot be null");
        Objects.requireNonNull(deltaRR, "DeltaRR cannot be null");
    }
}

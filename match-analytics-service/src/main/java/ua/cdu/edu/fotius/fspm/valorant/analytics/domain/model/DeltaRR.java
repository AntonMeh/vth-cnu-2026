package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

public record DeltaRR(int value, String tierStatus) {
    public DeltaRR {
        if (tierStatus == null || tierStatus.isBlank()) {
            throw new DomainException("INVALID_TIER_STATUS", "Tier status cannot be null or blank");
        }
        tierStatus = tierStatus.trim();
    }
}

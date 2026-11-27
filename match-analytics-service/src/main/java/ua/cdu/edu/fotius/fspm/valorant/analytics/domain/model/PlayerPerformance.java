package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

public record PlayerPerformance(int kills, int deaths, int assists, int combatScore) {
    public PlayerPerformance {
        if (kills < 0) {
            throw new DomainException("INVALID_KILLS", "Kills cannot be negative");
        }
        if (deaths < 0) {
            throw new DomainException("INVALID_DEATHS", "Deaths cannot be negative");
        }
        if (assists < 0) {
            throw new DomainException("INVALID_ASSISTS", "Assists cannot be negative");
        }
        if (combatScore < 0) {
            throw new DomainException("INVALID_COMBAT_SCORE", "Combat score cannot be negative");
        }
    }
}

package ua.cdu.edu.fotius.fspm.valorant.roster.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.roster.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.roster.domain.model.*;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Pure Domain Unit Tests: AgentPick Value Object & Roster Aggregate")
class RosterAggregateTest {

    @Test
    @DisplayName("GIVEN AgentPick Value Object WHEN slot is outside 1..5 THEN throws INVALID_SLOT")
    void shouldValidateAgentPickSlotRange() {
        DomainException ex = assertThrows(DomainException.class,
            () -> new AgentPick(6, new AgentKey("jett"), new PlayerId("p-001")));
        assertEquals("INVALID_SLOT", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN two identical AgentPick instances WHEN compared THEN are equal by value")
    void shouldCompareAgentPicksByValue() {
        var pick1 = new AgentPick(1, new AgentKey("Jett"), new PlayerId("p-001"));
        var pick2 = new AgentPick(1, new AgentKey("  jett "), new PlayerId("p-001"));
        assertEquals(pick1, pick2);
        assertEquals(pick1.hashCode(), pick2.hashCode());
    }

    @Test
    @DisplayName("GIVEN a DRAFT roster WHEN non-captain tries to lockIn THEN throws FORBIDDEN_NOT_CAPTAIN")
    void shouldForbidNonCaptainFromLocking() {
        Roster roster = Roster.createDraft(new RosterId("r-1"), new PlayerId("p-001"), "Ascent");
        roster.addAgent(new AgentPick(1, new AgentKey("jett"), new PlayerId("p-001")), "Cap#1");
        roster.addAgent(new AgentPick(2, new AgentKey("omen"), new PlayerId("p-002")), "Plr#2");

        DomainException ex = assertThrows(DomainException.class, () -> roster.lockIn(new PlayerId("p-002")));
        assertEquals("FORBIDDEN_NOT_CAPTAIN", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN a DRAFT roster WHEN duplicate agent is added THEN throws DUPLICATE_AGENT")
    void shouldRejectDuplicateAgents() {
        Roster roster = Roster.createDraft(new RosterId("r-1"), new PlayerId("p-001"), "Bind");
        roster.addAgent(new AgentPick(1, new AgentKey("Jett"), new PlayerId("p-001")), "Cap#1");

        DomainException ex = assertThrows(DomainException.class,
            () -> roster.addAgent(new AgentPick(2, new AgentKey("  jett "), new PlayerId("p-002")), "Plr#2"));
        assertEquals("DUPLICATE_AGENT", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN a DRAFT roster WHEN captain transfers captaincy to another member THEN captainId and member roles update")
    void shouldTransferCaptainAndUpdateMemberRoles() {
        Roster roster = Roster.createDraft(new RosterId("r-1"), new PlayerId("p-001"), "Ascent");
        roster.addAgent(new AgentPick(1, new AgentKey("jett"), new PlayerId("p-001")), "Cap#1");
        roster.addAgent(new AgentPick(2, new AgentKey("omen"), new PlayerId("p-002")), "Plr#2");

        roster.transferCaptain(new PlayerId("p-001"), new PlayerId("p-002"));

        assertEquals(new PlayerId("p-002"), roster.getCaptainId());
        assertTrue(roster.isCaptain(new PlayerId("p-002")));
        assertFalse(roster.isCaptain(new PlayerId("p-001")));
        assertEquals(RoleType.PLAYER, roster.getMembers().get(0).getRoleType());
        assertEquals(RoleType.CAPTAIN, roster.getMembers().get(1).getRoleType());
    }

    @Test
    @DisplayName("GIVEN a DRAFT roster WHEN non-captain tries to transfer captain THEN throws FORBIDDEN_NOT_CAPTAIN")
    void shouldForbidNonCaptainFromTransferringCaptain() {
        Roster roster = Roster.createDraft(new RosterId("r-1"), new PlayerId("p-001"), "Ascent");
        roster.addAgent(new AgentPick(1, new AgentKey("jett"), new PlayerId("p-001")), "Cap#1");
        roster.addAgent(new AgentPick(2, new AgentKey("omen"), new PlayerId("p-002")), "Plr#2");

        DomainException ex = assertThrows(DomainException.class,
            () -> roster.transferCaptain(new PlayerId("p-002"), new PlayerId("p-001")));
        assertEquals("FORBIDDEN_NOT_CAPTAIN", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN a DRAFT roster WHEN transferring captain to non-member THEN throws NOT_FOUND_MEMBER")
    void shouldRejectTransferCaptainToNonMember() {
        Roster roster = Roster.createDraft(new RosterId("r-1"), new PlayerId("p-001"), "Ascent");
        roster.addAgent(new AgentPick(1, new AgentKey("jett"), new PlayerId("p-001")), "Cap#1");

        DomainException ex = assertThrows(DomainException.class,
            () -> roster.transferCaptain(new PlayerId("p-001"), new PlayerId("p-999")));
        assertEquals("NOT_FOUND_MEMBER", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN a LOCKED roster WHEN transferring captain THEN throws ROSTER_NOT_IN_DRAFT")
    void shouldRejectTransferCaptainWhenRosterIsLocked() {
        Roster roster = Roster.createDraft(new RosterId("r-1"), new PlayerId("p-001"), "Ascent");
        roster.addAgent(new AgentPick(1, new AgentKey("jett"), new PlayerId("p-001")), "Cap#1");
        roster.addAgent(new AgentPick(2, new AgentKey("omen"), new PlayerId("p-002")), "Plr#2");
        roster.lockIn(new PlayerId("p-001"));

        DomainException ex = assertThrows(DomainException.class,
            () -> roster.transferCaptain(new PlayerId("p-001"), new PlayerId("p-002")));
        assertEquals("ROSTER_NOT_IN_DRAFT", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN an ARCHIVED roster WHEN transferring captain THEN throws ROSTER_NOT_IN_DRAFT")
    void shouldRejectTransferCaptainWhenRosterIsArchived() {
        Roster roster = Roster.createDraft(new RosterId("r-1"), new PlayerId("p-001"), "Ascent");
        roster.addAgent(new AgentPick(1, new AgentKey("jett"), new PlayerId("p-001")), "Cap#1");
        roster.addAgent(new AgentPick(2, new AgentKey("omen"), new PlayerId("p-002")), "Plr#2");
        roster.archive();

        DomainException ex = assertThrows(DomainException.class,
            () -> roster.transferCaptain(new PlayerId("p-001"), new PlayerId("p-002")));
        assertEquals("ROSTER_NOT_IN_DRAFT", ex.getCode());
    }
}

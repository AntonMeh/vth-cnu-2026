import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { renderRosterUI, isValidMatchResult, resolveHalUrl, transferCaptain } from './main.js';

describe('HATEOAS UI Contract Tests (ua.cdu.edu.fotius.fspm.valorant)', () => {
    beforeEach(() => {
        document.body.innerHTML = `
            <div id="auth-box"></div>
            <div id="user-select"></div>
            <div id="roster-header"></div>
            <div id="agents-grid"></div>
            <div id="hateoas-actions"></div>
        `;
    });

    it('GIVEN Roster response WITH _links.lock_in THEN renders Lock In button in DOM', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: { lock_in: { href: "/api/v1/rosters/r-101/lock", method: "POST" } }
        };
        renderRosterUI(mockRoster);
        const lockBtn = document.getElementById('lock-btn');
        expect(lockBtn).not.toBeNull();
        expect(lockBtn.textContent).toBe('LOCK IN ROSTER');
    });

    it("GIVEN null roster with reason 'unauthenticated' THEN shows Not Logged In prompt and pulses auth-box", () => {
        renderRosterUI(null, 'unauthenticated');
        const header = document.getElementById('roster-header');
        expect(header.textContent).toMatch(/Not Logged In/i);
        const gotoBtn = document.getElementById('goto-login-btn');
        expect(gotoBtn).not.toBeNull();
        expect(document.getElementById('auth-box').className).toMatch(/animate-pulse/);
    });

    it("GIVEN null roster with reason 'error' THEN clears any pulse and shows no login prompt", () => {
        renderRosterUI(null, 'error');
        const header = document.getElementById('roster-header');
        expect(header.innerHTML).toBe('');
        expect(document.getElementById('auth-box').className).not.toMatch(/animate-pulse/);
    });

    it('GIVEN authenticated roster THEN clears auth-box pulse left over from a prior prompt', () => {
        renderRosterUI(null, 'unauthenticated');
        expect(document.getElementById('auth-box').className).toMatch(/animate-pulse/);
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: {}
        };
        renderRosterUI(mockRoster);
        expect(document.getElementById('auth-box').className).not.toMatch(/animate-pulse/);
    });

    it('GIVEN ARCHIVED roster THEN renders UNARCHIVE ROSTER button', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "ARCHIVED", members: [],
            _links: { unarchive: { href: "/api/v1/rosters/r-101/unarchive", method: "POST" } }
        };
        renderRosterUI(mockRoster);
        const unarchiveBtn = Array.from(document.querySelectorAll('button')).find(b => b.textContent === 'UNARCHIVE ROSTER');
        expect(unarchiveBtn).not.toBeNull();
        expect(unarchiveBtn.className).toContain('bg-blue-600');
    });

    it('GIVEN DRAFT roster THEN does NOT render UNARCHIVE ROSTER button', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: {}
        };
        renderRosterUI(mockRoster);
        const unarchiveBtn = Array.from(document.querySelectorAll('button')).find(b => b.textContent === 'UNARCHIVE ROSTER');
        expect(unarchiveBtn).toBeUndefined();
    });

    it('GIVEN empty DRAFT roster (members: []) THEN renders 5 EMPTY slot placeholders', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: { self: { href: "/api/v1/rosters/r-101", method: "GET" } }
        };
        renderRosterUI(mockRoster);
        const grid = document.getElementById('agents-grid');
        expect(grid.innerHTML).toContain('SLOT #1 EMPTY');
        expect(grid.innerHTML).toContain('SLOT #5 EMPTY');
    });

    it('GIVEN roster response with MISSING members field (malformed) THEN does not crash and renders empty slots', () => {
        const malformedRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT",
            _links: { self: { href: "/api/v1/rosters/r-101", method: "GET" } }
        };
        expect(() => renderRosterUI(malformedRoster)).not.toThrow();
        expect(document.getElementById('agents-grid').innerHTML).toContain('SLOT #1 EMPTY');
    });
});

describe('Match submission result validation (no false success card)', () => {
    it('GIVEN a well-formed result THEN it is valid', () => {
        expect(isValidMatchResult({ matchId: 'm-1', deltaRR: 17, tierStatus: 'MAINTAINED' })).toBe(true);
    });

    it('GIVEN negative deltaRR THEN still valid', () => {
        expect(isValidMatchResult({ deltaRR: -12, tierStatus: 'DEMOTE' })).toBe(true);
    });

    it('GIVEN error body (no deltaRR/tierStatus) THEN invalid -> must NOT render green', () => {
        const errorBody = { _embedded: { errors: [{ message: 'Roster must be LOCKED' }] } };
        expect(isValidMatchResult(errorBody)).toBe(false);
    });

    it('GIVEN deltaRR missing or non-numeric THEN invalid', () => {
        expect(isValidMatchResult({ tierStatus: 'MAINTAINED' })).toBe(false);
        expect(isValidMatchResult({ deltaRR: 'not-a-number', tierStatus: 'MAINTAINED' })).toBe(false);
        expect(isValidMatchResult({ deltaRR: NaN, tierStatus: 'MAINTAINED' })).toBe(false);
    });

    it('GIVEN null/undefined body THEN invalid', () => {
        expect(isValidMatchResult(null)).toBe(false);
        expect(isValidMatchResult(undefined)).toBe(false);
        expect(isValidMatchResult({})).toBe(false);
    });
});

describe('resolveHalUrl (follow links, never rebuild routes)', () => {
    it('GIVEN an absolute cross-service href THEN used verbatim (frontend need not know the host)', () => {
        expect(resolveHalUrl('http://analytics.internal/api/v1/matches/submit'))
            .toBe('http://analytics.internal/api/v1/matches/submit');
        expect(resolveHalUrl('https://svc.gcp.example/submit'))
            .toBe('https://svc.gcp.example/submit');
    });

    it('GIVEN a service-relative href THEN prefixed with the roster service base', () => {
        const out = resolveHalUrl('/api/v1/rosters/r-101/lock');
        expect(out.endsWith('/api/v1/rosters/r-101/lock')).toBe(true);
        expect(out).not.toBe('/api/v1/rosters/r-101/lock'); // something was prefixed
    });
});

describe('Transfer Captain HATEOAS & Error Handling', () => {
    const sampleMembers = [
        { slot: 1, playerId: 'p-001', playerTag: 'ProGamer#EUW', agentKey: 'jett', roleType: 'CAPTAIN' },
        { slot: 2, playerId: 'p-002', playerTag: 'Tactician#UA', agentKey: 'omen', roleType: 'PLAYER' },
        { slot: 3, playerId: 'p-003', playerTag: 'DuelistKing#NA', agentKey: 'sova', roleType: 'PLAYER' }
    ];

    beforeEach(() => {
        localStorage.clear();
        localStorage.setItem('jwt_token', 'jwt-token-for-ProGamer#EUW');
        document.body.innerHTML = `
            <div id="env-mode-badge"></div>
            <div id="auth-box"></div>
            <div id="user-select"></div>
            <div id="roster-header"></div>
            <div id="captain-status"></div>
            <div id="agents-grid"></div>
            <div id="hateoas-actions"></div>
            <div id="match-result-card"></div>
        `;
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.unstubAllGlobals();
        localStorage.clear();
    });

    it('GIVEN roster WITH _links.transfer_captain THEN renders Make Captain button only for non-captain members', () => {
        const roster = {
            id: 'r-101',
            captainId: 'p-001',
            mapName: 'Ascent',
            status: 'DRAFT',
            members: sampleMembers,
            _links: {
                self: { href: '/api/v1/rosters/r-101', method: 'GET' },
                transfer_captain: { href: '/api/v1/rosters/r-101/captain', method: 'PUT' }
            }
        };

        renderRosterUI(roster);

        const captainCard = document.querySelector('[data-player-id="p-001"]');
        expect(captainCard.querySelector('[data-captain-badge]')?.textContent).toBe('CAPTAIN');
        expect(captainCard.querySelector('[data-transfer-captain]')).toBeNull();

        const transferButtons = Array.from(document.querySelectorAll('[data-transfer-captain]'));
        expect(transferButtons.map(b => b.dataset.transferCaptain)).toEqual(['p-002', 'p-003']);
        expect(transferButtons.every(b => b.textContent === 'Make Captain')).toBe(true);
    });

    it('GIVEN roster WITHOUT _links.transfer_captain THEN does NOT render Make Captain buttons', () => {
        const roster = {
            id: 'r-101',
            captainId: 'p-001',
            mapName: 'Ascent',
            status: 'DRAFT',
            members: sampleMembers,
            _links: {
                self: { href: '/api/v1/rosters/r-101', method: 'GET' }
            }
        };

        renderRosterUI(roster);

        expect(document.querySelectorAll('[data-transfer-captain]').length).toBe(0);
        expect(document.querySelector('[data-player-id="p-001"] [data-captain-badge]')?.textContent).toBe('CAPTAIN');
    });

    it('GIVEN successful transfer (200/204) THEN sends PUT to _links.transfer_captain.href and triggers Re-GET', async () => {
        const initialRoster = {
            id: 'r-101',
            captainId: 'p-001',
            mapName: 'Ascent',
            status: 'DRAFT',
            members: sampleMembers,
            _links: {
                self: { href: '/api/v1/rosters/r-101', method: 'GET' },
                transfer_captain: { href: '/api/v1/rosters/r-101/captain', method: 'PUT' }
            }
        };
        const updatedRoster = {
            id: 'r-101',
            captainId: 'p-002',
            mapName: 'Ascent',
            status: 'DRAFT',
            members: [
                { slot: 1, playerId: 'p-001', playerTag: 'ProGamer#EUW', agentKey: 'jett', roleType: 'PLAYER' },
                { slot: 2, playerId: 'p-002', playerTag: 'Tactician#UA', agentKey: 'omen', roleType: 'CAPTAIN' },
                { slot: 3, playerId: 'p-003', playerTag: 'DuelistKing#NA', agentKey: 'sova', roleType: 'PLAYER' }
            ],
            _links: {
                self: { href: '/api/v1/rosters/r-101', method: 'GET' }
            }
        };

        let resolvePut;
        const fetchMock = vi.fn()
            .mockImplementationOnce(() => new Promise(resolve => { resolvePut = resolve; }))
            .mockResolvedValueOnce(new Response(JSON.stringify(updatedRoster), {
                status: 200,
                headers: { 'Content-Type': 'application/json' }
            }));
        vi.stubGlobal('fetch', fetchMock);

        renderRosterUI(initialRoster);
        const btn = document.querySelector('[data-transfer-captain="p-002"]');
        expect(btn).not.toBeNull();

        btn.click();
        expect(btn.disabled).toBe(true);

        resolvePut(new Response(null, { status: 200 }));
        await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2));
        await vi.waitFor(() =>
            expect(document.querySelector('[data-player-id="p-002"] [data-captain-badge]')?.textContent).toBe('CAPTAIN')
        );

        const [putUrl, putOptions] = fetchMock.mock.calls[0];
        expect(putUrl).toBe(resolveHalUrl('/api/v1/rosters/r-101/captain'));
        expect(putOptions.method).toBe('PUT');
        expect(putOptions.headers.Authorization).toBe('Bearer jwt-token-for-ProGamer#EUW');
        expect(putOptions.headers['X-Player-Id']).toBe('p-001');
        expect(JSON.parse(putOptions.body)).toEqual({ newCaptainId: 'p-002' });

        const [reGetUrl] = fetchMock.mock.calls[1];
        expect(reGetUrl).toBe(resolveHalUrl('/api/v1/rosters/r-101'));
        expect(document.querySelectorAll('[data-transfer-captain]').length).toBe(0);
        expect(document.getElementById('captain-status').textContent).toContain('Captain Transferred');

        // Also verify 204 No Content triggers Re-GET
        const fetch204Mock = vi.fn()
            .mockResolvedValueOnce(new Response(null, { status: 204 }))
            .mockResolvedValueOnce(new Response(JSON.stringify(updatedRoster), {
                status: 200,
                headers: { 'Content-Type': 'application/json' }
            }));
        vi.stubGlobal('fetch', fetch204Mock);

        await transferCaptain('p-002', { href: '/api/v1/rosters/r-101/captain', method: 'PUT' });
        expect(fetch204Mock).toHaveBeenCalledTimes(2);
        expect(fetch204Mock.mock.calls[1][0]).toBe(resolveHalUrl('/api/v1/rosters/r-101'));
    });

    it('GIVEN 403 Forbidden THEN displays error message without crashing', async () => {
        const fetchMock = vi.fn().mockResolvedValueOnce(
            new Response(JSON.stringify({ code: 'FORBIDDEN_NOT_CAPTAIN', message: 'Only roster captain can perform this action' }), {
                status: 403,
                headers: { 'Content-Type': 'application/json' }
            })
        );
        vi.stubGlobal('fetch', fetchMock);

        const roster = {
            id: 'r-101',
            captainId: 'p-001',
            mapName: 'Ascent',
            status: 'DRAFT',
            members: sampleMembers,
            _links: { transfer_captain: { href: '/api/v1/rosters/r-101/captain', method: 'PUT' } }
        };
        renderRosterUI(roster);
        const btn = document.querySelector('[data-transfer-captain="p-002"]');

        await expect(transferCaptain('p-002', roster._links.transfer_captain, btn)).resolves.toBeUndefined();

        expect(fetchMock).toHaveBeenCalledTimes(1);
        expect(btn.disabled).toBe(false);
        const statusText = document.getElementById('captain-status').textContent;
        expect(statusText).toContain('FORBIDDEN_NOT_CAPTAIN');
        expect(statusText).toContain('Only roster captain can perform this action');
    });

    it('GIVEN 400 Bad Request THEN displays error message without crashing', async () => {
        const fetchMock = vi.fn().mockResolvedValueOnce(
            new Response(JSON.stringify({ code: 'SELF_CAPTAIN_TRANSFER', message: 'newCaptainId must differ from the current captain ID' }), {
                status: 400,
                headers: { 'Content-Type': 'application/json' }
            })
        );
        vi.stubGlobal('fetch', fetchMock);

        await expect(
            transferCaptain('p-001', { href: '/api/v1/rosters/r-101/captain', method: 'PUT' })
        ).resolves.toBeUndefined();

        expect(fetchMock).toHaveBeenCalledTimes(1);
        const statusText = document.getElementById('captain-status').textContent;
        expect(statusText).toContain('SELF_CAPTAIN_TRANSFER');
        expect(statusText).toContain('newCaptainId must differ from the current captain ID');
    });

    it('GIVEN 409 Conflict THEN displays error message without crashing', async () => {
        const fetchMock = vi.fn().mockResolvedValueOnce(
            new Response(JSON.stringify({ code: 'ROSTER_CONFLICT', message: 'Roster state changed concurrently' }), {
                status: 409,
                headers: { 'Content-Type': 'application/json' }
            })
        );
        vi.stubGlobal('fetch', fetchMock);

        await expect(
            transferCaptain('p-002', { href: '/api/v1/rosters/r-101/captain', method: 'PUT' })
        ).resolves.toBeUndefined();

        expect(fetchMock).toHaveBeenCalledTimes(1);
        const statusEl = document.getElementById('captain-status');
        expect(statusEl.textContent).toContain('ROSTER_CONFLICT');
        expect(statusEl.textContent).toContain('Roster state changed concurrently');
        expect(statusEl.innerHTML).toContain('border-amber-500/60');
    });
});

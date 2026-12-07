// Load test of the read paths, run against the perf database (perf-data.sql) and the perf Keycloak.
// Every virtual user (VU) acts as one perf user and walks through a session typical of its role,
// with 1-3 s think time between the pages, so the VU count is roughly the number of active users.
//
//   python get_tokens.py http://localhost:9180 users.json tokens.json
//   k6 run -e VUS=100 -e DURATION=2m -e BASE=http://perf-backend:8080 load.js
import http from 'k6/http';
import { check, sleep } from 'k6';
import crypto from 'k6/crypto';
import { Counter } from 'k6/metrics';
import { SharedArray } from 'k6/data';

const BASE = __ENV.BASE || 'http://perf-backend:8080';
const VUS = parseInt(__ENV.VUS || '50', 10);
const DURATION = __ENV.DURATION || '2m';
const LABEL = __ENV.LABEL || `vus${VUS}`;

export const options = {
    scenarios: {
        users: { executor: 'constant-vus', vus: VUS, duration: DURATION, gracefulStop: '30s' },
    },
    summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
    thresholds: {
        // Only so the summary lists every page separately; nothing fails the run.
        'http_req_duration{scenario:users}': ['max>=0'],
        'http_req_failed{scenario:users}': ['rate>=0'],
        'http_reqs{scenario:users}': ['count>=0'],
        'http_req_duration{page:me_views}': ['max>=0'],
        'http_req_duration{page:my_teams}': ['max>=0'],
        'http_req_duration{page:events}': ['max>=0'],
        'http_req_duration{page:event_detail}': ['max>=0'],
        'http_req_duration{page:chat}': ['max>=0'],
        'http_req_duration{page:matches}': ['max>=0'],
        'http_req_duration{page:clips}': ['max>=0'],
        'http_req_duration{page:cups}': ['max>=0'],
        'http_req_duration{page:children}': ['max>=0'],
        'http_req_duration{page:club_users}': ['max>=0'],
        'http_req_duration{page:club_teams}': ['max>=0'],
    },
};

const failures = new Counter('failed_pages');

// The same ids as perf-data.sql: md5(kind || ':' || n)::uuid
function uid(kind, n) {
    const h = crypto.md5(`${kind}:${n}`, 'hex');
    return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20, 32)}`;
}

// The teams a perf user belongs to, from the formulas of perf-data.sql.
function teamsOf(u) {
    const n = u.n;
    switch (u.kind) {
        case 'coach': return [1 + (n - 1) % 3000];
        case 'player': return [1 + Math.floor((n - 1) / 20)];
        case 'fan': return [1 + (n * 7) % 3000, 1 + (n * 14) % 3000];
        case 'club_admin': return [10 * (n - 1) + 1];
        case 'parent': {
            const teams = [1 + Math.floor((n - 1) / 20)];
            if (n <= 15000) teams.push(1 + Math.floor((n + 30000 - 1) / 20));
            return teams;
        }
    }
    return [];
}

// The tokens come from get_tokens.py, so no login falls inside the measured run. A SharedArray is
// read-only and shared by the VUs; a plain array would be copied into every one of thousands of VUs.
const TOKENS = new SharedArray('tokens', function () {
    // tokens.json is grouped by role. A fixed-seed shuffle mixes the roles, so a run with few VUs gets about
    // the same mix as the whole list (1/3 parents, 1/4 players, 1/8 coaches, 2/9 fans, 1/22 club admins).
    const users = JSON.parse(open('./tokens.json'));
    let seed = 42;
    for (let i = users.length - 1; i > 0; i--) {
        seed = (seed * 1103515245 + 12345) % 2147483648;
        const j = seed % (i + 1);
        [users[i], users[j]] = [users[j], users[i]];
    }
    return users;
});

function get(token, url, page) {
    const res = http.get(`${BASE}${url}`, { headers: { Authorization: `Bearer ${token}` }, tags: { page } });
    const ok = check(res, { 'status 200': (r) => r.status === 200 });
    if (!ok) failures.add(1, { page, status: String(res.status) });
    return res;
}

function think() {
    sleep(1 + Math.random() * 2);
}

function firstId(res, list) {
    if (res.status !== 200) return null;
    const body = res.json();
    const items = list ? body : body.items;
    return items && items.length ? items[0].id : null;
}

export default function () {
    // Every VU keeps one user: VU 1 is user 0, and so on, wrapping round the list.
    const u = TOKENS[(__VU - 1) % TOKENS.length];
    const t = u.token;
    const teams = teamsOf(u).map((n) => uid('team', n));
    const team = teams[0];
    const teamParams = teams.map((id) => `teamId=${id}`).join('&');

    get(t, '/api/me/views', 'me_views');
    think();

    switch (u.kind) {
        case 'parent': {
            get(t, '/api/me/children', 'children');
            get(t, '/api/teams?view=PARENT', 'my_teams');
            think();
            const events = get(t, `/api/teams/${team}/events`, 'events');
            think();
            const ev = firstId(events, true);
            if (ev) { get(t, `/api/teams/${team}/events/${ev}`, 'event_detail'); think(); }
            get(t, `/api/teams/${team}/chat?limit=50`, 'chat');
            think();
            get(t, `/api/matches?view=PARENT&${teamParams}&page=1&size=20`, 'matches');
            think();
            break;
        }
        case 'player': {
            get(t, '/api/teams?view=PLAYER', 'my_teams');
            think();
            const events = get(t, `/api/teams/${team}/events`, 'events');
            think();
            const ev = firstId(events, true);
            if (ev) { get(t, `/api/teams/${team}/events/${ev}`, 'event_detail'); think(); }
            get(t, `/api/teams/${team}/chat?limit=50`, 'chat');
            think();
            break;
        }
        case 'coach': {
            get(t, '/api/teams?view=COACH', 'my_teams');
            think();
            get(t, `/api/teams/${team}/events`, 'events');
            think();
            get(t, `/api/teams/${team}/chat?limit=50`, 'chat');
            think();
            const matches = get(t, '/api/matches?view=COACH&page=1&size=20', 'matches');
            think();
            const m = firstId(matches, false);
            if (m) { get(t, `/api/matches/${m}/clips?page=1&size=20`, 'clips'); think(); }
            break;
        }
        case 'fan': {
            get(t, '/api/teams?view=FAN', 'my_teams');
            think();
            get(t, '/api/matches?view=FAN&page=1&size=20', 'matches');
            think();
            get(t, '/api/cups?view=FAN&page=1&size=20', 'cups');
            think();
            break;
        }
        case 'club_admin': {
            const club = uid('club', u.n);
            get(t, '/api/teams?view=CLUB_ADMIN', 'my_teams');
            think();
            get(t, `/api/clubs/${club}/teams`, 'club_teams');
            think();
            get(t, `/api/clubs/${club}/users?page=1&size=20`, 'club_users');
            think();
            break;
        }
    }
}

export function handleSummary(summary) {
    return { [`/out/summary-${LABEL}.json`]: JSON.stringify(summary, null, 1) };
}

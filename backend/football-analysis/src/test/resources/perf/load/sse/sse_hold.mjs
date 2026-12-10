// Holds open team chat connections (SSE) in steps and measures them, while run_sse.sh measures the backend.
//
// Every connection is one user with its own token on its own team's chat, as an open chat page in a browser.
// Meanwhile messages go out to random teams with open chats. The content carries the send time, so every
// receiver measures how long the message took to arrive. At every step the script waits for run_sse.sh
// (the step-N.ready and step-N.done files), which runs the probe load and samples the backend meanwhile.
//
//   docker run --network perf-net -v <load>:/scripts:ro -v <out>:/out node:22-alpine node /scripts/sse/sse_hold.mjs
import http from 'node:http';
import crypto from 'node:crypto';
import fs from 'node:fs';

const BASE = new URL(process.env.BASE || 'http://perf-backend:8080');
const TOKENS = process.env.TOKENS || '/scripts/tokens-sse.json';
const OUT = process.env.OUT || '/out';
const STEPS = (process.env.STEPS || '1000,2000,4000,8000,10000').split(',').map(Number);
const RAMP = Number(process.env.RAMP || 200);                 // new connections per second
const MSG_PER_S = Number(process.env.MSG_PER_S || 5);         // chat messages per second, all teams together
const CONNECT_TIMEOUT = Number(process.env.CONNECT_TIMEOUT || 20000);

// The same ids and teams as perf-data.sql.
function uid(kind, n) {
    const h = crypto.createHash('md5').update(`${kind}:${n}`).digest('hex');
    return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20, 32)}`;
}
function teamOf(u) {
    if (u.kind === 'coach') return uid('team', 1 + (u.n - 1) % 3000);
    if (u.kind === 'player') return uid('team', 1 + Math.floor((u.n - 1) / 20));
    throw new Error(`no chat for ${u.kind}`);
}

const users = JSON.parse(fs.readFileSync(TOKENS, 'utf8'));
// Mixed, so every step has coaches and players on many teams.
for (let i = users.length - 1, seed = 7; i > 0; i--) {
    seed = (seed * 1103515245 + 12345) % 2147483648;
    const j = seed % (i + 1);
    [users[i], users[j]] = [users[j], users[i]];
}

const streamAgent = new http.Agent({ keepAlive: false, maxSockets: Infinity });
const postAgent = new http.Agent({ keepAlive: true, maxSockets: 20 });

const conns = [];
const teamOpen = new Map();
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);

// Measurements of the current window (one step's hold); reset when a step is reached.
let win;
function resetWindow() {
    win = { start: Date.now(), latencies: [], pings: [], expected: 0, delivered: 0, sent: 0, sendFailed: 0,
            sendMs: [], closedUnexpectedly: 0, closeReasons: {} };
}
resetWindow();

function open(u) {
    const c = { user: u, team: teamOf(u), state: 'connecting', startedAt: Date.now(), initMs: null, failure: null };
    conns.push(c);
    const req = http.request({
        host: BASE.hostname, port: BASE.port, path: `/api/teams/${c.team}/chat/subscribe`, method: 'GET',
        agent: streamAgent, headers: { Authorization: `Bearer ${u.token}`, Accept: 'text/event-stream' },
    });
    c.req = req;
    req.setTimeout(CONNECT_TIMEOUT, () => req.destroy(new Error('connect timeout')));
    req.on('response', (res) => {
        if (res.statusCode !== 200) {
            c.state = 'failed';
            c.failure = `http ${res.statusCode}`;
            res.resume();
            return;
        }
        res.setEncoding('utf8');
        let buffer = '';
        res.on('data', (chunk) => {
            buffer += chunk;
            let cut;
            while ((cut = buffer.indexOf('\n\n')) >= 0) {
                handleEvent(c, buffer.slice(0, cut));
                buffer = buffer.slice(cut + 2);
            }
        });
        res.on('end', () => closed(c, 'server ended'));
        res.on('error', (e) => closed(c, e.message));
    });
    req.on('error', (e) => {
        if (c.state === 'connecting') {
            c.state = 'failed';
            c.failure = e.message;
        } else {
            closed(c, e.message);
        }
    });
    req.end();
}

function handleEvent(c, block) {
    let name = 'message';
    const data = [];
    for (const line of block.split('\n')) {
        if (line.startsWith(':')) {
            if (c.state === 'open') win.pings.push(Date.now());
        } else if (line.startsWith('event:')) {
            name = line.slice(6).trim();
        } else if (line.startsWith('data:')) {
            data.push(line.slice(5).trimStart());
        }
    }
    if (name === 'INIT' && c.state === 'connecting') {
        c.state = 'open';
        c.initMs = Date.now() - c.startedAt;
        c.req.setTimeout(0);
        teamOpen.set(c.team, (teamOpen.get(c.team) || 0) + 1);
    } else if (name === 'TEAM_CHAT_MESSAGE') {
        const content = JSON.parse(data.join('\n')).content || '';
        const m = /^sse-lt:(\d+):/.exec(content);
        if (m && Number(m[1]) >= win.start) {
            win.latencies.push(Date.now() - Number(m[1]));
            win.delivered++;
        }
    }
}

function closed(c, reason) {
    if (c.state === 'open') {
        teamOpen.set(c.team, teamOpen.get(c.team) - 1);
        if (!c.closing) {
            win.closedUnexpectedly++;
            win.closeReasons[reason] = (win.closeReasons[reason] || 0) + 1;
        }
    }
    if (c.state !== 'failed') c.state = 'closed';
}

let seq = 0;
function sendOne() {
    const live = conns.filter((c) => c.state === 'open');
    if (!live.length) return;
    const c = live[Math.floor(Math.random() * live.length)];
    const sentAt = Date.now();
    const body = JSON.stringify({ content: `sse-lt:${sentAt}:${seq++}` });
    win.expected += teamOpen.get(c.team) || 0;
    win.sent++;
    const req = http.request({
        host: BASE.hostname, port: BASE.port, path: `/api/teams/${c.team}/chat`, method: 'POST', agent: postAgent,
        headers: { Authorization: `Bearer ${c.user.token}`, 'Content-Type': 'application/json',
                   'Content-Length': Buffer.byteLength(body) },
    }, (res) => {
        res.resume();
        win.sendMs.push(Date.now() - sentAt);
        if (res.statusCode !== 200) win.sendFailed++;
    });
    req.setTimeout(20000, () => req.destroy(new Error('send timeout')));
    req.on('error', () => win.sendFailed++);
    req.end(body);
}
setInterval(sendOne, 1000 / MSG_PER_S);

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
function pct(values, p) {
    if (!values.length) return null;
    const s = [...values].sort((a, b) => a - b);
    return s[Math.min(s.length - 1, Math.floor((p / 100) * s.length))];
}
// Pings of one heartbeat round arrive together; rounds are 25 s apart. The spread of a round is how long
// the server took to queue and write the ping to every open connection.
function pingRounds(times) {
    const s = [...times].sort((a, b) => a - b);
    const rounds = [];
    let start = 0;
    for (let i = 1; i <= s.length; i++) {
        if (i === s.length || s[i] - s[i - 1] > 5000) {
            rounds.push({ count: i - start, spreadMs: s[i - 1] - s[start] });
            start = i;
        }
    }
    return rounds;
}
function counts() {
    const by = { connecting: 0, open: 0, failed: 0, closed: 0 };
    for (const c of conns) by[c.state]++;
    return by;
}

for (const target of STEPS) {
    log(`step ${target}: opening`);
    while (conns.length < Math.min(target, users.length)) {
        const batch = Math.min(RAMP, target - conns.length);
        for (let i = 0; i < batch; i++) open(users[conns.length]);
        await sleep(1000);
    }
    const waitUntil = Date.now() + CONNECT_TIMEOUT + 5000;
    while (counts().connecting > 0 && Date.now() < waitUntil) await sleep(500);
    const reached = counts();
    const initMs = conns.filter((c) => c.initMs !== null).map((c) => c.initMs);
    const failures = {};
    for (const c of conns) if (c.state === 'failed') failures[c.failure] = (failures[c.failure] || 0) + 1;
    log(`step ${target}: reached`, JSON.stringify(reached));
    fs.writeFileSync(`${OUT}/step-${target}.ready`, JSON.stringify({ target, reached, failures,
        connectMs: { med: pct(initMs, 50), p95: pct(initMs, 95), max: pct(initMs, 100) } }, null, 1));

    resetWindow();
    while (!fs.existsSync(`${OUT}/step-${target}.done`)) await sleep(1000);

    const rounds = pingRounds(win.pings).filter((r) => r.count > 50);
    const result = {
        target, at: new Date().toISOString(), seconds: Math.round((Date.now() - win.start) / 1000), counts: counts(),
        messages: { sent: win.sent, sendFailed: win.sendFailed, expectedDeliveries: win.expected,
                    delivered: win.delivered,
                    sendMs: { med: pct(win.sendMs, 50), p95: pct(win.sendMs, 95), max: pct(win.sendMs, 100) },
                    deliveryMs: { med: pct(win.latencies, 50), p95: pct(win.latencies, 95),
                                  p99: pct(win.latencies, 99), max: pct(win.latencies, 100) } },
        heartbeat: { rounds: rounds.length, pingsPerRound: rounds.map((r) => r.count),
                     spreadMs: rounds.map((r) => r.spreadMs) },
        closedUnexpectedly: win.closedUnexpectedly, closeReasons: win.closeReasons,
    };
    fs.writeFileSync(`${OUT}/step-${target}.json`, JSON.stringify(result, null, 1));
    log(`step ${target}: done`, JSON.stringify(result.messages.deliveryMs), JSON.stringify(result.heartbeat.spreadMs));
}

log('closing');
for (const c of conns) {
    c.closing = true;
    if (c.req) c.req.destroy();
}
await sleep(2000);
process.exit(0);

// Мінімальна веб-панель для Minecraft-сервера (без залежностей).
// Керує контейнером через Docker Engine API (unix socket).
const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const CONTAINER = process.env.MC_CONTAINER || 'mc-server';
const PASSWORD = process.env.PANEL_PASSWORD || 'change-me';
const PUBLIC_ADDRESS = process.env.PUBLIC_ADDRESS || 'localhost:25565';
const IDLE_MINUTES = Number(process.env.IDLE_MINUTES ?? 10);
const DOCKER_SOCKET = process.env.DOCKER_SOCKET || '/var/run/docker.sock';
const PORT = Number(process.env.PORT || 8080);
const PUBLIC_DIR = path.join(__dirname, 'public');

// ---------- Docker API ----------
function docker(method, url, body) {
  return new Promise((resolve, reject) => {
    const data = body ? JSON.stringify(body) : null;
    const req = http.request({
      socketPath: DOCKER_SOCKET, method, path: url,
      headers: data ? { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(data) } : {},
    }, (res) => {
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => resolve({ status: res.statusCode, body: Buffer.concat(chunks) }));
    });
    req.on('error', reject);
    if (data) req.write(data);
    req.end();
  });
}

// Прибирає 8-байтові заголовки Docker-стріму (якщо контейнер без TTY)
function demux(buf) {
  const out = [];
  let i = 0, framed = true;
  while (i < buf.length) {
    if (i + 8 > buf.length || buf[i] > 2 || buf[i + 1] || buf[i + 2] || buf[i + 3]) { framed = false; break; }
    const len = buf.readUInt32BE(i + 4);
    out.push(buf.subarray(i + 8, i + 8 + len));
    i += 8 + len;
  }
  return framed ? Buffer.concat(out).toString('utf8') : buf.toString('utf8');
}

async function exec(cmd) {
  const created = await docker('POST', `/containers/${CONTAINER}/exec`,
    { Cmd: cmd, AttachStdout: true, AttachStderr: true, Tty: true });
  if (created.status !== 201) throw new Error('exec: ' + created.body.toString());
  const { Id } = JSON.parse(created.body);
  const res = await docker('POST', `/exec/${Id}/start`, { Detach: false, Tty: true });
  return res.body.toString('utf8').replace(/\x1b\[[0-9;]*[A-Za-z]/g, '').trim();
}

async function inspect() {
  const r = await docker('GET', `/containers/${CONTAINER}/json`);
  if (r.status === 404) return null;
  return JSON.parse(r.body);
}

async function getStatus() {
  const info = await inspect();
  if (!info) return { state: 'missing', players: [], max: 0, address: PUBLIC_ADDRESS };
  const s = info.State;
  let state = 'offline';
  if (s.Running) {
    const h = s.Health && s.Health.Status;
    state = h === 'healthy' || !h ? 'online' : 'starting';
  }
  if (s.Restarting) state = 'starting';
  const st = { state, players: [], max: 0, address: PUBLIC_ADDRESS, startedAt: s.Running ? s.StartedAt : null };
  if (state === 'online') {
    try {
      const out = await exec(['rcon-cli', 'list']);
      const m = out.match(/There are (\d+) of a max(?: of)? (\d+) players online:?\s*(.*)/);
      if (m) {
        st.max = Number(m[2]);
        st.players = m[3] ? m[3].split(',').map((x) => x.trim()).filter(Boolean) : [];
      } else {
        st.state = 'starting'; // RCON ще не готовий
      }
    } catch { st.state = 'starting'; }
  }
  return st;
}

async function logs(tail = 150) {
  const r = await docker('GET', `/containers/${CONTAINER}/logs?stdout=1&stderr=1&tail=${tail}`);
  if (r.status !== 200) return '';
  return demux(r.body).replace(/\x1b\[[0-9;]*[A-Za-z]/g, '');
}

// ---------- Автовимкнення при простої ----------
let idleSince = null;
async function idleWatcher() {
  if (!IDLE_MINUTES) return;
  try {
    const st = await getStatus();
    if (st.state !== 'online') { idleSince = null; return; }
    if (st.players.length > 0) { idleSince = null; return; }
    idleSince = idleSince || Date.now();
    if (Date.now() - idleSince >= IDLE_MINUTES * 60_000) {
      console.log(`[idle] ${IDLE_MINUTES} хв без гравців — зупиняю сервер`);
      idleSince = null;
      await docker('POST', `/containers/${CONTAINER}/stop?t=60`);
    }
  } catch (e) { console.error('[idle]', e.message); }
}
setInterval(idleWatcher, 30_000);

// ---------- HTTP ----------
function authorized(req) {
  const given = (req.headers.authorization || '').replace(/^Bearer /, '');
  const a = crypto.createHash('sha256').update(given).digest();
  const b = crypto.createHash('sha256').update(PASSWORD).digest();
  return crypto.timingSafeEqual(a, b);
}
const json = (res, code, obj) => { res.writeHead(code, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(obj)); };
const readBody = (req) => new Promise((r) => { let d = ''; req.on('data', (c) => { d += c; if (d.length > 1e5) req.destroy(); }); req.on('end', () => r(d)); });

const server = http.createServer(async (req, res) => {
  try {
    const url = new URL(req.url, 'http://x');
    if (req.method === 'GET' && !url.pathname.startsWith('/api/')) {
      const file = url.pathname === '/' ? 'index.html' : path.normalize(url.pathname).replace(/^(\.\.[/\\])+/, '');
      const full = path.join(PUBLIC_DIR, file);
      if (!full.startsWith(PUBLIC_DIR) || !fs.existsSync(full)) { res.writeHead(404); return res.end('Not found'); }
      res.writeHead(200, { 'Content-Type': full.endsWith('.html') ? 'text/html; charset=utf-8' : 'text/plain' });
      return fs.createReadStream(full).pipe(res);
    }
    if (!authorized(req)) return json(res, 401, { error: 'Невірний пароль' });

    if (url.pathname === '/api/status' && req.method === 'GET') return json(res, 200, await getStatus());
    if (url.pathname === '/api/logs' && req.method === 'GET') return json(res, 200, { logs: await logs() });
    if (url.pathname === '/api/start' && req.method === 'POST') {
      idleSince = null;
      const r = await docker('POST', `/containers/${CONTAINER}/start`);
      return json(res, r.status < 400 ? 200 : 500, { ok: r.status < 400 });
    }
    if (url.pathname === '/api/stop' && req.method === 'POST') {
      const r = await docker('POST', `/containers/${CONTAINER}/stop?t=60`);
      return json(res, r.status < 400 ? 200 : 500, { ok: r.status < 400 });
    }
    if (url.pathname === '/api/command' && req.method === 'POST') {
      const { command } = JSON.parse((await readBody(req)) || '{}');
      if (!command || typeof command !== 'string') return json(res, 400, { error: 'Порожня команда' });
      return json(res, 200, { output: await exec(['rcon-cli', command]) });
    }
    json(res, 404, { error: 'Not found' });
  } catch (e) {
    console.error(e);
    json(res, 500, { error: e.message });
  }
});

if (require.main === module) {
  server.listen(PORT, () => console.log(`Панель: http://0.0.0.0:${PORT}`));
}
module.exports = { server, demux };

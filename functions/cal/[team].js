// On-demand team calendar (ICS) generator. Replaces the old static snapshots:
// fetches each team's upcoming fixtures from free sources (ESPN team schedule,
// TheSportsDB for the Egyptian league) and builds the ICS live, edge-cached 12h.
// UID prefixes (espn- / tsdb-) and Arabic "X ضد Y" summaries match the old files,
// which the Android app's reminder and live-goal matching rely on.
// TheSportsDB's shared free key rate-limits often; when it fails, tsdb events are
// kept from the last static snapshot (via ASSETS) so Egyptian fixtures never vanish.
import { MAP, AR, LG } from './data.js';

const TTL = 12 * 3600;
const TAIL = 'المواعيد من مصادر مجانية وممكن تتغير. تفاصيل أكتر: matchaty.pages.dev';

function norm(s) {
  return (s || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase()
    .replace(/['’.]/g, ' ').replace(/[^a-z0-9]+/g, '-').replace(/-+/g, '-').replace(/^-|-$/g, '');
}
function ar(name) { return AR[norm(name)] || name; }
function z(dt) { // Date -> 20261202T203000Z
  return dt.toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '');
}
function esc(s) { return (s || '').replace(/\\/g, '\\\\').replace(/,/g, '\\,').replace(/;/g, '\\;').replace(/\n/g, '\\n'); }
function fold(line) { // ICS folding at <=70 chars, continuation lines start with a space
  const out = [];
  while (line.length > 70) { out.push(line.slice(0, 70)); line = ' ' + line.slice(70); }
  out.push(line);
  return out.join('\r\n');
}

async function espnEvents(lg, id) {
  const r = await fetch('https://site.api.espn.com/apis/site/v2/sports/soccer/' + lg + '/teams/' + id + '/schedule?fixture=true',
    { cf: { cacheTtl: TTL, cacheEverything: true } });
  if (!r.ok) return [];
  const d = await r.json();
  const out = [];
  for (const e of d.events || []) {
    const c = e.competitions && e.competitions[0]; if (!c) continue;
    const home = c.competitors.find((x) => x.homeAway === 'home') || c.competitors[0];
    const away = c.competitors.find((x) => x.homeAway === 'away') || c.competitors[1];
    const t = new Date(e.date);
    if (isNaN(t)) continue;
    out.push({
      uid: 'espn-' + e.id, t,
      sum: ar(home.team.displayName) + ' ضد ' + ar(away.team.displayName),
      lg: LG[lg] || lg,
      loc: c.venue && c.venue.fullName ? c.venue.fullName + (c.venue.address && c.venue.address.city ? ', ' + c.venue.address.city : '') : ''
    });
  }
  return out;
}

// One league-wide call (cached at the edge) covers every Egyptian team.
async function tsdbEvents(id) {
  const r = await fetch('https://www.thesportsdb.com/api/v1/json/123/eventsnextleague.php?id=4829',
    { cf: { cacheTtl: TTL, cacheEverything: true } });
  if (!r.ok) return null; // null = source failed: caller falls back to the snapshot
  const d = await r.json();
  const out = [];
  for (const e of d.events || []) {
    if (String(e.idHomeTeam) !== String(id) && String(e.idAwayTeam) !== String(id)) continue;
    const t = new Date((e.dateEvent || '') + 'T' + (e.strTime || '00:00:00') + 'Z');
    if (isNaN(t)) continue;
    out.push({
      uid: 'tsdb-' + e.idEvent, t,
      sum: ar(e.strHomeTeam) + ' ضد ' + ar(e.strAwayTeam),
      lg: LG.tsdb,
      loc: e.strVenue || ''
    });
  }
  return out;
}

// Raw tsdb- VEVENT blocks from the static snapshot, used when TheSportsDB is down.
async function snapshotTsdb(ctx, key) {
  try {
    const u = new URL(ctx.request.url);
    const r = await ctx.env.ASSETS.fetch(u.origin + '/cal/' + key + '.ics');
    if (!r.ok) return [];
    const text = await r.text();
    const blocks = [];
    const re = /BEGIN:VEVENT[\s\S]*?END:VEVENT/g;
    let m;
    while ((m = re.exec(text)) !== null) if (m[0].indexOf('UID:tsdb-') >= 0) blocks.push(m[0]);
    return blocks;
  } catch (err) { return []; }
}

function header(name) {
  return ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Matchaty//Team calendar//AR',
    'CALSCALE:GREGORIAN', 'METHOD:PUBLISH',
    'X-WR-CALNAME:مباريات ' + name + ' - ماتشاتي', 'X-WR-TIMEZONE:Africa/Cairo',
    'REFRESH-INTERVAL;VALUE=DURATION:PT12H', 'X-PUBLISHED-TTL:PT12H'];
}

function eventLines(e, now) {
  const lines = ['BEGIN:VEVENT',
    'UID:' + e.uid + '@matchaty.pages.dev',
    'DTSTAMP:' + now,
    'DTSTART:' + z(e.t),
    'DTEND:' + z(new Date(e.t.getTime() + 7200000)),
    'SUMMARY:' + esc(e.sum),
    'DESCRIPTION:' + esc(e.lg + '\n' + TAIL)];
  if (e.loc) lines.push('LOCATION:' + esc(e.loc));
  lines.push('TRANSP:TRANSPARENT', 'BEGIN:VALARM', 'ACTION:DISPLAY',
    'DESCRIPTION:' + esc('بعد ٣٠ دقيقة: ' + e.sum), 'TRIGGER:-PT30M', 'END:VALARM', 'END:VEVENT');
  return lines;
}

export async function onRequest(ctx) {
  const team = (ctx.params.team || '');
  if (!team.endsWith('.ics')) return ctx.env.ASSETS.fetch(ctx.request);
  const key = team.slice(0, -4);
  const srcs = MAP[key];
  if (!srcs) return ctx.env.ASSETS.fetch(ctx.request); // unmapped team: static snapshot

  const cache = caches.default;
  const hit = await cache.match(ctx.request);
  if (hit) return hit;

  let events = [], snapshot = [], degraded = false;
  await Promise.all(srcs.map(async (s) => {
    try {
      if (s.s === 'e') events = events.concat(await espnEvents(s.l, s.id));
      else {
        const t = await tsdbEvents(s.id);
        if (t === null) { degraded = true; if (!snapshot.length) snapshot = await snapshotTsdb(ctx, key); }
        else events = events.concat(t);
      }
    } catch (err) { /* source down: serve what we have */ }
  }));
  const seen = new Set();
  events = events.filter((e) => !seen.has(e.uid) && seen.add(e.uid)).sort((a, b) => a.t - b.t);
  const now = z(new Date());
  let lines = header(AR[key] || key);
  for (const e of events) lines = lines.concat(eventLines(e, now));
  const body = lines.map(fold).join('\r\n') + (snapshot.length ? '\r\n' + snapshot.join('\r\n') : '') + '\r\nEND:VCALENDAR\r\n';
  const res = new Response(body, {
    headers: { 'content-type': 'text/calendar; charset=utf-8', 'cache-control': 'public, max-age=' + (degraded ? 900 : 3600) }
  });
  ctx.waitUntil(cache.put(ctx.request, res.clone()));
  return res;
}

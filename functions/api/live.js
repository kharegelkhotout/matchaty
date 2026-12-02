// Free live-score layer for the Matchaty app. Source: ESPN public scoreboard JSON (same source the site uses).
// GET /api/live?ids=401879221,401915378  -> only matches in play or finished today, compact JSON.
const SLUGS = ['eng.1','esp.1','ita.1','ger.1','fra.1','eng.fa','esp.copa_del_rey',
  'uefa.champions','uefa.europa','uefa.europa.conf','caf.champions','caf.confed','caf.nations','fifa.world','fifa.worldq.caf',
  'fifa.friendly','ksa.1'];
const TTL = 20;

async function build() {
  const out = [];
  await Promise.all(SLUGS.map(async (slug) => {
    try {
      const r = await fetch('https://site.api.espn.com/apis/site/v2/sports/soccer/' + slug + '/scoreboard', { cf: { cacheTtl: TTL, cacheEverything: true } });
      if (!r.ok) return;
      const d = await r.json();
      for (const e of d.events || []) {
        const st = e.status && e.status.type && e.status.type.state;
        if (st !== 'in' && st !== 'post') continue;
        const c = e.competitions && e.competitions[0]; if (!c) continue;
        const home = c.competitors.find((x) => x.homeAway === 'home') || c.competitors[0];
        const away = c.competitors.find((x) => x.homeAway === 'away') || c.competitors[1];
        const goals = (c.details || []).filter((x) => x.scoringPlay);
        const last = goals[goals.length - 1];
        out.push({
          i: e.id, s: st === 'in' ? 1 : 2, c: e.status.displayClock || '',
          h: home.team.shortDisplayName || home.team.displayName, a: away.team.shortDisplayName || away.team.displayName,
          x: +home.score || 0, y: +away.score || 0,
          p: last ? ((last.athletesInvolved && last.athletesInvolved[0] && last.athletesInvolved[0].displayName) || '') : '',
          m: last && last.clock ? last.clock.displayValue : ''
        });
      }
    } catch (err) { /* skip league */ }
  }));
  return out;
}

export async function onRequest(ctx) {
  const url = new URL(ctx.request.url);
  const cache = caches.default;
  const key = new Request(url.origin + '/api/live?all=1');
  let res = await cache.match(key);
  let body;
  if (res) body = await res.text();
  else {
    body = JSON.stringify(await build());
    ctx.waitUntil(cache.put(key, new Response(body, { headers: { 'content-type': 'application/json', 'cache-control': 'public, max-age=' + TTL } })));
  }
  const ids = (url.searchParams.get('ids') || '').split(',').filter(Boolean);
  let arr = JSON.parse(body);
  if (ids.length) arr = arr.filter((m) => ids.indexOf(m.i) >= 0);
  return new Response(JSON.stringify({ t: Date.now(), m: arr }), {
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'public, max-age=15', 'access-control-allow-origin': '*' }
  });
}

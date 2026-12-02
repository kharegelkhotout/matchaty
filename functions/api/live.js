// Free live-score layer for the Matchaty app.
// Sources: ESPN public scoreboard JSON (same source the site uses) + filgoal.com /matches/
// for Egyptian competitions (no free API exists for them; robots.txt allows /matches/).
// GET /api/live?ids=401879221,401915378  -> only those ESPN ids. No ids -> full list.
const SLUGS = ['eng.1','esp.1','ita.1','ger.1','fra.1','eng.fa','esp.copa_del_rey',
  'uefa.champions','uefa.europa','uefa.europa.conf','caf.champions','caf.confed','caf.nations','fifa.world','fifa.worldq.caf',
  'fifa.friendly','ksa.1'];
const TTL = 20;
const FILGOAL = 'https://www.filgoal.com/matches/';

function clean(s) { return (s || '').replace(/<[^>]+>/g, '').replace(/&nbsp;/g, ' ').trim(); }

// Parse filgoal /matches/ for Egyptian competitions only (league name contains مصر).
// Item shape matches the ESPN one: i,s,c,h,a,x,y,p,m. Live minute is best-effort.
function parseFilgoal(html) {
  const out = [];
  const re = /<li class="lslide match-header-holder" data-match-id="(\d+)" data-champion="(\d+)">([\s\S]*?)<\/li>/g;
  let m;
  while ((m = re.exec(html)) !== null) {
    const id = m[1], b = m[3];
    const lg = clean((/<h6>([\s\S]*?)<\/h6>/.exec(b) || [])[1]);
    if (lg.indexOf('مصر') < 0) continue; // Egyptian competitions only
    const st = /class="status ([^"]*)">([\s\S]*?)<\/span>/.exec(b);
    const stCls = st ? st[1] : '', stTxt = st ? clean(st[2]) : '';
    const hs = clean((/<b class="home-score">([\s\S]*?)<\/b>/.exec(b) || [])[1]);
    const as = clean((/<b class="away-score">([\s\S]*?)<\/b>/.exec(b) || [])[1]);
    const names = [];
    const nre = /<span>([^<]+)<\/span>/g; let nm;
    while ((nm = nre.exec(b)) !== null && names.length < 2) { const t = clean(nm[1]); if (t) names.push(t.split('|')[0].trim()); }
    if (names.length < 2) continue;
    const over = stCls.indexOf('over') >= 0 || stTxt === 'انتهت';
    const played = hs !== '' && hs !== '-' && as !== '' && as !== '-' && stTxt !== 'لم تبدأ';
    if (!over && !played) continue; // upcoming: skip
    let clock = '';
    if (!over) { const dm = /(\d{1,3})\s*['’`]/.exec(b) || /<span class="time"[^>]*>(\d{1,3})/.exec(b); if (dm) clock = dm[1] + "'"; }
    out.push({ i: 'fg-' + id, s: over ? 2 : 1, c: over ? '' : clock, h: names[0], a: names[1], x: +hs || 0, y: +as || 0, p: '', m: '' });
  }
  return out;
}

async function build() {
  const out = [];
  const jobs = SLUGS.map(async (slug) => {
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
  });
  jobs.push((async () => {
    try {
      const r = await fetch(FILGOAL, {
        headers: { 'user-agent': 'Matchaty/1.0 (+https://matchaty.pages.dev - free Egyptian fixtures app; low-rate score check)', 'accept-language': 'ar' },
        cf: { cacheTtl: TTL, cacheEverything: true }
      });
      if (!r.ok) return;
      for (const it of parseFilgoal(await r.text())) out.push(it);
    } catch (err) { /* filgoal unreachable: skip */ }
  })());
  await Promise.all(jobs);
  return out;
}

export async function onRequest(ctx) {
  const url = new URL(ctx.request.url);
  const cache = caches.default;
  const key = new Request(url.origin + '/api/live?all=2');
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

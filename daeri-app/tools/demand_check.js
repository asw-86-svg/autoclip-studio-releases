// 콜 수요지도(demand.html) 확인: 동네 동그라미 + 등급 글자 + 누르면 말풍선 + 목록에서 고른 동네 보기
//   node tools/demand_check.js <카카오 키> <그림 파일> [화면시험이 만든 json]
const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
const A = path.join(__dirname, '..', 'app/src/main/assets');
const KEY = process.argv[2] || '', OUT = process.argv[3] || 'demand.png';
const D = +(process.env.DENSITY || 3);   // 화면시험의 화면 배율 (작은 폰 = 2)
const J = process.argv[4] ? JSON.parse(fs.readFileSync(process.argv[4])) : null;
const JS = J ? J.js : "setAreas([['수원시 팔달구 인계동',37.265,127.032,'S',46,'인계동 46콜','평균 23,000원',true],['수원시 영통구 영통동',37.252,127.074,'A',38,'영통동 38콜','평균 21,000원',true],['대전 유성구 봉명동',36.36,127.345,'',1,'봉명동 1콜','평균 25,000원',false]],true);";
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: J ? { width: Math.round(J.w / D), height: Math.round(J.h / D) } : { width: 387, height: 400 }, deviceScaleFactor: J ? D : 2 });
  p.on('pageerror', e => console.log('ERR', e.message));
  await p.route('https://appassets.androidplatform.net/**', r => {
    const f = path.join(A, new URL(r.request().url()).pathname.replace('/assets/', ''));
    r.fulfill({ body: fs.readFileSync(f), contentType: f.endsWith('.js') ? 'application/javascript' : f.endsWith('.css') ? 'text/css' : 'text/html' });
  });
  await p.goto('https://appassets.androidplatform.net/assets/demand.html?dark=' + (process.env.DARK || '1') + (KEY ? '&kakao=' + KEY : ''));
  await p.evaluate(JS);
  await p.waitForFunction(() => document.querySelectorAll('.ar').length > 0, null, { timeout: 15000 });
  await p.waitForTimeout(3500);
  await p.screenshot({ path: OUT });
  const r = await p.evaluate(() => ({ kakao: !!(window.kakao && kakao.maps && kakao.maps.Map), areas: document.querySelectorAll('.ar').length, graded: document.querySelectorAll('.gS .dot').length }));
  // 반경 보기: 화면에 보이는 짧은 쪽 절반이 몇 km 인지 (반경 3km 면 3km 언저리여야 한다)
  r.radius = await p.evaluate(() => { if (!ring || !impl.view) return 0; const v = impl.view();
    return +(Math.min((v[2] - v[0]) * 111, (v[3] - v[1]) * 111 * Math.cos(v[0] * Math.PI / 180)) / 2).toFixed(2); });
  // 지도 칸이 커지면(앱이 남는 자리만큼 늘림) 내 위치가 다시 한가운데, 새로 생긴 자리도 지도로 채워지는지
  if (await p.evaluate(() => !!(ring && impl.view))) {
    const v0 = p.viewportSize(); await p.setViewportSize({ width: v0.width, height: v0.height + 160 }); await p.waitForTimeout(1200);
    r.grow = await p.evaluate(() => { const v = impl.view(), c = impl.center(); const mid = (v[0] + v[2]) / 2; return Math.abs(mid - ring[0]) < 0.002 && Math.abs(c[0] - ring[0]) < 0.002; });
    await p.screenshot({ path: OUT.replace('.png', '_grow.png') });
    await p.setViewportSize(v0); await p.waitForTimeout(800);
  }
  // 내가 움직이면 점·반경·지도가 따라오고, 손으로 끌면 멈추고, ◎ 를 누르면 다시 따라온다. 확대 배율은 그대로
  if (await p.evaluate(() => !!(ring && impl.view))) {
    const W = p.viewportSize(), at0 = await p.evaluate(() => meLL.slice()), span = () => p.evaluate(() => { const v = impl.view(); return v[2] - v[0]; });
    const at = () => p.evaluate(() => { const c = impl.center(), e = document.querySelector('.me').getBoundingClientRect(); return { off: Math.hypot((c[0] - meLL[0]) * 111000, (c[1] - meLL[1]) * 88000), ring: Math.abs(ring[0] - meLL[0]) + Math.abs(ring[1] - meLL[1]), x: e.x + e.width / 2, y: e.y + e.height / 2 }; });
    const move = async (a, b) => { await p.evaluate(([a, b]) => moveMe(a, b), [at0[0] + a, at0[1] + b]); await p.waitForTimeout(900); return at(); };
    const mid = q => q.off < 30 && Math.abs(q.x - W.width / 2) < 6 && Math.abs(q.y - W.height / 2) < 6 && q.ring < 1e-9;
    const z0 = await span();
    const a = await move(0.004, 0.003); const b1 = await move(0.008, 0.006); const z1 = await span();
    await p.mouse.move(W.width * 0.3, W.height * 0.75); await p.mouse.down(); await p.mouse.move(W.width * 0.5, W.height * 0.55, { steps: 6 }); await p.mouse.up(); await p.waitForTimeout(900);
    const c0 = await p.evaluate(() => impl.center()); const d = await move(0.012, 0.009); const c1 = await p.evaluate(() => impl.center());
    const stay = Math.abs(c0[0] - c1[0]) + Math.abs(c0[1] - c1[1]) < 1e-6 && d.off > 100 && d.ring < 1e-9;
    await p.click('#here'); await p.waitForTimeout(900); const e = await move(0.016, 0.012);
    r.follow = mid(a) && mid(b1) && Math.abs(z0 - z1) < z0 * 0.01 && stay && mid(e);
    if (!r.follow) r.followWhy = { a, b1, z0, z1, stay, d, e };
    await p.screenshot({ path: OUT.replace('.png', '_follow.png') });
    await p.evaluate(q => { moveMe(q[0], q[1]); }, at0); await p.click('#here'); await p.waitForTimeout(900);
  }
  const box = await p.evaluate(() => { const d = (document.querySelector('.gS .dot') || document.querySelector('.gA .dot') || document.querySelector('.ar .dot')).getBoundingClientRect(); return [d.x + d.width / 2, d.y + d.height / 2]; });
  r.inView = box[0] > 0 && box[1] > 0 && box[0] < p.viewportSize().width && box[1] < p.viewportSize().height;
  await p.evaluate(() => { window.App = { picked: n => { window._p = n; }, noLoc() {} }; });
  await p.mouse.click(box[0], box[1]);
  await p.waitForTimeout(700);
  r.callout = await p.evaluate(() => (document.querySelector('.callout') || {}).innerText || '');
  r.picked = await p.evaluate(() => window._p === openId && openId);
  await p.evaluate(() => { const i = areas.findIndex(a => a[0] == openId); tap(i); });
  r.unpicked = await p.evaluate(() => window._p === '' && !document.querySelector('.callout'));
  await p.evaluate(() => { keepArea(areas[0][0]); }); await p.waitForTimeout(300);
  r.keep = await p.evaluate(() => !!document.querySelector('.callout'));
  await p.evaluate(() => showArea(areas[1][0]));
  await p.waitForTimeout(1500);
  // 말풍선 글자가 흰 칸 밖으로 나가지 않는지
  r.fits = await p.evaluate(() => { const c = document.querySelector('.callout'); return !!c && c.scrollWidth <= c.clientWidth + 1; });
  r.show = await p.evaluate(() => (document.querySelector('.callout') || {}).innerText || '');
  await p.screenshot({ path: OUT.replace('.png', '_tap.png') });
  console.log(JSON.stringify(r));
  await b.close();
})().catch(e => { console.log('FAIL', e.message); process.exit(1); });

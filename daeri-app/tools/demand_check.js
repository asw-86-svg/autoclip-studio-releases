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

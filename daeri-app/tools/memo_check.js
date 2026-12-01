// 내 지도 메모(memo.html) 확인: 핀 3개 + 내 위치 점 + 핀을 누르면 글 말풍선
const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
const A = path.join(__dirname, '..', 'app/src/main/assets');
const KEY = process.argv[2] || '';
const OUT = process.argv[3] || 'memo.png';
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 387, height: 560 }, deviceScaleFactor: 2 });
  p.on('pageerror', e => console.log('ERR', e.message));
  await p.route('https://appassets.androidplatform.net/**', r => {
    const f = path.join(A, new URL(r.request().url()).pathname.replace('/assets/', ''));
    r.fulfill({ body: fs.readFileSync(f), contentType: f.endsWith('.js') ? 'application/javascript' : f.endsWith('.css') ? 'text/css' : 'text/html' });
  });
  await p.exposeFunction('__edit', id => console.log('edit:', id));
  await p.addInitScript(() => { window.App = { edit: id => window.__edit(id), picked: (a, b) => { window.__picked = [a, b]; }, noLoc: () => {} }; });
  await p.goto('https://appassets.androidplatform.net/assets/memo.html?dark=1' + (KEY ? '&kakao=' + KEY : ''));
  await p.evaluate(() => {
    setMemos([['1', 37.25071, 127.07859, '화장실', '1층 상가 화장실\n비번 1234*', '12.01'], ['2', 37.2517, 127.0772, '쪽문', '아파트 뒤 쪽문 (밤 12시까지)', '11.28'], ['3', 37.2498, 127.0801, '기타', '대기하기 좋은 편의점', '11.30']], false);
    setMe(37.2507, 127.0786, true);
  });
  await p.waitForTimeout(7000);
  await p.evaluate(() => showMemo('1'));
  await p.waitForTimeout(2500);
  await p.evaluate(() => pickCenter());
  await p.waitForTimeout(300);
  const r = await p.evaluate(() => ({ kakao: !!(window.kakao && kakao.maps && kakao.maps.Map), pins: document.querySelectorAll('.drop').length, callout: document.querySelectorAll('.callout').length, me: document.querySelectorAll('.me').length, picked: !!window.__picked }));
  console.log(JSON.stringify(r));
  await p.screenshot({ path: OUT });
  await p.click('.callout');
  await p.waitForTimeout(300);
  await b.close();
})();

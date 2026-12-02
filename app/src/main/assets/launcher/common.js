/* Общий код для главного экрана и настроек */
const N = window.Native || {
  /* заглушка для проверки в обычном браузере */
  getConfig: () => localStorage.getItem('cfg') || '{}', setConfig: s => localStorage.setItem('cfg', s),
  getApps: () => JSON.stringify([{p:'demo.a',l:'Музыка'},{p:'demo.b',l:'Видео'},{p:'demo.c',l:'Карты'},{p:'demo.d',l:'Чат'},{p:'demo.e',l:'Радио'},{p:'demo.f',l:'Камера'}]),
  toggle: () => 'ok', batteryOpt: () => {}, getIcon: () => '', launch: () => true, sys: () => {}, openSettings: () => {}, close: () => history.back(),
  getState: () => '{"ok":false,"has":false,"speed":-1}', getArt: () => '', media: () => {},
  status: () => '{"def":false,"notif":false,"loc":false}', setDefault: () => {}, openNotifAccess: () => {}, requestLocation: () => {}
};
const J = s => { try { return JSON.parse(s) } catch (e) { return null } };
const esc = s => String(s).replace(/[&<>"]/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));

const PAL = [['#ff6a3d','#6a3dff'],['#ff2d55','#ff8a3d'],['#ffc83d','#ff5a1f'],['#3de0c8','#3d7bff'],
             ['#3d9bff','#8a3dff'],['#46e07a','#1aa6a6'],['#ff5fa8','#7a4dff'],['#e6e8f0','#6b7390']];
const NAVS = ['ru.yandex.yandexnavi','ru.yandex.yandexmaps','ru.dublgis.dgismobile','com.google.android.apps.maps','com.waze','com.sygic.aura','app.organicmaps','com.navitel'];
const MUSICS = ['ru.yandex.music','com.spotify.music','com.google.android.apps.youtube.music','com.zvooq.openplay','ru.mts.music.android','com.vk.vkmusic'];
const DOCK0 = ['ru.yandex.music','com.google.android.youtube','com.spotify.music','org.telegram.messenger','com.android.vending'];
const DEF = {dock:null, accentMode:'track', accent:PAL[0][0], accent2:PAL[0][1], clock24:true, navPkg:'', musicPkg:'',
             keepOn:true, immersive:true, lite:false, navWidget:true, navEmbed:true, showSpeedometer:false, viz:0, wLat:'', wLon:'', radioPkg:'', wDetails:true, wUnit:'c', wWind:'ms', skyTint:true, fx:true, autoLite:true, ring:true, tail:true, ringB:100, orbSec:'60', likeAct:'', clockPkg:'', datePkg:'', recent:[], recentOn:true, hidden:[], night:'auto', nightLvl:'mid'};

let cfg = {...DEF}, apps = [], appMap = {};
function loadApps() { apps = J(N.getApps()) || []; appMap = {}; apps.forEach(a => appMap[a.p] = a) }
const APPCMP = new Intl.Collator(['ru', 'en'], { numeric: true, sensitivity: 'base' });
const sortedApps = list => [...list].sort((a, b) => APPCMP.compare(a.l, b.l));
const guess = l => l.find(p => appMap[p]) || '';
function loadCfg() {
  const c = J(N.getConfig()) || {};
  cfg = {...DEF, ...c};
  if (!Array.isArray(cfg.dock)) cfg.dock = DOCK0.map(p => appMap[p] ? p : '');
  while (cfg.dock.length < 5) cfg.dock.push('');
  cfg.dock = cfg.dock.slice(0, 5);
  if (!Array.isArray(cfg.recent)) cfg.recent = [];
  if (!Array.isArray(cfg.hidden)) cfg.hidden = [];
  if (!cfg.navPkg || !appMap[cfg.navPkg]) cfg.navPkg = guess(NAVS);
  if (!cfg.musicPkg || !appMap[cfg.musicPkg]) cfg.musicPkg = guess(MUSICS);
}
const saveCfg = () => N.setConfig(JSON.stringify(cfg));

const iconCache = {};
const iconSrc = p => iconCache[p] || (iconCache[p] = N.getIcon(p));
const PLUS = '<svg viewBox="0 0 24 24"><path d="M12 5v14M5 12h14"/></svg>';
function appIcon(p) {
  return p && appMap[p] ? `<span class="ico real"><img src="${iconSrc(p)}" alt=""></span>`
                        : `<span class="ico empty">${PLUS}</span>`;
}

let toastT;
function toast(m) {
  const t = document.getElementById('toast'); if (!t) return;
  t.textContent = m; t.classList.add('on'); clearTimeout(toastT);
  toastT = setTimeout(() => t.classList.remove('on'), 1600);
}

/* окно выбора приложения: pick('Заголовок', pkg => ..., {clear:true, recent:[pkg], exclude:[pkg]}) */
const letterOf = l => { let c = String(l || '').trim().charAt(0).toUpperCase(); if (c === 'Ё') c = 'Е'; return /[A-ZА-Я]/.test(c) ? c : '#' };
const CLOCK_SVG = '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="8.500"/><path d="M12 7.500V12l3 2"/></svg>';
function pick(title, cb, o) {
  o = o || {};
  let sh = document.getElementById('sheet');
  if (!sh) {
    sh = document.createElement('div'); sh.id = 'sheet'; sh.innerHTML = '<div id="pn"></div>';
    (document.getElementById('stage') || document.body).appendChild(sh);
    sh.onclick = e => { if (e.target === sh) sh.classList.remove('on') };
  }
  const pn = sh.querySelector('#pn');
  const hid = new Set(o.exclude || []);
  const list = sortedApps(apps.filter(a => !hid.has(a.p)));
  const rec = (o.recent || []).map(p => appMap[p]).filter(a => a && !hid.has(a.p));
  const tile = a => `<button class="op" data-v="${esc(a.p)}"><span class="ico real"><img alt=""></span><span>${esc(a.l)}</span></button>`;
  const alpha = list.length >= 18;
  const groups = [], gm = {};
  if (alpha) {
    list.forEach(a => { const L = letterOf(a.l); if (!gm[L]) { gm[L] = { L, items: [] }; groups.push(gm[L]) } gm[L].items.push(a) });
    const hi = groups.findIndex(g => g.L === '#'); if (hi >= 0) groups.push(groups.splice(hi, 1)[0]);
  }
  let h = '';
  if (o.clear) h += `<button class="op clr" data-v=""><span class="ico empty"><svg viewBox="0 0 24 24"><path d="M6 6l12 12M18 6L6 18"/></svg></span><span>${esc(o.clearLabel || 'Убрать')}</span></button>`;
  if (rec.length) h += `<div class="sec" data-s="recent">Недавние</div>` + rec.map(tile).join('');
  if (alpha) h += groups.map(g => `<div class="sec" data-s="${g.L}">${g.L}</div>` + g.items.map(tile).join('')).join('');
  else h += (rec.length ? '<div class="sec" data-s="all">Все приложения</div>' : '') + list.map(tile).join('');
  const strip = alpha ? `<div class="al${groups.length > 26 ? ' dense' : ''}">` + (rec.length ? `<button data-j="recent" aria-label="Недавние">${CLOCK_SVG}</button>` : '') + groups.map(g => `<button data-j="${g.L}">${g.L}</button>`).join('') + '</div>' : '';
  pn.innerHTML = `<div class="ph"><h3>${esc(title)}</h3><button class="px" data-close="1" aria-label="Закрыть"><svg viewBox="0 0 24 24"><path d="M6 6l12 12M18 6L6 18"/></svg></button></div><div class="pb"><div class="og">${h}</div>${strip}</div>`;
  sh.classList.add('on');
  const og = pn.querySelector('.og'), al = pn.querySelector('.al');
  og.scrollTop = 0;
  pn.onclick = e => {
    if (e.target.closest('[data-close]')) { sh.classList.remove('on'); return }
    const b = e.target.closest('[data-v]'); if (!b) return; sh.classList.remove('on'); cb(b.dataset.v) };
  if (al) {
    const secs = [...og.querySelectorAll('.sec')], btns = [...al.querySelectorAll('[data-j]')];
    let cur = '', raf = 0;
    const mark = k => { if (k === cur) return; cur = k; btns.forEach(b => b.classList.toggle('on', b.dataset.j === k)) };
    const jump = k => { const t = secs.find(x => x.dataset.s === k); if (t) { og.scrollTop = Math.max(0, t.offsetTop - 14); mark(k) } };
    const sync = () => { raf = 0; const y = og.scrollTop + 40; let k = secs[0] && secs[0].dataset.s;
      for (const x of secs) { if (x.offsetTop <= y) k = x.dataset.s; else break }
      if (og.scrollTop + og.clientHeight >= og.scrollHeight - 4) k = secs[secs.length - 1].dataset.s;
      mark(k) };
    og.onscroll = () => { if (!raf) raf = requestAnimationFrame(sync) };
    const at = e => { const el = document.elementFromPoint(e.clientX, e.clientY), b = el && el.closest ? el.closest('[data-j]') : null; if (b && al.contains(b)) jump(b.dataset.j) };
    al.onpointerdown = e => { try { al.setPointerCapture(e.pointerId) } catch (x) {} at(e) };
    al.onpointermove = e => { if (e.buttons || e.pointerType === 'touch') at(e) };
    sync();
  }
  const imgs = [...pn.querySelectorAll('.op[data-v] img')];
  let i = 0;
  (function fill() { for (let n = 0; n < 10 && i < imgs.length; n++, i++) imgs[i].src = iconSrc(imgs[i].closest('.op').dataset.v); if (i < imgs.length) setTimeout(fill, 16) })();
}
const closePick = () => { const s = document.getElementById('sheet'); if (s) s.classList.remove('on') };

/* цвета */
function rgb2hsl(r, g, b) {
  r /= 255; g /= 255; b /= 255;
  const mx = Math.max(r, g, b), mn = Math.min(r, g, b), l = (mx + mn) / 2; let h = 0, s = 0;
  if (mx !== mn) {
    const d = mx - mn; s = l > .5 ? d / (2 - mx - mn) : d / (mx + mn);
    h = mx === r ? (g - b) / d + (g < b ? 6 : 0) : mx === g ? (b - r) / d + 2 : (r - g) / d + 4; h *= 60;
  }
  return [h, s, l];
}
function hex2rgb(h) { const n = parseInt(h.slice(1), 16); return [n >> 16 & 255, n >> 8 & 255, n & 255] }

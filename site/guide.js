// Install and Help pages: file sizes, copy buttons, and boxes that put the TV's address into the commands. The pages work without this script.
(() => {
'use strict';
const all = s => [...document.querySelectorAll(s)];
const size = kb => kb >= 1024 ? (kb / 1024).toFixed(1) + ' MB' : Math.round(kb) + ' KB';
fetch('release.json').then(r => r.ok ? r.json() : null).then(j => {
  if (!j || !j.files) return;
  Object.entries(j.files).forEach(([k, f]) => {
    if (f.url && f.url.startsWith('https://github.com/Nokoding/visor-launcher/')) all('.dl[data-file="' + k + '"]').forEach(a => { a.href = f.url; });
    if (f.size_kb) all('[data-size="' + k + '"]').forEach(e => { e.textContent = size(f.size_kb); });
  });
}).catch(() => {});
// Guides with an "adb pair" command get two boxes. What is typed stays in this browser.
const pres = all('pre'), pairPre = pres.find(p => /^adb pair /m.test(p.textContent)), connPre = pres.find(p => /^adb connect /m.test(p.textContent));
if (pairPre && connPre) {
  const NAME = { ip: 'TVIP', pair: 'PAIRPORT', port: 'PORT' }, val = { ip: '', pair: '', port: '' };
  const store = k => k === 'ip' ? localStorage : sessionStorage;   // ports change, so they are only kept for this visit
  const save = k => { try { store(k).setItem('visor-tv-' + k, val[k]); } catch (e) { /* private mode */ } };
  const load = k => { try { return store(k).getItem('visor-tv-' + k) || ''; } catch (e) { return ''; } };
  const okIp = s => /^(\d{1,3}\.){3}\d{1,3}$/.test(s) && s.split('.').every(n => +n < 256);
  const okPort = s => /^\d{1,5}$/.test(s) && +s > 0 && +s < 65536;
  const good = (k, s) => k === 'ip' ? okIp(s) : okPort(s);
  // every placeholder in every command becomes a spot that can be filled
  all('code').forEach(c => {
    const t = c.textContent; if (!t.includes('TVIP')) return;
    const spot = k => { const b = document.createElement('b'); b.className = 'spot'; b.dataset.k = k; b.textContent = NAME[k]; return b; };
    c.textContent = ''; let at = 0;
    for (const m of t.matchAll(/TVIP(?::(PAIRPORT|PORT))?/g)) {
      c.append(t.slice(at, m.index), spot('ip')); if (m[1]) c.append(':', spot(m[1] === 'PORT' ? 'port' : 'pair')); at = m.index + m[0].length;
    }
    c.append(t.slice(at));
  });
  const fill = k => all('.spot[data-k="' + k + '"]').forEach(b => { b.textContent = val[k] || NAME[k]; b.classList.toggle('set', !!val[k]); });
  const inputs = { ip: [], pair: [], port: [] };
  const set = (k, s, from) => {
    s = s.trim(); val[k] = good(k, s) ? s : ''; save(k); fill(k);
    inputs[k].forEach(i => { if (i !== from) i.value = s; i.setAttribute('aria-invalid', String(!!s && !val[k] && i !== document.activeElement)); });
  };
  const field = (k, label, hint) => {
    const l = document.createElement('label'), i = document.createElement('input');
    l.append(label, i); i.type = 'text'; i.inputMode = 'decimal'; i.autocomplete = 'off'; i.spellcheck = false; i.placeholder = hint; i.className = 'f-' + k; inputs[k].push(i);
    i.addEventListener('input', () => {
      const s = i.value.replace(/,/g, '.').replace(/\s/g, ''), m = s.match(/^([\d.]+):(\d*)$/);
      // a whole address typed or pasted in one go is split over the two fields
      if (m) { const other = i.closest('.tvbox').dataset.port; set('ip', m[1]); set(other, m[2]); if (k === 'ip') i.closest('.tvbox').querySelector('.f-' + other).focus(); }
      else { if (s !== i.value) i.value = s; set(k, s, i); }
    });
    i.addEventListener('blur', () => set(k, i.value));
    return l;
  };
  const box = (pre, k, title, note, label, hint) => {
    const d = document.createElement('div'), h = document.createElement('strong'), p = document.createElement('p'), row = document.createElement('div');
    d.className = 'tvbox'; d.dataset.port = k; d.setAttribute('role', 'group'); d.setAttribute('aria-label', title);
    h.textContent = title; p.textContent = note; row.className = 'fields';
    row.append(field('ip', 'TV IP', '192.168.1.50'), field(k, label, hint)); d.append(h, row, p); pre.before(d);
  };
  box(pairPre, 'pair', 'Type what the pairing pop-up shows', 'The TV IP goes into every command on this page. The pairing port is only for this one.', 'Pairing port', '41234');
  box(connPre, 'port', 'Now the port from the main Wireless debugging screen', 'It is a different number from the pairing port. It goes into this command and all the ones below.', 'Connect port', '37425');
  Object.keys(val).forEach(k => set(k, load(k)));
}
if (navigator.clipboard) all('pre').forEach(pre => {
  const b = document.createElement('button');
  b.type = 'button'; b.className = 'copy'; b.textContent = 'Copy';
  b.addEventListener('click', () => navigator.clipboard.writeText(pre.querySelector('code').textContent)
    .then(() => { b.textContent = pre.querySelector('.spot:not(.set)') ? 'Copied, TV address missing' : 'Copied'; b.classList.add('ok'); setTimeout(() => { b.textContent = 'Copy'; b.classList.remove('ok'); }, pre.querySelector('.spot:not(.set)') ? 3000 : 1500); }, () => { b.textContent = 'Select it by hand'; }));
  const box = document.createElement('div'); box.className = 'cmd'; pre.replaceWith(box); box.append(pre, b);
});
if (matchMedia('(max-width:899px)').matches) all('.toc').forEach(d => { d.open = false; });
const open = () => { const t = location.hash.length > 1 && document.getElementById(decodeURIComponent(location.hash.slice(1))); if (t && t.matches('details')) t.open = true; };
open(); addEventListener('hashchange', open);
})();

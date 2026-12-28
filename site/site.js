// Visor Launcher website. No framework and no external requests. Everything on the page works without this file.
(() => {
const root = document.documentElement;
const reduce = window.matchMedia('(prefers-reduced-motion: reduce)');
let paused = reduce.matches;
root.classList.toggle('motion', !paused);
const $ = s => document.querySelector(s), $$ = s => Array.from(document.querySelectorAll(s));

// a picture that did not load leaves its empty screen behind, not a broken icon
$$('.screen img, .phone img, .toast').forEach(i => {
  const gone = () => i.classList.add('missing');
  if (i.complete && i.getAttribute('loading') !== 'lazy' && !i.naturalWidth) gone();
  i.addEventListener('error', gone);
});

// release info: versions, sizes and file addresses come from release.json
const size = kb => kb >= 1024 ? (kb / 1024).toFixed(1) + ' MB' : Math.round(kb) + ' KB';
fetch('release.json').then(r => r.ok ? r.json() : null).then(j => {
  if (!j || !j.files) return;
  const text = {
    tv: v => 'APK for your TV' + v + '.', apk: v => 'Visor Link ' + j.link_version + v + '.', ipa: v => 'Visor Link ' + j.link_version + v + '.'
  };
  Object.entries(j.files).forEach(([k, f]) => {
    if (f.url && f.url.startsWith('https://github.com/Nokoding/visor-launcher/')) $$('.dl[data-file="' + k + '"]').forEach(a => a.href = f.url);
    $$('[data-meta="' + k + '"]').forEach(m => { m.textContent = text[k](f.size_kb ? ', about ' + size(f.size_kb) : ''); });
  });
}).catch(() => {});

// typed headings (the full text stays in the page for screen readers)
function typeIn(el) {
  if (el.dataset.done) return;
  el.dataset.done = '1';
  if (paused) return;
  const full = el.textContent.trim();
  const sr = document.createElement('span'); sr.className = 'sr'; sr.textContent = full;
  const vis = document.createElement('span'); vis.setAttribute('aria-hidden', 'true'); vis.className = 'caret';
  const rest = document.createElement('span'); rest.setAttribute('aria-hidden', 'true'); rest.style.visibility = 'hidden';
  rest.textContent = full;
  el.textContent = ''; el.append(sr, vis, rest);   // the hidden rest keeps the line breaks still while typing
  let i = 0;
  const step = () => {
    i += 1; vis.textContent = full.slice(0, i); rest.textContent = full.slice(i);
    if (i < full.length) setTimeout(step, 24); else setTimeout(() => { el.textContent = full; }, 600);
  };
  step();
}
const once = new IntersectionObserver(es => es.forEach(e => {
  if (!e.isIntersecting) return;
  if (e.target.matches('.lock')) e.target.classList.add('in'); else typeIn(e.target);
  once.unobserve(e.target);
}), { threshold: 0.2 });
$$('[data-type], .lock').forEach(el => once.observe(el));

// animations run only while their part of the page is on screen
const seen = new Set();
const live = new IntersectionObserver(es => es.forEach(e => {
  e.isIntersecting ? seen.add(e.target) : seen.delete(e.target);
  e.target.classList.toggle('run', e.isIntersecting && !paused);
}), { threshold: 0.25 });
$$('[data-anim], .pin').forEach(el => live.observe(el));
const running = el => !paused && !document.hidden && seen.has(el);

// the wheel in the first picture moves on by one app
const wheel = $$('#wheel img');
let at = 0;
setInterval(() => {
  if (!running($('.hero-tv'))) return;
  const next = (at + 1) % wheel.length;
  if (!wheel[next].complete || !wheel[next].naturalWidth) return;
  wheel.forEach((w, i) => { w.classList.toggle('on', i === next); w.classList.toggle('was', i === at); });
  at = next;
}, 1900);
wheel.slice(1).forEach(w => { w.loading = 'eager'; });

// themes: cycles by itself until a colour is picked
const layers = $$('#themes .layer'), sws = $$('.sw');
let theme = 0, picked = false;
function show(n) {
  theme = n;
  layers.forEach((l, i) => l.classList.toggle('on', i === n));
  sws.forEach((b, i) => b.setAttribute('aria-pressed', String(i === n)));
}
sws.forEach((b, i) => b.addEventListener('click', () => { picked = true; show(i); }));
setInterval(() => { if (!picked && running($('.theme-stage'))) show((theme + 1) % layers.length); }, 2200);

// the control center opens over the game as the page scrolls
const track = $('.track'), pin = $('.pin'), cc = $('.cc'), press = $('.press');
let queued = false;
function opening() {
  queued = false;
  if (paused) { cc.style.opacity = ''; return; }
  const r = track.getBoundingClientRect();
  const span = Math.max(1, r.height - pin.offsetHeight);
  const stick = parseFloat(getComputedStyle(pin).top) || 64;
  const p = Math.min(1, Math.max(0, (stick - r.top) / span));
  const q = Math.min(1, Math.max(0, (p - 0.18) / 0.32));
  cc.style.opacity = q.toFixed(3);
  press.classList.toggle('done', q > 0);
}
const onScroll = () => { if (!queued) { queued = true; requestAnimationFrame(opening); } };
addEventListener('scroll', onScroll, { passive: true });
addEventListener('resize', onScroll);
opening();

// pause button, and the system's reduced motion setting
const btn = $('#motion');
function setPaused(p) {
  paused = p;
  root.classList.toggle('motion', !p);
  btn.setAttribute('aria-pressed', String(p));
  btn.textContent = p ? 'Play animations' : 'Pause animations';
  $$('[data-anim], .pin').forEach(el => el.classList.toggle('run', !p && seen.has(el)));
  opening();
}
btn.hidden = reduce.matches;
btn.addEventListener('click', () => setPaused(!paused));
reduce.addEventListener('change', () => { btn.hidden = reduce.matches; setPaused(reduce.matches); });

// Android or iPhone and iPad. Without this script both are shown.
const bar = $('#tabs'), panels = $$('.panel');
bar.setAttribute('role', 'tablist');
bar.setAttribute('aria-label', 'Phone');
const tabs = panels.map((p, i) => {
  const t = document.createElement('button');
  t.type = 'button'; t.id = 'tab-' + p.id; t.textContent = p.dataset.tab;
  t.setAttribute('role', 'tab'); t.setAttribute('aria-controls', p.id);
  p.setAttribute('role', 'tabpanel'); p.setAttribute('aria-labelledby', t.id);
  t.addEventListener('click', () => pick(i));
  t.addEventListener('keydown', e => {
    const n = { ArrowRight: i + 1, ArrowLeft: i - 1, Home: 0, End: panels.length - 1 }[e.key];
    if (n === undefined) return;
    e.preventDefault(); const k = (n + panels.length) % panels.length; pick(k); tabs[k].focus();
  });
  bar.append(t); return t;
});
function pick(n) {
  panels.forEach((p, i) => { p.hidden = i !== n; });
  tabs.forEach((t, i) => { t.setAttribute('aria-selected', String(i === n)); t.tabIndex = i === n ? 0 : -1; });
}
bar.classList.add('ready');
pick(/iPhone|iPad|Macintosh/.test(navigator.userAgent) ? 1 : 0);

// copy the SideStore source address
const copy = $('#copy');
if (navigator.clipboard) {
  copy.hidden = false;
  copy.addEventListener('click', () => navigator.clipboard.writeText($('#src').textContent)
    .then(() => { $('#copied').textContent = 'Copied.'; }, () => { $('#copied').textContent = 'Could not copy. Select the address by hand.'; }));
}
})();

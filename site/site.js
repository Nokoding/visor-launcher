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
// short silent clips of the app: fetched when they come near, played only on screen
const clips = $$('.clip'), near = new Set();
const saver = navigator.connection && navigator.connection.saveData;
const roll = v => {
  if (paused || document.hidden || !near.has(v) || saver) { v.pause(); return; }
  if (!v.src) v.src = v.dataset.src;
  const p = v.play(); if (p) p.catch(() => {});
};
clips.forEach(v => { v.muted = true; v.addEventListener('playing', () => v.classList.add('on')); });
const clipSeen = new IntersectionObserver(es => es.forEach(e => {
  e.isIntersecting ? near.add(e.target) : near.delete(e.target); roll(e.target);
}), { rootMargin: '80px 0px', threshold: 0.15 });
clips.forEach(v => clipSeen.observe(v));
document.addEventListener('visibilitychange', () => clips.forEach(roll));
// the hint under the control center lights when that button is pressed in the clip
const press = $('.press'), ccClip = $('.cc .clip'), hint = n => $('.padhints [data-b="' + n + '"]');
const PRESSES = [[1.2, 'R1'], [2.5, 'R1'], [3.8, 'R1'], [5.1, 'L1'], [5.6, 'L1'], [6.1, 'L1']];
let lit = '';
const beat = () => {
  const t = ccClip.currentTime, hit = PRESSES.find(p => t >= p[0] && t < p[0] + .3), n = hit && press.classList.contains('done') ? hit[1] : '';
  if (n !== lit) { ['L1', 'R1'].forEach(b => hint(b).classList.toggle('hit', b === n)); lit = n; }
  if (!ccClip.paused) requestAnimationFrame(beat);
};
ccClip.addEventListener('playing', beat);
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
// picking one also colours the whole site, see theme.js
const vt = window.visorTheme, own = $('#own'), mixA = $('#mix-a'), mixB = $('#mix-b');
const NAMES = ['a', 'b', 'bg0', 'bg1', 'panel', 'text', 'dim'];
const colours = l => NAMES.map(k => l.style.getPropertyValue('--t-' + k).trim());
const paint = c => NAMES.forEach((k, i) => own.style.setProperty('--t-' + k, c[i]));
const last = layers.length - 1;
paint(vt.own(mixA.value, mixB.value));
sws.forEach((b, i) => b.addEventListener('click', () => {
  picked = true; show(i);
  const c = colours(layers[i]); vt.set(b.textContent, c); mixA.value = c[0]; mixB.value = c[1];
}));
const mixed = () => { picked = true; const c = vt.own(mixA.value, mixB.value); paint(c); show(last); vt.set('own', c); };
mixA.addEventListener('input', mixed); mixB.addEventListener('input', mixed);
if (vt.saved) {
  picked = true; mixA.value = vt.saved.c[0]; mixB.value = vt.saved.c[1];
  const i = sws.findIndex(b => b.textContent === vt.saved.n);
  if (i < 0) paint(vt.saved.c);
  show(i < 0 ? last : i);
}
setInterval(() => { if (!picked && running($('.theme-stage'))) show((theme + 1) % sws.length); }, 2200);

// the control center opens over the game as the page scrolls
const track = $('.track'), pin = $('.pin'), cc = $('.cc');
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
  if (q > 0 && !press.classList.contains('done') && ccClip.readyState) ccClip.currentTime = 0;   // the menu opens on its first section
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
  clips.forEach(roll);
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
})();

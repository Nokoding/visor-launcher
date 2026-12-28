// The colours of the site follow the theme picked on the Overview, on every page. Kept in this browser only.
(() => {
'use strict';
const KEY = 'visor-theme', D = document.documentElement;
const HEX = /^#[0-9a-f]{6}$/i;
const rgb = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16));
const hex = c => '#' + c.map(v => Math.round(v).toString(16).padStart(2, '0')).join('');
const mix = (x, y, k) => { const p = rgb(x), q = rgb(y); return hex(p.map((v, i) => v * (1 - k) + q[i] * k)); };
const lum = h => { const [r, g, b] = rgb(h).map(v => { v /= 255; return v <= .04045 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4; }); return .2126 * r + .7152 * g + .0722 * b; };
const ratio = (x, y) => { const p = lum(x), q = lum(y); return (Math.max(p, q) + .05) / (Math.min(p, q) + .05); };
// a whole theme out of two colours: the same accents on a dark tint of the second one
const lift = h => { for (let i = 0; i < 12 && ratio(h, '#0B0B11') < 3; i++) h = mix(h, '#FFFFFF', .12); return h; };
const own = (a, b) => [lift(a), lift(b), mix('#050507', b, .03), mix('#0A0A10', b, .13), mix('#0B0B11', b, .08), mix('#FFFFFF', b, .06), mix('#B4B4C2', b, .14)];
function apply(c) {
  let link = mix(c[0], '#FFFFFF', .22);
  for (let i = 0; i < 12 && ratio(link, c[4]) < 4.6; i++) link = mix(link, '#FFFFFF', .15);
  const v = { a: c[0], b: c[1], bg0: c[2], bg1: c[3], panel: c[4], text: c[5], dim: c[6], link, on: ratio(c[0], '#07040D') >= ratio(c[0], '#FFFFFF') ? '#07040D' : '#FFFFFF' };
  for (const k in v) D.style.setProperty('--' + k, v[k]);
  const m = document.querySelector('meta[name="theme-color"]'); if (m) m.content = c[2];
}
const save = o => { try { localStorage.setItem(KEY, JSON.stringify(o)); } catch (e) { /* private mode */ } };
const load = () => { try { const o = JSON.parse(localStorage.getItem(KEY)); return o && Array.isArray(o.c) && o.c.length === 7 && o.c.every(x => HEX.test(x)) && typeof o.n === 'string' ? o : null; } catch (e) { return null; } };
const set = (n, c) => { apply(c); save({ n, c }); };
const s = load(); if (s) apply(s.c);
window.visorTheme = { own, set, saved: s };
})();

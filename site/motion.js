// Motion shared by every page: things rise in once as they are reached. Without this script everything is simply there.
(() => {
'use strict';
if (matchMedia('(prefers-reduced-motion: reduce)').matches || !('IntersectionObserver' in window)) return;
const all = s => [...document.querySelectorAll(s)];
const RISE = '.sub, .split .text > p, .split .text > h3, .trio > div, figure:not(.shot), .pair, .tabs, .swatches, .mix, .finish .cta, .card, .jump a, .help details, .step, .pager';
const io = new IntersectionObserver(es => {
  let n = 0;
  es.forEach(e => {
    if (!e.isIntersecting) return;
    const el = e.target; io.unobserve(el);
    el.style.setProperty('--wait', Math.min(n++, 6) * 70 + 'ms');
    el.classList.add('up');
    el.addEventListener('animationend', ev => { if (ev.target === el) el.classList.remove('rise', 'up'); });
  });
}, { rootMargin: '0px 0px -6% 0px' });
const doc = document.body.classList.contains('doc');
all(RISE).forEach(el => {
  // what is already on screen on the Overview stays put; a link into a page must not land on something hidden
  if (el.closest('.hero') || (el.classList.contains('step') && location.hash)) return;
  if (!doc && el.getBoundingClientRect().top < innerHeight) return;
  if (el.getBoundingClientRect().bottom < 0) return;
  el.classList.add('rise'); io.observe(el);
});
// guides: a line under the top bar shows how far you are, and a step's number fills once you reach it
const steps = all('.step');
if (steps.length) {
  const bar = document.createElement('i'); bar.className = 'progress'; bar.setAttribute('aria-hidden', 'true');
  document.querySelector('.top').append(bar);
  let q = false;
  const go = () => {
    q = false;
    const h = document.documentElement.scrollHeight - innerHeight;
    bar.style.transform = 'scaleX(' + (h > 0 ? Math.min(1, scrollY / h) : 0) + ')';
    steps.forEach(s => s.classList.toggle('reached', s.getBoundingClientRect().top < innerHeight * .55));
  };
  addEventListener('scroll', () => { if (!q) { q = true; requestAnimationFrame(go); } }, { passive: true });
  go();
}
})();

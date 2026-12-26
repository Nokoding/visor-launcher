// Visor Launcher website. No framework, no external requests.
const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
document.documentElement.classList.add('js');

// ---- release info: the version and size on the download button
fetch('release.json').then(r => r.ok ? r.json() : null).then(j => {
  if (!j) return;
  const m = document.getElementById('dl-meta');
  if (m) m.textContent = 'v' + j.version + ' · about ' + (j.size_kb >= 1024 ? (j.size_kb / 1024).toFixed(1) + ' MB' : j.size_kb + ' KB');
  const a = document.getElementById('dl');
  if (a && j.url && j.url.startsWith('https://github.com/Nokoding/visor-launcher/')) a.href = j.url;
}).catch(() => {});

// ---- typed headings (full text stays in the page for screen readers)
const typeTargets = Array.from(document.querySelectorAll('[data-type]'));
typeTargets.forEach(el => {
  const full = el.textContent.trim();
  el.dataset.full = full;
  el.textContent = '';
  const sr = document.createElement('span'); sr.className = 'sr'; sr.textContent = full;
  const vis = document.createElement('span'); vis.setAttribute('aria-hidden', 'true');
  el.append(sr, vis);
  if (reduce) vis.textContent = full;
});
function typeIn(el) {
  if (el.dataset.done) return;
  el.dataset.done = '1';
  const vis = el.querySelector('[aria-hidden]'), full = el.dataset.full;
  if (reduce) { vis.textContent = full; return; }
  let i = 0; vis.classList.add('caret');
  const step = () => { i += 1; vis.textContent = full.slice(0, i); if (i < full.length) setTimeout(step, 28); else vis.classList.remove('caret'); };
  step();
}

// ---- lock-on frames and typing when things scroll into view
const io = new IntersectionObserver(es => es.forEach(e => {
  if (!e.isIntersecting) return;
  e.target.classList.add('in');
  e.target.querySelectorAll('[data-type]').forEach(typeIn);
  if (e.target.matches('[data-type]')) typeIn(e.target);
}), { threshold: 0.15 });
document.querySelectorAll('.frame').forEach(f => io.observe(f));
typeTargets.forEach(t => io.observe(t));
if (reduce) document.querySelectorAll('.frame').forEach(f => f.classList.add('in'));

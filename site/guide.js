// Install and Help pages: file sizes and copy buttons. The pages work without this script.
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
if (navigator.clipboard) all('pre').forEach(pre => {
  const b = document.createElement('button');
  b.type = 'button'; b.className = 'copy'; b.textContent = 'Copy';
  b.addEventListener('click', () => navigator.clipboard.writeText(pre.querySelector('code').textContent)
    .then(() => { b.textContent = 'Copied'; b.classList.add('ok'); setTimeout(() => { b.textContent = 'Copy'; b.classList.remove('ok'); }, 1500); }, () => { b.textContent = 'Select it by hand'; }));
  const box = document.createElement('div'); box.className = 'cmd'; pre.replaceWith(box); box.append(pre, b);
});
if (matchMedia('(max-width:899px)').matches) all('.toc').forEach(d => { d.open = false; });
const open = () => { const t = location.hash.length > 1 && document.getElementById(decodeURIComponent(location.hash.slice(1))); if (t && t.matches('details')) t.open = true; };
open(); addEventListener('hashchange', open);
})();

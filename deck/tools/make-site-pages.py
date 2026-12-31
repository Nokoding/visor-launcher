#!/usr/bin/env python3
"""Writes the Install and Help pages of the website from the guides in docs/, so the two never drift apart.
Needs: pip install markdown. Usage: python3 deck/tools/make-site-pages.py"""
import html, os, re
import markdown
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
GH = 'https://github.com/Nokoding/visor-launcher'
REL = GH + '/releases/download/v2.67/'
V, L = '2.67', '1.17'
PAGES = {'guide-laptop.md': 'install-tv-computer.html', 'guide-termux.md': 'install-tv-phone.html', 'faq.md': 'help.html', 'visor-link.md': 'install.html'}
read = lambda p: open(os.path.join(ROOT, p), encoding='utf-8').read()

def sections(md):
    parts = re.split(r'^## ', md, flags=re.M)
    return parts[0], [(b.split('\n', 1)[0].strip(), b.split('\n', 1)[1].strip()) for b in parts[1:]]

def render(md):
    md = re.sub(r'^(\d+\. .*|- .*|[^\n`].*:)\n```', r'\1\n\n```', md, flags=re.M)
    # a code block between two steps must not start the numbering again
    out, code, buf, n = [], False, [], 0
    for line in md.split('\n'):
        if line.startswith('```'):
            if code: out += ['', '<pre><code>%s</code></pre>' % html.escape('\n'.join(buf)), '']; buf = []
            code = not code; continue
        if code: buf.append(line); continue
        if re.match(r'\d+\. ', line) and out and out[-1] and not re.match(r'\d+\. |  ', out[-1]): out.append('')
        out.append(line)
    h = markdown.markdown('\n'.join(out), extensions=['tables', 'sane_lists'])
    def link(m):
        u = m.group(1)
        if re.match(r'https?:|#|mailto:', u): return m.group(0)
        name, _, frag = u.partition('#')
        base = os.path.basename(name)
        if base in PAGES: return 'href="%s"' % PAGES[base]
        path = name[3:] if name.startswith('../') else 'docs/' + name
        return 'href="%s/blob/main/%s%s"' % (GH, path, '#' + frag if frag else '')
    h = re.sub(r'href="([^"]+)"', link, h)
    h = h.replace('<table>', '<div class="scroll"><table>').replace('</table>', '</table></div>')
    return h

def slug(t): return re.sub(r'[^a-z0-9]+', '-', re.sub(r'^\d+\.\s*', '', t).lower()).strip('-')

def shell(file, title, desc, body, nav):
    cur = lambda n: ' aria-current="page"' if n == nav else ''
    return f'''<!doctype html>
<!-- written by deck/tools/make-site-pages.py, change the guides in docs/ instead -->
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title}: Visor</title>
<meta name="description" content="{desc}">
<meta name="theme-color" content="#07040D">
<meta property="og:title" content="{title}: Visor">
<meta property="og:description" content="{desc}">
<meta property="og:url" content="https://nokoding.github.io/visor-launcher/{file}">
<meta property="og:image" content="https://nokoding.github.io/visor-launcher/img/og.png">
<link rel="icon" type="image/svg+xml" href="img/favicon.svg">
<link rel="icon" type="image/png" sizes="32x32" href="img/favicon-32.png">
<link rel="stylesheet" href="site.css?v=8">
<script src="theme.js?v=1"></script>
</head>
<body class="doc">
<a class="skip" href="#main">Skip to the content</a>
<header class="top">
  <a class="brand" href="./" aria-label="Visor, overview"><img src="img/favicon.svg" width="34" height="34" alt=""><span>VISOR</span></a>
  <nav aria-label="Pages">
    <a href="./">Overview</a>
    <a href="install.html"{cur('install')}>Install</a>
    <a href="help.html"{cur('help')}>Help</a>
    <a class="gh" href="{GH}">GitHub</a>
  </nav>
</header>
<main id="main">
{body}
</main>
{FOOT}
<script src="guide.js?v=3" defer></script>
<script src="motion.js?v=1" defer></script>
</body>
</html>
'''

FOOT = re.search(r'<footer>.*?</footer>', read('site/index.html'), re.S).group(0)
FOOT = re.sub(r'\s*<button type="button" id="motion".*?</button>', '', FOOT)

GUIDES = [('install-tv-computer.html', 'TV, with a computer'), ('install-tv-phone.html', 'TV, with only a phone'),
          ('install-android.html', 'Visor Link on Android'), ('install-iphone.html', 'Visor Link on iPhone and iPad'), ('controller-switching.html', 'One controller, PS5 and TV')]

def guide(file, title, lead, get, secs):
    i = [g[0] for g in GUIDES].index(file)
    side = ''.join('<li><a href="%s"%s>%s</a></li>' % (f, ' aria-current="page"' if f == file else '', t) for f, t in GUIDES)
    toc = ''.join('<li><a href="#%s">%s</a></li>' % (slug(t), html.escape(re.sub(r'^\d+\.\s*', '', t))) for t, _ in secs)
    body = ''
    for t, md in secs:
        m = re.match(r'(\d+)\.\s*(.*)', t)
        num = '<span class="num" aria-hidden="true">%s</span>' % m.group(1) if m else ''
        body += '<section class="step" id="%s"><h2>%s%s</h2>\n%s\n</section>\n' % (slug(t), num, html.escape(m.group(2) if m else t), render(md))
    nxt = {'install-tv-computer.html': ('install-android.html', 'Next: Visor Link for your phone'), 'install-tv-phone.html': ('install-android.html', 'Next: Visor Link for your phone')}.get(file, ('help.html', 'Something not working? Help'))
    out = f'''<div class="wrap docs">
  <aside><nav aria-label="Guides"><p class="sidehead">Guides</p><ul>{side}</ul></nav></aside>
  <article>
    <p class="crumb"><a href="install.html">Install</a></p>
    <h1>{title}</h1>
    <p class="lead">{lead}</p>
    {get}
    <details class="toc" open><summary>On this page</summary><ol>{toc}</ol></details>
{body}
    <p class="pager"><a href="install.html">All guides</a><a class="next" href="{nxt[0]}">{nxt[1]}</a></p>
  </article>
</div>'''
    open(os.path.join(ROOT, 'site', file), 'w', encoding='utf-8').write(shell(file, title, lead, out, 'install'))

def btn(kind, file, text):
    return f'<p class="cta"><a class="btn primary dl" data-file="{kind}" href="{REL}{file}">{text}</a></p>'

for src, file, title, lead in (
    ('docs/guide-laptop.md', 'install-tv-computer.html', 'Install Visor with a computer', 'Windows, macOS or Linux. About 15 minutes the first time.'),
    ('docs/guide-termux.md', 'install-tv-phone.html', 'Install Visor with only a phone', 'An Android phone with Termux, no computer. About 20 minutes the first time.')):
    _, secs = sections(read(src))
    guide(file, title, lead, btn('tv', f'visor-launcher-v{V}.apk', f'Download Visor {V}'), secs)

link = dict(sections(read('docs/visor-link.md'))[1])
need = lambda s: '- Visor %s or newer on the TV.\n- %s\n- The phone and the TV on the same network.' % (V, s)
guide('install-android.html', 'Visor Link on Android', 'Install the APK, then pair it with the TV. A few minutes.', btn('apk', f'visor-link-v{L}.apk', 'Download the APK'),
      [('You need', need('Android 9 or newer.')), ('1. Install', link['Install on Android']), ('2. Pair with the TV', link['Pair']), ('Spotify, if you want it', link['Spotify'])])
inst = link['Install on iPhone and iPad']
a, b = inst.split('**The 7 day limit.**')
a = a.replace('### Good to know', '')
guide('install-iphone.html', 'Visor Link on iPhone and iPad', 'It is not in the App Store. A sideloading tool signs it with your Apple ID.', btn('ipa', f'visor-link-v{L}.ipa', 'Download the IPA'),
      [('You need', need('iOS or iPadOS 26 or newer, and an Apple ID.')), ('1. Install', a.strip()), ('The 7 day limit', b.strip()), ('2. Pair with the TV', link['Pair']), ('Spotify, if you want it', link['Spotify'])])

_, secs = sections(read('docs/controller-switching.md'))
guide('controller-switching.html', 'One controller for a PS5 and the TV', 'A DualSense remembers up to four devices. Switch with two buttons, no pairing each time.', '<p><strong>Not tried by us yet.</strong> The steps come from <a href="https://www.playstation.com/en-us/support/hardware/pair-dualsense-controller-bluetooth/">Sony\'s guide</a>. Testers are checking them with Visor right now.</p>', secs)

pick = f'''<div class="wrap pick">
  <h1>Install</h1>
  <p class="lead">Start with the TV. Then add Visor Link on your phone or iPad if you want it.</p>
  <h2>1. Visor on your TV</h2>
  <p class="sub">Android TV or Google TV. How do you want to send it to the TV?</p>
  <div class="cards">
    <a class="card" href="install-tv-computer.html"><strong>With a computer</strong><span>Windows, macOS or Linux</span><em>Open the guide</em></a>
    <a class="card" href="install-tv-phone.html"><strong>With only a phone</strong><span>Android, using Termux</span><em>Open the guide</em></a>
  </div>
  <h2>2. Visor Link on your phone</h2>
  <p class="sub">Optional. Needs Visor on the TV.</p>
  <div class="cards">
    <a class="card" href="install-android.html"><strong>Android</strong><span>Android 9 or newer</span><em>Open the guide</em></a>
    <a class="card" href="install-iphone.html"><strong>iPhone and iPad</strong><span>With or without a computer. iOS or iPadOS 26 or newer</span><em>Open the guide</em></a>
  </div>
  <h2>3. Your PlayStation controller</h2>
  <p class="sub">Optional. Use one DualSense on both the PS5 and the TV.</p>
  <div class="cards">
    <a class="card" href="controller-switching.html"><strong>PS5 and TV</strong><span>Switch with two buttons. Being tested</span><em>Open the guide</em></a>
  </div>
</div>'''
open(os.path.join(ROOT, 'site/install.html'), 'w', encoding='utf-8').write(shell('install.html', 'Install', 'Pick your device: Visor for the TV, Visor Link for Android, iPhone and iPad.', pick, 'install'))

def fold(q, md): return '<details><summary>%s</summary>%s</details>\n' % (render(q)[3:-4], render(md))
faq = ''.join(fold(q, a) for q, a in sections(read('docs/faq.md'))[1])
trouble = ''
for line in dict(sections(read('docs/guide-laptop.md'))[1])['Troubleshooting'].split('\n- '):
    m = re.match(r'(?:- )?\*\*(.+?):?\*\*:?\s*(.*)', line, re.S)
    if m: trouble += fold(m.group(1), m.group(2))
phone = ''.join(fold(c[0], c[1] + '.') for c in ([x.strip() for x in r.strip('| ').split(' | ', 1)] for r in link['When it does not work'].split('\n')[2:]) if len(c) == 2)
safety = read('deck/tools/site-safety.html')
helpb = f'''<div class="wrap help">
  <h1>Help</h1>
  <ul class="jump"><li><a href="#fix">Fix a problem</a></li><li><a href="#phone">Visor Link problems</a></li><li><a href="#faq">Questions</a></li><li><a href="#safety">Safety</a></li></ul>
  <section id="fix"><h2>Installing on the TV</h2><div class="faq">{trouble}</div></section>
  <section id="phone"><h2>Visor Link</h2><div class="faq">{phone}</div></section>
  <section id="faq"><h2>Questions</h2><div class="faq">{faq}</div></section>
  <section id="safety"><h2>Safety and honesty</h2>
{safety}
  </section>
  <p>Still stuck? <a href="{GH}/issues">Open an issue on GitHub</a>.</p>
</div>'''
open(os.path.join(ROOT, 'site/help.html'), 'w', encoding='utf-8').write(shell('help.html', 'Help', 'Fixes for common problems, answers, and what Visor connects to.', helpb, 'help'))
print('pages written')

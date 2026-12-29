'use strict';
(() => {
  const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)], root = document.documentElement;

  /* Buttons that lead nowhere yet */
  const status = $('#status');
  $$('[data-soon]').forEach(b => { let t; const was = b.innerHTML, text = b.classList.contains('store') ? $('span', b) : b, inner = text.innerHTML;
    b.addEventListener('click', () => { clearTimeout(t); b.style.width = b.offsetWidth + 'px'; text.textContent = 'Coming soon'; status.textContent = ''; requestAnimationFrame(() => status.textContent = 'Coming soon'); t = setTimeout(() => { text.innerHTML = inner; b.style.width = ''; }, 2200); }); });

  /* The example phone */
  const screen = $('.screen'), form = $('.rows'), go = v => { if (v === 'reels' && screen.classList.contains('no-reels')) v = 'home'; screen.dataset.view = v; if (v === 'reels') screen.classList.add('seen'); $$('.tabs button').forEach(b => b.dataset.go === v ? b.setAttribute('aria-current', 'true') : b.removeAttribute('aria-current')); };
  $('.grid').innerHTML = Array.from({ length: 15 }, (_, i) => `<span style="--x:${i % 3};--y:${i / 3 | 0}"></span>`).join('');
  const set = () => { for (const k of ['feed', 'reels', 'explore', 'button', 'grey']) screen.classList.toggle(k === 'grey' ? 'grey' : 'no-' + k, form.elements[k].value === '1'); };
  form.addEventListener('change', e => { set(); const k = e.target.name; if (k === 'button') { if (screen.dataset.view === 'reels') go('home'); } else if (k !== 'grey') go(k === 'feed' ? 'home' : k); });
  form.addEventListener('submit', e => e.preventDefault());
  $$('.tabs button').forEach(b => b.addEventListener('click', () => go(b.dataset.go)));
  set(); go('home');

  /* The header: white over the dark studio, name hidden further down so it never sits on text */
  const top = $('.top'), pin = $('.pin'), section = $('.strip'), get = $('#download'); const CUT = .525; let dayNow = 0, qNow = 0;
  const header = () => { const live = root.classList.contains('live'), y = scrollY, end = section.offsetHeight; const dark = live ? dayNow < .5 && y < end : y < $('.night').offsetHeight - 40; top.classList.toggle('dark', dark); top.classList.toggle('away', get.getBoundingClientRect().top < innerHeight * .5 || innerWidth <= 860 && y > end - 60); top.classList.toggle('quiet', y > end - innerHeight * .9 || (live ? qNow > CUT && qNow < .76 : y > 20)); };
  addEventListener('scroll', header, { passive: true }); header();
  if (!root.classList.contains('live')) return;

  /* The strip */
  const canvas = $('canvas', pin), one = $('.one'), two = $('.two'), { smooth, clamp } = Strip;
  const START = 3, RUN = 9.4;                       // clips that pass before the cut
  // neighbouring lanes run against each other, each at its own speed: [clips passed during the run, first place]
  const PACE = { 1: [-7.3, .35], '-1': [-9.8, .8], 2: [11.2, .15], '-2': [6.9, .55], 3: [-8.6, .7], '-3': [-6.1, .25], 4: [7.8, .45], '-4': [10.4, .05], 5: [-10.7, .9], '-5': [-8.2, .6], 6: [9.1, .3], '-6': [8.8, .75] };
  let ratio = Math.min(devicePixelRatio || 1, 2), idle = 0, idleGoal = 0, nextFlick = 0, shown = 0, last = 0, lastPos = START, lastWay = 0, running = false, visible = true, slow = 0, frames = 0, settle = 0;
  const target = () => clamp(scrollY / Math.max(1, section.offsetHeight - pin.offsetHeight));
  const size = () => { const w = Math.round(canvas.clientWidth * ratio), h = Math.round(canvas.clientHeight * ratio); if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; } };
  const tall = () => canvas.clientWidth / canvas.clientHeight < .85;
  const base = () => { const a = canvas.clientWidth / canvas.clientHeight; if (a < .85) return [0, -.13 * 29, 29]; return [-23.5 * a * .19, 0, 23.5]; };
  const fade = (el, v) => { el.style.opacity = v; el.style.visibility = v < .01 ? 'hidden' : 'visible'; };
  // While there is no 3D picture, during loading or after a lost context, the two still pictures follow the scrolling
  let without = true;
  const hold = () => { const q = target(), late = q >= CUT; pin.classList.toggle('late', late); dayNow = late ? 1 : 0; qNow = late ? 1 : 0; fade(one, late ? 0 : 1); fade(two, late ? 1 : 0); pin.style.setProperty('--lid', late ? 0 : 1); header(); };
  // where the visitor is: the part of the page and how far into it, so that turning the phone doesn't move them
  const parts = $$('main > section, .foot'), long = e => Math.max(1, e.offsetHeight - (e === section ? pin.offsetHeight : 0)); let spot = null, wide = innerWidth;
  const mark = () => { if (innerWidth !== wide) return; const e = parts.filter(e => e.offsetTop <= scrollY + 1).pop() || section; spot = [e, (scrollY - e.offsetTop) / long(e)]; };
  addEventListener('scroll', () => { mark(); if (without && root.classList.contains('live')) { const d = $('.dayscene img'); if (d.loading !== 'eager') { d.fetchPriority = 'high'; d.loading = 'eager'; } hold(); } }, { passive: true });
  function frame(now) {
    if (!running) return; requestAnimationFrame(frame);
    const dt = Math.min(100, now - last || 16); last = now;
    // lower detail when frames take too long
    if (dt > 26) slow++; frames++; if (frames >= 50) { if (slow > 25 && ratio > .8) { ratio = Math.max(.8, ratio * .8); size(); } slow = frames = 0; }
    const p = target(); shown += (p - shown) * (1 - Math.exp(-dt / 90)); if (Math.abs(p - shown) < 1e-5) shown = p;
    if (now > nextFlick && shown < .015) { if (nextFlick) idleGoal++; nextFlick = now + 2600; }
    idle += (idleGoal - idle) * (1 - Math.exp(-dt / 95)); if (idleGoal - idle < .0005) idle = idleGoal;
    draw(shown, dt);
  }
  let probe = false, seen = null;
  function draw(q, dt) {
    const small = tall(), b = base(), r = clamp(q / CUT), way = .3 * r + .7 * r * r * (2 - r), pace = (way - lastWay) * 16.7 / dt, pos = START + idle + RUN * way, speed = (pos - lastPos) * 16.7 / dt; lastPos = pos; lastWay = way;
    const cut = clamp((q - CUT) / .25), wall = smooth(.05, .19, q), note = smooth(.775, .81, q), day = smooth(.2, .55, cut);
    // the camera goes back until the lanes fill the picture, and comes home after the cut
    const back = smooth(.03, .33, q) * (1 - smooth(.15, .95, cut)), far = small ? [0, 0, 47] : [.8, 0, Math.max(27, 51 / (canvas.clientWidth / canvas.clientHeight))], v = b.map((x, i) => x + (far[i] - x) * back), n = small ? 2 : 6, lanes = [];
    if (q > .03 && cut < 1) for (let l = -n; l <= n; l++) if (l) { const side = Math.sign(l), k = Math.abs(l), t = clamp((q - .025 - .022 * (k - 1)) / .13), [d, first] = PACE[l]; if (t > 0) lanes.push({ l, x: l * Strip.LANE + side * 46 * Math.pow(1 - t, 3), pos: first + d * way, speed: d * pace }); }
    dayNow = day; qNow = q;
    seen = Strip.draw({ pos, pos0: START + idle, speed, run: q, wall, lanes, cut, note, view: v, tall: small, dim: .3, key: 1.5 + 2.2 * back, sun: 1, glow: 26 + 26 * back, probe });
    if (without) return hold();
    fade(one, 1 - smooth(.02, .065, q)); fade(two, smooth(.765, .81, q)); pin.style.setProperty('--melt', smooth(.93, 1, q)); pin.style.setProperty('--lid', 1 - smooth(.1, .5, day)); header();
  }
  const run = () => { const want = visible && !document.hidden; if (want && !running) { running = true; last = 0; requestAnimationFrame(frame); } if (!want) running = false; const v = $('video'); if (v) want ? v.play().catch(() => {}) : v.pause(); };
  const video = document.createElement('video'); video.muted = video.loop = video.playsInline = true; video.preload = 'auto'; video.setAttribute('muted', ''); video.setAttribute('playsinline', ''); video.setAttribute('aria-hidden', 'true'); video.style.cssText = 'position:absolute;width:1px;height:1px;opacity:0;pointer-events:none'; video.tabIndex = -1;
  // Many phones decode H.264 in hardware only up to the size of 1920 x 1088. Those get a picture that fits
  const pickVideo = async () => { if (Math.min(innerWidth, innerHeight) >= 600) return 'media/feed.mp4';
    try { const i = await navigator.mediaCapabilities.decodingInfo({ type: 'file', video: { contentType: 'video/mp4; codecs="avc1.640032"', width: 1800, height: 1616, bitrate: 3500000, framerate: 24 } }); if (i.supported && i.smooth && i.powerEfficient) return 'media/feed-small.mp4'; } catch {}
    return 'media/feed-tiny.mp4'; };
  const still = () => { root.classList.remove('live'); for (const e of [one, two]) e.removeAttribute('style'); header(); };   // anything fails: two still pictures
  window.__strip = { at: (q, i) => { running = false; if (i != null) idle = idleGoal = i; shown = q; size(); draw(q, 1e9); }, clips: q => { probe = true; draw(q, 1e9); probe = false; return seen; }, get ratio() { return ratio; } };
  Strip.start(canvas, StripData).then(() => {
    without = false; size(); shown = target(); draw(shown, 1e9); pin.classList.add('on');
    new IntersectionObserver(e => { visible = e[0].isIntersecting; run(); }).observe(pin);
    document.addEventListener('visibilitychange', run); let dpr = devicePixelRatio; addEventListener('resize', () => { if (dpr !== devicePixelRatio) { dpr = devicePixelRatio; ratio = Math.min(dpr, 2); }
      if (innerWidth !== wide) { wide = innerWidth; if (spot && scrollY > 0) { scrollTo({ top: spot[0].offsetTop + spot[1] * long(spot[0]), behavior: 'instant' }); shown = target(); } }
      size(); if (!running) draw(shown, 1e9); });
    if (!(navigator.connection && navigator.connection.saveData)) { pickVideo().then(src => { video.src = src; pin.append(video); Strip.useVideo(video); run(); }); }
    run();
  }).catch(e => { console.warn('Still pictures instead of 3D:', e.message); still(); });
  canvas.addEventListener('webglcontextlost', () => { without = true; pin.classList.remove('on'); hold(); }); canvas.addEventListener('stripback', () => { without = false; pin.classList.add('on'); });
})();

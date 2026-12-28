/* Full Stack Greenfield — Course 2, 2026. Shared behaviour for every page:
   top bar + chapter list, section nav, copy buttons, quizzes, progress, pager, syntax highlighting. */
{
const CHAPTERS = [
  ['index.html', 'Greenfield: build it all from zero', 'What we will build, in what order, and why that order'],
  ['01-design.html', 'Design before code', 'Requirements, domain, C4 diagrams, ADRs and an API-first contract'],
  ['02-workstation-repo.html', 'Workstation and an empty repo', 'Java 25, Node 24, Rust, Docker, Terraform, LocalStack, LazyVim, git'],
  ['03-testing-mindset.html', 'The testing mindset', 'Unit vs integration vs end-to-end, test doubles, and our test map'],
  ['04-spring-boot-skeleton.html', 'A Spring Boot 4 skeleton', 'start.spring.io, project anatomy, the first endpoint and first tests, CI from day one'],
  ['05-customer-api.html', 'The customer API', 'Records, layers, a DAO strategy, validation, errors, unit and slice tests'],
  ['06-postgres-flyway.html', 'Postgres 19, Flyway and Testcontainers', 'Schema design, migrations, JDBC and JPA, real-database tests'],
  ['07-sql-exercises.html', 'SQL exercises on your own schema', 'Seeding, joins, CTEs, window functions, indexes and EXPLAIN'],
  ['08-terraform-foundations.html', 'Terraform part 1: network and RDS', 'LocalStack, state, modules, a VPC and RDS Postgres for our API'],
  ['09-security-jwt.html', 'Security with JWT', 'Spring Security 7, BCrypt, HS256 tokens, filter chains, secrets in Terraform'],
  ['10-s3-profile-images.html', 'Profile images on S3', 'Multipart uploads, the AWS SDK, LocalStack S3, the s3 module'],
  ['11-transactions.html', 'Transactions that hold up', 'ACID, propagation, REQUIRES_NEW audit log, optimistic locking, proofs in tests'],
  ['12-containers-ecs.html', 'Containers and ECS', 'Jib images, docker compose, ECR, ECS, ALB and IAM with Terraform'],
  ['13-react-app.html', 'The React app from zero', 'Vite 8, React 19, Chakra UI 3, routing, auth and CRUD, tested as we go'],
  ['14-react-testing-deploy.html', 'React: testing deeper and shipping', 'MSW, hooks, coverage, Playwright, S3 static hosting with Terraform'],
  ['15-angular-app.html', 'The Angular app from zero', 'Angular 22 standalone, signals, zoneless, interceptors, guards, PrimeNG'],
  ['16-angular-testing.html', 'Testing Angular', 'Vitest builder, HttpTestingController, component tests, Playwright'],
  ['17-kafka-outbox.html', 'Events: Kafka and the outbox', 'The dual-write problem, KRaft, the outbox relay, Kafka in tests and Terraform'],
  ['18-notification-service.html', 'The notification service', 'A second service, idempotent consumers, DLTs, per-service databases in Terraform'],
  ['19-activity-contracts.html', 'The Activity page and contracts', 'Both frontends show events; a shared contract fixture keeps everyone honest'],
  ['20-e2e.html', 'End-to-end tests for the whole stack', 'Testcontainers boots it all; Playwright, Selenium and API journeys drive it'],
  ['21-observability.html', 'Observability', 'OpenTelemetry, Grafana LGTM, dashboards, alerts, LogQL, k6 and chaos'],
  ['22-ai-assistant.html', 'The AI assistant', 'Embeddings, pgvector, hybrid search, RAG with Claude, evals, Terraform'],
  ['23-rust-realtime.html', 'Rust real-time gateway', 'Actix, Tokio, rdkafka, tonic, Dioxus, anyhow, and Terraform for Rust services'],
  ['24-cicd.html', 'CI/CD for every service', 'GitHub Actions per app, CD, least privilege, injection-safe steps'],
  ['25-link-it-all.html', 'Linking it all together', 'One Terraform apply, one compose up, one sign-up traced through everything'],
  ['26-kubernetes-basics.html', 'Kubernetes from zero', 'Concepts, architecture and our manifests: Pods to Gateway API, Kustomize, policy tests'],
  ['27-kubernetes-operate.html', 'Operating it on kind', 'Deploy, scale up, down and to zero, autoscale, self-heal, roll back, drain, debug'],
];
const KEY = 'fspgf2026.done';
const here = location.pathname.split('/').pop() || 'index.html';
const idx = Math.max(0, CHAPTERS.findIndex(c => c[0] === here));
const esc = s => String(s).replace(/[&<>"']/g, ch => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[ch]));
const load = () => { try { return new Set(JSON.parse(localStorage.getItem(KEY) || '[]')); } catch { return new Set(); } };
const save = s => { try { localStorage.setItem(KEY, JSON.stringify([...s])); } catch {} };
let done = load();

/* fonts + highlighting (Prism from cdnjs) */
const head = document.head;
const addCss = href => { const l = document.createElement('link'); l.rel = 'stylesheet'; l.href = href; head.appendChild(l); };
addCss('https://fonts.googleapis.com/css2?family=Inter:wght@400;600;700&family=Outfit:wght@600&family=JetBrains+Mono:wght@400;600&display=swap');
addCss('https://cdnjs.cloudflare.com/ajax/libs/prism/1.30.0/themes/prism-tomorrow.min.css');
window.Prism = window.Prism || {}; window.Prism.manual = true;
const core = document.createElement('script');
core.src = 'https://cdnjs.cloudflare.com/ajax/libs/prism/1.30.0/components/prism-core.min.js';
core.onload = () => {
  const auto = document.createElement('script');
  auto.src = 'https://cdnjs.cloudflare.com/ajax/libs/prism/1.30.0/plugins/autoloader/prism-autoloader.min.js';
  auto.onload = () => {
    window.Prism.plugins.autoloader.languages_path = 'https://cdnjs.cloudflare.com/ajax/libs/prism/1.30.0/components/';
    window.Prism.highlightAll();
  };
  head.appendChild(auto);
};
head.appendChild(core);

/* top bar */
const top = document.createElement('header');
top.className = 'top';
top.innerHTML = `<div class="in">
  <a class="brand" href="index.html"><b>GF</b>Full Stack Greenfield · 2026</a>
  <button class="toc-btn" id="tocBtn" aria-expanded="false" aria-controls="toc">Chapters</button>
  <div class="xp" title="Chapters you marked complete"><span id="xpTxt"></span><span class="bar"><i id="xpBar"></i></span></div>
</div>
<nav class="toc" id="toc" aria-label="Chapters"><ol>${CHAPTERS.map((c, i) =>
  `<li data-f="${c[0]}"><a href="${c[0]}"${i === idx ? ' aria-current="page"' : ''}><span class="n">${i === 0 ? '★' : i}</span>${esc(c[1])}</a></li>`).join('')}</ol></nav>`;
document.body.prepend(top);
const tocBtn = document.getElementById('tocBtn'), toc = document.getElementById('toc');
tocBtn.addEventListener('click', () => { const o = toc.classList.toggle('open'); tocBtn.setAttribute('aria-expanded', o); });

function paintProgress() {
  const total = CHAPTERS.length - 1, n = CHAPTERS.slice(1).filter(c => done.has(c[0])).length;
  document.getElementById('xpTxt').textContent = `${n * 100} XP · ${n}/${total}`;
  document.getElementById('xpBar').style.width = (n / total * 100) + '%';
  document.querySelectorAll('[data-f]').forEach(li => li.classList.toggle('done', done.has(li.dataset.f)));
}

/* course map on the home page */
const map = document.getElementById('course-map');
if (map) map.innerHTML = CHAPTERS.slice(1).map((c, i) =>
  `<li data-f="${c[0]}"><a href="${c[0]}"><span class="n">Chapter ${i + 1}</span><b>${esc(c[1])}</b><span>${esc(c[2])}</span></a></li>`).join('');

/* section nav from h2[id] */
const lesson = document.querySelector('.lesson');
const side = document.querySelector('.side');
if (lesson && side) {
  const hs = [...lesson.querySelectorAll('h2')];
  hs.forEach((h, i) => { if (!h.id) h.id = 's' + (i + 1); });
  side.innerHTML = '<p>On this page</p>' + hs.map(h => `<a href="#${h.id}">${esc(h.textContent)}</a>`).join('');
  const links = [...side.querySelectorAll('a')];
  const spy = new IntersectionObserver(es => es.forEach(e => {
    if (e.isIntersecting) links.forEach(a => a.classList.toggle('on', a.getAttribute('href') === '#' + e.target.id));
  }), { rootMargin: '-20% 0px -70% 0px' });
  hs.forEach(h => spy.observe(h));
}

/* copy buttons */
document.querySelectorAll('figure.code').forEach(fig => {
  const cap = fig.querySelector('figcaption'), pre = fig.querySelector('pre');
  if (!cap || !pre) return;
  const b = document.createElement('button');
  b.className = 'copy'; b.type = 'button'; b.textContent = 'Copy';
  b.addEventListener('click', async () => {
    try { await navigator.clipboard.writeText(pre.innerText); b.textContent = 'Copied'; }
    catch { b.textContent = 'Select and copy'; }
    setTimeout(() => b.textContent = 'Copy', 1600);
  });
  cap.appendChild(b);
});

/* quizzes: <div class="quiz" data-answer="b"> with <button data-k="a"> options */
document.querySelectorAll('.quiz').forEach(q => {
  q.querySelectorAll('button[data-k]').forEach(btn => btn.addEventListener('click', () => {
    const right = btn.dataset.k === q.dataset.answer;
    q.querySelectorAll('button[data-k]').forEach(o => o.classList.remove('right', 'wrong'));
    btn.classList.add(right ? 'right' : 'wrong');
    if (right) q.classList.add('answered');
  }));
});

/* chapter footer: mark complete + pager */
if (lesson && idx > 0) {
  const box = document.createElement('div');
  box.className = 'done-box';
  box.innerHTML = `<div><b>Finished this chapter?</b><br><span style="color:var(--muted)">Mark it and collect your 100 XP.</span></div>
    <button class="done-btn" id="doneBtn" type="button" aria-pressed="false"></button>`;
  lesson.appendChild(box);
  const btn = document.getElementById('doneBtn');
  const paint = () => { const d = done.has(here); btn.setAttribute('aria-pressed', d); btn.textContent = d ? 'Completed ✓' : 'Mark chapter complete'; };
  btn.addEventListener('click', () => { done.has(here) ? done.delete(here) : done.add(here); save(done); paint(); paintProgress(); });
  paint();
}
if (lesson) {
  const prev = CHAPTERS[idx - 1], next = CHAPTERS[idx + 1];
  const pg = document.createElement('nav');
  pg.className = 'pager'; pg.setAttribute('aria-label', 'Previous and next chapter');
  pg.innerHTML = (prev ? `<a href="${prev[0]}"><small>Previous</small>${esc(prev[1])}</a>` : '') +
                 (next ? `<a class="next" href="${next[0]}"><small>Next</small>${esc(next[1])}</a>` : '');
  lesson.appendChild(pg);
}
const foot = document.createElement('footer');
foot.className = 'foot';
foot.innerHTML = '<div class="in">Course 2 · Full Stack Greenfield: the whole system built from an empty folder. Course 1 (the upgrade tour) lives in <a href="../tutorial/index.html">../tutorial</a>.</div>';
document.body.appendChild(foot);
paintProgress();

/* Vim-style keyboard navigation. Press ? for help. Ignored while typing in a field. */
const VIM_KEYS = [
  ['j / k', 'scroll down / up'],
  ['d / u', 'half page down / up'],
  ['gg / G', 'top / bottom of the page'],
  [']] / [[', 'next / previous section'],
  ['L / H', 'next / previous chapter'],
  ['t', 'toggle the chapter list'],
  ['gi', 'go to the course map (index)'],
  ['m', 'mark this chapter complete'],
  ['y', 'copy the code block nearest the top of the screen'],
  ['?', 'show or hide this help'],
  ['Esc', 'close help / chapter list'],
];
const help = document.createElement('div');
help.className = 'vimhelp';
help.setAttribute('role', 'dialog');
help.setAttribute('aria-label', 'Keyboard shortcuts');
help.innerHTML = `<div class="card"><h3>Vim keys for this tutorial</h3><table>${VIM_KEYS.map(k =>
  `<tr><td>${k[0].split(' / ').map(x => `<kbd>${esc(x)}</kbd>`).join(' / ')}</td><td>${esc(k[1])}</td></tr>`).join('')}</table>
  <p style="color:var(--muted);font-size:14px;margin:12px 0 0">The "In nvim" boxes in each chapter list the editor keys for the task at hand (LazyVim defaults, leader = <kbd>Space</kbd>).</p></div>`;
help.addEventListener('click', e => { if (e.target === help) help.classList.remove('open'); });
document.body.appendChild(help);
const hint = document.createElement('div');
hint.className = 'vimhint';
hint.setAttribute('aria-live', 'polite');
hint.textContent = 'Press ? for Vim keys';
document.body.appendChild(hint);
setTimeout(() => { hint.textContent = ''; }, 4000);
let pending = '', pendingTimer;
const flash = msg => { hint.textContent = msg; clearTimeout(flash.t); flash.t = setTimeout(() => hint.textContent = '', 1200); };
const sections = () => [...document.querySelectorAll('.lesson h2, .lesson h3')];
const jump = dir => {
  const y = 90, hs = sections();
  const target = dir > 0 ? hs.find(h => h.getBoundingClientRect().top > y + 2)
                         : [...hs].reverse().find(h => h.getBoundingClientRect().top < y - 2);
  if (target) target.scrollIntoView({ block: 'start' });
};
document.addEventListener('keydown', e => {
  const el = e.target;
  if (e.ctrlKey || e.metaKey || e.altKey) return;
  if (el.closest && el.closest('input, textarea, select, [contenteditable=""], [contenteditable="true"]')) return;
  const k = e.key, seq = pending + k;
  clearTimeout(pendingTimer);
  const vh = window.innerHeight;
  const act = {
    'j': () => window.scrollBy(0, 80), 'k': () => window.scrollBy(0, -80),
    'd': () => window.scrollBy(0, vh / 2), 'u': () => window.scrollBy(0, -vh / 2),
    'G': () => window.scrollTo(0, document.body.scrollHeight),
    'gg': () => window.scrollTo(0, 0),
    ']]': () => jump(1), '[[': () => jump(-1),
    'L': () => { const n = CHAPTERS[idx + 1]; if (n) location.href = n[0]; },
    'H': () => { const p = CHAPTERS[idx - 1]; if (p) location.href = p[0]; },
    't': () => tocBtn.click(),
    'gi': () => { location.href = 'index.html#map'; },
    'm': () => { const b = document.getElementById('doneBtn'); if (b) { b.click(); flash(done.has(here) ? 'Marked complete' : 'Unmarked'); } },
    'y': () => {
      const figs = [...document.querySelectorAll('figure.code')];
      const f = figs.find(x => x.getBoundingClientRect().bottom > 90);
      const b = f && f.querySelector('.copy'); if (b) { b.click(); flash('Yanked code block'); }
    },
    '?': () => help.classList.toggle('open'),
    'Escape': () => { help.classList.remove('open'); toc.classList.remove('open'); tocBtn.setAttribute('aria-expanded', 'false'); },
  };
  if (act[seq]) { e.preventDefault(); pending = ''; act[seq](); return; }
  if (['g', ']', '['].includes(k) && !pending) { pending = k; flash(k); pendingTimer = setTimeout(() => pending = '', 800); e.preventDefault(); return; }
  pending = '';
});
}

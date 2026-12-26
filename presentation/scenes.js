/* 장면의 모양. 글은 content.js에만 둔다. steps = 화살표로 넘기는 단계의 수 */
(() => {
  const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);
  /** 빈칸 [ ]이 남은 글은 화면에 내지 않는다 */
  const known = (s) => typeof s === "string" && s !== "" && !/\[\s*\]/.test(s);
  const t = (s) => (known(s) ? esc(s) : "");
  const tags = (s, deck) => {
    const run = s.run && (deck.runs[s.run] || s.run).split(" · ").filter(known).join(" · ");
    return `<p class="tags">${known(s.pro) ? `<em>${esc(s.pro)}</em>` : ""}${[s.state, run].filter(known).map((x) => `<span>${esc(x)}</span>`).join("")}</p>`;
  };

  const opener = (s, eye) => `<div class="opener op-${eye}"><b>${t(s.opener.no)}</b><h2>${t(s.opener.name)}</h2><p>${t(s.opener.line)}</p></div>`;
  const lis = (a, f = (x) => esc(x)) => a.filter((x) => typeof x !== "string" || known(x)).map((x, i) => `<li style="--i:${i}">${f(x, i)}</li>`).join("");
  /** 점 하나가 한 건. 망가진 점의 자리는 늘 같다 */
  const dots = (total, bad) => {
    const cols = 160, rows = Math.ceil(total / cols), c = [document.createElement("canvas"), document.createElement("canvas")];
    const order = [...Array(total).keys()];
    let seed = 7;
    for (let i = total - 1; i > 0; i--) { seed = (seed * 48271) % 2147483647; const j = seed % (i + 1); [order[i], order[j]] = [order[j], order[i]]; }
    c.forEach((e) => { e.width = cols * 12; e.height = rows * 12; });
    const g = c.map((e) => e.getContext("2d"));
    g[0].fillStyle = "#6f655c"; g[1].fillStyle = "#ff4a3d";
    order.forEach((n, i) => g.slice(0, i < bad ? 2 : 1).forEach((x) => x.fillRect((n % cols) * 12 + 2, Math.floor(n / cols) * 12 + 2, 8, 8)));
    return c.map((e, i) => `<img class="dots dots-${i}" alt="" src="${e.toDataURL()}">`).join("");
  };

  /** 실제로 돌린 결과의 표지. 10분 안의 것만 "방금"이라고 한다 */
  const ran = (s, deck, r) => {
    const d = r && new Date(r.at), z = (n) => String(n).padStart(2, "0"), hm = d && `${z(d.getHours())}:${z(d.getMinutes())}`;
    return tags({ state: s.state, pro: s.pro, run: !r ? "아직 결과 없음" : Date.now() - r.at < 600000 ? `방금 돌린 결과 · ${hm}` : `미리 잰 결과 · ${z(d.getMonth() + 1)}-${z(d.getDate())} ${hm}` }, deck);
  };
  const run = (name) => (window.RUN || {})[name];

  /** 큰 글. result가 있으면 마지막 단계에서 그 글로 바뀐다 */
  const big = (s) => `<h2 class="big${known(s.result) ? " turns" : ""}"><span>${t(s.headline)}</span>${known(s.result) ? `<span>${t(s.result)}</span>` : ""}</h2>`;

  window.SCENES = {
    privacy: {
      steps: 2,
      html: (s, deck) => `<p class="masked">${t(s.masked)}</p><p class="why"><span>${t(s.ask)}</span></p><p class="kept">${t(s.kept)}</p><ul class="who">${lis(s.who)}</ul>${tags(s, deck)}`,
    },

    stats: {
      steps: 1,
      html: (s, deck) => `${big(s)}${s.frames.map((f, i) => `<div class="frame frame-${i}"><i></i><img alt="" src="media/stats_${i}.png" onerror="this.remove()"><span>${t(f)}</span></div>`).join("")}${tags(s, deck)}`,
    },

    race: {
      steps: 3,
      html: (s, deck) => {
        const r = run("race"), sold = r && r.people.filter((p) => p.ok).length;
        return `${big(s)}
        <ol class="crowd">${[...Array(50).keys()].map((i) => { const p = r && r.people[i]; return `<li class="${p ? (p.ok ? "ok" : "no") : ""}" style="--ms:${p ? p.ms * 20 : 0}ms"></li>`; }).join("")}</ol>
        ${r ? `<p class="score"><b>${sold}</b><span>${t(s.won)}</span><b>${r.people.length - sold}</b><span>${t(s.lost)}</span></p>` : ""}
        <p class="foot">${r ? `${t(s.slow)} · ` : ""}${t(s.small)}</p>${ran(s, deck, r)}${opener(s, "data")}`;
      },
    },

    twice: {
      steps: 2,
      html: (s, deck) => {
        const r = run("duplicate");
        // 네 줄을 같은 20칸 위에 놓는다. 첫 줄은 보낸 요청, 나머지는 실제로 생긴 수
        const line = (name, n, i) => `<li class="r${i}"><span>${esc(name)}</span><ol class="taps">${[...Array(20).keys()].map((k) => `<li class="${k < n ? "on" : ""}" style="--i:${k}">${i ? "" : "Pay"}</li>`).join("")}</ol><b>${n}</b></li>`;
        return `${big(s)}<ul class="same20">${line(s.sent, 20, 0)}${r ? s.rows.map(([k, n], i) => line(n, Number(r.made[k]), i + 1)).join("") : ""}</ul>${ran(s, deck, r)}`;
      },
    },

    silent: {
      steps: 3,
      html: (s, deck) => `${big(s)}<div class="wire"><b>${t(s.shop)}</b><i></i><i></i><b>${t(s.pg)}</b></div><p class="unk">${t(s.unknown)}</p><p class="again">${t(s.ask)}</p><p class="sure">${t(s.sure)}</p><ul class="zero">${lis(s.facts)}</ul><p class="foot">${t(s.small)}</p>${tags(s, deck)}`,
    },

    down: {
      steps: 2,
      html: (s, deck) => {
        const r = run("down");
        return `${big(s)}
        <div class="stuck" style="--wait:${r ? r.aiSeconds : 0}s;--to:${r ? Math.round(r.aiSeconds) : 0}"><b>${t(s.ai)}</b><i></i><p class="w1">${t(s.waiting)}</p><p class="w2">${t(s.closed)}</p>${r ? `<p class="secs"></p>` : ""}</div>${r && r.recovered ? `<p class="revived">${t(s.back)}</p>` : ""}
        <div class="flow"><p>${t(s.orders)}</p><ol>${r ? r.orders.map((ok, i) => `<li class="${ok ? "ok" : "no"}" style="--at:${((i + 1) / r.perSec).toFixed(2)}s"></li>`).join("") : ""}</ol>${r ? `<b>${r.orders.filter(Boolean).length} / ${r.orders.length}<small>${t(s.done)}</small></b>` : ""}</div>
        <p class="foot">${t(s.small)}</p>${ran(s, deck, r)}`;
      },
    },

    lapse: {
      steps: 2,
      html: (s, deck) => {
        const days = window.LAPSE || [], n = days.length;
        return `<div class="woven">${days.map((d, i) => `<i style="--i:${i};--n:${n}"></i>`).join("")}</div>
        <ol class="days">${days.map((d, i) => `<li style="--i:${i}"${i === n - 1 ? ' class="today1"' : ""}>${esc(d)}</li>`).join("")}</ol>
        <p class="foot">${t(s.small)}</p>${big(s)}${tags(s, deck)}${opener(s, "diff")}`;
      },
    },

    extra: {
      steps: 1,
      html: (s, deck) => `<h2>${t(s.q)}</h2><p class="one">${t(s.line)}</p>${s.state ? tags(s, deck) : ""}`,
    },

    opening: {
      steps: 2,
      html: (s) => `
        <div class="eyes">${["photo", "data", "net", "diff"].map((k, i) => `<div class="eye eye-${k}" style="--i:${i}"></div>`).join("")}</div>
        <p class="first">${t(s.first)}</p>
        <header class="strip"><h1>${t(s.headline)}</h1><p>${t(s.small)}</p></header>
        <ol class="plates">${s.eyes.map((e, i) => `<li class="plate plate-${i + 1}" style="--i:${i}"><b>${t(e.no)}</b><div><h2>${t(e.name)}</h2><p>${t(e.eye)}</p></div></li>`).join("")}</ol>`,
    },

    meeting: {
      steps: 3,
      html: (s, deck) => `
        <blockquote class="ask"><p>${t(s.question)}</p></blockquote>
        <div class="lead"><b>${t(s.lead)}</b><span class="split">${t(s.leadSplit)}</span><span class="gather">${t(s.leadGather)}</span></div>
        <ol class="helpers" style="--called:${s.called}">${s.helpers.slice(0, s.called).map((h, i) => `
          <li style="--i:${i};--s:${h.seconds}s"><i class="fill"></i>
            <h2>${t(h.name)}</h2>
            <ul>${h.looks.filter(known).map((l, k, a) => `<li style="--at:${((k + 0.75) / a.length).toFixed(3)}">${esc(l)}</li>`).join("")}</ul>
            <p class="state"><span class="on">${t(s.working)}</span><span class="off">${t(s.done)}</span></p>
          </li>`).join("")}</ol>
        <section class="sheet"><ol class="meet">${s.found.filter((x) => known(x.n)).map((x, i) => `<li style="--c:${x.at};--i:${i};--called:${s.called}"><b>${t(x.n).replace(/^([\d.,]+)(.*)$/, "$1<small>$2</small>")}${known(x.o) ? `<i class="opt">${esc(x.o)}${known(x.all) ? `<br><small>${esc(x.all)}</small>` : ""}</i>` : ""}</b><span>${t(x.t)}</span></li>`).join("")}</ol>
          <p class="met"><b>${t(s.met)}</b><span>${t(s.meaning)}</span></p><p class="how">${t(s.small)}</p>
          <p class="closing">${t(s.closing)}</p></section>
        ${tags(s, deck)}`,
    },

    hacds: {
      steps: 4,
      html: (s, deck) => `<ol class="layers">${s.rows.map((r, i) => `<li class="ly${i}"><span>${t(r.does)}${known(r.also) ? `<small>${t(r.also)}</small>` : ""}</span>${i === 1 ? `<ul>${lis(s.agents, (x) => `<p>${esc(x)}</p>`)}</ul>` : ""}</li>`).join("")}</ol>
        <p class="hname"><b>${t(s.name)}</b><span>${t(s.full)}<br>${t(s.ko)}</span></p>${tags(s, deck)}`,
    },

    council: {
      steps: 4,
      html: (s, deck) => `
        ${[s.ask1, s.ask2].map((q, i) => `<blockquote class="say say${i}"><u><svg viewBox="0 0 24 24"><path d="M12 15a4 4 0 0 0 4-4V6a4 4 0 0 0-8 0v5a4 4 0 0 0 4 4zm7-4a7 7 0 0 1-6 6.9V21h-2v-3.1A7 7 0 0 1 5 11h2a5 5 0 0 0 10 0z"/></svg>${t(s.listening)}</u><em>${t(s.round[i])}</em><p>${t(q)}</p></blockquote>`).join("")}
        <ol class="seats">${s.agents.map((a, i) => `<li class="${s.again.includes(i) ? "back2" : "rest2"}" style="--i:${i}"><i></i><h2>${t(a)}</h2><p>${t(s.again.includes(i) ? s.busy : s.rest)}</p></li>`).join("")}</ol>
        <ul class="facts3">${lis(s.found.filter((x) => known(x.n)), (x) => `<b>${t(x.n)}${known(x.o) ? `<i class="opt">${esc(x.o)}${known(x.all) ? `<br><small>${esc(x.all)}</small>` : ""}</i>` : ""}</b><span>${t(x.t)}</span>`)}</ul>
        <section class="alts"><h2>${t(s.planHead)}</h2><ol>${s.plans.map((p) => `<li><h3>${t(p.name)}</h3><b>${p.rate}<small>%</small></b><em>${t(p.over)}</em><dl><dt>${t(s.priceLabel)}</dt><dd>${t(p.price)}원</dd><dt class="sum">${t(s.sumLabel)} (${t(s.sumNote)})</dt><dd>${t(p.sum)}원</dd></dl></li>`).join("")}</ol><p>${t(s.small)}</p><h4>${t(s.closing)}</h4></section>
        ${tags(s, deck)}`,
    },

    design: {
      steps: 2,
      html: (s, deck) => `
        ${["before", "after"].map((k) => `<div class="shop shop-${k}"><h2>${t(s[k])}</h2><div class="page"><i class="ph"></i><div class="info"><i></i><i></i><i></i><span class="btn">${t(s.button)}</span></div></div></div>`).join("")}
        <p class="pressed">${t(s.pressed)}</p><p class="foot">${t(s.small)}</p>${tags(s, deck)}${opener(s, "photo")}`,
    },

    order: {
      steps: 2,
      html: (s, deck) => `
        <div class="side left"><h2>${t(s.from)}</h2><span class="btn">${t(s.button)}</span></div>
        <div class="side right"><h2>${t(s.to)}</h2><ul>${lis(s.todo)}</ul><p class="no">${t(s.orderNo)}</p></div>
        ${tags(s, deck)}`,
    },

    leave: {
      steps: 2,
      html: (s, deck) => `
        <div class="side left"><h2>${t(s.from)}</h2><p class="other">${t(s.other)}</p><span class="btn">${t(s.button)}</span></div>
        <div class="side right"><h2>${t(s.to)}</h2><ul>${lis(s.todo)}</ul></div>
        ${tags(s, deck)}`,
    },

    returned: {
      steps: 3,
      html: (s, deck) => `
        ${big(s)}
        <div class="pair"><i></i><i class="back"></i></div>
        <ol class="path">${lis(s.path)}</ol><p class="pathline">${t(s.pathLine)}</p>
        <ul class="values">${lis(s.values)}</ul>${tags(s, deck)}`,
    },

    rules: {
      steps: 2,
      html: (s, deck) => `<ol class="words">${lis(s.words)}</ol><p class="line">${t(s.line)}</p><p class="count">${t(s.count)}</p>${tags(s, deck)}`,
    },

    deadlock: {
      steps: (s) => (s.cancel ? 3 : 2),
      html: (s, deck) => `${dots(s.total, s.failed)}
        <div class="board"><p>${t(s.line)}</p><h2><span>${t(s.label)}</span><b class="was">${s.failed.toLocaleString("en")}</b><b class="now">${t(s.after)}</b></h2><p class="fix">${t(s.fix)}</p></div>
        <p class="foot">${t(s.small)}</p>
        ${s.cancel ? `<div class="cancel"><ol>${[...Array(100).keys()].map((i) => `<li class="${i < Number(s.cancel.before) ? "bad" : ""}" style="--i:${i}"></li>`).join("")}</ol><div><p>${t(s.cancel.line)}</p><h2><span>${t(s.cancel.label)}</span><b class="c0">${t(s.cancel.before)}</b><b class="c1">${t(s.cancel.after)}</b></h2><p class="cfix">${t(s.cancel.fix)}</p><p class="ckept">${t(s.cancel.kept)}</p></div><p class="foot">${t(s.cancel.small)}</p></div>` : ""}${tags(s, deck)}`,
    },

    inside: {
      steps: 2,
      html: (s, deck) => `
        <ol class="tiles">${[...Array(s.total).keys()].map((i) => `<li class="${i < s.made ? "on" : ""}" style="--i:${i}"></li>`).join("")}</ol>
        <p class="tn tn0"><b>${s.made}</b><span>${t(s.madeLabel)}</span></p><p class="tn tn1"><b>${s.total}</b><span>${t(s.totalLabel)}</span></p>
        <div class="gap"><b>${t(s.unknown)}</b><span>${t(s.unknownLabel)}</span></div>
        <p class="rule"><span>${t(s.ai)}</span><b>${t(s.human)}</b></p>${tags(s, deck)}${opener(s, "net")}`,
    },

    photo: {
      steps: 2,
      html: (s, deck) => `
        <div class="shot"><img alt="" src="media/${esc(s.pic)}" onerror="this.remove()"><h2>${t(s.from)}</h2></div>
        <div class="read"><ul>${lis(s.reads)}</ul></div>
        <div class="found"><h2>${t(s.to)}</h2><ul>${[0, 1, 2].map((i) => `<li style="--i:${i}"><i></i>${s.card.filter(known).map((c) => `<p><span>${esc(c)}</span><b>${t(s.db)}</b></p>`).join("")}</li>`).join("")}</ul></div>
        <p class="foot">${t(s.small)}</p>${tags(s, deck)}`,
    },

    price: {
      steps: 2,
      html: (s, deck) => `
        <p class="what">${t(s.what)}</p><p class="ask60">${Number(s.ask)}<small>%</small></p>
        <div class="gauge" style="--ask:${Number(s.ask)}%;--limit:${Number(s.limit)}%"><i></i><em></em><b><span>${t(s.limitLabel)} ${Number(s.limit)}%</span></b>${s.ask > s.limit ? `<u>${t(s.over)} ${s.ask - s.limit}%p</u>` : ""}</div>
        <ol class="hands">${lis(s.rows, (r) => `<b>${t(r.who)}</b><span>${t(r.does)}</span>`)}</ol>${tags(s, deck)}`,
    },

    trace: {
      steps: 2,
      html: (s, deck) => {
        const sum = s.lanes.reduce((a, l) => a + l.took, 0), side = Math.max(...s.lanes.map((l) => l.took)), w = (a) => `left:${(a[0] / s.whole) * 100}%;width:${((a[1] - a[0]) / s.whole) * 100}%`;
        return `${big(s)}<ul class="kpis">${lis(s.kpis, (k) => `<b>${t(k.n)}<small>${t(k.u)}</small></b><span>${t(k.t)}</span>`)}</ul>
        <div class="gantt"><ol><li class="g0"><h3>${t(s.lead.name)}</h3><div>${s.lead.at.map((a) => `<i style="${w(a)}"></i>`).join("")}</div></li>${s.lanes.map((l, i) => `<li class="g${i + 1}" style="--i:${i}"><h3>${t(l.name)}</h3><div><i style="${w(l.at)}"><b>${l.took.toFixed(1)}초</b></i></div></li>`).join("")}</ol></div>
        <div class="versus"><p><span>${t(s.sumLabel)}</span><u>${s.lanes.map((l, i) => `<i class="v${i + 1}" style="width:${(l.took / sum) * 100}%"></i>`).join("")}</u><b>${sum.toFixed(1)}초</b></p><p><span>${t(s.sideLabel)}</span><u><i class="v0" style="width:${(side / sum) * 100}%"></i></u><b>${side.toFixed(1)}초</b></p></div>
        <p class="cap"><span>${t(s.capLabel)}</span><b>${t(s.cap)}</b></p>${tags(s, deck)}`;
      },
    },

    lies: {
      steps: 2,
      html: (s, deck) => `
        ${big(s)}<div class="lines" style="--n:${s.stopped.filter(known).length}"><i class="wall"></i>
        <div class="row stop"><ul>${lis(s.stopped)}</ul><p>${t(s.stoppedLabel)}</p></div>
        ${s.passed.some(known) ? `<div class="row pass"><ul>${lis(s.passed)}</ul><p>${t(s.passedLabel)}</p></div>` : ""}</div>
        <p class="today">${t(s.today)}</p>${tags(s, deck)}`,
    },

    makers: {
      steps: 2,
      html: (s, deck) => `<ol class="roles">${lis(s.roles, (x) => `<span>${esc(x)}</span>`)}</ol><p class="person">${t(s.person)}</p><p class="line">${t(s.line)}</p>${tags(s, deck)}`,
    },

    judged: {
      steps: window.DECK.scenes.find((s) => s.id === "judged").notes.length,
      html: (s, deck) => {
        const x = (at) => { const [h, m] = at.split(":").map(Number); return 60 + ((h * 60 + m - 1360) / 56) * 1260; };   // 22:40 ~ 23:36
        const a = x(s.split.at), b = x(s.fixed.at);
        return `<h2>${t(s.headline)}</h2><p class="date">${t(s.date)}</p>
        <div class="nj"><h3>${t(s.judge)}</h3>${s.found.map((f, i) => `<div class="nf nf${i}" style="left:${x(f.at)}px"><b>${t(f.at)}</b><p>${t(f.say)}</p><em>${t(f.but)}</em></div>`).join("")}
          <div class="nh"><p>${t(s.hidden)} ${s.gates[0].n}</p><div>${"<i></i>".repeat(s.gates[0].n)}</div></div></div>
        <p class="nw">${t(s.unseen)}</p>
        <div class="nx"><h3>${t(s.fixer)}</h3><svg viewBox="0 0 1400 280"><path class="t0" d="M60 140H${a}"/><path class="t1" d="M${a} 140C${a + 50} 140 ${a + 20} 76 ${a + 80} 76H${b}"/><path class="t2" d="M${a} 140C${a + 50} 140 ${a + 20} 204 ${a + 80} 204H1400"/><path class="t3" d="M${b} 76H1400"/></svg>
          <p class="ns" style="right:${1400 - a + 14}px"><b>${t(s.split.at)}</b> ${t(s.split.t)}</p><p class="nt nt1" style="right:${1400 - b - 12}px"><b>${t(s.fixed.at)}</b> ${t(s.fixed.t)}</p><p class="nt nt2">${t(s.tracks[1])}</p></div>
        <div class="np"><h3>${t(s.person)}</h3><p style="right:${1400 - x(s.rule.at) - 200}px"><b>${t(s.rule.at)}</b> ${t(s.rule.t)}</p></div>
        <div class="nr"><div class="own"><i>${t(s.own.at)}</i><b>${s.own.n}</b><p>${t(s.own.t)} <small>${t(s.own.set)}</small></p></div>
          <div class="ver"><i>${t(s.verdict.at)} <u>${t(s.verdict.gap)}</u></i><div>${[...Array(s.verdict.of).keys()].map((n) => `<s class="${(n * 137) % s.verdict.of < s.verdict.bad ? "x" : ""}"></s>`).join("")}</div><h4><small>${t(s.verdict.first)}</small>${t(s.verdict.t)}</h4><p><small>${t(s.verdict.set)}</small>통과 ${s.verdict.ok} · <em>실패 ${s.verdict.bad}</em></p><p class="same">${t(s.verdict.same)}</p></div></div>
        <div class="nq"><h4>${t(s.rounds.head)}</h4><div class="qp"><p>${t(s.rounds.pass.t)}</p><div>${s.rounds.pass.sets.map((g) => `<section><ol>${g.a.map((n) => `<li><b>${n}</b><i style="height:${(n / s.rounds.pass.of) * 300}px"></i></li>`).join("")}</ol><em>${t(g.t)}</em></section>`).join("")}</div></div>
          <div class="qb"><p>${t(s.rounds.broke.t)} <small>${t(s.rounds.broke.set)}</small></p><ol>${s.rounds.broke.a.map((n, i) => `<li><b>${n}</b><i style="height:${(n / s.rounds.broke.a[0]) * 300}px"></i><em>${s.rounds.broke.from + i}번째</em></li>`).join("")}</ol></div><p class="qs">${t(s.rounds.small)}</p></div>
        <ol class="gates">${s.gates.map((g, i) => `<li class="g-${g.state}" style="--i:${i}"><div class="open">${t(s.gateNames[g.state])}<small>${t(g.note)}</small></div><div class="leaf l"></div><div class="leaf r"></div><h4>${t(g.name)}</h4><p>${t(s.hidden)} ${g.n}</p>${i ? `<span>${t(s.gateNames[g.state])}</span>` : `<span class="was">${t(s.gateNames.running)}</span><span class="no-pass">${t(s.gateNames.fail)}</span>`}</li>`).join("")}</ol>${tags(s, deck)}`;
      },
    },
    journey: {
      steps: 5,
      html: (s, deck) => `
        <ol class="stops">${s.stops.map((x, i) => `<li class="n${i}${x.bad ? " bad" : ""}"><i></i><span>${t(x.who)}</span><b>${t(x.n)}</b><p>${t(x.t)}</p></li>`).join("")}</ol>
        ${big(s)}<ul class="metrics">${lis(s.metrics)}</ul>${tags(s, deck)}`,
    },

    question: {
      steps: 1,
      html: (s) => `<h2>${t(s.q)}</h2><p>${t(s.a)}</p>`,
    },

    closing: {
      steps: 3,
      html: (s, deck) => `
        <div class="eyes">${["photo", "data", "net", "diff"].map((k, i) => `<div class="eye eye-${k}" style="--i:${i}"></div>`).join("")}</div>
        <ol class="next">${lis(s.next, (x) => `<span>${esc(x)}</span>`)}</ol>
        <p class="last">${t(s.last)}</p>${tags(s, deck)}
        <div class="night"><div class="house"><i class="cloth"></i>${["photo", "data", "net", "diff"].map((k, i) => `<i class="pane pane-${k}" style="--i:${i}"></i>`).join("")}</div></div>
        <p class="end">${t(s.end)}</p>`,
    },
  };
})();

/* EdenMigrator · monitor del servidor, conectados y red de IPs */
(() => {
  "use strict";

  const $ = (sel, root = document) => root.querySelector(sel);
  const esc = (value) => String(value ?? "").replace(/[&<>"']/g, (c) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  }[c]));

  const token = () => localStorage.getItem("eden.token") || "";
  const RANGES = [
    { key: "15m", label: "15 min", ms: 15 * 60_000 },
    { key: "1h", label: "1 hora", ms: 60 * 60_000 },
    { key: "6h", label: "6 horas", ms: 6 * 3600_000 },
    { key: "24h", label: "24 horas", ms: 24 * 3600_000 }
  ];

  const state = {
    view: null,
    monitor: null,
    tab: null,
    network: null,
    range: "1h",
    chart: null,
    resources: null,
    timer: null,
    lastAt: 0,
    tabSort: "name",
    tabSig: null,
    tabDrawn: false,
    netSig: null,
    worldsSig: null,
    healthSig: null
  };

  async function api(path) {
    const res = await fetch(path, {
      headers: { "Authorization": `Bearer ${token()}` }
    });
    if (!res.ok) throw new Error(`Error ${res.status}`);
    return res.json();
  }

  /* ------------------------------------------------------------ formato */

  const flag = (code) => {
    const clean = String(code || "").trim().toUpperCase();
    if (clean.length !== 2) return "🌐";
    return String.fromCodePoint(...[...clean].map((c) => 127397 + c.charCodeAt(0)));
  };

  const headTag = (player) => `<img class="head" src="${esc(player.head)}"
    data-uuid="${esc(player.uuid || "")}" data-name="${esc(player.name || "")}"
    onerror="headFallback(this)" alt="" loading="lazy">`;

  const bytes = (value) => {
    const n = Number(value || 0);
    if (n >= 1024 ** 3) return `${(n / 1024 ** 3).toFixed(n >= 10 * 1024 ** 3 ? 0 : 1)} GB`;
    if (n >= 1024 ** 2) return `${(n / 1024 ** 2).toFixed(0)} MB`;
    return `${Math.round(n / 1024)} KB`;
  };

  const pct = (used, max) => (max > 0 ? Math.min(100, (used / max) * 100) : 0);

  const clock = (ms) => new Date(Number(ms || Date.now())).toLocaleTimeString("es-ES",
    { hour: "2-digit", minute: "2-digit" });

  const dateTime = (ms) => Number(ms) > 0
    ? new Date(Number(ms)).toLocaleString("es-ES",
      { day: "2-digit", month: "short", hour: "2-digit", minute: "2-digit" })
    : "—";

  const ago = (ms) => {
    if (!ms) return "—";
    const diff = Date.now() - Number(ms);
    if (diff < 60_000) return "ahora";
    const m = Math.floor(diff / 60_000);
    if (m < 60) return `hace ${m} min`;
    const h = Math.floor(m / 60);
    if (h < 24) return `hace ${h} h`;
    return `hace ${Math.floor(h / 24)} d`;
  };

  const hours = (ms) => {
    const h = Number(ms || 0) / 3600_000;
    if (h < 1) return `${Math.max(1, Math.round(h * 60))} min`;
    return `${h.toFixed(h < 10 ? 1 : 0)} h`;
  };

  const sessionText = (seconds) => {
    const s = Number(seconds || 0);
    if (s <= 0) return "—";
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    return h > 0 ? `${h} h ${m} min` : `${m} min`;
  };

  /* ------------------------------------------------------------ animacion */

  const counters = new WeakMap();

  function countTo(node, value, decimals = 0) {
    if (!node) return;
    const target = Number(value) || 0;
    const start = counters.get(node) ?? 0;
    counters.set(node, target);
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      node.textContent = target.toFixed(decimals);
      return;
    }
    const t0 = performance.now();
    const step = () => {
      const p = Math.min(1, (performance.now() - t0) / 550);
      const eased = 1 - Math.pow(1 - p, 3);
      node.textContent = (start + (target - start) * eased).toFixed(decimals);
      if (p < 1) requestAnimationFrame(step);
    };
    requestAnimationFrame(step);
  }

  /* ------------------------------------------------------------ monitor */

  function rangeMs() {
    return (RANGES.find((r) => r.key === state.range) || RANGES[1]).ms;
  }

  function chartPoints() {
    const data = state.monitor;
    if (!data) return [];
    const cut = Date.now() - rangeMs();
    const points = (data.history || []).filter((p) => Number(p.at) >= cut);
    return points.map((p) => ({
      at: Number(p.at),
      tps: Number(p.tps),
      tps5: Number(p.tps5),
      tps15: Number(p.tps15),
      cpu: Number(p.cpu),
      sys_cpu: Number(p.sys_cpu),
      rampct: Math.round(pct(p.ram, p.ram_max) * 10) / 10,
      ping: Number(p.ping),
      players: Number(p.players)
    }));
  }

  function kpiSpark(seriesKey) {
    return chartPoints().slice(-42).map((p) => p[seriesKey]);
  }

  function renderKpis() {
    const d = state.monitor || {};
    countTo($("#kpiTps"), d.tps, 2);
    countTo($("#kpiCpu"), d.cpu, 1);
    countTo($("#kpiRam"), pct(d.ram, d.ram_max), 1);
    countTo($("#kpiPing"), d.ping, 0);

    $("#kpiTpsSub").textContent = `${Number(d.tps5 || 0).toFixed(2)} / ${Number(d.tps15 || 0).toFixed(2)}`;
    $("#kpiCpuSub").textContent = `Sistema ${Number(d.sys_cpu || 0).toFixed(1)}% · ${d.cores || 0} nucleos`;
    $("#kpiRamSub").textContent = `${bytes(d.ram)} de ${bytes(d.ram_max)}`;
    $("#kpiPingSub").textContent = d.players
      ? `${d.players} de ${d.max} conectados`
      : "Sin jugadores conectados";

    const tpsNode = $("#kpiTps");
    tpsNode.classList.toggle("warn", d.tps < 18 && d.tps >= 15);
    tpsNode.classList.toggle("bad", d.tps < 15);

    const charts = [
      ["#sparkTps", "tps", "#ffb300"],
      ["#sparkCpu", "cpu", "#ff8a3d"],
      ["#sparkRam", "rampct", "#7aa8ff"],
      ["#sparkPing", "ping", "#47d18c"]
    ];
    for (const [sel, key, color] of charts) {
      const canvas = $(sel);
      if (canvas) window.EdenCharts.sparkline(canvas, kpiSpark(key), { color, min: 0 });
    }

    $("#kpiUpdated").textContent = `Muestra ${clock(d.history && d.history.length ? d.history[d.history.length - 1].at : Date.now())}`;
  }

  function renderHealth() {
    const d = state.monitor || {};
    const rows = [
      { label: "TPS actual", value: Number(d.tps).toFixed(2), bar: Math.min(100, d.tps / 20 * 100), tone: d.tps >= 18 ? "ok" : d.tps >= 15 ? "warn" : "bad" },
      { label: "CPU del proceso", value: `${Number(d.cpu).toFixed(1)}%`, bar: Math.min(100, d.cpu), tone: d.cpu < 60 ? "ok" : d.cpu < 85 ? "warn" : "bad" },
      { label: "Memoria del heap", value: `${Number(pct(d.ram, d.ram_max)).toFixed(0)}%`, bar: pct(d.ram, d.ram_max), tone: pct(d.ram, d.ram_max) < 70 ? "ok" : pct(d.ram, d.ram_max) < 90 ? "warn" : "bad" },
      { label: "Ping promedio", value: `${Number(d.ping).toFixed(0)} ms`, bar: Math.min(100, d.ping / 3), tone: d.ping < 80 ? "ok" : d.ping < 160 ? "warn" : "bad" }
    ];
    const healthSig = JSON.stringify(rows.map((r) => [r.value, r.tone])) + d.health;
    if (healthSig !== state.healthSig) {
      state.healthSig = healthSig;
      $("#healthRows").innerHTML = rows.map((r) => `
      <div class="health-row">
        <div class="health-top"><span>${r.label}</span><b class="${r.tone}">${r.value}</b></div>
          <div class="mini-bar"><i class="${r.tone}" style="width:${Math.max(2, r.bar)}%"></i></div>
        </div>`).join("");
    }

    const tps = Number(d.tps || 0);
    const health = d.health === "ok" ? "Estable" : d.health === "warn" ? "Carga alta" : "Critico";
    const badge = $("#healthBadge");
    badge.textContent = health;
    badge.className = `badge ${d.health === "ok" ? "green" : d.health === "warn" ? "gold" : "red"}`;

    const ring = $("#cpuRing");
    if (ring) {
      ring.style.background = `conic-gradient(var(--gold) ${Math.min(100, d.cpu) * 3.6}deg, rgba(255,255,255,0.07) 0deg)`;
      $("#cpuRingText").textContent = `${Number(d.cpu).toFixed(0)}%`;
    }
    const ramRing = $("#ramRing");
    if (ramRing) {
      const value = pct(d.ram, d.ram_max);
      ramRing.style.background = `conic-gradient(var(--blue) ${value * 3.6}deg, rgba(255,255,255,0.07) 0deg)`;
      $("#ramRingText").textContent = `${value.toFixed(0)}%`;
    }
    $("#cpuRing").classList.toggle("bad", d.cpu >= 85);
    $("#ramRing").classList.toggle("bad", pct(d.ram, d.ram_max) >= 90);
  }

  function renderWorlds() {
    const d = state.monitor || {};
    const list = Array.isArray(d.worlds_list) ? d.worlds_list : [];
    const worldSig = JSON.stringify(list);
    if (worldSig === state.worldsSig) return;
    state.worldsSig = worldSig;
    const worldCount = $("#worldCount");
    if (worldCount) worldCount.textContent = `${list.length} mundos`;
    const maxPlayers = Math.max(1, ...list.map((w) => Number(w.players)));
    $("#worldsBody").innerHTML = list.map((w) => `
      <div class="world-row">
        <div class="world-name">
          <b>${esc(w.name)}</b>
          <span class="badge ${w.environment === "NORMAL" ? "green" : w.environment === "NETHER" ? "red" : "blue"}">${esc(w.environment)}</span>
        </div>
        <div class="world-bars">
          <div class="mini-bar"><i class="ok" style="width:${Math.max(3, w.players / maxPlayers * 100)}%"></i></div>
        </div>
        <div class="world-meta">
          <span><b>${w.players}</b> jugadores</span>
          <span>${Number(w.chunks).toLocaleString("es-ES")} chunks</span>
          <span>${Number(w.entities).toLocaleString("es-ES")} entidades</span>
        </div>
      </div>`).join("") || '<div class="empty">Sin mundos cargados.</div>';

    const info = [
      ["Version", d.paper || "—"],
      ["Java", d.java || "—"],
      ["Nucleos", d.cores || "—"],
      ["Encendido", hours(d.uptime_ms)],
      ["Intervalo", `${d.interval || 5} s`],
      ["Muestras", (d.history || []).length]
    ];
    $("#serverInfo").innerHTML = info.map(([k, v]) => `
      <div class="info"><small>${esc(k)}</small><b>${esc(v)}</b></div>`).join("");
  }

  function renderCharts() {
    const points = chartPoints();
    if (!state.chart) return;
    state.chart.setData(points, [
      { key: "tps", label: "TPS 1 min", color: "#ffb300" },
      { key: "tps5", label: "TPS 5 min", color: "#7aa8ff", dashed: true, fill: false, width: 1.6 },
      { key: "tps15", label: "TPS 15 min", color: "#47d18c", dashed: true, fill: false, width: 1.6 }
    ]);
    if (state.resources) {
      state.resources.setData(points, [
        { key: "cpu", label: "CPU", color: "#ff8a3d" },
        { key: "rampct", label: "RAM", color: "#7aa8ff" }
      ]);
    }
  }

  function chartTooltip(event) {
    const tip = $("#chartTip");
    if (!tip) return;
    return (index, point, evt) => {
      if (index == null || !point) {
        tip.classList.remove("on");
        return;
      }
      const box = $("#chartBox").getBoundingClientRect();
      tip.innerHTML = `
        <b>${clock(point.at)}</b>
        <span><i style="background:#ffb300"></i>TPS ${point.tps.toFixed(2)}</span>
        <span><i style="background:#7aa8ff"></i>5m ${point.tps5.toFixed(2)} · 15m ${point.tps15.toFixed(2)}</span>
        <span><i style="background:#47d18c"></i>${point.players} conectados</span>`;
      tip.style.left = `${Math.min(box.width - 190, Math.max(10, evt.clientX - box.left + 14))}px`;
      tip.style.top = `${Math.max(8, evt.clientY - box.top - 30)}px`;
      tip.classList.add("on");
    };
  }

  function initMonitorCharts() {
    if (!$("#mainChart")) return;
    const points = chartPoints();
    state.chart = new window.EdenCharts.LineChart($("#mainChart"), {
      min: 0,
      max: 20,
      suggested: 20,
      left: 42,
      format: (v) => v.toFixed(0),
      timeFormat: clock,
      onHover: chartTooltip(),
      empty: "Esperando muestras de TPS…"
    });
    state.resources = new window.EdenCharts.LineChart($("#resChart"), {
      min: 0,
      max: 100,
      suggested: 100,
      left: 42,
      format: (v) => `${v.toFixed(0)}%`,
      timeFormat: clock,
      empty: "Esperando muestras de CPU y RAM…"
    });
    state.chart.setData(points, [
      { key: "tps", label: "TPS 1 min", color: "#ffb300" },
      { key: "tps5", label: "TPS 5 min", color: "#7aa8ff", dashed: true, fill: false, width: 1.6 },
      { key: "tps15", label: "TPS 15 min", color: "#47d18c", dashed: true, fill: false, width: 1.6 }
    ]);
    state.resources.setData(points, [
      { key: "cpu", label: "CPU", color: "#ff8a3d" },
      { key: "rampct", label: "RAM", color: "#7aa8ff" }
    ]);
  }

  async function loadMonitor() {
    if (document.hidden) return;
    try {
      state.monitor = await api("/api/monitor");
      state.lastAt = Date.now();
      renderKpis();
      renderHealth();
      renderWorlds();
      renderCharts();
      const d = state.monitor;
      const sideTps = $("#sideTps");
      if (sideTps) sideTps.textContent = `TPS ${Number(d.tps).toFixed(2)}`;
      const pill = $("#pillOnline");
      if (pill) pill.innerHTML = `<span class="dot"></span>${d.players} / ${d.max}`;
      const live = $("#monLive");
      if (live) live.classList.add("on");
    } catch (err) {
      const live = $("#monLive");
      if (live) live.classList.remove("on");
    }
  }

  /* ------------------------------------------------------------ conectados */

  function renderTab() {
    const data = state.tab || {};
    const list = (data.players || []).slice().sort((a, b) => {
      if (state.tabSort === "ping") return b.ping - a.ping;
      if (state.tabSort === "time") return b.session_s - a.session_s;
      return String(a.name).localeCompare(String(b.name));
    });
    const sig = `${state.tabSort}:${data.online}:${data.max}:${JSON.stringify(list.map((p) =>
      [p.uuid, p.ping, p.session_s, p.health, p.op, p.vanished, p.world]))}`;
    // Sin cambios: no se toca el DOM, para conservar scroll y foco.
    if (sig === state.tabSig) return;
    state.tabSig = sig;
    const animate = !state.tabDrawn;
    state.tabDrawn = true;
    const grid = $("#tabGrid");
    if (grid) grid.classList.toggle("no-anim", !animate);
    countTo($("#tabOnline"), data.online || 0, 0);
    $("#tabMax").textContent = data.max || 0;
    $("#tabPing").textContent = `${Number(data.ping_avg || 0).toFixed(0)} ms`;
    $("#tabAt").textContent = clock(data.at);
    const badge = $("#tabBadge");
    if (badge) badge.textContent = `${data.online || 0} en linea`;

    const bar = (ping) => {
      const level = ping < 60 ? 5 : ping < 110 ? 4 : ping < 180 ? 3 : ping < 300 ? 2 : 1;
      return `<span class="ping-bars tone-${level}">${[1, 2, 3, 4, 5].map((i) =>
        `<i class="${i <= level ? "on" : ""}"></i>`).join("")}</span>`;
    };

    $("#tabGrid").innerHTML = list.map((p, i) => `
      <article class="tab-player"${animate ? ` style="animation-delay:${Math.min(i * 26, 320)}ms"` : ""}>
        <div class="tp-head">
          ${headTag(p)}
          <span class="tp-dot"></span>
        </div>
        <div class="tp-name">
          <b>${esc(p.name)}</b>
          <small>${flag(p.country_code)} ${esc(p.city || p.country || p.world)}</small>
        </div>
        <div class="tp-ping">${bar(p.ping)}<span>${p.ping} ms</span></div>
        <div class="tp-tags">
          <span class="badge">${esc(String(p.game_mode || "").toLowerCase())}</span>
          ${p.op ? '<span class="badge gold">OP</span>' : ""}
          ${p.vanished ? '<span class="badge blue">Invisible</span>' : ""}
        </div>
      </article>`).join("") || `<div class="tab-empty">
        <div class="tab-empty-icon">◍</div>
        <b>No hay jugadores conectados</b>
        <span>Cuando alguien entre, aparecera aqui como en la lista del servidor.</span>
      </div>`;

    const body = $("#tabTable tbody");
    body.innerHTML = list.map((p) => `
      <tr data-uuid="${esc(p.uuid)}">
        <td><div class="cell-player">${headTag(p)}
          <div><b>${esc(p.name)}</b><div class="mono">${flag(p.country_code)} ${esc(p.ip || "IP oculta")}</div></div></div></td>
        <td>${bar(p.ping)} <span class="mono">${p.ping} ms</span></td>
        <td>${esc(p.world)}</td>
        <td><span class="badge">${esc(String(p.game_mode || "").toLowerCase())}</span></td>
        <td><span class="hp">${"♥".repeat(Math.max(0, Math.round(p.health / 2)))}</span> ${Number(p.health).toFixed(0)}</td>
        <td>${sessionText(p.session_s)}</td>
        <td class="mono">${Number(p.x).toFixed(0)}, ${Number(p.y).toFixed(0)}, ${Number(p.z).toFixed(0)}</td>
      </tr>`).join("") || `<tr><td colspan="7" class="mono">Nadie conectado.</td></tr>`;
    body.querySelectorAll("tr[data-uuid]").forEach((row) => {
      row.addEventListener("click", () => {
        if (window.EdenOpenPlayer) window.EdenOpenPlayer(row.dataset.uuid);
      });
    });
  }

  async function loadTab() {
    if (document.hidden) return;
    try {
      state.tab = await api("/api/tab");
      renderTab();
    } catch (err) { /* silencioso */ }
  }

  /* ------------------------------------------------------------ red e IPs */

  function renderNetwork() {
    const data = state.network || {};
    const totals = data.totals || {};
    const sig = JSON.stringify([totals, data.enabled, data.pending,
      (data.ips || []).length, (data.shared || []).length, (data.countries || []).length]);
    if (sig === state.netSig) return;
    state.netSig = sig;
    countTo($("#netIps"), totals.ips || 0, 0);
    countTo($("#netCountries"), totals.countries || 0, 0);
    countTo($("#netShared"), totals.shared || 0, 0);
    countTo($("#netAccounts"), totals.accounts || 0, 0);
    $("#netPending").textContent = data.enabled
      ? (Number(data.pending) > 0 ? `${data.pending} IPs en cola` : "Geolocalizacion al dia")
      : "Geolocalizacion desactivada";

    const map = $("#mapDots");
    if (map) {
      const points = (data.ips || []).filter((ip) => ip.geo && Number(ip.lat) !== 0 && Number(ip.lon) !== 0);
      const seen = new Set();
      const dots = [];
      for (const ip of points) {
        const key = `${Number(ip.lat).toFixed(1)}:${Number(ip.lon).toFixed(1)}`;
        if (seen.has(key)) continue;
        seen.add(key);
        const x = ((Number(ip.lon) + 180) / 360) * 1000;
        const y = ((90 - Number(ip.lat)) / 180) * 500;
        const accounts = ip.accounts ? ip.accounts.length : 1;
        const r = 2.6 + Math.min(6, accounts * 1.6);
        dots.push(`<g class="map-dot ${accounts > 1 ? "multi" : ""}" data-ip="${esc(ip.ip)}"
            data-city="${esc(ip.city)}" data-country="${esc(ip.country)}"
            data-accounts="${accounts}" data-code="${esc(ip.country_code)}"
            tabindex="0" transform="translate(${x.toFixed(1)},${y.toFixed(1)})">
            <circle class="halo" r="${(r * 2.4).toFixed(1)}"></circle>
            <circle class="core" r="${r.toFixed(1)}"></circle>
          </g>`);
      }
      map.innerHTML = dots.join("");
      map.querySelectorAll(".map-dot").forEach((node) => {
        const show = () => {
          const tip = $("#mapTip");
          const box = $("#mapBox").getBoundingClientRect();
          const r = node.getBoundingClientRect();
          tip.innerHTML = `<b>${flag(node.dataset.code)} ${esc(node.dataset.country || "Desconocido")}</b>
            <span>${esc(node.dataset.city || "Sin ciudad")}</span>
            <span>${node.dataset.accounts} cuenta(s) · ${esc(node.dataset.ip)}</span>`;
          tip.style.left = `${Math.min(box.width - 210, r.left - box.left + 14)}px`;
          tip.style.top = `${Math.max(8, r.top - box.top - 64)}px`;
          tip.classList.add("on");
        };
        node.addEventListener("mouseenter", show);
        node.addEventListener("focus", show);
        node.addEventListener("mouseleave", () => $("#mapTip").classList.remove("on"));
        node.addEventListener("blur", () => $("#mapTip").classList.remove("on"));
      });
      $("#mapCount").textContent = `${points.length} ubicaciones`;
    }

    const countries = data.countries || [];
    const maxCountry = Math.max(1, ...countries.map((c) => c.accounts));
    $("#countryList").innerHTML = countries.slice(0, 10).map((c) => `
      <div class="country-row">
        <span class="country-flag">${flag(c.code)}</span>
        <div class="country-main">
          <div class="country-top"><b>${esc(c.country || c.code)}</b><span>${c.accounts} cuentas · ${c.ips} IPs</span></div>
          <div class="mini-bar"><i style="width:${Math.max(4, c.accounts / maxCountry * 100)}%"></i></div>
        </div>
      </div>`).join("") || `<div class="empty small">Sin paises todavia. Las IPs se resuelven poco a poco.</div>`;

    const shared = data.shared || [];
    $("#sharedList").innerHTML = shared.map((ip) => `
      <div class="shared-row">
        <div class="shared-head">
          <span class="flag-lg">${flag(ip.country_code)}</span>
          <div>
            <b>${esc(ip.ip)}</b>
            <small>${esc(ip.city || "Sin ciudad")} · ${esc(ip.country || "Desconocido")}</small>
          </div>
          <span class="badge ${ip.accounts.length > 2 ? "red" : "gold"}">${ip.accounts.length} cuentas</span>
        </div>
        <div class="shared-accounts">
          ${ip.accounts.slice(0, 8).map((a) => `
            <button class="mini-account" data-uuid="${esc(a.uuid)}">
              ${headTag(a)}
              <span>${esc(a.name)}</span>
            </button>`).join("")}
          ${ip.accounts.length > 8 ? `<span class="mono">+${ip.accounts.length - 8}</span>` : ""}
        </div>
        <div class="shared-meta">Ultima conexion ${ago(ip.last_seen)} · ${esc(ip.isp || "ISP desconocido")}</div>
      </div>`).join("") || `<div class="empty small">Todavia no hay cuentas que compartan IP.</div>`;

    $("#ipList").innerHTML = (data.ips || []).slice(0, 40).map((ip) => `
      <div class="ip-row">
        <span class="flag-lg">${flag(ip.country_code)}</span>
        <div class="ip-main">
          <b>${esc(ip.ip)}</b>
          <small>${esc([ip.city, ip.country].filter(Boolean).join(", ") || "Sin geolocalizar")} · ${esc(ip.isp || "")}</small>
        </div>
        <div class="ip-side">
          <span>${ip.accounts.length} cuenta(s)</span>
          <small>${ago(ip.last_seen)}</small>
        </div>
      </div>`).join("") || `<div class="empty small">Sin IPs registradas.</div>`;

    document.querySelectorAll(".mini-account[data-uuid]").forEach((node) => {
      node.addEventListener("click", () => {
        if (window.EdenOpenPlayer) window.EdenOpenPlayer(node.dataset.uuid);
      });
    });
  }

  async function loadNetwork() {
    if (document.hidden) return;
    try {
      state.network = await api("/api/network");
      renderNetwork();
    } catch (err) { /* silencioso */ }
  }

  /* ------------------------------------------------------------ control */

  function stopTimer() {
    if (state.timer) clearInterval(state.timer);
    state.timer = null;
  }

  function enter(view) {
    state.view = view;
    stopTimer();
    if (view === "monitor") {
      requestAnimationFrame(() => { if (!state.chart) initMonitorCharts(); });
      loadMonitor();
      state.timer = setInterval(loadMonitor, 5000);
    } else if (view === "online") {
      loadTab();
      state.timer = setInterval(loadTab, 5000);
    } else if (view === "network") {
      loadNetwork();
      state.timer = setInterval(loadNetwork, 15000);
    }
  }

  function reset() {
    stopTimer();
    state.monitor = null;
    state.tab = null;
    state.network = null;
    state.chart = null;
    state.resources = null;
    state.tabSig = null;
    state.netSig = null;
    state.worldsSig = null;
    state.healthSig = null;
    state.tabDrawn = false;
    const map = $("#mapDots");
    if (map) map.innerHTML = "";
  }

  function bind() {
    document.querySelectorAll("#rangeChips .chip[data-range]").forEach((chip) => {
      chip.addEventListener("click", () => {
        document.querySelectorAll("#rangeChips .chip").forEach((c) => c.classList.remove("active"));
        chip.classList.add("active");
        state.range = chip.dataset.range;
        $("#chartRangeLabel").textContent = (RANGES.find((r) => r.key === state.range) || RANGES[1]).label;
        renderCharts();
      });
    });
    document.querySelectorAll("#tabSort .chip[data-sort]").forEach((chip) => {
      chip.addEventListener("click", () => {
        document.querySelectorAll("#tabSort .chip").forEach((c) => c.classList.remove("active"));
        chip.classList.add("active");
        state.tabSort = chip.dataset.sort;
        renderTab();
      });
    });
    const mapPath = $("#mapLand");
    if (mapPath && window.WORLD_PATH) mapPath.setAttribute("d", window.WORLD_PATH);
    const legend = $("#tpsLegend");
    if (legend) {
      legend.innerHTML = [
        ["#ffb300", "TPS 1 min"], ["#7aa8ff", "5 min"], ["#47d18c", "15 min"]
      ].map(([color, label]) => `<span class="legend-item"><i style="background:${color}"></i>${label}</span>`).join("");
    }
    const resLegend = $("#resLegend");
    if (resLegend) {
      resLegend.innerHTML = [
        ["#ff8a3d", "CPU %"], ["#7aa8ff", "RAM %"]
      ].map(([color, label]) => `<span class="legend-item"><i style="background:${color}"></i>${label}</span>`).join("");
    }
  }

  window.EdenMonitor = { enter, reset, refresh: loadMonitor };

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", bind);
  } else {
    bind();
  }
})();

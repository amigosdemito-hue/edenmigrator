/* EdenMigrator · panel web */
(() => {
  "use strict";

  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));
  const ASSETS = "https://raw.githubusercontent.com/InventivetalentDev/minecraft-assets/1.21.4/assets/minecraft/textures";

  const state = {
    token: localStorage.getItem("eden.token") || "",
    players: [],
    plugins: [],
    filter: "all",
    search: "",
    status: null,
    view: "migration",
    detail: null,
    lastScan: null,
    receiver: null,
    poll: null,
    clock: null,
    detailTimer: null,
    detailUuid: null,
    invSig: null,
    ecSig: null,
    invInFlight: false,
    playersSig: null,
    playersDrawn: false
  };

  const VIEWS = {
    migration: ["Migracion de datos", "Mueve todos los datos de una cuenta a otra sin comandos."],
    monitor: ["Monitor del servidor", "TPS, CPU, memoria y ping con historial y graficas."],
    online: ["Conectados", "Lista de jugadores en linea como el tab del servidor."],
    network: ["Red e IPs", "Geolocalizacion, IPs registradas y cuentas que comparten IP."],
    players: ["Jugadores", "Estado, tiempo jugado y ultima conexion de cada cuenta."],
    behavior: ["Comportamiento", "Muertes, causas y patrones sospechosos registrados."]
  };

  /* ------------------------------------------------------------ helpers */

  const esc = (value) => String(value ?? "").replace(/[&<>"']/g, (c) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  }[c]));

  const ago = (ms) => {
    if (!ms || Number(ms) <= 0) return "nunca";
    const diff = Date.now() - Number(ms);
    if (diff < 60000) return "hace instantes";
    const m = Math.floor(diff / 60000);
    if (m < 60) return `hace ${m} min`;
    const h = Math.floor(m / 60);
    if (h < 24) return `hace ${h} h`;
    const d = Math.floor(h / 24);
    if (d < 30) return `hace ${d} d`;
    return new Date(Number(ms)).toLocaleDateString("es-ES");
  };

  const dateTime = (ms) => {
    if (!ms || Number(ms) <= 0) return "—";
    return new Date(Number(ms)).toLocaleString("es-ES", {
      day: "2-digit", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit"
    });
  };

  const hours = (ms) => {
    const h = Number(ms || 0) / 3600000;
    if (h < 1) return `${Math.max(1, Math.round(h * 60))} min`;
    return `${h.toFixed(h < 10 ? 1 : 0)} h`;
  };

  const typeBadge = (player) => {
    const cls = player.type_key === "bedrock" ? "blue" : player.type_key === "java" ? "green" : "gold";
    return `<span class="badge ${cls}">${esc(player.type_label || "Java")}</span>`;
  };

  const CAUSES = {
    ENTITY_ATTACK: "Ataque de entidad", ENTITY_SWEEP_ATTACK: "Barrido", PROJECTILE: "Proyectil",
    SUFFOCATION: "Asfixia", FALL: "Caida", FIRE: "Fuego", FIRE_TICK: "Quemadura",
    LAVA: "Lava", DROWNING: "Ahogo", BLOCK_EXPLOSION: "Explosion", ENTITY_EXPLOSION: "Explosion",
    VOID: "Vacio", LIGHTNING: "Rayo", STARVATION: "Inanicion", POISON: "Veneno",
    MAGIC: "Magia", WITHER: "Wither", THORNS: "Espinas", DRAGON_BREATH: "Aliento de dragon",
    CUSTOM: "Personalizada", FLY_INTO_WALL: "Impacto en pared", HOT_FLOOR: "Suelo caliente",
    CRAMMING: "Aplastamiento", WORLD_BORDER: "Borde del mundo", CONTACT: "Contacto",
    FREEZE: "Congelacion", SONIC_BOOM: "Onda de sonido", KILL: "Comando kill",
    FALLING_BLOCK: "Bloque cayendo", CAMPFIRE: "Hoguera", UNKNOWN: "Desconocida"
  };

  const causeText = (cause) => {
    if (!cause) return "Desconocida";
    const raw = String(cause);
    const key = raw.split(" ")[0];
    return CAUSES[key] || raw.replace(/_/g, " ").toLowerCase();
  };

  function imgFallback(img, type) {
    const step = img.dataset.step;
    if (!step) {
      img.dataset.step = "1";
      img.src = `${ASSETS}/block/${String(type).toLowerCase()}.png`;
    } else {
      const span = document.createElement("span");
      span.className = "fallback";
      span.textContent = String(type).slice(0, 3);
      img.replaceWith(span);
    }
  }
  window.imgFallback = imgFallback;
  window.EdenOpenPlayer = (uuid) => openDetail(uuid);

  function toast(message, kind = "") {
    const node = document.createElement("div");
    node.className = `toast ${kind}`;
    node.textContent = message;
    $("#toasts").appendChild(node);
    setTimeout(() => node.remove(), 4200);
  }

  async function api(path, options = {}) {
    const res = await fetch(path, {
      ...options,
      headers: {
        "Authorization": `Bearer ${state.token}`,
        "Content-Type": "application/json",
        ...(options.headers || {})
      }
    });
    let data = null;
    try { data = await res.json(); } catch (_) { data = null; }
    if (res.status === 401) {
      logout(true);
      throw new Error("Clave del panel no valida.");
    }
    if (!res.ok) throw new Error((data && data.error) || `Error ${res.status}`);
    return data;
  }

  /* ------------------------------------------------------------ auth */

  async function tryBoot(token) {
    state.token = token;
    try {
      const health = await api("/api/health");
      localStorage.setItem("eden.token", token);
      const host = $("#sideHost");
      if (host) {
        const publicUrl = health && health.public_url ? health.public_url : "";
        host.textContent = publicUrl ? `Panel: ${publicUrl}` : "";
        host.classList.toggle("hidden", !publicUrl);
      }
      $("#login").classList.add("hidden");
      $("#app").classList.remove("hidden");
      await loadAll();
      if (state.clock) clearInterval(state.clock);
      state.clock = setInterval(tickStatus, 10000);
      return true;
    } catch (err) {
      localStorage.removeItem("eden.token");
      state.token = "";
      $("#loginError").textContent = err.message || "No se pudo conectar.";
      return false;
    }
  }

  function logout(silent) {
    localStorage.removeItem("eden.token");
    state.token = "";
    if (state.clock) clearInterval(state.clock);
    if (state.poll) clearInterval(state.poll);
    closeModal();
    if (window.EdenMonitor) window.EdenMonitor.reset();
    $("#app").classList.add("hidden");
    $("#login").classList.remove("hidden");
    if (!silent) $("#loginError").textContent = "";
  }

  /* ------------------------------------------------------------ load */

  async function loadAll() {
    await Promise.all([refreshStatus(), loadPlayers(), loadPlugins()]);
    if (state.view === "behavior") loadBehavior();
  }

  async function refreshStatus() {
    try {
      const data = await api("/api/status");
      state.status = data;
      $("#pillOnline").innerHTML = `<span class="dot"></span>${data.online} / ${data.max}`;
      $("#statPlayers").textContent = data.players;
      $("#statMigrations").textContent = data.migrations;
      $("#statOnline").textContent = data.online;
      $("#sideState").textContent = "Servidor conectado";
      $("#sideTps").textContent = `TPS ${Number(data.tps).toFixed(2)}`;
      $("#sideUptime").textContent = hours(data.uptime_ms);
      updateHistory(data.history, data.players);
    } catch (err) {
      $("#sideState").textContent = "Sin conexion";
      $("#sideTps").textContent = "—";
    }
  }

  const playersSignature = (list) => (Array.isArray(list) ? list : [])
    .map((p) => `${p.uuid}:${p.online ? 1 : 0}:${p.ping}:${p.last_seen}:${p.playtime_ms}:${p.banned}`)
    .join("|");

  async function loadPlayers(quiet = false) {
    const params = new URLSearchParams({ type: "all", limit: "5000", search: state.search });
    try {
      const list = await api(`/api/players?${params}`);
      const signature = playersSignature(list);
      // En segundo plano no se toca el DOM si nada cambio: conserva scroll y foco.
      if (quiet && signature === state.playersSig) return;
      state.players = Array.isArray(list) ? list : [];
      state.playersSig = signature;
      renderPlayers();
      renderTable();
    } catch (err) {
      if (!quiet) toast(err.message, "err");
    }
  }

  async function tickStatus() {
    await refreshStatus();
    await loadPlayers(true);
  }

  function updateHistory(history, players) {
    const badge = $("#historyBadge");
    if (!badge || !history) return;
    if (history.running) {
      badge.textContent = `Escaneando el servidor… ${history.files} archivos`;
      badge.className = "badge gold";
    } else {
      const total = Number(players || history.total || 0);
      badge.textContent = `${total} cuentas · historial completo`;
      badge.className = "badge green";
    }
    if (history.last_scan && history.last_scan !== state.lastScan) {
      const first = !state.lastScan;
      state.lastScan = history.last_scan;
      if (!first && !history.running) loadPlayers();
    }
  }

  async function loadPlugins() {
    try {
      const list = await api("/api/plugins");
      state.plugins = Array.isArray(list) ? list : [];
      const installed = state.plugins.filter((p) => p.installed).length;
      const supported = state.plugins.filter((p) => p.supported).length;
      $("#pluginCount").textContent = `${installed} instalados · ${supported} soportados`;
      $("#pluginGrid").innerHTML = state.plugins.map((p) => {
        const badge = !p.supported ? "gold" : p.installed ? "green" : "";
        const text = !p.supported ? "Manual" : p.installed ? "Activo" : "Disponible";
        return `<div class="plugin ${p.installed ? "on" : ""} ${p.supported ? "" : "manual"}">
          <div class="plugin-top"><b>${esc(p.label)}</b><span class="badge ${badge}">${text}</span></div>
          <small>${esc(p.note || "")}</small>
        </div>`;
      }).join("");
    } catch (err) {
      $("#pluginGrid").innerHTML = `<div class="empty">No se pudo leer la lista de plugins.</div>`;
    }
  }

  /* ------------------------------------------------------------ cards */

  function filteredPlayers() {
    const q = state.search.trim().toLowerCase();
    return state.players.filter((p) => {
      if (state.filter !== "all" && p.type_key !== state.filter) return false;
      if (!q) return true;
      return String(p.name).toLowerCase().includes(q) || String(p.uuid).includes(q);
    });
  }

  function renderPlayers() {
    const grid = $("#playerGrid");
    const list = filteredPlayers();
    // La animacion de entrada solo se usa en el primer dibujo de la lista.
    const animate = !state.playersDrawn;
    state.playersDrawn = true;
    grid.classList.toggle("no-anim", !animate);
    const active = document.activeElement;
    const focused = active && active.dataset ? active.dataset.uuid : null;
    if (!list.length) {
      grid.innerHTML = `<div class="empty">No hay cuentas que coincidan. Prueba con otro filtro.</div>`;
      return;
    }
    grid.innerHTML = list.map((p, i) => `
      <article class="card" data-uuid="${esc(p.uuid)}" tabindex="0" role="button"
        aria-label="Abrir ficha de ${esc(p.name)}"${animate ? ` style="animation-delay:${Math.min(i * 22, 300)}ms"` : ""}>
        <div class="card-top">
          <div class="head-wrap">
            ${headTag(p)}
            <span class="head-status ${p.online ? "online" : ""}"></span>
          </div>
          <div style="min-width:0">
            <h4 class="card-name">${esc(p.name)}</h4>
            <div class="card-sub">${p.online ? "En linea ahora" : `Visto ${ago(p.last_seen)}`}</div>
          </div>
        </div>
        <div class="badges">
          ${typeBadge(p)}
          <span class="badge">${hours(p.playtime_ms)}</span>
          ${p.banned ? '<span class="badge red">Sancionado</span>' : ""}
        </div>
        <div class="card-foot">
          <span class="card-meta">${p.has_joined ? "Datos disponibles" : "Sin datos"}</span>
          <span class="card-action">Seleccionar →</span>
        </div>
      </article>
    `).join("");
    $$(".card", grid).forEach((card) => {
      const open = () => openDetail(card.dataset.uuid);
      card.addEventListener("click", open);
      card.addEventListener("keydown", (event) => {
        if (event.key === "Enter" || event.key === " ") {
          event.preventDefault();
          open();
        }
      });
      if (focused && card.dataset.uuid === focused) card.focus();
    });
  }

  function renderTable() {
    const body = $("#playersTable tbody");
    const q = $("#playerSearch").value.trim().toLowerCase();
    const list = state.players.filter((p) =>
      !q || String(p.name).toLowerCase().includes(q) || String(p.uuid).includes(q));
    body.innerHTML = list.map((p) => `
      <tr data-uuid="${esc(p.uuid)}">
        <td>
          <div class="cell-player">
            ${headTag(p)}
            <div><b>${esc(p.name)}</b><div class="mono">${esc(p.uuid)}</div></div>
          </div>
        </td>
        <td>${typeBadge(p)}</td>
        <td>${p.online ? '<span class="badge green">En linea</span>' : '<span class="badge">Offline</span>'}</td>
        <td>${p.online ? `${p.ping} ms` : "—"}</td>
        <td>${esc(p.world || "—")}</td>
        <td>${hours(p.playtime_ms)}</td>
        <td>${ago(p.last_seen)}</td>
      </tr>
    `).join("") || `<tr><td colspan="7" style="color:var(--muted)">Sin resultados.</td></tr>`;
    $$("tr[data-uuid]", body).forEach((row) => {
      row.addEventListener("click", () => openDetail(row.dataset.uuid));
    });
  }

  /* ------------------------------------------------------------ detail */

  const ROMAN = ["", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"];

  const pretty = (key) => String(key ?? "")
    .replace(/^minecraft:/, "")
    .replace(/:/g, ": ")
    .replace(/_/g, " ")
    .replace(/\s+/g, " ")
    .trim()
    .replace(/\b\w/g, (c) => c.toUpperCase());

  const roman = (level) => ROMAN[Number(level)] || String(level ?? "");

  /** Lista de objetos con nombre, descripcion y encantamientos. */
  function renderItemDetails(items) {
    const list = (Array.isArray(items) ? items : [])
      .filter((item) => item && item.type)
      .sort((a, b) => Number(a.slot) - Number(b.slot));
    if (!list.length) return `<div class="empty small">Sin objetos guardados.</div>`;
    return `<div class="item-details">${list.map((item) => {
      const lore = Array.isArray(item.lore) ? item.lore.filter(Boolean) : [];
      const enchants = item.enchants && typeof item.enchants === "object"
        ? Object.entries(item.enchants) : [];
      return `<div class="item-detail">
        <img class="item-icon" src="${ASSETS}/item/${esc(String(item.type).toLowerCase())}.png"
             alt="${esc(item.type)}" loading="lazy"
             onerror="imgFallback(this,'${esc(item.type)}')">
        <div class="item-main">
          <div class="item-name">${esc(item.name || pretty(item.type))}${Number(item.amount) > 1 ? `<span class="item-amount">× ${esc(item.amount)}</span>` : ""}</div>
          <div class="item-type">${esc(pretty(item.type))} · espacio ${Number(item.slot) + 1}</div>
          ${lore.length ? `<div class="item-lore">${lore.map((line) => `<span>${esc(line)}</span>`).join("")}</div>` : ""}
          ${enchants.length ? `<div class="item-enchants">${enchants.map(([key, level]) =>
            `<span class="enchant">${esc(pretty(key))} ${esc(roman(level))}</span>`).join("")}</div>` : ""}
        </div>
      </div>`;
    }).join("")}</div>`;
  }

  /** Firma del objeto: cambia con cantidad, nombre, lore o encantamientos. */
  function slotSignature(item) {
    if (!item || !item.type) return "";
    return [item.type, Number(item.amount) || 1, item.name || "",
      JSON.stringify(item.lore || []), JSON.stringify(item.enchants || {})].join("|");
  }

  function slotMarkup(index, item) {
    const sig = slotSignature(item);
    if (!sig) return `<div class="slot" data-slot="${index}" data-sig=""></div>`;
    const label = item.name ? `${item.name} (${item.type})` : pretty(item.type);
    return `<div class="slot has" data-slot="${index}" data-sig="${esc(sig)}"
      tabindex="0" title="${esc(label)}" aria-label="${esc(label)}">
      <img src="${ASSETS}/item/${esc(String(item.type).toLowerCase())}.png" alt="${esc(item.type)}"
           onerror="imgFallback(this,'${esc(item.type)}')">
      ${Number(item.amount) > 1 ? `<span class="count">${esc(item.amount)}</span>` : ""}
    </div>`;
  }

  function renderInv(items, slots) {
    const arr = Array.isArray(items) ? items : [];
    const map = new Map(arr.filter((item) => item && item.type)
      .map((item) => [Number(item.slot), item]));
    let html = "";
    for (let i = 0; i < slots; i++) html += slotMarkup(i, map.get(i));
    return `<div class="inv" data-slots="${slots}">${html}</div>`;
  }

  /** Rellena una casilla del inventario con el objeto actual. */
  function fillSlot(node, item) {
    const sig = slotSignature(item);
    if (node.dataset.sig === sig) return false;
    node.dataset.sig = sig;
    node.className = sig ? "slot has" : "slot";
    if (sig) {
      const label = item.name ? `${item.name} (${item.type})` : pretty(item.type);
      node.tabIndex = 0;
      node.title = label;
      node.setAttribute("aria-label", label);
      node.innerHTML = `<img src="${ASSETS}/item/${esc(String(item.type).toLowerCase())}.png"
          alt="${esc(item.type)}" onerror="imgFallback(this,'${esc(item.type)}')">
        ${Number(item.amount) > 1 ? `<span class="count">${esc(item.amount)}</span>` : ""}`;
    } else {
      node.tabIndex = -1;
      node.removeAttribute("title");
      node.removeAttribute("aria-label");
      node.innerHTML = "";
    }
    return true;
  }

  /** Solo toca las casillas que cambiaron. Una casilla vacia llega como null. */
  function applySlots(box, items, slots) {
    if (!box) return;
    if (box.children.length !== slots) {
      let html = "";
      for (let i = 0; i < slots; i++) html += slotMarkup(i, null);
      box.innerHTML = html;
    }
    const map = new Map((Array.isArray(items) ? items : [])
      .filter((item) => item && item.type)
      .map((item) => [Number(item.slot), item]));
    for (let i = 0; i < slots; i++) {
      const node = box.children[i];
      if (!node) continue;
      const item = map.get(i) || null;
      if (fillSlot(node, item) && item) flashSlot(node);
    }
  }

  /** Resaltado corto de la casilla que cambio. No retrasa el dato. */
  function flashSlot(node) {
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    node.classList.remove("flash");
    void node.offsetWidth;
    node.classList.add("flash");
    setTimeout(() => node.classList.remove("flash"), 260);
  }

  const itemsSignature = (items) => (Array.isArray(items) ? items : [])
    .filter((item) => item && item.type)
    .sort((a, b) => Number(a.slot) - Number(b.slot))
    .map((item) => `${Number(item.slot)}:${slotSignature(item)}`)
    .join("~");

  async function openDetail(uuid) {
    openModal(`<div class="modal-body"><div class="empty">Cargando informacion de la cuenta…</div></div>`);
    try {
      const data = await api(`/api/player/${uuid}`);
      state.detail = data;
      const p = data.player || {};
      const homes = Array.isArray(data.homes) ? data.homes : [];
      const deaths = Array.isArray(data.deaths) ? data.deaths : [];
      const last = data.last_death || deaths[0] || null;
      const sessions = Array.isArray(data.sessions) ? data.sessions : [];

      const invCount = (Array.isArray(data.inventory) ? data.inventory : []).length;
      const ecCount = (Array.isArray(data.enderchest) ? data.enderchest : []).length;

      openModal(`
        <button class="modal-close" data-close>×</button>
        <div class="modal-body">
          <div class="profile-head">
            ${headTag(p.head ? p : { ...p, uuid, head: headFor(uuid) })}
            <div>
              <h3>${esc(p.name || uuid.slice(0, 8))}</h3>
              <div class="badges">
                ${typeBadge(p)}
                <span class="badge${p.online ? " green" : ""}" id="detailState">${p.online ? "En linea" : "Offline"}</span>
                ${p.banned ? '<span class="badge red">Sancionado</span>' : ""}
                <span class="badge">${esc(p.has_joined ? "Datos verificados" : "Sin historial")}</span>
              </div>
              <div class="mono" style="margin-top:8px">${esc(uuid)}</div>
            </div>
          </div>

          <div class="info-grid">
            <div class="info"><small>Tiempo jugado</small><b>${hours(p.playtime_ms)}</b></div>
            <div class="info"><small>Ultima conexion</small><b>${ago(p.last_seen)}</b></div>
            <div class="info"><small>Saldo</small><b>${Number(p.balance || 0).toFixed(2)}</b></div>
            <div class="info"><small>Rango</small><b>${esc(p.rank || "Sin rango")}</b></div>
            <div class="info"><small>Homes</small><b>${homes.length}</b></div>
            <div class="info"><small>Sesiones</small><b>${sessions.length}</b></div>
          </div>

          <div class="section-title"><span>Inventario</span><b id="invCount">${invCount} objetos</b></div>
          <div id="invBox">${renderInv(data.inventory, 45)}</div>
          <div class="section-title sub"><span>Detalle de los objetos</span>
            <b id="invLive" class="live-state ${p.online ? "on" : "saved"}">${p.online ? "en vivo" : "guardado"}</b></div>
          <div id="invDetails">${renderItemDetails(data.inventory)}</div>

          <div class="section-title"><span>Enderchest</span><b id="ecCount">${ecCount} objetos</b></div>
          <div id="ecBox">${renderInv(data.enderchest, 27)}</div>
          <div class="section-title sub"><span>Detalle del enderchest</span>
            <b id="ecLive" class="live-state ${p.online ? "on" : "saved"}">${p.online ? "en vivo" : "guardado"}</b></div>
          <div id="ecDetails">${renderItemDetails(data.enderchest)}</div>

          <div class="section-title"><span>Homes</span><b>${homes.length}</b></div>
          <div class="homes">
            ${homes.length ? homes.map((h) => `
              <div class="home-chip">${esc(h.name || "home")}
                <small>${esc(h.world || "mundo")} · ${Number(h.x || 0).toFixed(0)}, ${Number(h.y || 0).toFixed(0)}, ${Number(h.z || 0).toFixed(0)}</small>
              </div>`).join("") : '<span style="color:var(--muted);font-size:12px">Sin homes registrados.</span>'}
          </div>

          <div class="section-title"><span>Ultima muerte</span><b>${last ? ago(last.at) : "sin datos"}</b></div>
          ${last ? `
            <div class="death-box">
              Causa: <b>${esc(causeText(last.cause))}</b>
              ${last.killer ? ` · Atacado por <b>${esc(last.killer)}</b>` : ""}<br>
              Lugar: ${esc(last.world || "?")} · ${Number(last.x || 0).toFixed(0)}, ${Number(last.y || 0).toFixed(0)}, ${Number(last.z || 0).toFixed(0)}
              <br>Fecha: ${dateTime(last.at)}
            </div>` : '<div class="death-box" style="color:var(--muted)">Aun no hay muertes registradas.</div>'}

          <div class="modal-actions">
            <button class="btn ghost" data-close>Cerrar</button>
            <button class="btn primary" id="exportBtn" ${p.has_joined ? "" : "disabled"}>Exportar datos →</button>
          </div>
        </div>
      `);

      const exportBtn = $("#exportBtn");
      if (exportBtn) exportBtn.addEventListener("click", () => openReceiver(uuid, p.name));
      if (!p.online) updateLiveTags(false, p.last_seen);
      watchInventory(uuid);
    } catch (err) {
      toast(err.message, "err");
      closeModal();
    }
  }

  /** Muestra si el inventario es en vivo o el ultimo guardado. */
  function updateLiveTags(online, savedAt) {
    for (const id of ["#invLive", "#ecLive"]) {
      const tag = $(id);
      if (!tag) continue;
      if (online) {
        tag.textContent = "en vivo";
        tag.className = "live-state on";
      } else {
        tag.textContent = savedAt ? `guardado ${dateTime(savedAt)}` : "guardado";
        tag.className = "live-state saved";
      }
    }
  }

  /** Refresca inventario y enderchest cada segundo, solo con la ficha abierta. */
  function watchInventory(uuid) {
    stopInventoryWatch();
    state.detailUuid = uuid;
    state.invSig = null;
    state.ecSig = null;
    state.invInFlight = false;
    state.detailTimer = setInterval(() => pollInventory(uuid), 1000);
  }

  function stopInventoryWatch() {
    if (state.detailTimer) clearInterval(state.detailTimer);
    state.detailTimer = null;
    state.invInFlight = false;
    state.detailUuid = null;
  }

  async function pollInventory(uuid) {
    if (document.hidden || state.invInFlight) return;
    if (state.detailUuid !== uuid || !$("#invBox")) return;
    state.invInFlight = true;
    try {
      const data = await api(`/api/player/${uuid}/inventory`);
      // Respuesta vieja: el usuario ya abrio otra ficha.
      if (state.detailUuid !== uuid) return;
      applyInventory(data);
    } catch (_) {
      if (state.detailUuid === uuid) {
        for (const id of ["#invLive", "#ecLive"]) {
          const tag = $(id);
          if (tag) {
            tag.textContent = "sin conexion";
            tag.className = "live-state off";
          }
        }
      }
    } finally {
      state.invInFlight = false;
    }
  }

  /** Aplica el inventario nuevo sin reconstruir toda la ficha. */
  function applyInventory(data) {
    const inv = Array.isArray(data.inventory) ? data.inventory : [];
    const ec = Array.isArray(data.enderchest) ? data.enderchest : [];
    applySlots($("#invBox .inv"), inv, 45);
    applySlots($("#ecBox .inv"), ec, 27);

    const invSig = itemsSignature(inv);
    if (invSig !== state.invSig) {
      state.invSig = invSig;
      const box = $("#invDetails");
      if (box) box.innerHTML = renderItemDetails(inv);
      const count = $("#invCount");
      if (count) count.textContent = `${inv.length} objetos`;
    }
    const ecSig = itemsSignature(ec);
    if (ecSig !== state.ecSig) {
      state.ecSig = ecSig;
      const box = $("#ecDetails");
      if (box) box.innerHTML = renderItemDetails(ec);
      const count = $("#ecCount");
      if (count) count.textContent = `${ec.length} objetos`;
    }

    const stateNode = $("#detailState");
    if (stateNode) {
      stateNode.textContent = data.online ? "En linea" : "Offline";
      stateNode.className = `badge${data.online ? " green" : ""}`;
    }
    updateLiveTags(Boolean(data.online), data.saved_at);
  }

  const headFor = (uuid) => uuid
    ? `https://heads.discordsrv.com/${uuid}/head/96`
    : "https://mc-heads.net/avatar/Steve/96";

  function headTag(player, lazy = true) {
    const uuid = player.uuid || "";
    const name = player.name || "";
    const src = player.head || (uuid ? headFor(uuid) : "https://mc-heads.net/avatar/Steve/96");
    return `<img class="head" src="${esc(src)}" data-uuid="${esc(uuid)}"
      data-name="${esc(name)}" onerror="headFallback(this)" alt="${esc(name)}"
      ${lazy ? 'loading="lazy"' : ""}>`;
  }

  function headFallback(img) {
    const step = Number(img.dataset.step || 0);
    const uuid = img.dataset.uuid || "";
    const name = String(img.dataset.name || "").replace(/^\./, "");
    const urls = [];
    if (uuid) urls.push(`https://minotar.net/helm/${uuid}/96`);
    if (name) urls.push(`https://mc-heads.net/avatar/${name}/96`);
    if (uuid) urls.push(`https://crafatar.com/avatars/${uuid}?size=96&overlay`);
    if (step < urls.length) {
      img.dataset.step = String(step + 1);
      img.src = urls[step];
      return;
    }
    img.onerror = null;
    const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="96" height="96">
      <rect width="96" height="96" rx="10" fill="#2a2a33"/>
      <rect x="20" y="18" width="56" height="56" rx="8" fill="#4a4a58"/>
      <rect x="32" y="36" width="10" height="10" fill="#c9c9d4"/>
      <rect x="54" y="36" width="10" height="10" fill="#c9c9d4"/>
      <rect x="36" y="58" width="24" height="6" fill="#c9c9d4"/></svg>`;
    img.src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg);
  }
  window.headFallback = headFallback;

  /* ------------------------------------------------------------ receiver */

  async function openReceiver(fromUuid, fromName) {
    try {
      const list = (await api("/api/players?type=all&limit=5000"))
        .filter((p) => p.uuid !== fromUuid);
      const eligible = list.filter((p) => p.has_joined);
      state.receiver = null;

      openModal(`
        <button class="modal-close" data-close>×</button>
        <div class="modal-body">
          <span class="eyebrow">PASO 2 DE 3</span>
          <h3 style="font-family:var(--display);margin:10px 0 6px">Cuenta que recibe los datos</h3>
          <p style="color:var(--muted);font-size:13px;margin:0 0 6px">
            Origen: <b style="color:var(--gold-soft)">${esc(fromName || fromUuid.slice(0, 8))}</b>.
            La cuenta receptora debe haber entrado al menos una vez.
          </p>
          <div class="search" style="margin-top:14px">
            <span>⌕</span>
            <input id="receiverSearch" placeholder="Buscar cuenta receptora" spellcheck="false">
          </div>
          <div class="receiver-list" id="receiverList">
            ${eligible.map(receiverRow).join("") || '<div class="empty">No hay cuentas receptoras validas.</div>'}
          </div>
          <div class="confirm-bar" id="confirmBar" style="display:none">
            <span id="confirmText">Selecciona una cuenta.</span>
            <button class="btn primary" id="confirmMigrate" disabled>Exportar hacia aca</button>
          </div>
          <div class="modal-actions">
            <button class="btn ghost" data-close>Cancelar</button>
          </div>
        </div>
      `);

      const listNode = $("#receiverList");
      const bar = $("#confirmBar");
      const text = $("#confirmText");
      const confirm = $("#confirmMigrate");

      const bindRows = () => {
        $$(".receiver", listNode).forEach((row) => {
          row.addEventListener("click", () => {
            $$(".receiver", listNode).forEach((r) => r.classList.remove("selected"));
            row.classList.add("selected");
            state.receiver = row.dataset.uuid;
            text.innerHTML = `Todo pasara de <b>${esc(fromName)}</b> a <b>${esc(row.dataset.name)}</b>. Las dos cuentas quedaran bloqueadas hasta terminar.`;
            confirm.disabled = false;
            bar.style.display = "flex";
          });
        });
      };
      bindRows();

      $("#receiverSearch").addEventListener("input", (event) => {
        const q = event.target.value.trim().toLowerCase();
        $$(".receiver", listNode).forEach((row) => {
          row.style.display = row.dataset.search.includes(q) ? "" : "none";
        });
      });

      confirm.addEventListener("click", async () => {
        if (!state.receiver) return;
        confirm.disabled = true;
        confirm.textContent = "Iniciando…";
        try {
          const params = new URLSearchParams({ from: fromUuid, to: state.receiver });
          const job = await api(`/api/migrate?${params}`, { method: "POST" });
          toast("Migracion iniciada.", "ok");
          openProgress(job.id);
          loadPlayers();
        } catch (err) {
          toast(err.message, "err");
          confirm.disabled = false;
          confirm.textContent = "Exportar hacia aca";
        }
      });
    } catch (err) {
      toast(err.message, "err");
    }
  }

  function receiverRow(player) {
    return `
      <button class="receiver" data-uuid="${esc(player.uuid)}" data-name="${esc(player.name)}"
              data-search="${esc(String(player.name).toLowerCase())}">
        ${headTag(player)}
        <div style="flex:1;min-width:0">
          <div class="r-name">${esc(player.name)}</div>
          <div class="r-meta">${esc(player.type_label)} · ${hours(player.playtime_ms)} · visto ${ago(player.last_seen)}</div>
        </div>
        ${player.online ? '<span class="badge green">En linea</span>' : '<span class="badge">Offline</span>'}
      </button>`;
  }

  /* ------------------------------------------------------------ progress */

  async function openProgress(jobId) {
    if (state.poll) clearInterval(state.poll);
    openModal(`<button class="modal-close" data-close>×</button>
      <div class="modal-body" id="progressBody">
        <span class="eyebrow">MIGRACION EN CURSO</span>
        <h3 style="font-family:var(--display);margin:10px 0 18px">Trabajo ${esc(jobId)}</h3>
        <div class="progress-wrap">
          <div class="ring" id="ring"><b id="ringText">0%</b></div>
          <div class="steps" id="stepList"></div>
        </div>
        <div class="log" id="jobLog">Preparando…</div>
        <div class="modal-actions"><button class="btn ghost" data-close>Cerrar</button></div>
      </div>`);

    const tick = async () => {
      try {
        const job = await api(`/api/jobs/${jobId}`);
        const percent = job.progress || 0;
        const ring = $("#ring");
        if (!ring) return;
        ring.style.background = `conic-gradient(var(--gold) ${percent * 3.6}deg, rgba(255,255,255,0.07) 0deg)`;
        $("#ringText").textContent = `${percent}%`;
        $("#stepList").innerHTML = (job.steps || []).map((step) => `
          <div class="step ${esc(step.state)}">
            <span class="st">${step.state === "OK" ? "✓" : step.state === "FAIL" ? "!" : step.state === "SKIP" ? "–" : ""}</span>
            <div>${esc(step.name)}${step.detail ? `<small>${esc(step.detail)}</small>` : ""}</div>
          </div>`).join("");
        $("#jobLog").textContent = job.log || "Sin registros.";
        $("#jobLog").scrollTop = $("#jobLog").scrollHeight;

        if (job.state !== "RUNNING" && job.state !== "QUEUED") {
          clearInterval(state.poll);
          state.poll = null;
          toast(job.state === "FINISHED" ? "Migracion completada." : "La migracion fallo. Revisa el registro.",
            job.state === "FINISHED" ? "ok" : "err");
          loadPlayers();
          refreshStatus();
        }
      } catch (err) {
        clearInterval(state.poll);
        state.poll = null;
        toast(err.message, "err");
      }
    };
    await tick();
    state.poll = setInterval(tick, 1200);
  }

  /* ------------------------------------------------------------ behavior */

  async function loadBehavior() {
    try {
      const [deaths, susp] = await Promise.all([
        api("/api/deaths?limit=60"),
        api("/api/suspicion")
      ]);
      const deathFeed = $("#deathFeed");
      const list = Array.isArray(deaths) ? deaths : [];
      $("#deathCount").textContent = list.length;
      deathFeed.innerHTML = list.map((d) => `
        <div class="feed-item">
          <div class="feed-icon">☠</div>
          <div class="feed-body">
            <div class="feed-title"><b>${esc(d.name)}</b> <span>· ${esc(causeText(d.cause))}</span></div>
            <div class="feed-meta">
              ${d.killer ? `Asesinado por ${esc(d.killer)}<br>` : ""}
              ${esc(d.world || "?")} · ${Number(d.x || 0).toFixed(0)}, ${Number(d.y || 0).toFixed(0)}, ${Number(d.z || 0).toFixed(0)}
              · ${dateTime(d.at)}
            </div>
          </div>
        </div>`).join("") || '<div class="empty">Sin muertes registradas.</div>';

      const flagged = (susp && susp.players) || [];
      $("#suspCount").textContent = flagged.length;
      const max = Math.max(10, ...flagged.map((f) => Number(f.score || 0)));
      $("#suspFeed").innerHTML = flagged.map((f) => `
        <div class="feed-item" data-uuid="${esc(f.uuid)}" style="cursor:pointer">
          <div class="feed-icon warn">⚠</div>
          <div class="feed-body">
            <div class="feed-title"><b>${esc(f.name || String(f.uuid).slice(0, 8))}</b></div>
            <div class="feed-meta">${f.events} alertas · ultima ${ago(f.at)}</div>
            <div class="score">
              <div class="score-bar"><div class="score-fill" style="width:${Math.min(100, Number(f.score || 0) / max * 100)}%"></div></div>
              <b>${f.score}</b>
            </div>
          </div>
        </div>`).join("") || '<div class="empty">Sin patrones sospechosos.</div>';

      $$("#suspFeed .feed-item[data-uuid]").forEach((node) => {
        node.addEventListener("click", () => openDetail(node.dataset.uuid));
      });
    } catch (err) {
      toast(err.message, "err");
    }
  }

  /* ------------------------------------------------------------ modal & events */

  function openModal(inner) {
    const root = $("#modalRoot");
    root.innerHTML = `<div class="modal-backdrop" data-backdrop><div class="modal">${inner}</div></div>`;
    root.querySelectorAll("[data-close]").forEach((btn) => btn.addEventListener("click", closeModal));
    root.querySelector("[data-backdrop]").addEventListener("click", (event) => {
      if (event.target.dataset.backdrop !== undefined) closeModal();
    });
  }

  function closeModal() {
    stopInventoryWatch();
    $("#modalRoot").innerHTML = "";
  }

  function switchView(view) {
    if (view === state.view) return;
    const apply = () => {
      state.view = view;
      $$(".view").forEach((node) => node.classList.remove("active"));
      $(`#view-${view}`).classList.add("active");
      $$(".nav-btn").forEach((btn) => btn.classList.toggle("active", btn.dataset.view === view));
      $("#viewTitle").textContent = VIEWS[view][0];
      $("#viewSub").textContent = VIEWS[view][1];
      if (view === "behavior") loadBehavior();
      if (view === "players") renderTable();
      if (window.EdenMonitor) window.EdenMonitor.enter(view);
    };
    // Transicion nativa entre vistas. Sin soporte, el cambio es inmediato.
    const reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (document.startViewTransition && !reduce) document.startViewTransition(apply);
    else apply();
  }

  function bind() {
    $("#loginForm").addEventListener("submit", async (event) => {
      event.preventDefault();
      const token = $("#tokenInput").value.trim();
      if (!token) return;
      $("#loginError").textContent = "";
      await tryBoot(token);
    });

    $("#logoutBtn").addEventListener("click", () => logout(false));
    $("#refreshBtn").addEventListener("click", () => {
      loadAll();
      if (window.EdenMonitor) window.EdenMonitor.enter(state.view);
    });

    $$(".nav-btn").forEach((btn) => btn.addEventListener("click", () => switchView(btn.dataset.view)));

    $$("#typeChips .chip").forEach((chip) => {
      chip.addEventListener("click", () => {
        $$("#typeChips .chip").forEach((c) => c.classList.remove("active"));
        chip.classList.add("active");
        state.filter = chip.dataset.type;
        renderPlayers();
      });
    });

    let debounce = null;
    $("#searchInput").addEventListener("input", (event) => {
      state.search = event.target.value;
      clearTimeout(debounce);
      debounce = setTimeout(loadPlayers, 250);
    });

    $("#playerSearch").addEventListener("input", renderTable);

    document.addEventListener("keydown", (event) => {
      if (event.key === "Escape") closeModal();
    });
  }

  document.addEventListener("DOMContentLoaded", () => {
    bind();
    if (state.token) tryBoot(state.token);
  });
})();

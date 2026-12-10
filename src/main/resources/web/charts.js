/* EdenCharts · graficas ligeras en canvas, sin dependencias */
(() => {
  "use strict";

  const ease = (t) => 1 - Math.pow(1 - t, 3);
  const clamp = (v, a, b) => Math.max(a, Math.min(b, v));

  function fit(canvas) {
    const rect = canvas.getBoundingClientRect();
    const w = Math.max(60, rect.width);
    const h = Math.max(40, rect.height);
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(h * dpr)) {
      canvas.width = Math.round(w * dpr);
      canvas.height = Math.round(h * dpr);
    }
    const ctx = canvas.getContext("2d");
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, w, h);
    return { ctx, w, h };
  }

  /** Curva suave por puntos medios. */
  function trace(ctx, pts) {
    if (!pts.length) return;
    ctx.moveTo(pts[0][0], pts[0][1]);
    for (let i = 1; i < pts.length; i++) {
      const p = pts[i];
      const prev = pts[i - 1];
      if (i === 1) {
        ctx.lineTo((prev[0] + p[0]) / 2, (prev[1] + p[1]) / 2);
      } else {
        const mx = (prev[0] + p[0]) / 2;
        const my = (prev[1] + p[1]) / 2;
        ctx.quadraticCurveTo(prev[0], prev[1], mx, my);
      }
    }
    const last = pts[pts.length - 1];
    ctx.lineTo(last[0], last[1]);
  }

  class LineChart {
    constructor(canvas, opts = {}) {
      this.canvas = canvas;
      this.opts = opts;
      this.points = [];
      this.series = [];
      this.values = {};
      this.from = {};
      this.hover = null;
      this.t0 = 0;
      this.raf = null;
      this.animate = true;

      canvas.addEventListener("mousemove", (event) => {
        const rect = canvas.getBoundingClientRect();
        const pad = this.padding();
        const x = event.clientX - rect.left;
        const inner = Math.max(1, rect.width - pad.l - pad.r);
        if (x < pad.l || x > rect.width - pad.r || this.points.length < 2) {
          this.hover = null;
        } else {
          this.hover = Math.round(((x - pad.l) / inner) * (this.points.length - 1));
        }
        this.draw(1);
        if (this.opts.onHover) {
          this.opts.onHover(this.hover, this.points[this.hover], event, this.series);
        }
      });
      canvas.addEventListener("mouseleave", () => {
        this.hover = null;
        this.draw(1);
        if (this.opts.onHover) this.opts.onHover(null, null, null, this.series);
      });
      if (window.ResizeObserver) {
        new ResizeObserver(() => this.draw(1)).observe(canvas.parentElement || canvas);
      }
    }

    padding() {
      return { l: this.opts.left ?? 46, r: 12, t: 16, b: 26 };
    }

    setData(points, series) {
      this.series = series || [];
      this.points = points || [];
      this.from = {};
      for (const s of this.series) {
        this.from[s.key] = (this.values[s.key] || []).slice();
      }
      this.t0 = performance.now();
      this.animate = true;
      this.loop();
    }

    loop() {
      if (this.raf) cancelAnimationFrame(this.raf);
      const step = () => {
        const p = clamp((performance.now() - this.t0) / 480, 0, 1);
        this.draw(ease(p));
        if (p < 1) this.raf = requestAnimationFrame(step);
        else this.raf = null;
      };
      this.raf = requestAnimationFrame(step);
    }

    draw(progress) {
      const { ctx, w, h } = fit(this.canvas);
      const pad = this.padding();
      const innerW = w - pad.l - pad.r;
      const innerH = h - pad.t - pad.b;
      const points = this.points;
      if (points.length < 2) {
        this.values = {};
        ctx.fillStyle = "rgba(154,154,168,0.85)";
        ctx.font = "12px Inter, system-ui, sans-serif";
        ctx.textAlign = "center";
        ctx.fillText(this.opts.empty || "Recolectando datos…", w / 2, h / 2);
        return;
      }

      // Escala vertical
      let max = this.opts.max;
      if (!max) {
        max = 0;
        for (const s of this.series) {
          for (const p of points) max = Math.max(max, Number(p[s.key]) || 0);
        }
        max = max <= 0 ? 1 : max * 1.18;
        if (this.opts.suggested && max < this.opts.suggested) max = this.opts.suggested;
      }
      const min = this.opts.min ?? 0;
      const span = Math.max(0.0001, max - min);
      const yOf = (v) => pad.t + innerH - (clamp(v, min, max) - min) / span * innerH;
      const xOf = (i) => pad.l + (i / (points.length - 1)) * innerW;

      // Rejilla
      ctx.save();
      ctx.strokeStyle = "rgba(255,255,255,0.055)";
      ctx.fillStyle = "rgba(154,154,168,0.75)";
      ctx.font = "10px Inter, system-ui, sans-serif";
      ctx.textAlign = "right";
      ctx.textBaseline = "middle";
      ctx.lineWidth = 1;
      const ticks = 4;
      for (let i = 0; i <= ticks; i++) {
        const value = min + (span / ticks) * i;
        const y = Math.round(yOf(value)) + 0.5;
        ctx.beginPath();
        ctx.moveTo(pad.l, y);
        ctx.lineTo(w - pad.r, y);
        ctx.stroke();
        ctx.fillText(this.opts.format ? this.opts.format(value) : String(Math.round(value)), pad.l - 8, y);
      }
      ctx.textAlign = "left";
      ctx.textBaseline = "alphabetic";
      const stamps = [0, Math.floor(points.length / 2), points.length - 1];
      for (const i of stamps) {
        const label = this.opts.timeFormat ? this.opts.timeFormat(points[i].at) : "";
        const x = xOf(i);
        ctx.textAlign = i === 0 ? "left" : i === points.length - 1 ? "right" : "center";
        ctx.fillText(label, x, h - 7);
      }
      ctx.restore();

      // Series
      const next = {};
      for (const s of this.series) {
        const target = points.map((p) => Number(p[s.key]) || 0);
        const start = this.from[s.key];
        const aligned = start && start.length === target.length ? start : target;
        const values = target.map((v, i) => aligned[i] + (v - aligned[i]) * progress);
        next[s.key] = values;

        const pts = values.map((v, i) => [xOf(i), yOf(v)]);
        const color = s.color || "#ffb300";

        if (s.fill !== false) {
          const gradient = ctx.createLinearGradient(0, pad.t, 0, pad.t + innerH);
          gradient.addColorStop(0, hexA(color, 0.22));
          gradient.addColorStop(1, hexA(color, 0));
          ctx.beginPath();
          trace(ctx, pts);
          ctx.lineTo(pts[pts.length - 1][0], pad.t + innerH);
          ctx.lineTo(pts[0][0], pad.t + innerH);
          ctx.closePath();
          ctx.fillStyle = gradient;
          ctx.fill();
        }

        ctx.beginPath();
        trace(ctx, pts);
        ctx.strokeStyle = color;
        ctx.lineWidth = s.width || 2;
        ctx.lineJoin = "round";
        ctx.lineCap = "round";
        if (s.dashed) ctx.setLineDash([5, 4]);
        ctx.shadowColor = hexA(color, 0.5);
        ctx.shadowBlur = 8;
        ctx.stroke();
        ctx.shadowBlur = 0;
        ctx.setLineDash([]);

        const last = pts[pts.length - 1];
        ctx.beginPath();
        ctx.arc(last[0], last[1], s.dashed ? 2 : 3, 0, Math.PI * 2);
        ctx.fillStyle = color;
        ctx.fill();
        if (!s.dashed) {
          ctx.beginPath();
          ctx.arc(last[0], last[1], 7, 0, Math.PI * 2);
          ctx.fillStyle = hexA(color, 0.16);
          ctx.fill();
        }
      }
      this.values = next;

      // Cruz del puntero
      if (this.hover != null && points[this.hover]) {
        const x = xOf(this.hover);
        ctx.beginPath();
        ctx.moveTo(x, pad.t);
        ctx.lineTo(x, pad.t + innerH);
        ctx.strokeStyle = "rgba(255,255,255,0.22)";
        ctx.lineWidth = 1;
        ctx.stroke();
        for (const s of this.series) {
          const v = (next[s.key] || [])[this.hover];
          if (v == null) continue;
          ctx.beginPath();
          ctx.arc(x, yOf(v), 3.5, 0, Math.PI * 2);
          ctx.fillStyle = "#0b0b10";
          ctx.fill();
          ctx.lineWidth = 2;
          ctx.strokeStyle = s.color || "#ffb300";
          ctx.stroke();
        }
      }
    }
  }

  function hexA(hex, alpha) {
    const clean = String(hex).replace("#", "");
    const full = clean.length === 3 ? clean.split("").map((c) => c + c).join("") : clean;
    const num = parseInt(full, 16);
    if (Number.isNaN(num)) return `rgba(255,179,0,${alpha})`;
    const r = (num >> 16) & 255;
    const g = (num >> 8) & 255;
    const b = num & 255;
    return `rgba(${r},${g},${b},${alpha})`;
  }

  function sparkline(canvas, values, opts = {}) {
    const { ctx, w, h } = fit(canvas);
    const list = (values || []).map((v) => Number(v) || 0);
    if (list.length < 2) return;
    const max = Math.max(...list) * 1.12 || 1;
    const min = opts.min ?? 0;
    const span = Math.max(0.0001, max - min);
    const pad = 3;
    const pts = list.map((v, i) => [
      pad + (i / (list.length - 1)) * (w - pad * 2),
      pad + (h - pad * 2) - ((clamp(v, min, max) - min) / span) * (h - pad * 2)
    ]);
    const color = opts.color || "#ffb300";
    const gradient = ctx.createLinearGradient(0, 0, 0, h);
    gradient.addColorStop(0, hexA(color, 0.34));
    gradient.addColorStop(1, hexA(color, 0));
    ctx.beginPath();
    trace(ctx, pts);
    ctx.lineTo(pts[pts.length - 1][0], h);
    ctx.lineTo(pts[0][0], h);
    ctx.closePath();
    ctx.fillStyle = gradient;
    ctx.fill();
    ctx.beginPath();
    trace(ctx, pts);
    ctx.strokeStyle = color;
    ctx.lineWidth = 1.8;
    ctx.lineJoin = "round";
    ctx.shadowColor = hexA(color, 0.45);
    ctx.shadowBlur = 6;
    ctx.stroke();
    const last = pts[pts.length - 1];
    ctx.beginPath();
    ctx.arc(last[0], last[1], 2.6, 0, Math.PI * 2);
    ctx.fillStyle = color;
    ctx.fill();
  }

  window.EdenCharts = { LineChart, sparkline };
})();

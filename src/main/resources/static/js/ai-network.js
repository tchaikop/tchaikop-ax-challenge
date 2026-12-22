/* Tchaikop.AX — 실시간 AI 에이전트 노드 네트워크 (2페이지 /curriculum 용, 무료 GitHub API + 10분 캐시) */
(function () {
  const ROOT_ID = "ai-network-root";
  const CACHE_KEY = "tchaikop_ai_net_v1";
  const CACHE_TTL_MS = 10 * 60 * 1000;

  function loadCache() {
    try {
      const raw = localStorage.getItem(CACHE_KEY);
      if (!raw) return null;
      const parsed = JSON.parse(raw);
      if (Date.now() - parsed.ts > CACHE_TTL_MS) return null;
      return parsed.data;
    } catch (_) {
      return null;
    }
  }

  function saveCache(data) {
    try {
      localStorage.setItem(CACHE_KEY, JSON.stringify({ ts: Date.now(), data }));
    } catch (_) {}
  }

  function init() {
    const root = document.getElementById(ROOT_ID);
    if (!root) return;

    root.innerHTML = `
      <div class="an-card" aria-label="실시간 AI 에이전트 노드 네트워크">
        <canvas class="an-canvas" width="360" height="460"></canvas>
        <div class="an-caption">
          <span class="an-label"><i class="an-dot"></i>AI AGENT · RAG · LIVE</span>
          <span class="an-metrics" id="an-metrics">SYNCING...</span>
        </div>
      </div>
    `;

    const metricsEl = root.querySelector("#an-metrics");
    const canvas = root.querySelector(".an-canvas");
    const ctx = canvas ? canvas.getContext("2d") : null;

    let pulseSpeed = 1.0;

    function applyMetrics(data, isFallback) {
      if (!data) return;
      const agents = data.agents || 0;
      const rag = data.rag || 0;
      if (metricsEl) {
        const aTxt = agents > 0 ? agents.toLocaleString() : "-";
        const rTxt = rag > 0 ? rag.toLocaleString() : "-";
        metricsEl.textContent = isFallback
          ? "AGENT · RAG · CACHED"
          : `AGENT ${aTxt} · RAG ${rTxt}`;
      }
      pulseSpeed = Math.min(2.2, Math.max(0.85, 0.9 + ((agents + rag) % 1000) / 1000));
    }

    const cached = loadCache();
    if (cached) {
      applyMetrics(cached, false);
    } else {
      Promise.all([
        fetch("https://api.github.com/search/repositories?q=topic:ai-agent&per_page=1").then((r) => (r.ok ? r.json() : null)),
        fetch("https://api.github.com/search/repositories?q=topic:rag&per_page=1").then((r) => (r.ok ? r.json() : null))
      ])
        .then(([aData, rData]) => {
          const payload = {
            agents: aData && typeof aData.total_count === "number" ? aData.total_count : 0,
            rag: rData && typeof rData.total_count === "number" ? rData.total_count : 0
          };
          if (payload.agents > 0 || payload.rag > 0) {
            saveCache(payload);
            applyMetrics(payload, false);
          } else {
            applyMetrics({ agents: 0, rag: 0 }, true);
          }
        })
        .catch(() => applyMetrics({ agents: 0, rag: 0 }, true));
    }

    if (!ctx) return;

    const w = canvas.width;
    const h = canvas.height;
    const nodes = Array.from({ length: 18 }, (_, i) => {
      const angle = (i / 18) * Math.PI * 2;
      const ring = i % 3 === 0 ? 0.18 : i % 3 === 1 ? 0.34 : 0.44;
      return {
        x: w * 0.5 + Math.cos(angle) * w * ring,
        y: h * 0.47 + Math.sin(angle) * h * (ring * 0.85),
        vx: (Math.random() - 0.5) * 0.35,
        vy: (Math.random() - 0.5) * 0.35,
        r: i === 0 ? 6 : i % 4 === 0 ? 4.4 : 3.2
      };
    });

    let tick = 0;
    function draw() {
      tick += 0.016 * pulseSpeed;
      ctx.clearRect(0, 0, w, h);

      const bgGrad = ctx.createRadialGradient(w * 0.5, h * 0.46, 20, w * 0.5, h * 0.46, w * 0.72);
      bgGrad.addColorStop(0, "#102145");
      bgGrad.addColorStop(1, "#090f1f");
      ctx.fillStyle = bgGrad;
      ctx.fillRect(0, 0, w, h);

      for (let i = 0; i < nodes.length; i++) {
        const n = nodes[i];
        n.x += n.vx * pulseSpeed;
        n.y += n.vy * pulseSpeed;
        if (n.x < 28 || n.x > w - 28) n.vx *= -1;
        if (n.y < 36 || n.y > h - 68) n.vy *= -1;
      }

      for (let i = 0; i < nodes.length; i++) {
        for (let j = i + 1; j < nodes.length; j++) {
          const dx = nodes[i].x - nodes[j].x;
          const dy = nodes[i].y - nodes[j].y;
          const dist = Math.hypot(dx, dy);
          if (dist < 118) {
            const alpha = (1 - dist / 118) * 0.42;
            ctx.strokeStyle = `rgba(96, 165, 250, ${alpha.toFixed(3)})`;
            ctx.lineWidth = 1;
            ctx.beginPath();
            ctx.moveTo(nodes[i].x, nodes[i].y);
            ctx.lineTo(nodes[j].x, nodes[j].y);
            ctx.stroke();

            if ((i + j) % 5 === 0) {
              const p = (tick * 0.7 + i * 0.23 + j * 0.11) % 1;
              const px = nodes[i].x + (nodes[j].x - nodes[i].x) * p;
              const py = nodes[i].y + (nodes[j].y - nodes[i].y) * p;
              ctx.fillStyle = "rgba(191, 219, 254, 0.95)";
              ctx.beginPath();
              ctx.arc(px, py, 2, 0, Math.PI * 2);
              ctx.fill();
            }
          }
        }
      }

      for (let i = 0; i < nodes.length; i++) {
        const n = nodes[i];
        const glow = 0.65 + 0.35 * Math.sin(tick * 2.2 + i);
        ctx.fillStyle = `rgba(59, 130, 246, ${(0.22 * glow).toFixed(3)})`;
        ctx.beginPath();
        ctx.arc(n.x, n.y, n.r * 2.4, 0, Math.PI * 2);
        ctx.fill();

        ctx.fillStyle = i % 3 === 0 ? "#dbeafe" : "#60a5fa";
        ctx.beginPath();
        ctx.arc(n.x, n.y, n.r, 0, Math.PI * 2);
        ctx.fill();
      }

      // 중앙 AI 코어 링
      ctx.strokeStyle = `rgba(147, 197, 253, ${(0.28 + 0.14 * Math.sin(tick * 1.6)).toFixed(3)})`;
      ctx.lineWidth = 1.2;
      ctx.beginPath();
      ctx.arc(w * 0.5, h * 0.46, 36 + Math.sin(tick * 1.4) * 3, 0, Math.PI * 2);
      ctx.stroke();

      ctx.fillStyle = "rgba(226, 232, 240, 0.92)";
      ctx.font = "700 13px system-ui, -apple-system, sans-serif";
      ctx.textAlign = "center";
      ctx.textBaseline = "middle";
      ctx.fillText("AI", w * 0.5, h * 0.46);

      requestAnimationFrame(draw);
    }
    requestAnimationFrame(draw);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();

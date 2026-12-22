/* Tchaikop.AX — 실시간 학습 진도 체크 현황표 (1:1 정사각형, 무료 GitHub API + 10분 캐시) */
(function () {
  const ROOT_ID = "lab-pulse-root";
  const REPO_URL = "https://api.github.com/repos/tchaikop/tchaikop-ax-challenge";
  const CACHE_KEY = "tchaikop_lab_pulse_v1";
  const CACHE_TTL_MS = 10 * 60 * 1000;

  // 필요 시 여기 숫자만 바꾸면 진도율이 바로 갱신됩니다.
  const TOTAL_WEEKS = 28;
  const CURRENT_WEEK = 14;

  function formatRelativeDate(iso) {
    if (!iso) return "최근";
    const diffMs = Date.now() - new Date(iso).getTime();
    const min = Math.floor(diffMs / 60000);
    if (min < 1) return "방금 전";
    if (min < 60) return `${min}분 전`;
    const hr = Math.floor(min / 60);
    if (hr < 24) return `${hr}시간 전`;
    const day = Math.floor(hr / 24);
    return `${day}일 전`;
  }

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

    const pct = Math.max(0, Math.min(100, Math.round((CURRENT_WEEK / TOTAL_WEEKS) * 100)));

    root.innerHTML = `
      <div class="lp-card" aria-label="실시간 학습 진도 체크 현황표">
        <div class="lp-head">
          <span class="lp-title">실시간 학습 진도 체크 현황표</span>
          <span class="lp-live"><i class="lp-dot"></i>LIVE</span>
        </div>
        <div class="lp-scope-wrap">
          <canvas class="lp-canvas" width="320" height="140"></canvas>
        </div>
        <div class="lp-meta">
          <div class="lp-progress-row">
            <span class="lp-label">${CURRENT_WEEK} / ${TOTAL_WEEKS}주차 진행 중</span>
            <strong class="lp-pct">${pct}%</strong>
          </div>
          <div class="lp-bar"><span class="lp-bar-fill" style="width:${pct}%"></span></div>
          <div class="lp-foot">
            <span id="lp-updated">GitHub 확인 중...</span>
            <span id="lp-stats">tchaikop-ax-challenge</span>
          </div>
        </div>
      </div>
    `;

    const updatedEl = root.querySelector("#lp-updated");
    const statsEl = root.querySelector("#lp-stats");
    const canvas = root.querySelector(".lp-canvas");
    const ctx = canvas ? canvas.getContext("2d") : null;

    function applyRepo(data, isFallback) {
      if (!data) return;
      if (updatedEl) {
        updatedEl.textContent = isFallback
          ? "로컬 상태 표시"
          : `최근 반영 · ${formatRelativeDate(data.pushed_at)}`;
      }
      if (statsEl) {
        const stars = typeof data.stargazers_count === "number" ? data.stargazers_count : 0;
        const forks = typeof data.forks_count === "number" ? data.forks_count : 0;
        statsEl.textContent = `★ ${stars} · Fork ${forks}`;
      }
    }

    const cached = loadCache();
    if (cached) {
      applyRepo(cached, false);
    } else {
      fetch(REPO_URL)
        .then((res) => (res.ok ? res.json() : Promise.reject(new Error("HTTP"))))
        .then((data) => {
          saveCache({
            pushed_at: data.pushed_at,
            stargazers_count: data.stargazers_count,
            forks_count: data.forks_count
          });
          applyRepo(data, false);
        })
        .catch(() => {
          applyRepo({ pushed_at: null, stargazers_count: 0, forks_count: 0 }, true);
        });
    }

    if (ctx) {
      let phase = 0;
      function drawWave() {
        const w = canvas.width;
        const h = canvas.height;
        const mid = h / 2;
        const isDark = document.documentElement.getAttribute("data-theme") === "dark";

        ctx.clearRect(0, 0, w, h);

        ctx.strokeStyle = isDark ? "rgba(148,163,184,0.16)" : "rgba(15,23,42,0.07)";
        ctx.lineWidth = 1;
        for (let gx = 32; gx < w; gx += 32) {
          ctx.beginPath();
          ctx.moveTo(gx, 0);
          ctx.lineTo(gx, h);
          ctx.stroke();
        }
        for (let gy = 28; gy < h; gy += 28) {
          ctx.beginPath();
          ctx.moveTo(0, gy);
          ctx.lineTo(w, gy);
          ctx.stroke();
        }

        ctx.beginPath();
        ctx.lineWidth = 2.4;
        ctx.strokeStyle = isDark ? "#3b82f6" : "#0047ff";
        for (let x = 0; x <= w; x += 2) {
          const t = (x + phase) % 160;
          let y = 0;
          if (t > 55 && t < 66) y = -10 * Math.sin(((t - 55) / 11) * Math.PI);
          else if (t >= 66 && t < 74) y = 14 * Math.sin(((t - 66) / 8) * Math.PI);
          else if (t >= 74 && t < 84) y = -40 * Math.sin(((t - 74) / 10) * Math.PI);
          else if (t >= 84 && t < 93) y = 26 * Math.sin(((t - 84) / 9) * Math.PI);
          else if (t >= 93 && t < 106) y = -8 * Math.sin(((t - 93) / 13) * Math.PI);
          else y = Math.sin((x + phase) * 0.04) * 1.6;

          if (x === 0) ctx.moveTo(x, mid + y);
          else ctx.lineTo(x, mid + y);
        }
        ctx.stroke();

        phase += 1.4;
        requestAnimationFrame(drawWave);
      }
      requestAnimationFrame(drawWave);
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();

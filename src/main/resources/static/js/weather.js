(() => {
  const DEFAULT_LOC = { lat: 37.6584, lon: 126.77, name: "고양시 일산동구" };
  const CACHE_KEY = "tchaikop_wx_v1";
  const CACHE_TTL = 15 * 60 * 1000;
  const DAYS = ["일", "월", "화", "수", "목", "금", "토"];

  const root = document.getElementById("weather-compact");
  if (!root) return;

  let currentMode = "temp";
  let lastData = null;

  const WMO = (code) => {
    if (code === 0) return { label: "맑음", icon: "☀️" };
    if ([1, 2].includes(code)) return { label: "구름 조금", icon: "🌤️" };
    if (code === 3) return { label: "흐림", icon: "☁️" };
    if ([45, 48].includes(code)) return { label: "안개", icon: "🌫️" };
    if ([51, 53, 55, 61, 63, 65, 80, 81, 82].includes(code)) return { label: "비", icon: "🌧️" };
    if ([71, 73, 75, 77, 85, 86].includes(code)) return { label: "눈", icon: "❄️" };
    if ([95, 96, 99].includes(code)) return { label: "뇌우", icon: "⛈️" };
    return { label: "맑음", icon: "🌤️" };
  };

  function readCache(lat, lon) {
    try {
      const raw = localStorage.getItem(CACHE_KEY);
      if (!raw) return null;
      const obj = JSON.parse(raw);
      if (Date.now() - obj.ts > CACHE_TTL) return null;
      if (Math.abs(obj.lat - lat) > 0.05 || Math.abs(obj.lon - lon) > 0.05) return null;
      return obj.data;
    } catch {
      return null;
    }
  }

  function writeCache(lat, lon, data) {
    try {
      localStorage.setItem(CACHE_KEY, JSON.stringify({ ts: Date.now(), lat, lon, data }));
    } catch {}
  }

  async function reverseGeocode(lat, lon) {
    try {
      const url = `https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=${lat}&longitude=${lon}&localityLanguage=ko`;
      const res = await fetch(url);
      if (!res.ok) return null;
      const j = await res.json();
      const parts = [j.city || j.principalSubdivision, j.locality].filter(Boolean);
      return parts.length ? [...new Set(parts)].join(" ") : null;
    } catch {
      return null;
    }
  }

  async function fetchWeather(lat, lon, nameHint) {
    const cached = readCache(lat, lon);
    if (cached) {
      lastData = cached;
      render();
      return;
    }
    const url =
      `https://api.open-meteo.com/v1/forecast?latitude=${lat}&longitude=${lon}` +
      `&current=temperature_2m,relative_humidity_2m,precipitation_probability,weather_code,wind_speed_10m` +
      `&hourly=temperature_2m,precipitation_probability,wind_speed_10m` +
      `&daily=weather_code,temperature_2m_max,temperature_2m_min` +
      `&wind_speed_unit=ms&timezone=Asia%2FSeoul&forecast_days=5`;

    const res = await fetch(url);
    if (!res.ok) throw new Error("weather fetch failed");
    const raw = await res.json();
    const resolvedName = nameHint || (await reverseGeocode(lat, lon)) || DEFAULT_LOC.name;

    const nowIdx = Math.max(0, raw.hourly.time.findIndex((t) => t >= raw.current.time.slice(0, 13)));
    const slice = (arr) => arr.slice(nowIdx, nowIdx + 12).filter((_, i) => i % 2 === 0).slice(0, 6);

    const data = {
      name: resolvedName,
      temp: Math.round(raw.current.temperature_2m),
      humidity: Math.round(raw.current.relative_humidity_2m),
      precip: Math.round(raw.current.precipitation_probability ?? 0),
      wind: Number(raw.current.wind_speed_10m).toFixed(1),
      code: raw.current.weather_code,
      updated: raw.current.time.slice(11, 16),
      times: slice(raw.hourly.time).map((t) => t.slice(11, 13) + "시"),
      hourlyTemp: slice(raw.hourly.temperature_2m).map(Math.round),
      hourlyPrecip: slice(raw.hourly.precipitation_probability).map((v) => Math.round(v ?? 0)),
      hourlyWind: slice(raw.hourly.wind_speed_10m).map((v) => Number((v ?? 0).toFixed(1))),
      daily: raw.daily.time.map((d, i) => ({
        day: DAYS[new Date(d + "T00:00:00").getDay()],
        code: raw.daily.weather_code[i],
        max: Math.round(raw.daily.temperature_2m_max[i]),
        min: Math.round(raw.daily.temperature_2m_min[i])
      }))
    };

    writeCache(lat, lon, data);
    lastData = data;
    render();
  }

  function buildChart(values, times, color, unit) {
    const w = 320, h = 58, px = 22, top = 16, bot = 16;
    const min = Math.min(...values);
    const max = Math.max(...values);
    const span = max - min || 1;
    const pts = values.map((v, i) => {
      const x = px + (i * (w - px * 2)) / (values.length - 1 || 1);
      const y = top + (1 - (v - min) / span) * (h - top - bot);
      return { x, y, v, t: times[i] };
    });

    const line = pts.map((p, i) => `${i === 0 ? "M" : "L"}${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(" ");
    const area = `${line} L${pts[pts.length - 1].x.toFixed(1)},${h - bot + 4} L${pts[0].x.toFixed(1)},${h - bot + 4} Z`;

    return `
      <svg viewBox="0 0 ${w} ${h}" class="wx-svg" aria-hidden="true">
        <path d="${area}" fill="${color}" fill-opacity="0.14"></path>
        <path d="${line}" fill="none" stroke="${color}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"></path>
        ${pts.map((p) => `
          <text x="${p.x.toFixed(1)}" y="${(p.y - 5).toFixed(1)}" text-anchor="middle" class="wx-val">${p.v}${unit}</text>
          <text x="${p.x.toFixed(1)}" y="${h - 2}" text-anchor="middle" class="wx-time">${p.t}</text>
        `).join("")}
      </svg>
    `;
  }

  function render() {
    if (!lastData) return;
    const info = WMO(lastData.code);
    const cfg =
      currentMode === "precip"
        ? { vals: lastData.hourlyPrecip, color: "#3b82f6", unit: "%" }
        : currentMode === "wind"
          ? { vals: lastData.hourlyWind, color: "#10b981", unit: "" }
          : { vals: lastData.hourlyTemp, color: "#f5b800", unit: "°" };

    root.querySelector("[data-wx-loc]").textContent = lastData.name;
    root.querySelector("[data-wx-icon]").textContent = info.icon;
    root.querySelector("[data-wx-temp]").textContent = `${lastData.temp}°C`;
    root.querySelector("[data-wx-meta]").textContent =
      `${info.label} · 강수 ${lastData.precip}% · 습도 ${lastData.humidity}% · 바람 ${lastData.wind}m/s · ${lastData.updated}`;
    root.querySelector("[data-wx-chart]").innerHTML = buildChart(cfg.vals, lastData.times, cfg.color, cfg.unit);
    root.querySelector("[data-wx-daily]").innerHTML = lastData.daily
      .map(
        (d, i) => `
        <div class="wx-day ${i === 0 ? "is-today" : ""}">
          <span class="wx-day-name">${i === 0 ? "오늘" : d.day}</span>
          <span class="wx-day-icon">${WMO(d.code).icon}</span>
          <span class="wx-day-t">${d.max}° <em>${d.min}°</em></span>
        </div>`
      )
      .join("");

    root.querySelectorAll("[data-wx-tab]").forEach((btn) => {
      btn.classList.toggle("is-active", btn.dataset.wxTab === currentMode);
    });
  }

  root.addEventListener("click", (e) => {
    const tab = e.target.closest("[data-wx-tab]");
    if (tab) {
      currentMode = tab.dataset.wxTab;
      render();
      return;
    }
    const locBtn = e.target.closest("[data-wx-geo]");
    if (locBtn && navigator.geolocation) {
      locBtn.textContent = "확인 중…";
      navigator.geolocation.getCurrentPosition(
        async (pos) => {
          try {
            localStorage.removeItem(CACHE_KEY);
            await fetchWeather(pos.coords.latitude, pos.coords.longitude, null);
          } catch {}
          locBtn.textContent = "내 위치";
        },
        () => {
          locBtn.textContent = "위치 허용 필요";
          setTimeout(() => (locBtn.textContent = "정확한 위치 사용"), 2000);
        },
        { enableHighAccuracy: false, timeout: 7000 }
      );
    }
  });

  fetchWeather(DEFAULT_LOC.lat, DEFAULT_LOC.lon, DEFAULT_LOC.name).catch(() => {
    const meta = root.querySelector("[data-wx-meta]");
    if (meta) meta.textContent = "날씨 정보를 불러오지 못했습니다.";
  });
})();

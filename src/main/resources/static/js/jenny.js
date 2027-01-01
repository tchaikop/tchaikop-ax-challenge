/* Tchaikop.AX — 비서 제니 리셉션 위젯 v2.5 (전송/마이크 분리 + 엔터 전송 + 로그인 상태 전달) */
(function () {
  const POSE_INTERVAL_MS = 4000;
  const CHAT_TIMEOUT_MS = 30000;
  const YOUTUBE_URL = "https://www.youtube.com/@TchaikopJenny";

  const POSES = [
    "https://cdn.jsdelivr.net/gh/tchaikop/tchaikop-ax-challenge@master/src/main/resources/static/img/jenny/pose1.gif",
    "https://cdn.jsdelivr.net/gh/tchaikop/tchaikop-ax-challenge@master/src/main/resources/static/img/jenny/pose2.gif",
    "https://cdn.jsdelivr.net/gh/tchaikop/tchaikop-ax-challenge@master/src/main/resources/static/img/jenny/pose3.gif",
    "https://cdn.jsdelivr.net/gh/tchaikop/tchaikop-ax-challenge@master/src/main/resources/static/img/jenny/pose4.gif"
  ];

  const MENUS = [
    { key: "home", label: "홈", href: "/" },
    { key: "footprint", label: "발자취", href: "/footprint" },
    { key: "curriculum", label: "과정 소개", href: "/curriculum" },
    { key: "roadmap", label: "5개년 계획", href: "/roadmap" },
    { key: "notice", label: "공지사항", href: "/question/list?board=notice" },
    { key: "free", label: "자유게시판", href: "/question/list?board=free" },
    { key: "youtube", label: "유튜브", href: YOUTUBE_URL, external: true },
    { key: "chat", label: "비서와 직접 대화", isChat: true }
  ];

  const QUICK_CHIPS = [
    { label: "차이콥은 어떤 분?", prompt: "차이콥은 어떤 분이에요?" },
    { label: "요즘 공부하는 건?", prompt: "요즘 어떤 공부를 하고 계세요?" },
    { label: "5개년 계획 요약", prompt: "향후 5개년 계획을 쉽게 알려 주세요." },
    { label: "자유게시판 가줘", prompt: "자유게시판으로 이동해 주세요." }
  ];

  const WAKE_REPLIES = [
    "네, 여기 있어요! 무엇을 도와드릴까요?",
    "네, 비서 제니예요. 편하게 말씀해 주세요.",
    "네, 부르셨나요? 궁금한 거 먼저 말씀해 주세요."
  ];
  const WAKE_PATTERN = /^(안녕\s*하세요?|안녕|하이|야|저기|여보세요)?\s*(비서\s*)?제니(야|님|씨|아)?[\s!?.,~]*$/;

  const KEY_CLOSED = "tchaikop_jenny_closed";
  const KEY_MUTED = "tchaikop_jenny_muted";
  const KEY_NAV_COUNT = "tchaikop_jenny_nav_count";
  const KEY_HISTORY = "tchaikop_jenny_history";
  const KEY_WEATHER = "tchaikop_jenny_weather";
  const KEY_CHAT_OPEN = "tchaikop_jenny_chat_open";
  const KEY_VISIT_DATE = "tchaikop_jenny_visit_date";
  const KEY_CHAT_POS = "tchaikop_jenny_chat_pos";
  const MAX_HISTORY = 6;

  function safeGet(storage, key) {
    try { return storage.getItem(key); } catch (_) { return null; }
  }
  function safeSet(storage, key, val) {
    try { storage.setItem(key, val); } catch (_) {}
  }

  function injectExtraStyles() {
    if (document.getElementById("jenny-v2-extra-style")) return;
    const style = document.createElement("style");
    style.id = "jenny-v2-extra-style";
    style.textContent = `
      .jenny-chat-panel {
        position: fixed !important;
        left: 20px;
        bottom: 20px;
        right: auto;
        top: auto;
        transform: none !important;
        z-index: 1050 !important;
        touch-action: none;
      }
      .jenny-chat-head {
        cursor: grab;
        user-select: none;
        -webkit-user-select: none;
        touch-action: none;
      }
      .jenny-chat-head:active {
        cursor: grabbing;
      }
      .jenny-drag-hint {
        font-size: 10px;
        font-weight: 500;
        color: #64748b;
        margin-left: 6px;
      }
      .jenny-head-actions {
        display: inline-flex;
        align-items: center;
        gap: 6px;
      }
      .jenny-reset-btn {
        font-size: 11px;
        font-weight: 600;
        padding: 3px 8px;
        border-radius: 999px;
        border: 1px solid rgba(148, 163, 184, 0.5);
        background: transparent;
        color: inherit;
        cursor: pointer;
        white-space: nowrap;
        line-height: 1.2;
      }
      .jenny-reset-btn:hover {
        background: rgba(0, 71, 255, 0.1);
        border-color: #0047ff;
      }
      .jenny-chips {
        display: flex;
        flex-wrap: wrap;
        gap: 5px;
        padding: 6px 10px 4px;
        border-top: 1px solid rgba(148, 163, 184, 0.25);
        background: rgba(248, 250, 252, 0.7);
      }
      .jenny-chip {
        font-size: 11.5px;
        font-weight: 600;
        padding: 4px 9px;
        border-radius: 999px;
        border: 1px solid #cbd5e1;
        background: #ffffff;
        color: #1e293b;
        cursor: pointer;
        white-space: nowrap;
        line-height: 1.25;
        transition: background 0.15s, border-color 0.15s;
      }
      .jenny-chip:hover {
        background: #dbeafe;
        border-color: #0047ff;
        color: #0047ff;
      }
      .jenny-chat-input-row {
        display: flex;
        align-items: center;
        gap: 6px;
      }
      .jenny-chat-input-row .jenny-chat-input {
        flex: 1 1 auto;
        min-width: 0;
      }
      .jenny-send-btn,
      .jenny-chat-input-row .jenny-mic-btn {
        flex: 0 0 36px;
        width: 36px;
        height: 36px;
        padding: 0;
        border-radius: 8px;
        display: inline-flex;
        align-items: center;
        justify-content: center;
        cursor: pointer;
        font-size: 16px;
        font-weight: 700;
        line-height: 1;
        transition: background 0.15s, border-color 0.15s, transform 0.1s;
      }
      .jenny-send-btn {
        border: 1px solid #0047ff;
        background: #0047ff;
        color: #ffffff;
      }
      .jenny-send-btn:hover {
        background: #0039cc;
        border-color: #0039cc;
      }
      .jenny-send-btn:active {
        transform: scale(0.95);
      }
      .jenny-chat-input-row .jenny-mic-btn {
        border: 1px solid #cbd5e1;
        background: #f1f5f9;
        color: #1e293b;
      }
      .jenny-chat-input-row .jenny-mic-btn:hover {
        background: #e2e8f0;
        border-color: #94a3b8;
      }
      .jenny-mic-btn.is-listening {
        background: #ef4444 !important;
        color: #ffffff !important;
        border-color: #ef4444 !important;
      }
      body.dark-mode .jenny-drag-hint,
      [data-theme="dark"] .jenny-drag-hint {
        color: #94a3b8;
      }
      body.dark-mode .jenny-chips,
      [data-theme="dark"] .jenny-chips {
        background: rgba(15, 23, 42, 0.75);
        border-top-color: rgba(100, 116, 139, 0.35);
      }
      body.dark-mode .jenny-chip,
      [data-theme="dark"] .jenny-chip {
        background: #1e293b;
        border-color: #475569;
        color: #f1f5f9;
      }
      body.dark-mode .jenny-chip:hover,
      [data-theme="dark"] .jenny-chip:hover {
        background: #1e3a8a;
        border-color: #60a5fa;
        color: #ffffff;
      }
      body.dark-mode .jenny-chat-input-row .jenny-mic-btn,
      [data-theme="dark"] .jenny-chat-input-row .jenny-mic-btn {
        background: #1e293b;
        border-color: #475569;
        color: #f1f5f9;
      }
      body.dark-mode .jenny-chat-input-row .jenny-mic-btn:hover,
      [data-theme="dark"] .jenny-chat-input-row .jenny-mic-btn:hover {
        background: #334155;
        border-color: #64748b;
      }
      @media (max-width: 480px) {
        .jenny-chips {
          padding: 5px 8px 3px;
          gap: 4px;
        }
        .jenny-chip {
          font-size: 11px;
          padding: 4px 8px;
        }
      }
    `;
    document.head.appendChild(style);
  }

  function todayStr() {
    const d = new Date();
    const y = d.getFullYear();
    const m = String(d.getMonth() + 1).padStart(2, "0");
    const day = String(d.getDate()).padStart(2, "0");
    return `${y}-${m}-${day}`;
  }

  function loadHistory() {
    try {
      const raw = safeGet(sessionStorage, KEY_HISTORY);
      if (!raw) return [];
      const arr = JSON.parse(raw);
      return Array.isArray(arr) ? arr.slice(-MAX_HISTORY) : [];
    } catch (_) {
      return [];
    }
  }

  function saveHistory(arr) {
    try {
      safeSet(sessionStorage, KEY_HISTORY, JSON.stringify(arr.slice(-MAX_HISTORY)));
    } catch (_) {}
  }

  function clampPosition(panel, left, top) {
    const margin = 8;
    const w = panel.offsetWidth || 310;
    const h = panel.offsetHeight || 360;
    const maxLeft = Math.max(margin, window.innerWidth - w - margin);
    const maxTop = Math.max(margin, window.innerHeight - h - margin);
    return {
      left: Math.min(Math.max(margin, left), maxLeft),
      top: Math.min(Math.max(margin, top), maxTop)
    };
  }

  function applySavedPos(panel) {
    try {
      const raw = safeGet(sessionStorage, KEY_CHAT_POS);
      if (!raw) return;
      const pos = JSON.parse(raw);
      if (typeof pos.left === "number" && typeof pos.top === "number") {
        const clamped = clampPosition(panel, pos.left, pos.top);
        panel.style.left = clamped.left + "px";
        panel.style.top = clamped.top + "px";
        panel.style.right = "auto";
        panel.style.bottom = "auto";
      }
    } catch (_) {}
  }

  function makeDraggable(panel, handle) {
    let dragging = false;
    let startX = 0;
    let startY = 0;
    let originLeft = 0;
    let originTop = 0;

    handle.addEventListener("pointerdown", (e) => {
      if (e.target.closest("button")) return;
      dragging = true;
      const rect = panel.getBoundingClientRect();
      startX = e.clientX;
      startY = e.clientY;
      originLeft = rect.left;
      originTop = rect.top;
      panel.style.left = rect.left + "px";
      panel.style.top = rect.top + "px";
      panel.style.right = "auto";
      panel.style.bottom = "auto";
      try { handle.setPointerCapture(e.pointerId); } catch (_) {}
      e.preventDefault();
    });

    handle.addEventListener("pointermove", (e) => {
      if (!dragging) return;
      const dx = e.clientX - startX;
      const dy = e.clientY - startY;
      const clamped = clampPosition(panel, originLeft + dx, originTop + dy);
      panel.style.left = clamped.left + "px";
      panel.style.top = clamped.top + "px";
    });

    function endDrag(e) {
      if (!dragging) return;
      dragging = false;
      try { handle.releasePointerCapture(e.pointerId); } catch (_) {}
      const rect = panel.getBoundingClientRect();
      safeSet(sessionStorage, KEY_CHAT_POS, JSON.stringify({ left: rect.left, top: rect.top }));
    }

    handle.addEventListener("pointerup", endDrag);
    handle.addEventListener("pointercancel", endDrag);

    window.addEventListener("resize", () => {
      if (!panel.classList.contains("is-open")) return;
      if (panel.style.top) {
        const rect = panel.getBoundingClientRect();
        const clamped = clampPosition(panel, rect.left, rect.top);
        panel.style.left = clamped.left + "px";
        panel.style.top = clamped.top + "px";
      }
    });
  }

  function detectPage() {
    const path = window.location.pathname || "/";
    const qs = window.location.search || "";
    if (path === "/" || path === "/index") return { key: "home", label: "홈", isLanding: true };
    if (path.startsWith("/footprint")) return { key: "footprint", label: "발자취", isLanding: false };
    if (path.startsWith("/curriculum")) return { key: "curriculum", label: "과정 소개", isLanding: false };
    if (path.startsWith("/roadmap")) return { key: "roadmap", label: "5개년 계획", isLanding: false };
    if (path.startsWith("/question/detail")) {
      return { key: "detail", label: "게시글", isLanding: false, isDetail: true };
    }
    if (path.startsWith("/question")) {
      if (qs.includes("board=notice")) return { key: "notice", label: "공지사항", isLanding: false };
      return { key: "free", label: "자유게시판", isLanding: false };
    }
    return { key: "other", label: "차이콥 연구실", isLanding: false };
  }

  function timeGreeting() {
    const h = new Date().getHours();
    if (h >= 5 && h < 11) return "좋은 아침이에요.";
    if (h >= 11 && h < 17) return "편안한 오후네요.";
    if (h >= 17 && h < 22) return "오늘 하루 수고 많으셨어요.";
    return "늦은 시간까지 들러 주셨네요.";
  }

  function captureWeather() {
    try {
      const el = document.querySelector("#weather-widget, .weather-widget, [id*='weather'], [class*='weather']");
      if (el) {
        const text = (el.innerText || el.textContent || "").replace(/\s+/g, " ").trim().slice(0, 120);
        if (text.length >= 2) {
          safeSet(sessionStorage, KEY_WEATHER, text);
          return text;
        }
      }
    } catch (_) {}
    return safeGet(sessionStorage, KEY_WEATHER) || "";
  }

  function extractPageContext(page) {
    let pageTitle = "";
    let pageContent = "";
    if (!page.isDetail) return { pageTitle, pageContent };
    try {
      const titleEl = document.querySelector(".detail-title, .question-title, .post-title, main h1, main h2, h1, h2");
      if (titleEl) {
        pageTitle = (titleEl.innerText || titleEl.textContent || "").replace(/\s+/g, " ").trim().slice(0, 160);
      }
      const bodyEl = document.querySelector(".detail-content, .question-content, .post-content, .card-text, article, main");
      if (bodyEl) {
        pageContent = (bodyEl.innerText || bodyEl.textContent || "").replace(/\s+/g, " ").trim().slice(0, 1000);
      }
    } catch (_) {}
    return { pageTitle, pageContent };
  }

  function buildKeycap(item, activeKey) {
    if (item.external) {
      const a = document.createElement("a");
      a.href = item.href;
      a.target = "_blank";
      a.rel = "noopener noreferrer";
      a.className = "jenny-keycap";
      a.innerHTML = `<span class="jenny-yt-dot"></span>${item.label}`;
      return a;
    }
    if (item.isChat) {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "jenny-keycap is-primary";
      btn.textContent = item.label;
      btn.dataset.action = "chat";
      return btn;
    }
    const a = document.createElement("a");
    a.href = item.href;
    a.className = "jenny-keycap" + (item.key === activeKey ? " is-active" : "");
    a.textContent = item.label;
    return a;
  }

  function init() {
    if (document.getElementById("jenny-widget-root")) return;
    injectExtraStyles();

    const page = detectPage();
    captureWeather();

    const today = todayStr();
    const isFirstToday = safeGet(localStorage, KEY_VISIT_DATE) !== today;
    safeSet(localStorage, KEY_VISIT_DATE, today);

    let isClosed = safeGet(localStorage, KEY_CLOSED) === "1";
    let isMuted = safeGet(localStorage, KEY_MUTED) !== "0";
    let isDocked = !page.isLanding;
    let navCount = parseInt(safeGet(sessionStorage, KEY_NAV_COUNT) || "0", 10);
    if (!page.isLanding) {
      navCount += 1;
      safeSet(sessionStorage, KEY_NAV_COUNT, String(navCount));
    }

    let activeReqId = 0;
    let activeAbort = null;
    let activeTimeout = null;
    let wakeIdx = 0;

    const root = document.createElement("div");
    root.id = "jenny-widget-root";
    const dockSide = navCount % 2 === 1 ? "dock-right" : "dock-left";
    root.className = page.isLanding
      ? "stage-landing"
      : `stage-docked ${dockSide}`;
    if (isClosed) root.classList.add("is-hidden");

    const shell = document.createElement("div");
    shell.className = "jenny-shell";

    const frame = document.createElement("div");
    frame.className = "jenny-frame";

    const img = document.createElement("img");
    img.className = "jenny-pose-img";
    img.src = POSES[0];
    img.alt = "비서 제니";

    const sheen = document.createElement("div");
    sheen.className = "jenny-sheen";

    const topbar = document.createElement("div");
    topbar.className = "jenny-topbar";
    topbar.innerHTML = `
      <span class="jenny-badge">비서 제니</span>
      <span class="jenny-top-actions">
        <button type="button" class="jenny-icon-btn" id="jenny-mute-btn" title="음성 켜기/끄기">${isMuted ? "🔇" : "🔊"}</button>
        <button type="button" class="jenny-icon-btn" id="jenny-close-btn" title="닫기">×</button>
      </span>
    `;

    const subtitle = document.createElement("div");
    subtitle.className = "jenny-subtitle";
    const welcomeText = page.isLanding
      ? (isFirstToday
          ? `${timeGreeting()} 오늘 처음 들러 주셨네요! 차이콥 연구실에 오신 걸 환영해요.`
          : `${timeGreeting()} 다시 오셨네요. 어디로 먼저 안내해 드릴까요?`)
      : `${page.label} 페이지예요. 궁금한 게 있으면 편하게 불러 주세요.`;
    subtitle.textContent = welcomeText;

    frame.appendChild(img);
    frame.appendChild(sheen);
    frame.appendChild(topbar);
    frame.appendChild(subtitle);

    function renderMenus() {
      shell.innerHTML = "";
      if (!isDocked) {
        const leftCol = document.createElement("div");
        leftCol.className = "jenny-menu-col";
        MENUS.slice(0, 4).forEach((m) => leftCol.appendChild(buildKeycap(m, page.key)));

        const rightCol = document.createElement("div");
        rightCol.className = "jenny-menu-col";
        MENUS.slice(4).forEach((m) => rightCol.appendChild(buildKeycap(m, page.key)));

        shell.appendChild(leftCol);
        shell.appendChild(frame);
        shell.appendChild(rightCol);
      } else {
        const sideCol = document.createElement("div");
        sideCol.className = "jenny-menu-col";
        MENUS.forEach((m) => sideCol.appendChild(buildKeycap(m, page.key)));

        shell.appendChild(sideCol);
        shell.appendChild(frame);
      }
      shell.querySelectorAll('[data-action="chat"]').forEach((btn) => {
        btn.addEventListener("click", () => {
          const open = chatPanel.classList.toggle("is-open");
          safeSet(sessionStorage, KEY_CHAT_OPEN, open ? "1" : "0");
          if (open) applySavedPos(chatPanel);
        });
      });
    }

    const reopenBtn = document.createElement("button");
    reopenBtn.type = "button";
    reopenBtn.id = "jenny-reopen-btn";
    reopenBtn.textContent = "비서 제니 열기";

    const chatPanel = document.createElement("div");
    chatPanel.className = "jenny-chat-panel";
    if (!isClosed && safeGet(sessionStorage, KEY_CHAT_OPEN) === "1") {
      chatPanel.classList.add("is-open");
    }
    chatPanel.innerHTML = `
      <div class="jenny-chat-head" id="jenny-chat-drag-handle" title="끌어서 원하는 위치로 이동">
        <span>비서 제니<span class="jenny-drag-hint">끌어서 이동</span></span>
        <span class="jenny-head-actions">
          <button type="button" class="jenny-reset-btn" id="jenny-chat-reset" title="대화 새로 시작">새 대화</button>
          <button type="button" class="jenny-icon-btn" id="jenny-chat-close" title="대화 닫기">×</button>
        </span>
      </div>
      <div class="jenny-chat-log" id="jenny-chat-log"></div>
      <div class="jenny-chips" id="jenny-chips"></div>
      <div class="jenny-chat-input-row">
        <input type="text" class="jenny-chat-input" id="jenny-chat-input" placeholder="무엇이든 물어보거나 이동 요청..." />
        <button type="button" class="jenny-send-btn" id="jenny-send-btn" title="전송" aria-label="전송">↑</button>
        <button type="button" class="jenny-mic-btn" id="jenny-mic-btn" title="목소리로 대화하기" aria-label="목소리로 대화하기">🎤</button>
      </div>
    `;

    root.appendChild(shell);
    root.appendChild(reopenBtn);
    document.body.appendChild(root);
    document.body.appendChild(chatPanel);

    if (chatPanel.classList.contains("is-open")) {
      applySavedPos(chatPanel);
    }
    makeDraggable(chatPanel, chatPanel.querySelector("#jenny-chat-drag-handle"));

    renderMenus();

    const chipsBox = chatPanel.querySelector("#jenny-chips");
    QUICK_CHIPS.forEach((chip) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "jenny-chip";
      btn.textContent = chip.label;
      btn.addEventListener("click", () => {
        answerQuestion(chip.prompt);
      });
      chipsBox.appendChild(btn);
    });

    function dockOnScroll() {
      if (isDocked || isClosed) return;
      if (window.scrollY > 80) {
        isDocked = true;
        root.className = "stage-docked dock-right";
        subtitle.textContent = "홈 화면을 천천히 둘러보세요.";
        renderMenus();
        startLoop();
      }
    }
    if (page.isLanding) {
      window.addEventListener("scroll", dockOnScroll, { passive: true });
    }

    let preferredVoice = null;
    function pickKoreanVoice() {
      try {
        if (!window.speechSynthesis) return;
        const all = window.speechSynthesis.getVoices() || [];
        const koVoices = all.filter((v) => (v.lang || "").toLowerCase().startsWith("ko"));
        if (koVoices.length === 0) return;
        preferredVoice = koVoices.find((v) => /google\s*(한국|korean)/i.test(v.name)) || koVoices[0];
      } catch (_) {}
    }
    pickKoreanVoice();
    try {
      if (window.speechSynthesis && "onvoiceschanged" in window.speechSynthesis) {
        window.speechSynthesis.onvoiceschanged = pickKoreanVoice;
      }
    } catch (_) {}

    function stopSpeaking() {
      try {
        if (window.speechSynthesis) {
          window.speechSynthesis.cancel();
        }
      } catch (_) {}
    }

    function speak(text) {
      if (isMuted || !text) return;
      try {
        if (!window.speechSynthesis) return;
        if (!preferredVoice) pickKoreanVoice();
        window.speechSynthesis.cancel();
        const utt = new SpeechSynthesisUtterance(text);
        utt.lang = "ko-KR";
        utt.rate = 1.03;
        if (preferredVoice) utt.voice = preferredVoice;
        window.speechSynthesis.speak(utt);
      } catch (_) {}
    }

    function abortPendingRequest() {
      if (activeTimeout) {
        clearTimeout(activeTimeout);
        activeTimeout = null;
      }
      if (activeAbort) {
        try { activeAbort.abort(); } catch (_) {}
        activeAbort = null;
      }
    }

    function addMsg(who, text) {
      const log = chatPanel.querySelector("#jenny-chat-log");
      const div = document.createElement("div");
      div.className = `jenny-msg ${who}`;
      div.textContent = text;
      log.appendChild(div);
      log.scrollTop = log.scrollHeight;
      return div;
    }

    function showInitialGreeting() {
      const firstLine = isFirstToday
        ? `${timeGreeting()} 차이콥의 비서 제니예요.`
        : `${timeGreeting()} 비서 제니예요.`;
      addMsg("bot", `${firstLine} 무엇을 도와드릴까요?`);
    }

    const history = loadHistory();
    if (history.length > 0) {
      history.forEach((h) => addMsg(h.role === "user" ? "user" : "bot", h.text));
    } else {
      showInitialGreeting();
    }

    chatPanel.querySelector("#jenny-chat-reset").addEventListener("click", () => {
      activeReqId += 1;
      abortPendingRequest();
      stopSpeaking();
      try { sessionStorage.removeItem(KEY_HISTORY); } catch (_) {}
      const log = chatPanel.querySelector("#jenny-chat-log");
      log.innerHTML = "";
      showInitialGreeting();
    });

    function navigateSafely(navUrl) {
      if (!navUrl) return;
      if (navUrl === YOUTUBE_URL) {
        setTimeout(() => {
          window.open(navUrl, "_blank", "noopener,noreferrer");
        }, 900);
        return;
      }
      if (navUrl.startsWith("/")) {
        safeSet(sessionStorage, KEY_CHAT_OPEN, "1");
        setTimeout(() => {
          window.location.href = navUrl;
        }, 1200);
      }
    }

    function respondLocally(q, reply) {
      addMsg("user", q);
      addMsg("bot", reply);
      subtitle.textContent = reply;
      speak(reply);

      const prevHistory = loadHistory();
      prevHistory.push({ role: "user", text: q });
      prevHistory.push({ role: "model", text: reply });
      saveHistory(prevHistory);
    }

    async function answerQuestion(raw) {
      const q = (raw || "").trim();
      if (!q) return;

      activeReqId += 1;
      const myReqId = activeReqId;
      abortPendingRequest();
      stopSpeaking();

      if (WAKE_PATTERN.test(q)) {
        const wakeReply = WAKE_REPLIES[wakeIdx % WAKE_REPLIES.length];
        wakeIdx += 1;
        respondLocally(q, wakeReply);
        return;
      }

      addMsg("user", q);
      const pendingEl = addMsg("bot", "잠시만요...");

      const weatherNow = captureWeather();
      const pageCtx = extractPageContext(page);
      const prevHistory = loadHistory();
      const jennyCtx = window.JENNY_CONTEXT || {};

      const controller = new AbortController();
      activeAbort = controller;
      activeTimeout = setTimeout(() => {
        try { controller.abort(); } catch (_) {}
      }, CHAT_TIMEOUT_MS);

      try {
        const res = await fetch("/api/jenny/chat", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          signal: controller.signal,
          body: JSON.stringify({
            message: q,
            currentPath: (window.location.pathname || "/") + (window.location.search || ""),
            pageTitle: pageCtx.pageTitle,
            pageContent: pageCtx.pageContent,
            weather: weatherNow,
            history: prevHistory,
            isLogin: Boolean(jennyCtx.isLogin),
            userRole: jennyCtx.userRole || ""
          })
        });
        if (myReqId !== activeReqId) return;
        if (!res.ok) throw new Error("network");
        const data = await res.json();
        if (myReqId !== activeReqId) return;

        const reply = (data && data.reply) ? String(data.reply).trim() : "다시 한 번 말씀해 주실 수 있을까요?";
        pendingEl.textContent = reply;
        subtitle.textContent = reply;
        speak(reply);

        prevHistory.push({ role: "user", text: q });
        prevHistory.push({ role: "model", text: reply });
        saveHistory(prevHistory);

        if (data && data.nav) {
          navigateSafely(String(data.nav).trim());
        }
      } catch (err) {
        if (myReqId !== activeReqId) return;
        const isTimeout = err && err.name === "AbortError";
        const fallback = isTimeout
          ? "답변이 조금 늦어졌어요. 한 번만 다시 말씀해 주실 수 있을까요?"
          : `지금 연결이 잠시 고르지 않아요. ${page.label} 메뉴로 바로 이동하실 수 있어요.`;
        pendingEl.textContent = fallback;
        subtitle.textContent = fallback;
        speak(fallback);
      } finally {
        if (myReqId === activeReqId) {
          if (activeTimeout) {
            clearTimeout(activeTimeout);
            activeTimeout = null;
          }
          activeAbort = null;
        }
      }

      const log = chatPanel.querySelector("#jenny-chat-log");
      log.scrollTop = log.scrollHeight;
    }

    const sendBtn = chatPanel.querySelector("#jenny-send-btn");
    const micBtn = chatPanel.querySelector("#jenny-mic-btn");
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    let recognition = null;
    let isListening = false;

    function stopListening() {
      isListening = false;
      micBtn.classList.remove("is-listening");
      if (SR) {
        micBtn.textContent = "🎤";
        micBtn.title = "목소리로 대화하기";
      }
      if (recognition) {
        try { recognition.stop(); } catch (_) {}
      }
    }

    const muteBtn = topbar.querySelector("#jenny-mute-btn");
    muteBtn.addEventListener("click", () => {
      isMuted = !isMuted;
      safeSet(localStorage, KEY_MUTED, isMuted ? "1" : "0");
      muteBtn.textContent = isMuted ? "🔇" : "🔊";
      if (isMuted) {
        stopSpeaking();
      } else {
        speak(subtitle.textContent);
      }
    });

    topbar.querySelector("#jenny-close-btn").addEventListener("click", () => {
      isClosed = true;
      safeSet(localStorage, KEY_CLOSED, "1");
      root.classList.add("is-hidden");
      chatPanel.classList.remove("is-open");
      safeSet(sessionStorage, KEY_CHAT_OPEN, "0");
      activeReqId += 1;
      abortPendingRequest();
      stopSpeaking();
      stopListening();
      stopLoop();
    });

    reopenBtn.addEventListener("click", () => {
      isClosed = false;
      safeSet(localStorage, KEY_CLOSED, "0");
      root.classList.remove("is-hidden");
      if (isDocked) startLoop();
    });

    chatPanel.querySelector("#jenny-chat-close").addEventListener("click", () => {
      chatPanel.classList.remove("is-open");
      safeSet(sessionStorage, KEY_CHAT_OPEN, "0");
      stopSpeaking();
      stopListening();
    });

    const inputEl = chatPanel.querySelector("#jenny-chat-input");
    function submitInput() {
      const text = (inputEl.value || "").trim();
      if (!text) return;
      stopListening();
      inputEl.value = "";
      answerQuestion(text);
    }

    inputEl.addEventListener("keydown", (e) => {
      if (e.key === "Enter" && !e.isComposing) {
        e.preventDefault();
        submitInput();
      }
    });
    sendBtn.addEventListener("click", submitInput);

    if (SR) {
      micBtn.addEventListener("click", () => {
        if (isListening) {
          stopListening();
          return;
        }
        stopSpeaking();
        try {
          if (!recognition) {
            recognition = new SR();
            recognition.lang = "ko-KR";
            recognition.interimResults = false;
            recognition.onstart = () => {
              isListening = true;
              micBtn.classList.add("is-listening");
              micBtn.textContent = "■";
              micBtn.title = "듣는 중 (클릭해서 중지)";
            };
            recognition.onresult = (evt) => {
              const text = evt.results && evt.results[0] && evt.results[0][0]
                ? evt.results[0][0].transcript
                : "";
              if (text.trim()) {
                answerQuestion(text);
              }
            };
            recognition.onend = () => {
              isListening = false;
              micBtn.classList.remove("is-listening");
              micBtn.textContent = "🎤";
              micBtn.title = "목소리로 대화하기";
            };
            recognition.onerror = () => {
              isListening = false;
              micBtn.classList.remove("is-listening");
              micBtn.textContent = "🎤";
              micBtn.title = "목소리로 대화하기";
            };
          }
          recognition.start();
        } catch (_) {
          isListening = false;
          micBtn.classList.remove("is-listening");
          micBtn.textContent = "🎤";
          micBtn.title = "목소리로 대화하기";
        }
      });
    } else {
      micBtn.style.display = "none";
    }

    document.addEventListener("keydown", (e) => {
      if (e.key === "Escape") {
        chatPanel.classList.remove("is-open");
        safeSet(sessionStorage, KEY_CHAT_OPEN, "0");
        stopSpeaking();
        stopListening();
      }
    });

    let poseIdx = 0;
    let poseTimer = null;
    let swapTimer = null;

    function nextPose() {
      poseIdx = (poseIdx + 1) % POSES.length;
      sheen.classList.remove("is-firing");
      void sheen.offsetWidth;
      sheen.classList.add("is-firing");
      img.classList.add("is-swapping");
      if (swapTimer) clearTimeout(swapTimer);
      swapTimer = setTimeout(() => {
        img.src = POSES[poseIdx];
        img.classList.remove("is-swapping");
      }, 220);
    }

    function startLoop() {
      stopLoop();
      if (!isDocked || isClosed) return;
      poseTimer = setInterval(nextPose, POSE_INTERVAL_MS);
    }

    function stopLoop() {
      if (poseTimer) { clearInterval(poseTimer); poseTimer = null; }
      if (swapTimer) { clearTimeout(swapTimer); swapTimer = null; }
    }

    if (isDocked && !isClosed) startLoop();
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();

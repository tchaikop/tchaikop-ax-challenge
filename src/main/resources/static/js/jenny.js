/* Tchaikop.AX — 비서 제니 리셉션 위젯 (스위스 에디토리얼 · 스크롤 자동 이동 + AI 대화 연동) */
(function () {
  const POSE_INTERVAL_MS = 4000;
  const YOUTUBE_URL = "https://www.youtube.com/@TchaikopJenny";

  const POSES = [
    "/img/jenny/pose1.gif",
    "/img/jenny/pose2.gif",
    "/img/jenny/pose3.gif",
    "/img/jenny/pose4.gif"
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

  const KEY_CLOSED = "tchaikop_jenny_closed";
  const KEY_MUTED = "tchaikop_jenny_muted";
  const KEY_NAV_COUNT = "tchaikop_jenny_nav_count";

  function safeGet(storage, key) {
    try { return storage.getItem(key); } catch (_) { return null; }
  }
  function safeSet(storage, key, val) {
    try { storage.setItem(key, val); } catch (_) {}
  }

  function detectPage() {
    const path = window.location.pathname || "/";
    const qs = window.location.search || "";
    if (path === "/" || path === "/index") return { key: "home", label: "홈", isLanding: true };
    if (path.startsWith("/footprint")) return { key: "footprint", label: "발자취", isLanding: false };
    if (path.startsWith("/curriculum")) return { key: "curriculum", label: "과정 소개", isLanding: false };
    if (path.startsWith("/roadmap")) return { key: "roadmap", label: "5개년 계획", isLanding: false };
    if (path.startsWith("/question")) {
      if (qs.includes("board=notice")) return { key: "notice", label: "공지사항", isLanding: false };
      return { key: "free", label: "자유게시판", isLanding: false };
    }
    return { key: "other", label: "차이콥 연구실", isLanding: false };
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

    const page = detectPage();
    let isClosed = safeGet(localStorage, KEY_CLOSED) === "1";
    let isMuted = safeGet(localStorage, KEY_MUTED) !== "0";
    let isDocked = !page.isLanding;
    let navCount = parseInt(safeGet(sessionStorage, KEY_NAV_COUNT) || "0", 10);
    if (!page.isLanding) {
      navCount += 1;
      safeSet(sessionStorage, KEY_NAV_COUNT, String(navCount));
    }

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
      ? "차이콥 연구실에 오셨습니다. 방문을 환영합니다. 어디로 먼저 안내해 드릴까요?"
      : `${page.label} 페이지에 도착했습니다.`;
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
        btn.addEventListener("click", () => chatPanel.classList.toggle("is-open"));
      });
    }

    const reopenBtn = document.createElement("button");
    reopenBtn.type = "button";
    reopenBtn.id = "jenny-reopen-btn";
    reopenBtn.textContent = "비서 제니 열기";

    const chatPanel = document.createElement("div");
    chatPanel.className = "jenny-chat-panel";
    chatPanel.innerHTML = `
      <div class="jenny-chat-head">
        <span>비서 제니</span>
        <button type="button" class="jenny-icon-btn" id="jenny-chat-close" title="대화 닫기">×</button>
      </div>
      <div class="jenny-voice-row">
        <select class="jenny-voice-select" id="jenny-voice-select" aria-label="목소리 선택"></select>
        <button type="button" class="jenny-mini-btn" id="jenny-voice-test">미리듣기</button>
      </div>
      <div class="jenny-chat-log" id="jenny-chat-log"></div>
      <div class="jenny-chat-input-row">
        <input type="text" class="jenny-chat-input" id="jenny-chat-input" placeholder="홈페이지 안내 질문..." />
        <button type="button" class="jenny-mic-btn" id="jenny-mic-btn">말하기</button>
      </div>
    `;

    root.appendChild(shell);
    root.appendChild(reopenBtn);
    root.appendChild(chatPanel);
    document.body.appendChild(root);

    renderMenus();

    // 첫 화면 스크롤 시작 시 자동으로 오른쪽 여백으로 이동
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

    // 목소리 목록 (Google 한국의 ko-KR 기본 선택)
    const voiceSelect = chatPanel.querySelector("#jenny-voice-select");
    let koVoices = [];

    function populateVoices() {
      try {
        if (!window.speechSynthesis) return;
        const all = window.speechSynthesis.getVoices() || [];
        koVoices = all.filter((v) => (v.lang || "").toLowerCase().startsWith("ko"));
        voiceSelect.innerHTML = "";
        if (koVoices.length === 0) {
          const opt = document.createElement("option");
          opt.textContent = "한국어 음성 준비 중";
          voiceSelect.appendChild(opt);
          return;
        }
        let defaultIdx = 0;
        koVoices.forEach((v, i) => {
          const opt = document.createElement("option");
          opt.value = String(i);
          opt.textContent = `${v.name} (${v.lang})`;
          voiceSelect.appendChild(opt);
          if (/google\s*(한국|korean)/i.test(v.name)) defaultIdx = i;
        });
        voiceSelect.selectedIndex = defaultIdx;
      } catch (_) {}
    }
    populateVoices();
    try {
      if (window.speechSynthesis && "onvoiceschanged" in window.speechSynthesis) {
        window.speechSynthesis.onvoiceschanged = populateVoices;
      }
    } catch (_) {}

    function speak(text) {
      if (isMuted) return;
      try {
        if (!window.speechSynthesis) return;
        window.speechSynthesis.cancel();
        const utt = new SpeechSynthesisUtterance(text);
        utt.lang = "ko-KR";
        utt.rate = 1.03;
        const idx = parseInt(voiceSelect.value || "0", 10);
        if (koVoices[idx]) utt.voice = koVoices[idx];
        window.speechSynthesis.speak(utt);
      } catch (_) {}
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

    addMsg("bot", `안녕하세요! 차이콥 박사님의 비서 제니입니다. 현재 보고 계신 ${page.label} 페이지 안내가 필요하시면 편하게 말씀해 주세요.`);

    async function answerQuestion(raw) {
      const q = (raw || "").trim();
      if (!q) return;
      addMsg("user", q);
      const pendingEl = addMsg("bot", "잠시만요, 생각 중입니다...");

      try {
        const res = await fetch("/api/jenny/chat", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            message: q,
            currentPath: window.location.pathname || "/"
          })
        });
        if (!res.ok) throw new Error("network");
        const data = await res.json();
        const reply = (data && data.reply) ? String(data.reply).trim() : "다시 한 번 말씀해 주실 수 있을까요?";
        pendingEl.textContent = reply;
        subtitle.textContent = reply;
        speak(reply);
      } catch (_) {
        const fallback = `지금 잠시 연결이 고르지 않습니다. 현재 ${page.label} 페이지의 메뉴를 통해 바로 이동하실 수 있습니다.`;
        pendingEl.textContent = fallback;
        subtitle.textContent = fallback;
        speak(fallback);
      }
      const log = chatPanel.querySelector("#jenny-chat-log");
      log.scrollTop = log.scrollHeight;
    }

    const muteBtn = topbar.querySelector("#jenny-mute-btn");
    muteBtn.addEventListener("click", () => {
      isMuted = !isMuted;
      safeSet(localStorage, KEY_MUTED, isMuted ? "1" : "0");
      muteBtn.textContent = isMuted ? "🔇" : "🔊";
      if (isMuted) {
        try { window.speechSynthesis && window.speechSynthesis.cancel(); } catch (_) {}
      } else {
        speak(subtitle.textContent);
      }
    });

    topbar.querySelector("#jenny-close-btn").addEventListener("click", () => {
      isClosed = true;
      safeSet(localStorage, KEY_CLOSED, "1");
      root.classList.add("is-hidden");
      chatPanel.classList.remove("is-open");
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
    });

    chatPanel.querySelector("#jenny-voice-test").addEventListener("click", () => {
      const prevMuted = isMuted;
      isMuted = false;
      speak("안녕하세요, 차이콥 박사님의 비서 제니입니다.");
      isMuted = prevMuted;
    });

    const inputEl = chatPanel.querySelector("#jenny-chat-input");
    inputEl.addEventListener("keydown", (e) => {
      if (e.key === "Enter") {
        answerQuestion(inputEl.value);
        inputEl.value = "";
      }
    });

    const micBtn = chatPanel.querySelector("#jenny-mic-btn");
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    let recognition = null;
    if (SR) {
      micBtn.addEventListener("click", () => {
        try {
          if (!recognition) {
            recognition = new SR();
            recognition.lang = "ko-KR";
            recognition.interimResults = false;
            recognition.onresult = (evt) => {
              answerQuestion(evt.results[0][0].transcript);
            };
            recognition.onend = () => micBtn.classList.remove("is-listening");
            recognition.onerror = () => micBtn.classList.remove("is-listening");
          }
          micBtn.classList.add("is-listening");
          recognition.start();
        } catch (_) {
          micBtn.classList.remove("is-listening");
        }
      });
    } else {
      micBtn.textContent = "전송";
      micBtn.addEventListener("click", () => {
        answerQuestion(inputEl.value);
        inputEl.value = "";
      });
    }

    document.addEventListener("keydown", (e) => {
      if (e.key === "Escape") chatPanel.classList.remove("is-open");
    });

    // 포즈 전환: 첫 화면 정지(Pose 1), 이동/스크롤 후 4초 루프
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

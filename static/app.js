(() => {
  const root = document.documentElement;
  const desktop = window.matchMedia("(min-width: 64rem)");
  const main = document.getElementById("main-content");
  const sidebar = document.getElementById("sidebar");
  const backdrop = document.querySelector("[data-sidebar-close]");
  const toggles = [...document.querySelectorAll("[data-sidebar-toggle]")];
  const tvButtons = [...document.querySelectorAll("[data-tv-mode-toggle]")];

  const SIDEBAR_KEY = "sl-sidebar";
  const TV_KEY = "sl-tv-mode";

  const storeGet = (key) => {
    try {
      return localStorage.getItem(key);
    } catch (e) {
      return null;
    }
  };
  const storeSet = (key, value) => {
    try {
      localStorage.setItem(key, value);
    } catch (e) {}
  };

  const applyTVMode = (on, persist = true) => {
    root.dataset.tvMode = on ? "on" : "off";
    tvButtons.forEach((btn) => btn.setAttribute("aria-pressed", String(on)));
    if (persist) storeSet(TV_KEY, on ? "1" : "0");
  };

  const isAndroidTV = /AndroidTV|AFT|BRAVIA|SmartTV|Leanback|GoogleTV/i.test(navigator.userAgent);
  const savedTV = storeGet(TV_KEY) === "1";
  applyTVMode(isAndroidTV || savedTV, false);

  window.toggleTVMode = () => applyTVMode(root.dataset.tvMode !== "on");
  tvButtons.forEach((btn) => btn.addEventListener("click", window.toggleTVMode));

  const syncSidebar = () => {
    const open = root.dataset.sidebar === "open";
    const drawer = open && !desktop.matches;
    toggles.forEach((btn) => btn.setAttribute("aria-expanded", String(open && desktop.matches ? true : open)));
    if (main) main.inert = drawer;
  };

  const setSidebar = (open, persist = false) => {
    root.dataset.sidebar = open ? "open" : "closed";
    if (persist && !desktop.matches) storeSet(SIDEBAR_KEY, open ? "open" : "closed");
    syncSidebar();
  };

  const closeSidebar = () => {
    if (root.dataset.sidebar !== "open") return false;
    setSidebar(false);
    return true;
  };

  const openSidebar = () => {
    setSidebar(true);
    if (!desktop.matches && sidebar) {
      const first = sidebar.querySelector("a, button");
      if (first) first.focus({ preventScroll: true });
    }
  };

  toggles.forEach((btn) => {
    btn.addEventListener("click", () => {
      if (root.dataset.sidebar === "open") {
        setSidebar(false);
        btn.focus({ preventScroll: true });
      } else {
        openSidebar();
      }
    });
  });

  if (backdrop) {
    backdrop.addEventListener("click", () => setSidebar(false));
  }

  desktop.addEventListener("change", () => setSidebar(false));
  if (!desktop.matches) setSidebar(false);
  else root.dataset.sidebar = "closed";

  document.querySelectorAll("[data-reload]").forEach((btn) => {
    btn.addEventListener("click", () => location.reload());
  });

  const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex="0"]';

  function getVisibleFocusables() {
    const scope = document;
    return [...scope.querySelectorAll(FOCUSABLE)].filter((el) => {
      if (el.closest("[inert]")) return false;
      const r = el.getBoundingClientRect();
      if (r.width <= 0 || r.height <= 0) return false;
      if (r.bottom <= 0 || r.top >= window.innerHeight) return false;
      if (r.right <= 0 || r.left >= window.innerWidth) return false;
      const style = getComputedStyle(el);
      return style.visibility !== "hidden" && style.display !== "none";
    });
  }

  function moveSpatial(dir) {
    const items = getVisibleFocusables();
    if (!items.length) return;

    const current = document.activeElement;
    if (!current || current === document.body || !items.includes(current)) {
      items[0].focus({ preventScroll: false });
      return;
    }

    const cr = current.getBoundingClientRect();
    const cx = cr.left + cr.width / 2;
    const cy = cr.top + cr.height / 2;

    let best = null;
    let bestScore = Infinity;

    for (const el of items) {
      if (el === current) continue;
      const r = el.getBoundingClientRect();
      const ex = r.left + r.width / 2;
      const ey = r.top + r.height / 2;
      const dx = ex - cx;
      const dy = ey - cy;

      if (dir === "ArrowRight" && dx <= 8) continue;
      if (dir === "ArrowLeft" && dx >= -8) continue;
      if (dir === "ArrowDown" && dy <= 8) continue;
      if (dir === "ArrowUp" && dy >= -8) continue;

      const primary = dir === "ArrowLeft" || dir === "ArrowRight" ? Math.abs(dx) : Math.abs(dy);
      const secondary = dir === "ArrowLeft" || dir === "ArrowRight" ? Math.abs(dy) : Math.abs(dx);
      const score = primary + secondary * 2.8;
      if (score < bestScore) {
        bestScore = score;
        best = el;
      }
    }

    if (best) {
      best.focus({ preventScroll: false });
      best.scrollIntoView({ block: "nearest", inline: "nearest", behavior: "smooth" });
    }
  }

  document.addEventListener("keydown", (event) => {
    const active = document.activeElement;
    const tag = active?.tagName;
    const isTyping = tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT";

    if (event.key === "Escape") {
      if (closeSidebar()) {
        const toggle = toggles[0];
        if (toggle) toggle.focus({ preventScroll: true });
        event.preventDefault();
      } else if (root.dataset.tvMode === "on" && location.pathname !== "/home") {
        history.back();
        event.preventDefault();
      }
      return;
    }

    if (isTyping) return;

    if (["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"].includes(event.key)) {
      if (tag === "VIDEO" || tag === "IFRAME") return;
      const inScroller = active?.closest(".rail-track, .side-list, .event-options");
      if (root.dataset.tvMode === "on" || inScroller) {
        event.preventDefault();
        moveSpatial(event.key);
      }
      return;
    }

    if (event.key.toLowerCase() === "t") {
      event.preventDefault();
      window.toggleTVMode();
    } else if (event.key.toLowerCase() === "m") {
      const video = document.querySelector("video");
      if (video) video.muted = !video.muted;
    } else if (event.key.toLowerCase() === "f") {
      const target = document.querySelector("video, .player-frame");
      if (target?.requestFullscreen) target.requestFullscreen().catch(() => {});
    }
  });
})();

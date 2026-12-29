const DOWNLOAD_URL =
  "https://github.com/Tarto97/Growzer/actions/runs/52550602328/artifacts/18157352867";

const MENU_PAGES = [
  {
    title: "Basic Browsing",
    items: [
      { code: "TH", name: "Day Mode", desc: "Dark / Light / System" },
      { code: "BM", name: "Bookmark", desc: "Folders & JSON sync" },
      { code: "HS", name: "History", desc: "Search & date groups" },
      { code: "DL", name: "Downloads", desc: "Pause, resume & open" },
      { code: "IN", name: "Incognito", desc: "Isolated private tabs" },
      { code: "SH", name: "Share", desc: "Native OS share sheet" },
      { code: "AM", name: "Add Mark", desc: "Save current website" },
      { code: "DT", name: "Desktop", desc: "Desktop UA & viewport" },
      { code: "TL", name: "Tools", desc: "Diagnostics & utilities" },
      { code: "ST", name: "Settings", desc: "Theme, search & privacy" }
    ]
  },
  {
    title: "Webpage Tools",
    items: [
      { code: "FD", name: "Find", desc: "Search text in page" },
      { code: "SV", name: "Save Page", desc: "Offline .mht archive" },
      { code: "SP", name: "Saved", desc: "Open offline pages" },
      { code: "TR", name: "Translate", desc: "Web page translator" },
      { code: "SR", name: "Source", desc: "View HTML source" },
      { code: "FS", name: "Full Screen", desc: "Immersive browsing" },
      { code: "IM", name: "Images", desc: "Data-saver toggle" },
      { code: "RS", name: "Resources", desc: "DOM & load metrics" },
      { code: "UA", name: "User-Agent", desc: "Presets or custom UA" },
      { code: "NL", name: "Net Log", desc: "Blocked request log" }
    ]
  },
  {
    title: "Advanced Tools",
    items: [
      { code: "QR", name: "Scan QR", desc: "CameraX + ZXing" },
      { code: "SC", name: "Shortcut", desc: "Pin to home screen" },
      { code: "RA", name: "Read Aloud", desc: "Platform TTS reader" },
      { code: "PR", name: "Print / PDF", desc: "Export via PrintManager" },
      { code: "OR", name: "Rotate", desc: "Auto / Port / Land" },
      { code: "AB", name: "Ad Block", desc: "Per-site shield toggle" },
      { code: "MA", name: "Mark Ad", desc: "Tap element to hide" },
      { code: "ZM", name: "Zoom", desc: "50% – 200% scale" },
      { code: "CD", name: "Clear Data", desc: "Cookies, cache, history" },
      { code: "CM", name: "Customize", desc: "Reorder 3 menu pages" }
    ]
  }
];

function renderMenuPage(index) {
  const page = MENU_PAGES[index] || MENU_PAGES[0];
  const grid = document.getElementById("menu-grid");
  const titleEl = document.getElementById("menu-page-label");
  if (titleEl) {
    titleEl.textContent = `Page ${index + 1} of 3 — ${page.title}`;
  }
  if (!grid) return;

  grid.replaceChildren();
  page.items.forEach((item) => {
    const tile = document.createElement("div");
    tile.className = "menu-tile";

    const badge = document.createElement("div");
    badge.className = "tile-icon mono";
    badge.textContent = item.code;

    const name = document.createElement("div");
    name.className = "tile-name";
    name.textContent = item.name;

    const desc = document.createElement("div");
    desc.className = "tile-desc";
    desc.textContent = item.desc;

    tile.appendChild(badge);
    tile.appendChild(name);
    tile.appendChild(desc);
    grid.appendChild(tile);
  });

  document.querySelectorAll(".tab-btn").forEach((btn) => {
    btn.classList.toggle("active", Number(btn.dataset.page) === index);
  });
  document.querySelectorAll(".pager-dot").forEach((dot) => {
    dot.classList.toggle("active", Number(dot.dataset.page) === index);
  });
}

function showToast(message) {
  const toast = document.getElementById("toast");
  if (!toast) return;
  toast.textContent = message;
  toast.classList.add("show");
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => {
    toast.classList.remove("show");
  }, 2400);
}

function initTheme() {
  const saved = localStorage.getItem("growzer-dashboard-theme") || "dark";
  document.documentElement.setAttribute("data-theme", saved);
  const btn = document.getElementById("theme-toggle");
  if (btn) {
    btn.addEventListener("click", () => {
      const current = document.documentElement.getAttribute("data-theme");
      const next = current === "dark" ? "light" : "dark";
      document.documentElement.setAttribute("data-theme", next);
      localStorage.setItem("growzer-dashboard-theme", next);
      showToast(next === "dark" ? "Dark theme enabled" : "Light theme enabled");
    });
  }
}

function initCopyButtons() {
  const copyBtn = document.getElementById("copy-download-link");
  if (copyBtn) {
    copyBtn.addEventListener("click", async () => {
      try {
        await navigator.clipboard.writeText(DOWNLOAD_URL);
        showToast("Download link copied to clipboard");
      } catch {
        showToast("Copy unavailable in this browser");
      }
    });
  }
}

function initMenuSwitcher() {
  document.querySelectorAll("[data-page]").forEach((el) => {
    el.addEventListener("click", () => {
      renderMenuPage(Number(el.dataset.page));
    });
  });
  renderMenuPage(0);
}

document.addEventListener("DOMContentLoaded", () => {
  initTheme();
  initCopyButtons();
  initMenuSwitcher();
});

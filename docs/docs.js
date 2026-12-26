/* ==========================================================================
   ZopHop Docs v4 — Interactive Logic
   Version sync, smart Android/Desktop downloads, tabs, search, copy & lightbox.
   ========================================================================== */

document.addEventListener("DOMContentLoaded", () => {
  const version = typeof APP_VERSION !== "undefined" ? APP_VERSION : "4.3.0";
  const desktopVersion = version.split("-")[0];
  const releaseBase = `https://github.com/aman400/zophop/releases/download/v${version}`;

  // 1. Theme (default dark, persisted)
  const root = document.documentElement;
  const savedTheme = localStorage.getItem("zophop_docs_theme");
  const initialTheme = savedTheme || "dark";
  root.setAttribute("data-theme", initialTheme);

  const themeBtn = document.getElementById("themeToggle");
  const syncThemeIcon = () => {
    if (!themeBtn) return;
    const isLight = root.getAttribute("data-theme") === "light";
    themeBtn.textContent = isLight ? "🌙" : "☀️";
    themeBtn.setAttribute("aria-label", isLight ? "Switch to dark mode" : "Switch to light mode");
  };
  syncThemeIcon();
  themeBtn?.addEventListener("click", () => {
    const next = root.getAttribute("data-theme") === "light" ? "dark" : "light";
    root.setAttribute("data-theme", next);
    localStorage.setItem("zophop_docs_theme", next);
    syncThemeIcon();
  });

  // 2. Sync versions & download links across all pages
  const universalApk = `ZopHop-v${version}.apk`;
  const abiApk = abi => `ZopHop-${abi}-v${version}.apk`;
  const telegramApk = `ZopHop-Telegram-Plugin-v${version}.apk`;
  const smtpApk = `ZopHop-SMTP-Plugin-v${version}.apk`;
  const pluginApiAar = `zophop-plugin-api-v${version}.aar`;
  const coreModelAar = `zophop-core-model-v${version}.aar`;
  const desktopDmg = `ZopHop-${desktopVersion}.dmg`;
  const desktopMsi = `ZopHop-${desktopVersion}.msi`;
  const desktopDeb = `zophop_${desktopVersion}_amd64.deb`;

  const setText = (sel, val) => document.querySelectorAll(sel).forEach(el => { el.textContent = val; });
  const setHref = (sel, val) => document.querySelectorAll(sel).forEach(el => { el.href = val; });

  setText(".app-version", version);
  setText(".app-version-v", `v${version}`);
  setText(".app-apk-name", universalApk);
  setText(".app-apk-arm64-name", abiApk("arm64-v8a"));
  setText(".app-apk-armv7-name", abiApk("armeabi-v7a"));
  setText(".app-apk-x86_64-name", abiApk("x86_64"));
  setText(".app-apk-x86-name", abiApk("x86"));
  setText(".app-telegram-apk-name", telegramApk);
  setText(".app-smtp-apk-name", smtpApk);
  setText(".app-plugin-api-aar", pluginApiAar);
  setText(".app-core-model-aar", coreModelAar);
  setText(".app-desktop-dmg-name", desktopDmg);
  setText(".app-desktop-msi-name", desktopMsi);
  setText(".app-desktop-deb-name", desktopDeb);

  setHref("a.app-apk-link", `${releaseBase}/${universalApk}`);
  setHref("a.app-apk-arm64-link", `${releaseBase}/${abiApk("arm64-v8a")}`);
  setHref("a.app-apk-armv7-link", `${releaseBase}/${abiApk("armeabi-v7a")}`);
  setHref("a.app-apk-x86_64-link", `${releaseBase}/${abiApk("x86_64")}`);
  setHref("a.app-apk-x86-link", `${releaseBase}/${abiApk("x86")}`);
  setHref("a.app-telegram-apk-link", `${releaseBase}/${telegramApk}`);
  setHref("a.app-smtp-apk-link", `${releaseBase}/${smtpApk}`);
  setHref("a.app-plugin-api-link", `${releaseBase}/${pluginApiAar}`);
  setHref("a.app-core-model-link", `${releaseBase}/${coreModelAar}`);
  setHref("a.app-desktop-dmg-link", `${releaseBase}/${desktopDmg}`);
  setHref("a.app-desktop-msi-link", `${releaseBase}/${desktopMsi}`);
  setHref("a.app-desktop-deb-link", `${releaseBase}/${desktopDeb}`);
  setHref("a.app-desktop-sums-link", `${releaseBase}/SHA256SUMS-desktop.txt`);

  // 3. Smart Android ABI & Desktop OS detection
  const ua = navigator.userAgent || "";
  const isMac = /Mac|Macintosh/i.test(ua) && !/iPhone|iPad/i.test(ua);
  const isWin = /Windows/i.test(ua);
  const isLinux = /Linux/i.test(ua) && !/Android/i.test(ua);
  const isAndroid = /Android/i.test(ua);

  const smartDesktopBtn = document.querySelectorAll("a.app-smart-desktop-link");
  if (smartDesktopBtn.length > 0) {
    let file = desktopDmg;
    let label = "Download for macOS (.dmg)";
    if (isWin) {
      file = desktopMsi;
      label = "Download for Windows (.msi)";
    } else if (isLinux) {
      file = desktopDeb;
      label = "Download for Linux (.deb)";
    }
    smartDesktopBtn.forEach(el => { el.href = `${releaseBase}/${file}`; });
    setText(".app-smart-desktop-label", label);
  }

  async function detectAndroidApk() {
    try {
      if (isAndroid && navigator.userAgentData?.getHighEntropyValues) {
        const hints = await navigator.userAgentData.getHighEntropyValues(["architecture", "bitness"]);
        const arch = (hints.architecture || "").toLowerCase();
        const bits = String(hints.bitness || "");
        if (arch === "arm") return bits === "32" ? "armeabi-v7a" : "arm64-v8a";
        if (arch === "x86") return bits === "64" ? "x86_64" : "x86";
      }
    } catch (_) {
      // Fallback to universal APK
    }
    return isAndroid ? "arm64-v8a" : "universal";
  }

  detectAndroidApk().then(abi => {
    const file = abi === "universal" ? universalApk : abiApk(abi);
    const badge = abi === "universal" ? "Universal APK (works on all Android phones)" : `Recommended for your phone (${abi})`;
    setHref("a.app-smart-apk-link", `${releaseBase}/${file}`);
    setText(".app-smart-apk-name", file);
    setText(".app-smart-apk-badge", badge);
    document.querySelectorAll(`[data-abi="${abi}"] .abi-rec`).forEach(el => {
      el.style.display = "inline-flex";
    });
  });

  // 4. Tabs
  document.querySelectorAll("[data-tabs]").forEach(group => {
    const buttons = group.querySelectorAll(".tab-btn");
    const panels = group.querySelectorAll(".tab-panel");
    buttons.forEach(btn => {
      btn.addEventListener("click", () => {
        const target = btn.dataset.tab;
        buttons.forEach(b => b.classList.toggle("active", b === btn));
        panels.forEach(p => p.classList.toggle("active", p.dataset.panel === target));
      });
    });
    // Auto-select matching desktop tab if present
    if (group.dataset.tabs === "desktop-install") {
      const auto = isWin ? "windows" : isLinux ? "linux" : "macos";
      const btn = group.querySelector(`.tab-btn[data-tab="${auto}"]`);
      btn?.click();
    }
  });

  // 5. Copy buttons on code blocks
  document.querySelectorAll(".code-wrap").forEach(wrap => {
    const btn = wrap.querySelector(".copy-btn");
    const pre = wrap.querySelector("pre");
    if (!btn || !pre) return;
    btn.addEventListener("click", async () => {
      try {
        await navigator.clipboard.writeText(pre.innerText.trim());
        const prev = btn.textContent;
        btn.textContent = "Copied!";
        setTimeout(() => { btn.textContent = prev; }, 1400);
      } catch (_) {
        btn.textContent = "Select & Copy";
      }
    });
  });

  // 6. Sidebar mobile drawer & live search
  const sidebar = document.getElementById("docsSidebar");
  const sidebarToggle = document.getElementById("sidebarToggle");
  sidebarToggle?.addEventListener("click", () => {
    sidebar?.classList.toggle("open");
  });
  sidebar?.querySelectorAll(".sidebar-link").forEach(link => {
    link.addEventListener("click", () => sidebar.classList.remove("open"));
  });

  const searchInput = document.getElementById("sidebarSearch");
  searchInput?.addEventListener("input", () => {
    const q = searchInput.value.trim().toLowerCase();
    document.querySelectorAll(".sidebar-link").forEach(link => {
      const hay = `${link.textContent} ${link.dataset.keywords || ""}`.toLowerCase();
      link.parentElement.style.display = !q || hay.includes(q) ? "" : "none";
    });
  });

  // Active section highlight on scroll
  const sections = Array.from(document.querySelectorAll("section[id], div.doc-hero[id]"));
  const navLinks = Array.from(document.querySelectorAll(".sidebar-link"));
  if (sections.length > 0 && navLinks.length > 0 && "IntersectionObserver" in window) {
    const observer = new IntersectionObserver(entries => {
      const visible = entries.find(e => e.isIntersecting);
      if (!visible) return;
      const id = visible.target.id;
      navLinks.forEach(a => a.classList.toggle("active", a.getAttribute("href") === `#${id}`));
    }, { rootMargin: "-20% 0px -65% 0px", threshold: 0 });
    sections.forEach(s => observer.observe(s));
  }

  // 7. Screenshot lightbox viewer
  const lightbox = document.createElement("div");
  lightbox.className = "lightbox";
  lightbox.setAttribute("role", "dialog");
  lightbox.setAttribute("aria-modal", "true");
  lightbox.innerHTML = `<button class="lightbox-close" type="button" aria-label="Close preview">×</button><img alt="">`;
  document.body.appendChild(lightbox);
  const lightboxImg = lightbox.querySelector("img");
  const closeLightbox = () => lightbox.classList.remove("open");

  lightbox.addEventListener("click", e => {
    if (e.target === lightbox || e.target.classList.contains("lightbox-close")) closeLightbox();
  });
  document.addEventListener("keydown", e => {
    if (e.key === "Escape") closeLightbox();
  });

  document.querySelectorAll(".showcase-frame img, .split-visual img, .phone-shot img").forEach(img => {
    img.addEventListener("click", () => {
      lightboxImg.src = img.src;
      lightboxImg.alt = img.alt;
      lightbox.classList.add("open");
    });
  });
});

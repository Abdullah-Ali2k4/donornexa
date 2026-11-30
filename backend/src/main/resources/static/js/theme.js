(function (root) {
  "use strict";

  const STORAGE_KEY = "dn-theme";
  const docEl = document.documentElement;

  function systemPreference() {
    if (root.matchMedia && root.matchMedia("(prefers-color-scheme: dark)").matches) {
      return "dark";
    }
    return "light";
  }

  function readStored() {
    try {
      const saved = root.localStorage.getItem(STORAGE_KEY);
      if (saved === "dark" || saved === "light") {
        return saved;
      }
    } catch (_) {
      // Ignore storage access restrictions.
    }
    return null;
  }

  function currentTheme() {
    return docEl.getAttribute("data-theme") === "dark" ? "dark" : "light";
  }

  function applyTheme(theme, persist) {
    const resolved = theme === "dark" ? "dark" : "light";
    docEl.setAttribute("data-theme", resolved);
    docEl.style.colorScheme = resolved;

    const metaTheme = document.querySelector('meta[name="theme-color"]');
    if (metaTheme) {
      metaTheme.setAttribute("content", resolved === "dark" ? "#0e0f12" : "#1d4ed8");
    }

    if (persist) {
      try {
        root.localStorage.setItem(STORAGE_KEY, resolved);
      } catch (_) {
        // Ignore storage write errors.
      }
    }

    syncToggleButtons(resolved);
    root.dispatchEvent(new CustomEvent("dn:themechange", { detail: { theme: resolved } }));
  }

  function syncToggleButtons(theme) {
    const isDark = theme === "dark";
    document.querySelectorAll("[data-theme-toggle]").forEach(function (btn) {
      btn.setAttribute("aria-pressed", String(isDark));
      btn.setAttribute("aria-label", isDark ? "Switch to light mode" : "Switch to dark mode");
      const label = btn.querySelector("[data-theme-label]");
      if (label) {
        label.textContent = isDark ? "Light" : "Dark";
      }
    });
  }

  // Apply immediately in <head> before first paint to avoid white flash.
  applyTheme(readStored() || systemPreference(), false);

  document.addEventListener("DOMContentLoaded", function () {
    syncToggleButtons(currentTheme());
    document.querySelectorAll("[data-theme-toggle]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        applyTheme(currentTheme() === "dark" ? "light" : "dark", true);
      });
    });
    if (root.lucide && typeof root.lucide.createIcons === "function") {
      root.lucide.createIcons();
    }
  });

  root.DonorNexaTheme = Object.freeze({
    current: currentTheme,
    apply: applyTheme
  });
})(window);

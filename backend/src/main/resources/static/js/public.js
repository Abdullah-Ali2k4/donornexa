(function () {
  "use strict";

  const api = window.DonorNexaApi;
  const ui = window.DonorNexaUi;

  let activeEntries = [];
  let timerHandle = null;
  let resyncHandle = null;

  function updateCountTag() {
    const countTag = document.getElementById("emergencies-count-tag");
    if (countTag) {
      countTag.textContent = activeEntries.length + " open";
    }
  }

  function renderEmptyBoard() {
    const container = document.getElementById("emergencies-list");
    ui.clear(container);
    updateCountTag();
    container.appendChild(
      ui.el("div", { className: "empty-state", style: "grid-column: 1 / -1;" }, [
        ui.el("p", { text: "No active emergency blood requests right now." }),
        ui.el("p", { text: "New verified hospital requests appear here automatically with live countdowns." })
      ])
    );
  }

  function renderBoard() {
    const container = document.getElementById("emergencies-list");
    ui.clear(container);
    updateCountTag();

    if (!activeEntries.length) {
      renderEmptyBoard();
      return;
    }

    const nowMono = performance.now();
    activeEntries.forEach(function (entry) {
      const remainingMs = entry.initialRemainingMs - (nowMono - entry.syncedAtMono);
      const timerValueNode = ui.el("div", {
        className: "countdown-value tabular",
        text: ui.formatCountdown(remainingMs)
      });
      entry.timerNode = timerValueNode;

      const card = ui.el("article", { className: "emergency-item" }, [
        ui.el("div", { className: "emergency-item-main" }, [
          ui.bloodBadge(entry.bloodGroup),
          ui.el("div", null, [
            ui.el("div", { className: "emergency-city", text: entry.city }),
            ui.el("div", { className: "emergency-sub" }, [
              ui.urgencyBadge(entry.urgency)
            ])
          ])
        ]),
        ui.el("div", { className: "emergency-timer" }, [
          timerValueNode,
          ui.el("div", { className: "countdown-label", text: "time remaining" })
        ])
      ]);

      entry.cardNode = card;
      container.appendChild(card);
    });
  }

  function tickCountdowns() {
    if (!activeEntries.length) {
      return;
    }
    const nowMono = performance.now();
    let removed = 0;

    activeEntries = activeEntries.filter(function (entry) {
      const remainingMs = entry.initialRemainingMs - (nowMono - entry.syncedAtMono);
      if (remainingMs <= 0) {
        if (entry.cardNode && entry.cardNode.parentNode) {
          const dyingCard = entry.cardNode;
          dyingCard.classList.add("emergency-item-expiring");
          window.setTimeout(function () {
            if (dyingCard.parentNode) {
              dyingCard.parentNode.removeChild(dyingCard);
            }
          }, 220);
        }
        removed += 1;
        return false;
      }
      if (entry.timerNode) {
        entry.timerNode.textContent = ui.formatCountdown(remainingMs);
      }
      return true;
    });

    if (removed > 0) {
      updateCountTag();
      const activeStatNode = document.getElementById("stat-active");
      if (activeStatNode) {
        const current = parseInt(activeStatNode.textContent, 10);
        if (!Number.isNaN(current)) {
          activeStatNode.textContent = String(Math.max(0, current - removed));
        }
      }
      if (!activeEntries.length) {
        window.setTimeout(renderEmptyBoard, 230);
      }
    }
  }

  async function loadPublicBoard() {
    const refreshBtn = document.getElementById("refresh-board-btn");
    if (refreshBtn) {
      refreshBtn.disabled = true;
    }

    try {
      const results = await Promise.all([
        api.get("/api/public/stats"),
        api.get("/api/public/emergencies")
      ]);
      const stats = results[0];
      const emergencies = Array.isArray(results[1]) ? results[1] : [];

      ui.clearBanner("public-error-banner");
      ui.setText("stat-active", stats.activeRequests);
      ui.setText("stat-donors", stats.registeredDonors);
      ui.setText("stat-fulfilled", stats.unitsFulfilled);

      // Timezone-safe countdown base: ISO-8601 instant delta against serverNow + monotonic clock.
      const serverNowMs = Date.parse(stats.serverNow);
      const syncedAtMono = performance.now();

      activeEntries = emergencies
        .map(function (item) {
          const requiredByMs = Date.parse(item.requiredBy);
          const initialRemainingMs = requiredByMs - serverNowMs;
          return {
            bloodGroup: item.bloodGroup,
            city: item.city,
            urgency: item.urgency,
            requiredBy: item.requiredBy,
            initialRemainingMs,
            syncedAtMono,
            cardNode: null,
            timerNode: null
          };
        })
        .filter(function (entry) {
          return Number.isFinite(entry.initialRemainingMs) && entry.initialRemainingMs > 0;
        });

      renderBoard();
    } catch (err) {
      ui.showBanner("public-error-banner", err.message || "Could not load live board data.", "error");
    } finally {
      if (refreshBtn) {
        refreshBtn.disabled = false;
      }
    }
  }

  function wireAccordion() {
    const trigger = document.getElementById("emergencies-accordion-btn");
    const body = document.getElementById("emergencies-accordion-body");
    if (!trigger || !body) {
      return;
    }
    trigger.addEventListener("click", function () {
      const currentlyExpanded = trigger.getAttribute("aria-expanded") === "true";
      const nextExpanded = !currentlyExpanded;
      trigger.setAttribute("aria-expanded", String(nextExpanded));
      body.setAttribute("data-collapsed", String(!nextExpanded));
    });
  }

  function wireProtocolMotionToggle() {
    const btn = document.getElementById("protocol-motion-btn");
    const label = document.getElementById("protocol-motion-label");
    const wrap = document.getElementById("protocol-track-wrap");
    if (!btn || !wrap) {
      return;
    }
    btn.addEventListener("click", function () {
      const paused = wrap.classList.toggle("protocol-paused");
      btn.setAttribute("aria-pressed", String(paused));
      if (label) {
        label.textContent = paused ? "Resume flow" : "Pause flow";
      } else {
        btn.textContent = paused ? "Resume flow" : "Pause flow";
      }
      const oldIcon = btn.querySelector("svg, [data-lucide]");
      if (oldIcon) {
        const nextIcon = ui.el("i", { "data-lucide": paused ? "play" : "pause", "aria-hidden": "true" });
        oldIcon.replaceWith(nextIcon);
        if (window.lucide && typeof window.lucide.createIcons === "function") {
          window.lucide.createIcons();
        }
      }
    });
  }

  document.addEventListener("DOMContentLoaded", function () {
    const refreshBtn = document.getElementById("refresh-board-btn");
    if (refreshBtn) {
      refreshBtn.addEventListener("click", loadPublicBoard);
    }
    wireAccordion();
    wireProtocolMotionToggle();

    loadPublicBoard();
    timerHandle = window.setInterval(tickCountdowns, 1000);
    resyncHandle = window.setInterval(loadPublicBoard, 60000);

    window.addEventListener("beforeunload", function () {
      if (timerHandle) {
        window.clearInterval(timerHandle);
      }
      if (resyncHandle) {
        window.clearInterval(resyncHandle);
      }
    });
  });
})();

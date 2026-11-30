(function () {
  "use strict";

  const api = window.DonorNexaApi;
  const ui = window.DonorNexaUi;

  const BLOOD_GROUPS = ["A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"];

  let hospitalProfile = null;
  let requestsCache = [];
  let selectedRequestId = null;
  let revealedByMatchId = {};

  function setDefaultRequiredBy() {
    const input = document.getElementById("req-required-by");
    if (!input || input.value) {
      return;
    }
    const target = new Date(Date.now() + 6 * 3600 * 1000);
    const pad = function (n) { return String(n).padStart(2, "0"); };
    input.value =
      target.getFullYear() + "-" + pad(target.getMonth() + 1) + "-" + pad(target.getDate()) +
      "T" + pad(target.getHours()) + ":" + pad(target.getMinutes());
  }

  function renderProfile(profile) {
    hospitalProfile = profile;
    ui.setText("hospital-title", profile.name || "Hospital workspace");
    ui.setText("hospital-subtitle", (profile.city || "") + " · Licence " + (profile.licenceNo || "—"));
    ui.setText("summary-status", profile.verificationStatus);
    ui.setText("summary-licence", "Licence: " + (profile.licenceNo || "—"));
    ui.setText("summary-trust", profile.trustScore + " / 100");

    const createBtn = document.getElementById("create-request-btn");
    const createForm = document.getElementById("create-request-form");
    const status = profile.verificationStatus;
    const isVerified = status === "VERIFIED";

    if (createForm) {
      createForm.querySelectorAll("input, select, textarea, button").forEach(function (ctrl) {
        ctrl.disabled = !isVerified;
      });
    }

    if (status === "PENDING") {
      ui.showBanner(
        "verification-banner",
        "Account status: PENDING verification. An administrator must verify your uploaded licence PDF before you can create blood requests.",
        "warn"
      );
      createBtn.disabled = true;
    } else if (status === "REJECTED") {
      ui.showBanner(
        "verification-banner",
        "Account status: REJECTED. Contact an administrator regarding your hospital licence verification.",
        "error"
      );
      createBtn.disabled = true;
    } else {
      ui.showBanner(
        "verification-banner",
        "Verified hospital account. You may post emergency blood requests and coordinate with accepted donors.",
        "success"
      );
      createBtn.disabled = false;
    }

    renderInventory(profile.inventory || []);
  }

  function renderInventory(items) {
    const grid = document.getElementById("inventory-grid");
    ui.clear(grid);
    const byGroup = {};
    let total = 0;
    items.forEach(function (item) {
      byGroup[item.bloodGroup] = item.unitsAvailable;
      total += Number(item.unitsAvailable || 0);
    });
    ui.setText("summary-inventory-total", total);

    BLOOD_GROUPS.forEach(function (group) {
      const units = byGroup[group] || 0;
      grid.appendChild(
        ui.el("div", { className: "inventory-tile" }, [
          ui.el("div", { className: "inventory-group", text: group }),
          ui.el("div", { className: "inventory-units tabular", text: units })
        ])
      );
    });
  }

  function renderRequestsTable() {
    const container = document.getElementById("requests-table-container");
    ui.clear(container);

    const openCount = requestsCache.filter(function (r) { return r.status === "OPEN"; }).length;
    ui.setText("summary-open-requests", openCount);

    if (!requestsCache.length) {
      container.appendChild(
        ui.el("div", { className: "empty-state" }, [
          ui.el("p", { text: "No blood requests created yet." }),
          ui.el("p", { text: "Verified hospitals can post a new blood request above." })
        ])
      );
      return;
    }

    const tbody = ui.el("tbody");
    requestsCache.forEach(function (req) {
      const isSelected = req.id === selectedRequestId;
      const tr = ui.el("tr", { className: isSelected ? "request-row-selected" : "" });

      const actions = [];
      const viewBtn = ui.el("button", {
        type: "button",
        className: "btn btn-secondary btn-sm",
        text: "Matches (" + req.matchedDonorCount + ")"
      });
      viewBtn.addEventListener("click", function () {
        selectRequest(req.id);
      });
      actions.push(viewBtn);

      if (req.status === "OPEN" && hospitalProfile && hospitalProfile.verificationStatus === "VERIFIED") {
        if (req.unitsFulfilled > 0) {
          const closeBtn = ui.el("button", {
            type: "button",
            className: "btn btn-ghost btn-sm",
            text: "Close"
          });
          closeBtn.addEventListener("click", function () { handleCloseRequest(req.id); });
          actions.push(closeBtn);
        } else {
          const cancelBtn = ui.el("button", {
            type: "button",
            className: "btn btn-danger btn-sm",
            text: "Cancel"
          });
          cancelBtn.addEventListener("click", function () { handleCancelRequest(req.id); });
          actions.push(cancelBtn);
        }
      }

      tr.appendChild(ui.el("td", { className: "mono", text: "#" + req.id }));
      tr.appendChild(ui.el("td", null, [ui.bloodBadge(req.bloodGroup)]));
      tr.appendChild(ui.el("td", null, [ui.urgencyBadge(req.urgency)]));
      tr.appendChild(ui.el("td", { className: "tabular", text: req.unitsFulfilled + " / " + req.unitsNeeded }));
      tr.appendChild(ui.el("td", null, [ui.statusBadge(req.status)]));
      tr.appendChild(ui.el("td", { className: "tabular", text: ui.formatDateTime(req.requiredBy) }));
      tr.appendChild(ui.el("td", null, [ui.el("div", { className: "table-actions" }, actions)]));
      tbody.appendChild(tr);
    });

    const table = ui.el("table", { className: "data-table" }, [
      ui.el("thead", null, [
        ui.el("tr", null, [
          ui.el("th", { text: "ID" }),
          ui.el("th", { text: "Group" }),
          ui.el("th", { text: "Urgency" }),
          ui.el("th", { text: "Units" }),
          ui.el("th", { text: "Status" }),
          ui.el("th", { text: "Required by" }),
          ui.el("th", { text: "Actions" })
        ])
      ]),
      tbody
    ]);

    container.appendChild(ui.el("div", { className: "table-wrap" }, [table]));
  }

  async function selectRequest(requestId) {
    selectedRequestId = requestId;
    renderRequestsTable();
    const req = requestsCache.find(function (r) { return r.id === requestId; });
    ui.setText(
      "selected-request-subtitle",
      req
        ? "Request #" + req.id + " · " + req.bloodGroup + " (" + req.unitsFulfilled + "/" + req.unitsNeeded + " units, " + req.status + ")"
        : "Request #" + requestId
    );

    const container = document.getElementById("hospital-matches-container");
    ui.clear(container);
    container.appendChild(ui.el("div", { className: "empty-state" }, [ui.el("p", { text: "Loading ranked donors…" })]));

    try {
      const matches = await api.get("/api/requests/" + requestId + "/matches");
      renderMatches(req, matches || []);
    } catch (err) {
      ui.clear(container);
      container.appendChild(ui.el("div", { className: "banner banner-error", text: err.message || "Could not load matched donors." }));
    }
  }

  function renderMatches(req, matches) {
    const container = document.getElementById("hospital-matches-container");
    ui.clear(container);

    if (!matches.length) {
      container.appendChild(
        ui.el("div", { className: "empty-state" }, [
          ui.el("p", { text: "No matched donors for this request." }),
          ui.el("p", { text: "Eligible compatible donors are matched automatically when a request is created." })
        ])
      );
      return;
    }

    matches.forEach(function (match, idx) {
      const revealed = revealedByMatchId[match.matchId];
      const children = [
        ui.el("div", { className: "match-card-top" }, [
          ui.el("div", { className: "badge-row" }, [
            ui.el("span", { className: "badge badge-neutral tabular", text: "Rank #" + (idx + 1) }),
            ui.bloodBadge(match.bloodGroup),
            ui.statusBadge(match.status)
          ]),
          ui.el("span", { className: "tabular muted", text: "Score " + Number(match.score).toFixed(1) })
        ]),
        ui.el("div", { className: "match-card-meta" }, [
          ui.el("span", { text: "City: " + match.city }),
          ui.el("span", { className: "mono", text: "Phone: " + (revealed ? revealed.phone : match.maskedPhone) })
        ])
      ];

      if (match.declineReason) {
        children.push(ui.el("p", { className: "muted", text: "Decline reason: " + match.declineReason }));
      }

      if (revealed) {
        children.push(
          ui.el("div", { className: "revealed-box" }, [
            ui.el("strong", { text: "Revealed contact (audited)" }),
            ui.el("span", { text: "Name: " + (revealed.name || "—") }),
            ui.el("span", { className: "mono", text: "Phone: " + (revealed.phone || "—") }),
            ui.el("span", { text: "Email: " + (revealed.email || "—") })
          ])
        );
      }

      const actionButtons = [];
      if (match.status === "ACCEPTED" || match.status === "COMPLETED") {
        const revealBtn = ui.el("button", {
          type: "button",
          className: "btn btn-secondary btn-sm",
          text: revealed ? "Refresh contact" : "Reveal contact"
        });
        revealBtn.addEventListener("click", function () {
          handleRevealContact(req, match, revealBtn);
        });
        actionButtons.push(revealBtn);
      }

      if (match.status === "ACCEPTED" && req && req.status === "OPEN") {
        const completeBtn = ui.el("button", {
          type: "button",
          className: "btn btn-success btn-sm",
          text: "Mark donation completed"
        });
        completeBtn.addEventListener("click", function () {
          handleCompleteDonation(req, match, completeBtn);
        });
        actionButtons.push(completeBtn);
      }

      if (actionButtons.length) {
        children.push(ui.el("div", { className: "match-card-actions" }, actionButtons));
      }

      container.appendChild(ui.el("article", { className: "match-card" }, children));
    });
  }

  async function handleRevealContact(req, match, button) {
    button.disabled = true;
    try {
      const contact = await api.post("/api/requests/" + match.requestId + "/matches/" + match.matchId + "/reveal", {});
      revealedByMatchId[match.matchId] = contact;
      ui.toast("Donor contact revealed and recorded in audit log.", "success");
      await selectRequest(match.requestId);
    } catch (err) {
      ui.showBanner("hospital-banner", err.message || "Could not reveal donor contact.", "error");
      button.disabled = false;
    }
  }

  async function handleCompleteDonation(req, match, button) {
    const remaining = Math.max(1, req.unitsNeeded - req.unitsFulfilled);
    const res = await ui.openDialog({
      title: "Record completed donation",
      message: "Confirm the number of blood units donated. Your hospital blood inventory and the donor's last-donation date will update automatically.",
      confirmLabel: "Confirm completion",
      confirmClass: "btn-success",
      input: {
        label: "Units donated",
        type: "number",
        min: 1,
        max: remaining,
        value: 1,
        required: true
      }
    });
    if (!res.confirmed) {
      return;
    }
    button.disabled = true;
    try {
      const completion = await api.post(
        "/api/requests/" + match.requestId + "/matches/" + match.matchId + "/complete",
        { units: Number(res.value) }
      );
      ui.toast(
        "Donation recorded. " + completion.bloodGroup + " stock is now " + completion.hospitalInventoryUnits + " unit(s).",
        "success"
      );
      await refreshAll();
      await selectRequest(match.requestId);
    } catch (err) {
      ui.showBanner("hospital-banner", err.message || "Could not complete donation.", "error");
      button.disabled = false;
    }
  }

  async function handleCloseRequest(requestId) {
    const res = await ui.openDialog({
      title: "Close blood request #" + requestId + "?",
      message: "Closing marks this partially fulfilled request as CLOSED and withdraws remaining uncompleted matches.",
      confirmLabel: "Close request",
      confirmClass: "btn-primary"
    });
    if (!res.confirmed) {
      return;
    }
    try {
      await api.post("/api/requests/" + requestId + "/close", {});
      ui.toast("Blood request #" + requestId + " closed.", "success");
      await refreshAll();
    } catch (err) {
      ui.showBanner("hospital-banner", err.message || "Could not close request.", "error");
    }
  }

  async function handleCancelRequest(requestId) {
    const res = await ui.openDialog({
      title: "Cancel blood request #" + requestId + "?",
      message: "Cancelling an uncompleted request withdraws pending/accepted matches and reduces your hospital's trust score.",
      confirmLabel: "Cancel request",
      confirmClass: "btn-danger"
    });
    if (!res.confirmed) {
      return;
    }
    try {
      const result = await api.post("/api/requests/" + requestId + "/cancel", {});
      ui.toast("Request cancelled. Trust score is now " + result.trustScore + ".", "success");
      await refreshAll();
    } catch (err) {
      ui.showBanner("hospital-banner", err.message || "Could not cancel request.", "error");
    }
  }

  function wireCreateForm() {
    const form = document.getElementById("create-request-form");
    const blood = document.getElementById("req-blood-group");
    const units = document.getElementById("req-units");
    const urgency = document.getElementById("req-urgency");
    const requiredBy = document.getElementById("req-required-by");
    const ward = document.getElementById("req-ward");
    const notes = document.getElementById("req-notes");
    const submitBtn = document.getElementById("create-request-btn");

    form.addEventListener("submit", async function (e) {
      e.preventDefault();
      ui.clearBanner("create-request-banner");
      ui.clearFormErrors(form);

      let ok = true;
      if (!blood.value) {
        ui.setFieldError(blood, "Blood group is required.");
        ok = false;
      }
      const unitsNum = Number(units.value);
      if (!Number.isInteger(unitsNum) || unitsNum < 1) {
        ui.setFieldError(units, "Enter at least 1 unit.");
        ok = false;
      }
      const parsedDate = requiredBy.value ? new Date(requiredBy.value) : null;
      if (!parsedDate || Number.isNaN(parsedDate.getTime()) || parsedDate.getTime() <= Date.now()) {
        ui.setFieldError(requiredBy, "Required-by time must be in the future.");
        ok = false;
      }

      if (!ok) {
        const first = form.querySelector('[aria-invalid="true"]');
        if (first) {
          first.focus();
        }
        return;
      }

      submitBtn.disabled = true;
      submitBtn.textContent = "Posting request…";
      try {
        const created = await api.post("/api/requests", {
          bloodGroup: blood.value,
          unitsNeeded: unitsNum,
          urgency: urgency.value,
          requiredBy: parsedDate.toISOString(),
          ward: ward.value.trim() || null,
          notes: notes.value.trim() || null
        });
        form.reset();
        setDefaultRequiredBy();
        ui.showBanner(
          "create-request-banner",
          "Blood request #" + created.id + " created (" + created.matchedDonorCount + " eligible donor(s) matched).",
          "success"
        );
        await refreshAll();
        await selectRequest(created.id);
      } catch (err) {
        ui.applyServerFieldErrors(form, err.message);
        ui.showBanner("create-request-banner", err.message || "Could not create blood request.", "error");
      } finally {
        if (hospitalProfile && hospitalProfile.verificationStatus === "VERIFIED") {
          submitBtn.disabled = false;
        }
        submitBtn.textContent = "Create blood request";
      }
    });
  }

  async function refreshAll() {
    ui.clearBanner("hospital-banner");
    try {
      const profile = await api.get("/api/hospitals/me");
      renderProfile(profile);

      if (profile.verificationStatus !== "VERIFIED") {
        requestsCache = [];
        selectedRequestId = null;
        ui.setText("summary-open-requests", 0);
        const container = document.getElementById("requests-table-container");
        ui.clear(container);
        container.appendChild(
          ui.el("div", { className: "empty-state" }, [
            ui.el("p", { text: "Blood requests unlock once an administrator verifies your hospital licence." }),
            ui.el("p", { text: "Your uploaded licence PDF is available above via Download licence PDF." })
          ])
        );
        return;
      }

      const requests = await api.get("/api/requests");
      requestsCache = Array.isArray(requests) ? requests : [];
      renderRequestsTable();
      if (selectedRequestId && requestsCache.some(function (r) { return r.id === selectedRequestId; })) {
        await selectRequest(selectedRequestId);
      }
    } catch (err) {
      ui.showBanner("hospital-banner", err.message || "Could not load hospital data.", "error");
    }
  }

  document.addEventListener("DOMContentLoaded", async function () {
    setDefaultRequiredBy();
    wireCreateForm();
    document.getElementById("refresh-hospital-btn").addEventListener("click", refreshAll);

    const account = await ui.initDashboardHeader("HOSPITAL");
    if (!account) {
      return;
    }
    await refreshAll();
  });
})();

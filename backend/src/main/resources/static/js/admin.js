(function () {
  "use strict";

  const api = window.DonorNexaApi;
  const ui = window.DonorNexaUi;

  const BLOOD_GROUPS = ["A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"];

  let citiesCache = [];
  let weeklyChart = null;
  let demandSupplyChart = null;
  let fulfilmentChart = null;
  let lastWeeklyData = null;
  let lastDemandSupplyData = null;
  let lastFulfilmentData = null;

  function chartPalette() {
    const cs = getComputedStyle(document.documentElement);
    return {
      accent: cs.getPropertyValue("--accent").trim() || "#1d4ed8",
      flare: cs.getPropertyValue("--flare").trim() || "#e11d48",
      supply: cs.getPropertyValue("--chart-supply").trim() || "#0d9488",
      fulfilled: cs.getPropertyValue("--chart-fulfilled").trim() || "#059669",
      track: cs.getPropertyValue("--chart-track").trim() || "#dce4f0",
      grid: cs.getPropertyValue("--chart-grid").trim() || "rgba(15, 23, 42, 0.08)",
      tick: cs.getPropertyValue("--chart-tick").trim() || "#415066"
    };
  }

  // Explorer state with race-safety (AbortController + monotonic sequence number).
  const explorerState = {
    resource: "donors",
    page: 0,
    size: 20,
    sort: "id",
    dir: "DESC",
    filters: {},
    totalPages: 0,
    totalElements: 0,
    seq: 0,
    abortController: null
  };

  const DEFAULT_SORTS = {
    donors: "id",
    hospitals: "createdAt",
    users: "createdAt",
    requests: "createdAt",
    donations: "donatedOn",
    "audit-logs": "occurredAt"
  };

  /* -------------------- Charts (#15) -------------------- */
  function buildRangeParams() {
    const params = new URLSearchParams();
    const fromVal = document.getElementById("chart-from").value;
    const toVal = document.getElementById("chart-to").value;
    if (fromVal) {
      params.set("from", fromVal);
    }
    if (toVal) {
      params.set("to", toVal);
    }
    const qs = params.toString();
    return qs ? "?" + qs : "";
  }

  function renderWeeklyChart(data) {
    lastWeeklyData = data;
    ui.setText("chart-weekly-meta", (data.totalRequests || 0) + " requests (" + data.from + " to " + data.to + ")");
    if (typeof window.Chart !== "function") {
      return;
    }
    const p = chartPalette();
    const labels = (data.weeks || []).map(function (w) { return w.weekStart; });
    const counts = (data.weeks || []).map(function (w) { return w.requestCount; });
    const ctx = document.getElementById("chart-requests-weekly").getContext("2d");

    if (weeklyChart) {
      weeklyChart.destroy();
    }
    weeklyChart = new window.Chart(ctx, {
      type: "line",
      data: {
        labels,
        datasets: [
          {
            label: "Requests created",
            data: counts,
            borderColor: p.accent,
            backgroundColor: "rgba(59, 130, 246, 0.14)",
            pointBackgroundColor: p.flare,
            pointBorderColor: p.accent,
            borderWidth: 2.2,
            fill: true,
            tension: 0.25,
            pointRadius: 3.5
          }
        ]
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        plugins: { legend: { display: false } },
        scales: {
          x: {
            ticks: { color: p.tick },
            grid: { color: p.grid }
          },
          y: {
            beginAtZero: true,
            suggestedMax: 4,
            ticks: { precision: 0, color: p.tick },
            grid: { color: p.grid }
          }
        }
      }
    });
  }

  function renderDemandSupplyChart(points) {
    lastDemandSupplyData = points;
    const list = Array.isArray(points) ? points : [];
    const totalDemand = list.reduce(function (sum, pt) { return sum + Number(pt.demandUnits || 0); }, 0);
    const totalSupply = list.reduce(function (sum, pt) { return sum + Number(pt.supplyUnits || 0); }, 0);
    ui.setText("chart-ds-meta", "Open demand: " + totalDemand + " units · Stock: " + totalSupply + " units");

    if (typeof window.Chart !== "function") {
      return;
    }
    const p = chartPalette();
    const labels = list.map(function (pt) { return pt.bloodGroup; });
    const demand = list.map(function (pt) { return pt.demandUnits; });
    const supply = list.map(function (pt) { return pt.supplyUnits; });
    const ctx = document.getElementById("chart-demand-supply").getContext("2d");

    if (demandSupplyChart) {
      demandSupplyChart.destroy();
    }
    demandSupplyChart = new window.Chart(ctx, {
      type: "bar",
      data: {
        labels,
        datasets: [
          { label: "Open demand", data: demand, backgroundColor: p.flare, borderRadius: 4 },
          { label: "In stock", data: supply, backgroundColor: p.supply, borderRadius: 4 }
        ]
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        plugins: {
          legend: { labels: { color: p.tick } }
        },
        scales: {
          x: {
            ticks: { color: p.tick },
            grid: { color: p.grid }
          },
          y: {
            beginAtZero: true,
            suggestedMax: 4,
            ticks: { precision: 0, color: p.tick },
            grid: { color: p.grid }
          }
        }
      }
    });
  }

  function renderFulfilmentChart(data) {
    lastFulfilmentData = data;
    const emptyBox = document.getElementById("chart-fulfilment-empty");
    const stageBox = document.getElementById("chart-fulfilment-stage");

    if (!data.hasData) {
      ui.setText(
        "chart-fulfilment-meta",
        "No cohort requests · Cancelled: " + (data.cancelledRequests || 0)
      );
      ui.setText("chart-fulfilment-empty-text", data.message || "No data");
      emptyBox.classList.remove("hidden");
      stageBox.classList.add("hidden");
      if (fulfilmentChart) {
        fulfilmentChart.destroy();
        fulfilmentChart = null;
      }
      return;
    }

    emptyBox.classList.add("hidden");
    stageBox.classList.remove("hidden");
    const pct = Number(data.fulfilmentPct || 0);
    const completed = Number(data.totalCompletedUnits || 0);
    const requested = Number(data.totalRequestedUnits || 0);
    const shortfall = Math.max(0, requested - completed);
    ui.setText(
      "chart-fulfilment-meta",
      pct.toFixed(1) + "% fulfilled (" + completed + "/" + requested + " units) · Cancelled: " + (data.cancelledRequests || 0)
    );

    if (typeof window.Chart !== "function") {
      return;
    }
    const p = chartPalette();
    const ctx = document.getElementById("chart-fulfilment-rate").getContext("2d");
    if (fulfilmentChart) {
      fulfilmentChart.destroy();
    }
    fulfilmentChart = new window.Chart(ctx, {
      type: "doughnut",
      data: {
        labels: ["Completed units", "Unfulfilled shortfall"],
        datasets: [
          {
            data: [completed, shortfall],
            backgroundColor: [p.fulfilled, p.track],
            borderWidth: 0
          }
        ]
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        cutout: "66%",
        plugins: {
          legend: { labels: { color: p.tick } }
        }
      }
    });
  }

  window.addEventListener("dn:themechange", function () {
    if (lastWeeklyData) {
      renderWeeklyChart(lastWeeklyData);
    }
    if (lastDemandSupplyData) {
      renderDemandSupplyChart(lastDemandSupplyData);
    }
    if (lastFulfilmentData) {
      renderFulfilmentChart(lastFulfilmentData);
    }
  });

  async function loadCharts() {
    ui.clearBanner("admin-banner");
    const qs = buildRangeParams();
    try {
      const results = await Promise.all([
        api.get("/api/admin/stats/requests-per-week" + qs),
        api.get("/api/admin/stats/demand-vs-supply"),
        api.get("/api/admin/stats/fulfilment-rate" + qs)
      ]);
      renderWeeklyChart(results[0]);
      renderDemandSupplyChart(results[1]);
      renderFulfilmentChart(results[2]);
    } catch (err) {
      ui.showBanner("admin-banner", err.message || "Could not load dashboard charts.", "error");
    }
  }

  /* -------------------- Explorer Filters, Debounce & Race-Safety (#35) -------------------- */
  function buildExplorerQuery(includePaging) {
    const params = new URLSearchParams();
    Object.keys(explorerState.filters).forEach(function (key) {
      const val = explorerState.filters[key];
      if (val !== undefined && val !== null && String(val).trim() !== "") {
        params.set(key, String(val).trim());
      }
    });
    if (explorerState.sort) {
      params.set("sort", explorerState.sort);
      params.set("dir", explorerState.dir);
    }
    if (includePaging) {
      params.set("page", String(explorerState.page));
      params.set("size", String(explorerState.size));
    }
    return params.toString();
  }

  function updateExportHref() {
    const btn = document.getElementById("export-csv-btn");
    const qs = buildExplorerQuery(false);
    btn.href = "/api/admin/" + explorerState.resource + "/export" + (qs ? "?" + qs : "");
  }

  const debouncedReload = ui.debounce(function () {
    explorerState.page = 0;
    loadExplorerData();
  }, 300);

  function addFilterField(host, id, labelText, control) {
    const field = ui.el("div", { className: "field" }, [
      ui.el("label", { for: id, text: labelText }),
      control
    ]);
    host.appendChild(field);
  }

  function makeSelect(id, options, filterKey) {
    const sel = ui.el("select", { id });
    options.forEach(function (opt) {
      sel.appendChild(ui.el("option", { value: opt.value, text: opt.label }));
    });
    sel.value = explorerState.filters[filterKey] || "";
    sel.addEventListener("change", function () {
      explorerState.filters[filterKey] = sel.value;
      explorerState.page = 0;
      loadExplorerData();
    });
    return sel;
  }

  function renderExplorerFilters() {
    const host = document.getElementById("explorer-filters");
    ui.clear(host);

    const searchInput = ui.el("input", {
      id: "explorer-search",
      type: "search",
      placeholder: "Search " + explorerState.resource.replace("-", " ") + "…",
      value: explorerState.filters.q || ""
    });
    searchInput.addEventListener("input", function () {
      explorerState.filters.q = searchInput.value;
      debouncedReload();
    });
    addFilterField(host, "explorer-search", "Search", searchInput);

    const cityOpts = [{ value: "", label: "All cities" }].concat(
      citiesCache.map(function (c) { return { value: String(c.id), label: c.name }; })
    );
    const bloodOpts = [{ value: "", label: "All groups" }].concat(
      BLOOD_GROUPS.map(function (g) { return { value: g, label: g }; })
    );

    if (explorerState.resource === "donors") {
      addFilterField(host, "f-blood", "Blood group", makeSelect("f-blood", bloodOpts, "bloodGroup"));
      addFilterField(host, "f-city", "City", makeSelect("f-city", cityOpts, "cityId"));
      addFilterField(host, "f-avail", "Availability", makeSelect("f-avail", [
        { value: "", label: "Any" },
        { value: "true", label: "Available" },
        { value: "false", label: "Unavailable" }
      ], "available"));
    } else if (explorerState.resource === "hospitals") {
      addFilterField(host, "f-city", "City", makeSelect("f-city", cityOpts, "cityId"));
      addFilterField(host, "f-verif", "Verification", makeSelect("f-verif", [
        { value: "", label: "All statuses" },
        { value: "PENDING", label: "Pending" },
        { value: "VERIFIED", label: "Verified" },
        { value: "REJECTED", label: "Rejected" }
      ], "verificationStatus"));
    } else if (explorerState.resource === "users") {
      addFilterField(host, "f-role", "Role", makeSelect("f-role", [
        { value: "", label: "All roles" },
        { value: "DONOR", label: "Donor" },
        { value: "HOSPITAL", label: "Hospital" },
        { value: "ADMIN", label: "Admin" }
      ], "role"));
      addFilterField(host, "f-active", "Status", makeSelect("f-active", [
        { value: "", label: "All" },
        { value: "true", label: "Active" },
        { value: "false", label: "Blocked" }
      ], "active"));
    } else if (explorerState.resource === "requests") {
      addFilterField(host, "f-blood", "Blood group", makeSelect("f-blood", bloodOpts, "bloodGroup"));
      addFilterField(host, "f-urgency", "Urgency", makeSelect("f-urgency", [
        { value: "", label: "All urgencies" },
        { value: "CRITICAL", label: "Critical" },
        { value: "URGENT", label: "Urgent" },
        { value: "NORMAL", label: "Normal" }
      ], "urgency"));
      addFilterField(host, "f-status", "Status", makeSelect("f-status", [
        { value: "", label: "All statuses" },
        { value: "OPEN", label: "Open" },
        { value: "FULFILLED", label: "Fulfilled" },
        { value: "CLOSED", label: "Closed" },
        { value: "EXPIRED", label: "Expired" },
        { value: "CANCELLED", label: "Cancelled" }
      ], "status"));
    } else if (explorerState.resource === "donations") {
      addFilterField(host, "f-blood", "Blood group", makeSelect("f-blood", bloodOpts, "bloodGroup"));
    } else if (explorerState.resource === "audit-logs") {
      const entityInput = ui.el("input", {
        id: "f-entity",
        type: "text",
        placeholder: "e.g. HOSPITAL, USER",
        value: explorerState.filters.entity || ""
      });
      entityInput.addEventListener("input", function () {
        explorerState.filters.entity = entityInput.value;
        debouncedReload();
      });
      addFilterField(host, "f-entity", "Entity", entityInput);

      const actionInput = ui.el("input", {
        id: "f-action",
        type: "text",
        placeholder: "e.g. REVEAL, VERIFY",
        value: explorerState.filters.action || ""
      });
      actionInput.addEventListener("input", function () {
        explorerState.filters.action = actionInput.value;
        debouncedReload();
      });
      addFilterField(host, "f-action", "Action", actionInput);
    }

    const resetBtn = ui.el("button", {
      type: "button",
      className: "btn btn-ghost btn-sm",
      text: "Clear filters",
      onClick: function () {
        explorerState.filters = {};
        explorerState.page = 0;
        renderExplorerFilters();
        loadExplorerData();
      }
    });
    host.appendChild(ui.el("div", { className: "filter-bar-actions" }, [resetBtn]));
  }

  function makeSortableHeader(label, sortKey) {
    if (!sortKey) {
      return ui.el("th", { text: label });
    }
    const active = explorerState.sort === sortKey;
    const arrow = active ? (explorerState.dir === "ASC" ? " ↑" : " ↓") : "";
    const btn = ui.el("button", {
      type: "button",
      className: "sort-btn",
      text: label + arrow,
      onClick: function () {
        if (explorerState.sort === sortKey) {
          explorerState.dir = explorerState.dir === "ASC" ? "DESC" : "ASC";
        } else {
          explorerState.sort = sortKey;
          explorerState.dir = "ASC";
        }
        explorerState.page = 0;
        loadExplorerData();
      }
    });
    return ui.el("th", { "aria-sort": active ? (explorerState.dir === "ASC" ? "ascending" : "descending") : "none" }, [btn]);
  }

  async function loadExplorerData() {
    ui.clearBanner("explorer-banner");
    updateExportHref();

    if (explorerState.abortController) {
      explorerState.abortController.abort();
    }
    const controller = new AbortController();
    explorerState.abortController = controller;
    const currentSeq = ++explorerState.seq;

    const qs = buildExplorerQuery(true);
    try {
      const data = await api.get("/api/admin/" + explorerState.resource + "?" + qs, {
        signal: controller.signal
      });
      // Ignore any stale response that resolved out of order.
      if (currentSeq !== explorerState.seq) {
        return;
      }
      explorerState.totalPages = data.totalPages || 0;
      explorerState.totalElements = data.totalElements || 0;
      renderExplorerTable(data.items || []);
      renderPager(data);
    } catch (err) {
      if (err && err.name === "AbortError") {
        return;
      }
      if (currentSeq !== explorerState.seq) {
        return;
      }
      ui.showBanner("explorer-banner", err.message || "Could not load records.", "error");
    }
  }

  function renderPager(data) {
    const total = data.totalElements || 0;
    const pages = Math.max(1, data.totalPages || 1);
    const current = (data.page || 0) + 1;
    ui.setText("pager-summary", "Page " + current + " of " + pages + " · " + total + " record(s)");
    document.getElementById("pager-prev-btn").disabled = (data.page || 0) <= 0;
    document.getElementById("pager-next-btn").disabled = (data.page || 0) + 1 >= (data.totalPages || 0);
  }

  function renderExplorerTable(items) {
    const host = document.getElementById("explorer-table-host");
    ui.clear(host);

    if (!items.length) {
      host.appendChild(
        ui.el("div", { className: "empty-state" }, [
          ui.el("p", { text: "No matching records found." })
        ])
      );
      return;
    }

    const res = explorerState.resource;
    const theadRow = ui.el("tr");
    const tbody = ui.el("tbody");

    if (res === "donors") {
      [
        ["ID", "id"], ["Name", "name"], ["Email", null], ["Group", "bloodGroup"],
        ["City", "city"], ["Weight", null], ["Available", "available"], ["Last donation", "lastDonationDate"]
      ].forEach(function (c) { theadRow.appendChild(makeSortableHeader(c[0], c[1])); });

      items.forEach(function (d) {
        tbody.appendChild(ui.el("tr", null, [
          ui.el("td", { className: "mono", text: "#" + d.id }),
          ui.el("td", { text: d.name || "—" }),
          ui.el("td", { text: d.email }),
          ui.el("td", null, [ui.bloodBadge(d.bloodGroup)]),
          ui.el("td", { text: d.city }),
          ui.el("td", { className: "tabular", text: d.weightKg + " kg" }),
          ui.el("td", null, [ui.statusBadge(d.available ? "ACTIVE" : "INELIGIBLE")]),
          ui.el("td", { className: "tabular", text: ui.formatDate(d.lastDonationDate) })
        ]));
      });
    } else if (res === "hospitals") {
      [
        ["ID", "id"], ["Hospital", "name"], ["City", "city"], ["Status", "verificationStatus"],
        ["Trust", "trustScore"], ["Created", "createdAt"], ["Actions", null]
      ].forEach(function (c) { theadRow.appendChild(makeSortableHeader(c[0], c[1])); });

      items.forEach(function (h) {
        const actions = [
          ui.el("a", {
            className: "btn btn-ghost btn-sm",
            href: "/api/admin/hospitals/" + h.id + "/licence",
            text: "Licence PDF"
          })
        ];
        if (h.verificationStatus !== "VERIFIED") {
          actions.push(ui.el("button", {
            type: "button",
            className: "btn btn-success btn-sm",
            text: "Verify",
            onClick: function () { handleVerifyHospital(h); }
          }));
        }
        if (h.verificationStatus !== "REJECTED") {
          actions.push(ui.el("button", {
            type: "button",
            className: "btn btn-danger btn-sm",
            text: "Reject",
            onClick: function () { handleRejectHospital(h); }
          }));
        }

        tbody.appendChild(ui.el("tr", null, [
          ui.el("td", { className: "mono", text: "#" + h.id }),
          ui.el("td", null, [
            ui.el("div", { text: h.name }),
            ui.el("div", { className: "field-hint", text: h.email })
          ]),
          ui.el("td", { text: h.city }),
          ui.el("td", null, [ui.statusBadge(h.verificationStatus)]),
          ui.el("td", { className: "tabular", text: h.trustScore + " / 100" }),
          ui.el("td", { className: "tabular", text: ui.formatDateTime(h.createdAt) }),
          ui.el("td", null, [ui.el("div", { className: "table-actions" }, actions)])
        ]));
      });
    } else if (res === "users") {
      [
        ["ID", "id"], ["Name", "name"], ["Email", "email"], ["Role", "role"],
        ["Status", "active"], ["Created", "createdAt"], ["Action", null]
      ].forEach(function (c) { theadRow.appendChild(makeSortableHeader(c[0], c[1])); });

      items.forEach(function (u) {
        const toggleBtn = ui.el("button", {
          type: "button",
          className: "btn btn-sm " + (u.active ? "btn-danger" : "btn-success"),
          text: u.active ? "Block" : "Unblock",
          onClick: function () { handleToggleBlockUser(u); }
        });

        tbody.appendChild(ui.el("tr", null, [
          ui.el("td", { className: "mono", text: "#" + u.id }),
          ui.el("td", { text: u.name || "—" }),
          ui.el("td", { text: u.email }),
          ui.el("td", null, [ui.el("span", { className: "badge badge-neutral", text: u.role })]),
          ui.el("td", null, [ui.statusBadge(u.active ? "ACTIVE" : "BLOCKED")]),
          ui.el("td", { className: "tabular", text: ui.formatDateTime(u.createdAt) }),
          ui.el("td", null, [toggleBtn])
        ]));
      });
    } else if (res === "requests") {
      [
        ["ID", "id"], ["Hospital", "hospital"], ["Group", "bloodGroup"], ["Urgency", "urgency"],
        ["Units", null], ["Status", "status"], ["Created", "createdAt"], ["Expires", "expiresAt"]
      ].forEach(function (c) { theadRow.appendChild(makeSortableHeader(c[0], c[1])); });

      items.forEach(function (r) {
        tbody.appendChild(ui.el("tr", null, [
          ui.el("td", { className: "mono", text: "#" + r.id }),
          ui.el("td", null, [
            ui.el("div", { text: r.hospitalName }),
            ui.el("div", { className: "field-hint", text: r.city })
          ]),
          ui.el("td", null, [ui.bloodBadge(r.bloodGroup)]),
          ui.el("td", null, [ui.urgencyBadge(r.urgency)]),
          ui.el("td", { className: "tabular", text: r.unitsFulfilled + " / " + r.unitsNeeded }),
          ui.el("td", null, [ui.statusBadge(r.status)]),
          ui.el("td", { className: "tabular", text: ui.formatDateTime(r.createdAt) }),
          ui.el("td", { className: "tabular", text: ui.formatDateTime(r.expiresAt) })
        ]));
      });
    } else if (res === "donations") {
      [
        ["ID", "id"], ["Date", "donatedOn"], ["Donor", "donor"], ["Hospital", "hospital"],
        ["Group", null], ["Units", "units"], ["Verified by", null]
      ].forEach(function (c) { theadRow.appendChild(makeSortableHeader(c[0], c[1])); });

      items.forEach(function (dn) {
        tbody.appendChild(ui.el("tr", null, [
          ui.el("td", { className: "mono", text: "#" + dn.id }),
          ui.el("td", { className: "tabular", text: ui.formatDate(dn.donatedOn) }),
          ui.el("td", { text: dn.donorName || "Donor #" + dn.donorId }),
          ui.el("td", { text: dn.hospitalName }),
          ui.el("td", null, [ui.bloodBadge(dn.bloodGroup)]),
          ui.el("td", { className: "tabular", text: String(dn.units) }),
          ui.el("td", { text: dn.verifiedByDisplay || "—" })
        ]));
      });
    } else if (res === "audit-logs") {
      [
        ["Time", "occurredAt"], ["Actor", "actor"], ["Action", "action"],
        ["Entity", "entity"], ["Change (old → new)", null], ["IP", null]
      ].forEach(function (c) { theadRow.appendChild(makeSortableHeader(c[0], c[1])); });

      items.forEach(function (a) {
        const actorLabel = a.actorDisplay || "SYSTEM";
        const entityLabel = a.entity + (a.entityId != null ? " #" + a.entityId : "");
        const diffText = (a.oldValue || "—") + " → " + (a.newValue || "—");
        tbody.appendChild(ui.el("tr", null, [
          ui.el("td", { className: "tabular", text: ui.formatDateTime(a.occurredAt) }),
          ui.el("td", null, [
            ui.el("div", { text: actorLabel }),
            ui.el("div", { className: "field-hint", text: a.actorRole || "SYSTEM" })
          ]),
          ui.el("td", null, [ui.el("span", { className: "badge badge-neutral mono", text: a.action })]),
          ui.el("td", { className: "mono", text: entityLabel }),
          ui.el("td", { className: "audit-diff", text: diffText }),
          ui.el("td", { className: "mono", text: a.ipAddress || "—" })
        ]));
      });
    }

    const table = ui.el("table", { className: "data-table" }, [
      ui.el("thead", null, [theadRow]),
      tbody
    ]);
    host.appendChild(ui.el("div", { className: "table-wrap" }, [table]));
  }

  /* -------------------- Admin Operations (#34) -------------------- */
  async function handleVerifyHospital(hospital) {
    const res = await ui.openDialog({
      title: "Verify " + hospital.name + "?",
      message: "Once verified, this hospital can create emergency blood requests and reveal accepted donor contacts.",
      confirmLabel: "Verify hospital",
      confirmClass: "btn-success"
    });
    if (!res.confirmed) {
      return;
    }
    try {
      await api.post("/api/admin/hospitals/" + hospital.id + "/verify", {});
      ui.toast(hospital.name + " verified.", "success");
      await loadExplorerData();
    } catch (err) {
      ui.showBanner("explorer-banner", err.message || "Could not verify hospital.", "error");
    }
  }

  async function handleRejectHospital(hospital) {
    const res = await ui.openDialog({
      title: "Reject " + hospital.name,
      message: "Provide a reason for rejecting this hospital registration. This reason is logged in the audit trail.",
      confirmLabel: "Reject hospital",
      confirmClass: "btn-danger",
      input: {
        label: "Rejection reason",
        multiline: true,
        required: true,
        requiredMessage: "Rejection reason is required.",
        placeholder: "e.g. Licence PDF is expired or unreadable",
        maxlength: 500
      }
    });
    if (!res.confirmed) {
      return;
    }
    try {
      await api.post("/api/admin/hospitals/" + hospital.id + "/reject", { reason: res.value });
      ui.toast(hospital.name + " rejected.", "success");
      await loadExplorerData();
    } catch (err) {
      ui.showBanner("explorer-banner", err.message || "Could not reject hospital.", "error");
    }
  }

  async function handleToggleBlockUser(user) {
    const blocking = user.active;
    const res = await ui.openDialog({
      title: (blocking ? "Block " : "Unblock ") + user.email + "?",
      message: blocking
        ? "Blocking revokes access immediately and withdraws any open donor matches or hospital requests."
        : "Unblocking restores account access.",
      confirmLabel: blocking ? "Block user" : "Unblock user",
      confirmClass: blocking ? "btn-danger" : "btn-success"
    });
    if (!res.confirmed) {
      return;
    }
    try {
      const path = "/api/admin/users/" + user.id + (blocking ? "/block" : "/unblock");
      await api.post(path, {});
      ui.toast(user.email + (blocking ? " blocked." : " unblocked."), "success");
      await loadExplorerData();
    } catch (err) {
      ui.showBanner("explorer-banner", err.message || "Could not update user status.", "error");
    }
  }

  async function loadSettings() {
    try {
      const settings = await api.get("/api/admin/settings");
      document.getElementById("cooldown-days-input").value = settings.cooldownDays;
    } catch (err) {
      ui.showBanner("settings-banner", err.message || "Could not load cooldown setting.", "error");
    }
  }

  async function loadCities() {
    ui.clearBanner("cities-banner");
    try {
      citiesCache = await api.get("/api/admin/cities");
      renderCitiesTable();
    } catch (err) {
      ui.showBanner("cities-banner", err.message || "Could not load cities.", "error");
    }
  }

  function renderCitiesTable() {
    const host = document.getElementById("cities-table-host");
    ui.clear(host);
    if (!citiesCache.length) {
      host.appendChild(ui.el("div", { className: "empty-state" }, [ui.el("p", { text: "No cities configured." })]));
      return;
    }
    const tbody = ui.el("tbody");
    citiesCache.forEach(function (city) {
      const editBtn = ui.el("button", {
        type: "button",
        className: "btn btn-secondary btn-sm",
        text: "Edit",
        onClick: function () { handleEditCity(city); }
      });
      const delBtn = ui.el("button", {
        type: "button",
        className: "btn btn-danger btn-sm",
        text: "Delete",
        onClick: function () { handleDeleteCity(city); }
      });
      tbody.appendChild(ui.el("tr", null, [
        ui.el("td", { text: city.name }),
        ui.el("td", { text: city.province || "—" }),
        ui.el("td", null, [ui.el("div", { className: "table-actions" }, [editBtn, delBtn])])
      ]));
    });
    const table = ui.el("table", { className: "data-table" }, [
      ui.el("thead", null, [
        ui.el("tr", null, [
          ui.el("th", { text: "City" }),
          ui.el("th", { text: "Province" }),
          ui.el("th", { text: "Actions" })
        ])
      ]),
      tbody
    ]);
    host.appendChild(ui.el("div", { className: "table-wrap" }, [table]));
  }

  async function handleEditCity(city) {
    const res = await ui.openDialog({
      title: "Rename city: " + city.name,
      message: "Enter the updated city name (province stays \"" + (city.province || "—") + "\").",
      confirmLabel: "Save name",
      input: {
        label: "City name",
        value: city.name,
        required: true,
        maxlength: 100
      }
    });
    if (!res.confirmed) {
      return;
    }
    try {
      await api.put("/api/admin/cities/" + city.id, {
        name: res.value,
        province: city.province || null
      });
      ui.toast("City updated.", "success");
      await loadCities();
      renderExplorerFilters();
    } catch (err) {
      ui.showBanner("cities-banner", err.message || "Could not update city.", "error");
    }
  }

  async function handleDeleteCity(city) {
    const res = await ui.openDialog({
      title: "Delete " + city.name + "?",
      message: "Cities referenced by existing donors or hospitals cannot be deleted.",
      confirmLabel: "Delete city",
      confirmClass: "btn-danger"
    });
    if (!res.confirmed) {
      return;
    }
    try {
      await api.del("/api/admin/cities/" + city.id);
      ui.toast("City deleted.", "success");
      await loadCities();
      renderExplorerFilters();
    } catch (err) {
      ui.showBanner("cities-banner", err.message || "Could not delete city.", "error");
    }
  }

  function wireControls() {
    // Explorer tabs
    const tabBtns = Array.prototype.slice.call(document.querySelectorAll('[role="tab"][data-resource]'));
    tabBtns.forEach(function (btn) {
      btn.addEventListener("click", function () {
        const resName = btn.getAttribute("data-resource");
        tabBtns.forEach(function (b) { b.setAttribute("aria-selected", String(b === btn)); });
        explorerState.resource = resName;
        explorerState.filters = {};
        explorerState.page = 0;
        explorerState.sort = DEFAULT_SORTS[resName] || "id";
        explorerState.dir = "DESC";
        renderExplorerFilters();
        loadExplorerData();
      });
    });

    // Pager
    document.getElementById("pager-prev-btn").addEventListener("click", function () {
      if (explorerState.page > 0) {
        explorerState.page -= 1;
        loadExplorerData();
      }
    });
    document.getElementById("pager-next-btn").addEventListener("click", function () {
      if (explorerState.page + 1 < explorerState.totalPages) {
        explorerState.page += 1;
        loadExplorerData();
      }
    });
    document.getElementById("page-size-select").addEventListener("change", function (e) {
      explorerState.size = Number(e.target.value) || 20;
      explorerState.page = 0;
      loadExplorerData();
    });

    // Chart date range form
    document.getElementById("chart-range-form").addEventListener("submit", function (e) {
      e.preventDefault();
      loadCharts();
    });

    // Refresh all
    document.getElementById("admin-refresh-all-btn").addEventListener("click", function () {
      Promise.all([loadCharts(), loadExplorerData(), loadSettings(), loadCities()]);
    });

    // Settings form
    const settingsForm = document.getElementById("settings-form");
    const cooldownInput = document.getElementById("cooldown-days-input");
    const settingsBtn = document.getElementById("settings-save-btn");
    settingsForm.addEventListener("submit", async function (e) {
      e.preventDefault();
      ui.clearBanner("settings-banner");
      const val = Number(cooldownInput.value);
      if (!Number.isInteger(val) || val < 1 || val > 365) {
        ui.setFieldError(cooldownInput, "Cooldown days must be a whole number between 1 and 365.");
        cooldownInput.focus();
        return;
      }
      ui.setFieldError(cooldownInput, "");
      settingsBtn.disabled = true;
      try {
        const updated = await api.put("/api/admin/settings", { cooldownDays: val });
        cooldownInput.value = updated.cooldownDays;
        ui.showBanner("settings-banner", "Cooldown policy updated to " + updated.cooldownDays + " days.", "success");
      } catch (err) {
        ui.showBanner("settings-banner", err.message || "Could not save setting.", "error");
      } finally {
        settingsBtn.disabled = false;
      }
    });

    // City create form
    const cityForm = document.getElementById("city-create-form");
    const cityNameInput = document.getElementById("new-city-name");
    const cityProvinceInput = document.getElementById("new-city-province");
    const cityBtn = document.getElementById("city-create-btn");
    cityForm.addEventListener("submit", async function (e) {
      e.preventDefault();
      ui.clearBanner("cities-banner");
      if (!cityNameInput.value.trim()) {
        ui.setFieldError(cityNameInput, "City name is required.");
        cityNameInput.focus();
        return;
      }
      ui.setFieldError(cityNameInput, "");
      cityBtn.disabled = true;
      try {
        await api.post("/api/admin/cities", {
          name: cityNameInput.value.trim(),
          province: cityProvinceInput.value.trim() || null
        });
        cityForm.reset();
        ui.toast("City added.", "success");
        await loadCities();
        renderExplorerFilters();
      } catch (err) {
        ui.showBanner("cities-banner", err.message || "Could not add city.", "error");
      } finally {
        cityBtn.disabled = false;
      }
    });
  }

  document.addEventListener("DOMContentLoaded", async function () {
    wireControls();
    const account = await ui.initDashboardHeader("ADMIN");
    if (!account) {
      return;
    }
    await loadCities();
    renderExplorerFilters();
    await Promise.all([loadCharts(), loadExplorerData(), loadSettings()]);
  });
})();

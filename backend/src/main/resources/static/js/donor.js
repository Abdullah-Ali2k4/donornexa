(function () {
  "use strict";

  const api = window.DonorNexaApi;
  const ui = window.DonorNexaUi;
  const v = window.DonorNexaValidation;

  const MAX_PHOTO_BYTES = 2 * 1024 * 1024;
  let currentProfile = null;
  let citiesCache = [];

  function initTabs() {
    const pairs = [
      { tab: document.getElementById("tab-matches"), panel: document.getElementById("panel-matches") },
      { tab: document.getElementById("tab-profile"), panel: document.getElementById("panel-profile") },
      { tab: document.getElementById("tab-history"), panel: document.getElementById("panel-history") }
    ];

    pairs.forEach(function (entry) {
      entry.tab.addEventListener("click", function () {
        pairs.forEach(function (other) {
          const active = other === entry;
          other.tab.setAttribute("aria-selected", String(active));
          other.panel.classList.toggle("hidden", !active);
        });
      });
    });
  }

  function renderAvatar(profile, cacheBust) {
    const frame = document.getElementById("donor-avatar");
    ui.clear(frame);
    if (profile.hasPhoto) {
      const img = ui.el("img", {
        src: "/api/donors/me/photo" + (cacheBust ? "?t=" + cacheBust : ""),
        alt: (profile.name || "Donor") + " profile photo"
      });
      img.addEventListener("error", function () {
        ui.clear(frame);
        frame.textContent = initials(profile.name || profile.email);
      });
      frame.appendChild(img);
    } else {
      frame.textContent = initials(profile.name || profile.email);
    }
  }

  function initials(text) {
    const parts = String(text || "DN").trim().split(/\s+/);
    if (parts.length >= 2) {
      return (parts[0][0] + parts[1][0]).toUpperCase();
    }
    return String(text || "DN").slice(0, 2).toUpperCase();
  }

  function renderProfile(profile, cacheBust) {
    currentProfile = profile;
    ui.setText("donor-greeting", profile.name ? "Welcome, " + profile.name : "Donor workspace");
    ui.setText("summary-blood-city", profile.bloodGroup + " · " + profile.city);
    ui.setText("summary-availability", profile.available ? "Available for matching" : "Paused (unavailable)");
    ui.setText("summary-last-donation", profile.lastDonationDate ? ui.formatDate(profile.lastDonationDate) : "No donations yet");

    if (profile.cooldownEligible) {
      ui.setText("summary-eligibility", "Eligible now");
      ui.setText("summary-eligibility-note", profile.available ? "Ready to receive matches" : "Turn availability ON to receive matches");
    } else {
      ui.setText("summary-eligibility", ui.formatDate(profile.eligibleAgainOn));
      ui.setText("summary-eligibility-note", "Eligible to donate again on this date");
    }

    const availBtn = document.getElementById("toggle-availability-btn");
    availBtn.disabled = false;
    availBtn.className = "btn " + (profile.available ? "btn-success" : "btn-secondary");
    availBtn.textContent = profile.available ? "Availability: ON (Pause)" : "Availability: OFF (Turn ON)";

    // Sync edit form values
    document.getElementById("edit-name").value = profile.name || "";
    document.getElementById("edit-blood").value = profile.bloodGroup || "O+";
    if (citiesCache.length) {
      ui.populateCitySelect(document.getElementById("edit-city"), citiesCache, null);
    }
    document.getElementById("edit-city").value = String(profile.cityId || "");
    document.getElementById("edit-phone").value = profile.phone || "";
    document.getElementById("edit-dob").value = profile.dateOfBirth || "";
    document.getElementById("edit-weight").value = profile.weightKg != null ? profile.weightKg : "";
    document.getElementById("edit-cnic").value = profile.cnic || "";
    document.getElementById("edit-available").checked = Boolean(profile.available);

    renderAvatar(profile, cacheBust);
  }

  function renderBadges(container, badges) {
    ui.clear(container);
    if (!badges || !badges.length) {
      container.appendChild(ui.el("span", { className: "badge badge-neutral", text: "No milestone badges yet" }));
      return;
    }
    badges.forEach(function (label) {
      container.appendChild(ui.el("span", { className: "badge badge-success", text: label + " donation" }));
    });
  }

  async function loadHistory() {
    const container = document.getElementById("history-container");
    try {
      const history = await api.get("/api/donors/me/donations");
      ui.setText("summary-donations-count", history.totalDonations || 0);
      renderBadges(document.getElementById("summary-badges"), history.badges);
      renderBadges(document.getElementById("history-badges"), history.badges);

      ui.clear(container);
      if (!history.donations || !history.donations.length) {
        container.appendChild(
          ui.el("div", { className: "empty-state" }, [
            ui.el("p", { text: "No completed donations recorded yet." }),
            ui.el("p", { text: "Once a hospital confirms your completed donation, it appears here automatically." })
          ])
        );
        return;
      }

      const tbody = ui.el("tbody");
      history.donations.forEach(function (item) {
        tbody.appendChild(
          ui.el("tr", null, [
            ui.el("td", { className: "tabular", text: ui.formatDate(item.donatedOn) }),
            ui.el("td", { text: item.hospitalName }),
            ui.el("td", null, [ui.bloodBadge(item.bloodGroup)]),
            ui.el("td", { className: "tabular", text: item.units + " unit" + (item.units === 1 ? "" : "s") }),
            ui.el("td", { className: "mono", text: "#" + item.requestId })
          ])
        );
      });

      const table = ui.el("table", { className: "data-table" }, [
        ui.el("thead", null, [
          ui.el("tr", null, [
            ui.el("th", { text: "Date" }),
            ui.el("th", { text: "Hospital" }),
            ui.el("th", { text: "Blood group" }),
            ui.el("th", { text: "Units" }),
            ui.el("th", { text: "Request" })
          ])
        ]),
        tbody
      ]);
      container.appendChild(ui.el("div", { className: "table-wrap" }, [table]));
    } catch (err) {
      ui.clear(container);
      container.appendChild(ui.el("div", { className: "banner banner-error", text: err.message || "Could not load donation history." }));
    }
  }

  async function handleAccept(requestId, button) {
    const confirm = await ui.openDialog({
      title: "Accept blood request #" + requestId + "?",
      message: "Accepting reserves one unit and allows the hospital to reveal your contact details for coordination.",
      confirmLabel: "Accept match",
      confirmClass: "btn-success"
    });
    if (!confirm.confirmed) {
      return;
    }
    button.disabled = true;
    try {
      await api.post("/api/requests/" + requestId + "/accept", {});
      ui.toast("Match accepted. The hospital can now contact you.", "success");
      await loadMatches();
    } catch (err) {
      ui.showBanner("donor-banner", err.message || "Could not accept this match.", "error");
      button.disabled = false;
    }
  }

  async function handleDecline(requestId, button) {
    const result = await ui.openDialog({
      title: "Decline blood request #" + requestId,
      message: "You may optionally share a brief reason (for example, travelling or unwell).",
      confirmLabel: "Decline match",
      confirmClass: "btn-danger",
      input: {
        label: "Reason (optional)",
        multiline: true,
        placeholder: "Optional note",
        maxlength: 500
      }
    });
    if (!result.confirmed) {
      return;
    }
    button.disabled = true;
    try {
      await api.post("/api/requests/" + requestId + "/decline", {
        reason: result.value || null
      });
      ui.toast("Match declined.", "success");
      await loadMatches();
    } catch (err) {
      ui.showBanner("donor-banner", err.message || "Could not decline this match.", "error");
      button.disabled = false;
    }
  }

  async function loadMatches() {
    const list = document.getElementById("matches-list");
    const refreshBtn = document.getElementById("refresh-matches-btn");
    if (refreshBtn) {
      refreshBtn.disabled = true;
    }
    try {
      const matches = await api.get("/api/donors/me/matches");
      ui.clear(list);

      if (!matches || !matches.length) {
        list.appendChild(
          ui.el("div", { className: "empty-state" }, [
            ui.el("p", { text: "No matched blood requests yet." }),
            ui.el("p", { text: "When a verified hospital posts a compatible request and you are eligible, it will appear here." })
          ])
        );
        return;
      }

      matches.forEach(function (match) {
        const actionable = match.matchStatus === "PENDING" && match.requestStatus === "OPEN";
        const metaItems = [
          ui.el("span", { text: match.hospitalName + " · " + match.city }),
          ui.el("span", { className: "tabular", text: "Units: " + match.unitsFulfilled + " / " + match.unitsNeeded }),
          ui.el("span", { className: "tabular", text: "Required by: " + ui.formatDateTime(match.requiredBy) }),
          ui.el("span", { className: "tabular", text: "Match score: " + Number(match.score).toFixed(1) })
        ];
        if (match.ward) {
          metaItems.push(ui.el("span", { text: "Ward: " + match.ward }));
        }

        const children = [
          ui.el("div", { className: "match-card-top" }, [
            ui.el("div", { className: "badge-row" }, [
              ui.bloodBadge(match.bloodGroup),
              ui.urgencyBadge(match.urgency),
              ui.statusBadge(match.matchStatus),
              ui.el("span", { className: "badge badge-neutral", text: "Request: " + match.requestStatus })
            ]),
            ui.el("span", { className: "mono muted", text: "Request #" + match.requestId })
          ]),
          ui.el("div", { className: "match-card-meta" }, metaItems)
        ];

        if (match.notes) {
          children.push(ui.el("p", { className: "muted", text: "Notes: " + match.notes }));
        }
        if (match.declineReason) {
          children.push(ui.el("p", { className: "muted", text: "Decline reason: " + match.declineReason }));
        }

        if (actionable) {
          const acceptBtn = ui.el("button", {
            type: "button",
            className: "btn btn-success btn-sm",
            text: "Accept match"
          });
          const declineBtn = ui.el("button", {
            type: "button",
            className: "btn btn-danger btn-sm",
            text: "Decline match"
          });
          acceptBtn.addEventListener("click", function () { handleAccept(match.requestId, acceptBtn); });
          declineBtn.addEventListener("click", function () { handleDecline(match.requestId, declineBtn); });
          children.push(ui.el("div", { className: "match-card-actions" }, [acceptBtn, declineBtn]));
        }

        list.appendChild(ui.el("article", { className: "match-card" }, children));
      });
    } catch (err) {
      ui.clear(list);
      list.appendChild(ui.el("div", { className: "banner banner-error", text: err.message || "Could not load matches." }));
    } finally {
      if (refreshBtn) {
        refreshBtn.disabled = false;
      }
    }
  }

  function wireForms() {
    const availBtn = document.getElementById("toggle-availability-btn");
    availBtn.addEventListener("click", async function () {
      if (!currentProfile) {
        return;
      }
      availBtn.disabled = true;
      ui.clearBanner("donor-banner");
      try {
        const updated = await api.patch("/api/donors/me/availability", {
          available: !currentProfile.available
        });
        renderProfile(updated);
        ui.toast(updated.available ? "Availability turned ON." : "Availability paused.", "success");
      } catch (err) {
        ui.showBanner("donor-banner", err.message || "Could not update availability.", "error");
        availBtn.disabled = false;
      }
    });

    document.getElementById("refresh-matches-btn").addEventListener("click", loadMatches);

    // Photo upload
    const photoForm = document.getElementById("photo-upload-form");
    const photoInput = document.getElementById("donor-photo-input");
    const photoBtn = document.getElementById("photo-upload-btn");

    photoInput.addEventListener("change", function () {
      validatePhoto(photoInput);
    });

    photoForm.addEventListener("submit", async function (e) {
      e.preventDefault();
      if (!validatePhoto(photoInput)) {
        photoInput.focus();
        return;
      }
      const fd = new FormData();
      fd.append("photo", photoInput.files[0]);
      photoBtn.disabled = true;
      photoBtn.textContent = "Uploading…";
      try {
        await api.put("/api/donors/me/photo", fd);
        const refreshed = await api.get("/api/donors/me");
        renderProfile(refreshed, Date.now());
        photoInput.value = "";
        ui.toast("Profile photo updated.", "success");
      } catch (err) {
        ui.setFieldError(photoInput, err.message || "Photo upload failed.");
      } finally {
        photoBtn.disabled = false;
        photoBtn.textContent = "Upload photo";
      }
    });

    // Profile edit
    const editForm = document.getElementById("profile-edit-form");
    const eName = document.getElementById("edit-name");
    const eBlood = document.getElementById("edit-blood");
    const eCity = document.getElementById("edit-city");
    const ePhone = document.getElementById("edit-phone");
    const eDob = document.getElementById("edit-dob");
    const eWeight = document.getElementById("edit-weight");
    const eCnic = document.getElementById("edit-cnic");
    const eAvail = document.getElementById("edit-available");
    const saveBtn = document.getElementById("profile-save-btn");

    v.attachFieldValidation(ePhone, v.validateMobile, { required: true });
    v.attachFieldValidation(eCnic, v.validateCnic, { allowEmpty: true });

    editForm.addEventListener("submit", async function (e) {
      e.preventDefault();
      if (!currentProfile) {
        return;
      }
      ui.clearBanner("profile-banner");
      ui.clearFormErrors(editForm);

      let ok = true;
      if (!eName.value.trim()) {
        ui.setFieldError(eName, "Full name is required.");
        ok = false;
      }
      const phoneRes = v.validateMobile(ePhone.value, { required: true });
      if (!phoneRes.valid) {
        ui.setFieldError(ePhone, phoneRes.message);
        ok = false;
      }
      if (eCnic.value.trim()) {
        const cnicRes = v.validateCnic(eCnic.value);
        if (!cnicRes.valid) {
          ui.setFieldError(eCnic, cnicRes.message);
          ok = false;
        }
      }
      const weightNum = Number(eWeight.value);
      if (!eWeight.value || Number.isNaN(weightNum) || weightNum < 50) {
        ui.setFieldError(eWeight, "Weight must be at least 50 kg.");
        ok = false;
      }
      if (!eDob.value) {
        ui.setFieldError(eDob, "Date of birth is required.");
        ok = false;
      }

      if (!ok) {
        const first = editForm.querySelector('[aria-invalid="true"]');
        if (first) {
          first.focus();
        }
        return;
      }

      saveBtn.disabled = true;
      saveBtn.textContent = "Saving…";
      try {
        const updated = await api.put("/api/donors/" + currentProfile.id, {
          name: eName.value.trim(),
          bloodGroup: eBlood.value,
          cityId: Number(eCity.value),
          phone: ePhone.value.trim(),
          dateOfBirth: eDob.value,
          weightKg: weightNum,
          cnic: eCnic.value.trim() || null,
          available: eAvail.checked
        });
        renderProfile(updated);
        ui.showBanner("profile-banner", "Profile changes saved.", "success");
      } catch (err) {
        ui.applyServerFieldErrors(editForm, err.message);
        ui.showBanner("profile-banner", err.message || "Could not save profile.", "error");
      } finally {
        saveBtn.disabled = false;
        saveBtn.textContent = "Save profile changes";
      }
    });
  }

  function validatePhoto(input) {
    const file = input.files && input.files[0];
    if (!file) {
      ui.setFieldError(input, "Choose a JPG or PNG image first.");
      return false;
    }
    const allowed = ["image/jpeg", "image/png"];
    if (file.type && !allowed.includes(file.type)) {
      ui.setFieldError(input, "Only JPG and PNG images are accepted.");
      return false;
    }
    if (file.size > MAX_PHOTO_BYTES) {
      ui.setFieldError(input, "Photo must not exceed 2 MB.");
      return false;
    }
    ui.setFieldError(input, "");
    return true;
  }

  document.addEventListener("DOMContentLoaded", async function () {
    initTabs();
    wireForms();

    const account = await ui.initDashboardHeader("DONOR");
    if (!account) {
      return;
    }

    try {
      const results = await Promise.all([
        api.cities(),
        api.get("/api/donors/me")
      ]);
      citiesCache = results[0] || [];
      renderProfile(results[1]);
      await Promise.all([loadMatches(), loadHistory()]);
    } catch (err) {
      ui.showBanner("donor-banner", err.message || "Could not load donor profile.", "error");
    }
  });
})();

(function (root) {
  "use strict";

  const KARACHI_FMT = new Intl.DateTimeFormat("en-GB", {
    timeZone: "Asia/Karachi",
    year: "numeric",
    month: "short",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false
  });

  const DATE_FMT = new Intl.DateTimeFormat("en-GB", {
    year: "numeric",
    month: "short",
    day: "2-digit"
  });

  // Safe DOM element builder — always uses textContent, never innerHTML.
  function el(tag, attrs, children) {
    const node = document.createElement(tag);
    if (attrs) {
      Object.keys(attrs).forEach(function (key) {
        const val = attrs[key];
        if (val === undefined || val === null || val === false) {
          return;
        }
        if (key === "className") {
          node.className = val;
        } else if (key === "text") {
          node.textContent = String(val);
        } else if (key === "dataset" && typeof val === "object") {
          Object.keys(val).forEach(function (dk) {
            node.dataset[dk] = String(val[dk]);
          });
        } else if (key.startsWith("on") && typeof val === "function") {
          node.addEventListener(key.slice(2).toLowerCase(), val);
        } else if (val === true) {
          node.setAttribute(key, "");
        } else {
          node.setAttribute(key, String(val));
        }
      });
    }
    if (children !== undefined && children !== null) {
      const list = Array.isArray(children) ? children : [children];
      list.forEach(function (child) {
        if (child === undefined || child === null || child === false) {
          return;
        }
        if (typeof child === "string" || typeof child === "number") {
          node.appendChild(document.createTextNode(String(child)));
        } else {
          node.appendChild(child);
        }
      });
    }
    return node;
  }

  function clear(node) {
    if (!node) {
      return;
    }
    while (node.firstChild) {
      node.removeChild(node.firstChild);
    }
  }

  function setText(target, value) {
    const node = typeof target === "string" ? document.getElementById(target) : target;
    if (node) {
      node.textContent = value === undefined || value === null ? "" : String(value);
    }
  }

  function formatDateTime(isoString) {
    if (!isoString) {
      return "—";
    }
    const date = new Date(isoString);
    if (Number.isNaN(date.getTime())) {
      return String(isoString);
    }
    return KARACHI_FMT.format(date) + " PKT";
  }

  function formatDate(dateString) {
    if (!dateString) {
      return "—";
    }
    const parts = String(dateString).split("-");
    if (parts.length === 3) {
      const d = new Date(Number(parts[0]), Number(parts[1]) - 1, Number(parts[2]));
      if (!Number.isNaN(d.getTime())) {
        return DATE_FMT.format(d);
      }
    }
    return String(dateString);
  }

  function formatCountdown(ms) {
    const totalSec = Math.max(0, Math.floor(ms / 1000));
    const days = Math.floor(totalSec / 86400);
    const hours = Math.floor((totalSec % 86400) / 3600);
    const mins = Math.floor((totalSec % 3600) / 60);
    const secs = totalSec % 60;
    const pad = function (n) {
      return String(n).padStart(2, "0");
    };
    if (days > 0) {
      return days + "d " + pad(hours) + "h " + pad(mins) + "m " + pad(secs) + "s";
    }
    return pad(hours) + "h " + pad(mins) + "m " + pad(secs) + "s";
  }

  function urgencyBadge(urgency) {
    const u = String(urgency || "NORMAL").toUpperCase();
    let cls = "status-tag status-tag-normal";
    if (u === "CRITICAL") {
      cls = "status-tag status-tag-critical";
    } else if (u === "URGENT") {
      cls = "status-tag status-tag-urgent";
    }
    return el("span", { className: cls }, [
      el("span", { className: "status-tag-dot", "aria-hidden": "true" }),
      el("span", { text: u })
    ]);
  }

  function statusBadge(status) {
    const s = String(status || "").toUpperCase();
    let cls = "badge badge-neutral";
    if (["VERIFIED", "FULFILLED", "COMPLETED", "ACCEPTED", "ACTIVE", "ELIGIBLE"].includes(s)) {
      cls = "badge badge-success";
    } else if (["PENDING", "OPEN", "INELIGIBLE"].includes(s)) {
      cls = "badge badge-warn";
    } else if (["REJECTED", "CANCELLED", "EXPIRED", "DECLINED", "BLOCKED", "WITHDRAWN", "NO_RESPONSE"].includes(s)) {
      cls = "badge badge-critical";
    } else if (s === "CLOSED") {
      cls = "badge badge-normal";
    }
    return el("span", { className: cls, text: s.replace(/_/g, " ") });
  }

  function bloodBadge(group) {
    return el("span", { className: "badge-blood tabular", text: group || "—" });
  }

  function showBanner(container, message, variant) {
    const target = typeof container === "string" ? document.getElementById(container) : container;
    if (!target) {
      return;
    }
    clear(target);
    if (!message) {
      target.classList.add("hidden");
      return;
    }
    target.className = "banner banner-" + (variant || "info");
    target.setAttribute("role", variant === "error" ? "alert" : "status");
    target.appendChild(el("span", { text: message }));
    target.classList.remove("hidden");
  }

  function clearBanner(container) {
    const target = typeof container === "string" ? document.getElementById(container) : container;
    if (!target) {
      return;
    }
    clear(target);
    target.classList.add("hidden");
  }

  function ensureToastRegion() {
    let region = document.getElementById("dn-toast-region");
    if (!region) {
      region = el("div", {
        id: "dn-toast-region",
        className: "toast-region",
        role: "status",
        "aria-live": "polite"
      });
      document.body.appendChild(region);
    }
    return region;
  }

  function toast(message, variant) {
    const region = ensureToastRegion();
    const item = el("div", {
      className: "toast" + (variant ? " toast-" + variant : ""),
      text: message
    });
    region.appendChild(item);
    window.setTimeout(function () {
      if (item.parentNode) {
        item.parentNode.removeChild(item);
      }
    }, 4200);
  }

  function setFieldError(input, message) {
    if (!input) {
      return;
    }
    const text = message || "";
    input.setCustomValidity(text);
    input.setAttribute("aria-invalid", text ? "true" : "false");
    const errId = input.getAttribute("data-error-target");
    const errNode = errId ? document.getElementById(errId) : null;
    if (errNode) {
      errNode.textContent = text;
    }
  }

  function clearFormErrors(form) {
    if (!form) {
      return;
    }
    form.querySelectorAll("[data-error-target]").forEach(function (input) {
      setFieldError(input, "");
    });
  }

  // Maps GlobalExceptionHandler's "fieldName: reason; other: reason" to inline inputs.
  function applyServerFieldErrors(form, errorMessage) {
    if (!form || !errorMessage) {
      return false;
    }
    let matched = false;
    String(errorMessage).split(";").forEach(function (part) {
      const idx = part.indexOf(":");
      if (idx <= 0) {
        return;
      }
      const fieldName = part.slice(0, idx).trim();
      const msg = part.slice(idx + 1).trim();
      const input = form.querySelector('[name="' + CSS.escape(fieldName) + '"]');
      if (input) {
        setFieldError(input, msg);
        matched = true;
      }
    });
    return matched;
  }

  function debounce(fn, waitMs) {
    let timer = null;
    return function () {
      const args = arguments;
      const ctx = this;
      if (timer) {
        window.clearTimeout(timer);
      }
      timer = window.setTimeout(function () {
        timer = null;
        fn.apply(ctx, args);
      }, waitMs);
    };
  }

  // Accessible dialog replacing native prompt/confirm.
  function openDialog(options) {
    return new Promise(function (resolve) {
      const dialog = el("dialog", { className: "dn-dialog" });
      const form = el("form", { className: "dn-dialog-body", method: "dialog" });
      form.appendChild(el("h3", { text: options.title || "Confirm action" }));
      if (options.message) {
        form.appendChild(el("p", { className: "muted", text: options.message }));
      }

      let inputEl = null;
      let errEl = null;
      if (options.input) {
        const inpId = "dn-dialog-input-" + Date.now();
        const field = el("div", { className: "field" });
        field.appendChild(el("label", { for: inpId, text: options.input.label || "Details" }));
        if (options.input.multiline) {
          inputEl = el("textarea", {
            id: inpId,
            placeholder: options.input.placeholder || "",
            maxlength: options.input.maxlength || 500
          });
        } else {
          inputEl = el("input", {
            id: inpId,
            type: options.input.type || "text",
            min: options.input.min,
            max: options.input.max,
            value: options.input.value !== undefined ? options.input.value : "",
            placeholder: options.input.placeholder || ""
          });
        }
        errEl = el("span", { className: "field-error" });
        field.appendChild(inputEl);
        field.appendChild(errEl);
        form.appendChild(field);
      }

      const actions = el("div", { className: "dn-dialog-actions" });
      const cancelBtn = el("button", {
        type: "button",
        className: "btn btn-secondary",
        text: options.cancelLabel || "Cancel",
        onClick: function () {
          dialog.close("cancel");
        }
      });
      const confirmBtn = el("button", {
        type: "submit",
        className: "btn " + (options.confirmClass || "btn-primary"),
        text: options.confirmLabel || "Confirm"
      });
      actions.appendChild(cancelBtn);
      actions.appendChild(confirmBtn);
      form.appendChild(actions);
      dialog.appendChild(form);

      form.addEventListener("submit", function (e) {
        if (options.input && options.input.required && inputEl && !inputEl.value.trim()) {
          e.preventDefault();
          errEl.textContent = options.input.requiredMessage || "This field is required.";
          inputEl.setAttribute("aria-invalid", "true");
          inputEl.focus();
          return;
        }
        if (options.input && options.input.type === "number" && inputEl) {
          const val = Number(inputEl.value);
          if (!Number.isInteger(val) || (options.input.min !== undefined && val < options.input.min)) {
            e.preventDefault();
            errEl.textContent = "Enter a valid whole number.";
            inputEl.setAttribute("aria-invalid", "true");
            inputEl.focus();
            return;
          }
        }
        e.preventDefault();
        dialog.close("confirm");
      });

      dialog.addEventListener("close", function () {
        const confirmed = dialog.returnValue === "confirm";
        const value = inputEl ? inputEl.value.trim() : null;
        dialog.remove();
        resolve({ confirmed, value });
      });

      document.body.appendChild(dialog);
      dialog.showModal();
      if (inputEl) {
        inputEl.focus();
      }
    });
  }

  function populateCitySelect(selectEl, cities, includeEmptyLabel) {
    if (!selectEl) {
      return;
    }
    const previous = selectEl.value;
    clear(selectEl);
    if (includeEmptyLabel) {
      selectEl.appendChild(el("option", { value: "", text: includeEmptyLabel }));
    }
    (cities || []).forEach(function (city) {
      const label = city.province ? city.name + " (" + city.province + ")" : city.name;
      selectEl.appendChild(el("option", { value: city.id, text: label }));
    });
    if (previous) {
      selectEl.value = previous;
    }
  }

  async function initDashboardHeader(expectedRole) {
    const emailNode = document.getElementById("nav-user-email");
    const roleNode = document.getElementById("nav-user-role");
    const logoutBtn = document.getElementById("logout-btn");

    try {
      const account = await root.DonorNexaApi.me();
      if (expectedRole && account.role !== expectedRole) {
        window.location.replace(root.DonorNexaApi.roleHome(account.role));
        return null;
      }
      if (emailNode) {
        emailNode.textContent = account.email;
      }
      if (roleNode) {
        roleNode.textContent = account.role;
      }
      if (logoutBtn) {
        logoutBtn.addEventListener("click", async function () {
          logoutBtn.disabled = true;
          try {
            await root.DonorNexaApi.logout();
            window.location.href = "/";
          } catch (err) {
            logoutBtn.disabled = false;
            toast(err.message || "Sign out failed", "error");
          }
        });
      }
      await root.DonorNexaApi.ensureCsrf();
      return account;
    } catch (err) {
      if (err && err.status === 401) {
        window.location.replace("/login");
      }
      return null;
    }
  }

  root.DonorNexaUi = Object.freeze({
    el,
    clear,
    setText,
    formatDateTime,
    formatDate,
    formatCountdown,
    urgencyBadge,
    statusBadge,
    bloodBadge,
    showBanner,
    clearBanner,
    toast,
    setFieldError,
    clearFormErrors,
    applyServerFieldErrors,
    debounce,
    openDialog,
    populateCitySelect,
    initDashboardHeader
  });
})(window);

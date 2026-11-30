(function (root) {
  "use strict";

  // In-memory CSRF state only — never stored in localStorage or sessionStorage.
  let csrfState = null;

  class ApiError extends Error {
    constructor(status, message, payload) {
      super(message || "Request failed");
      this.name = "ApiError";
      this.status = status;
      this.payload = payload || null;
    }
  }

  async function refreshCsrf() {
    const res = await fetch("/api/csrf", {
      method: "GET",
      credentials: "same-origin",
      cache: "no-store",
      headers: { Accept: "application/json" }
    });
    if (!res.ok) {
      throw new ApiError(res.status, "Could not initialize security token");
    }
    const data = await res.json();
    csrfState = {
      token: data.token,
      headerName: data.headerName || "X-CSRF-TOKEN",
      parameterName: data.parameterName || "_csrf"
    };
    return csrfState;
  }

  async function ensureCsrf() {
    if (csrfState && csrfState.token) {
      return csrfState;
    }
    return refreshCsrf();
  }

  function clearCsrf() {
    csrfState = null;
  }

  function isSafeMethod(method) {
    return method === "GET" || method === "HEAD" || method === "OPTIONS";
  }

  async function parseResponseBody(res) {
    if (res.status === 204) {
      return null;
    }
    const contentType = (res.headers.get("content-type") || "").toLowerCase();
    if (contentType.includes("application/json")) {
      try {
        return await res.json();
      } catch (_) {
        return null;
      }
    }
    const text = await res.text();
    return text || null;
  }

  async function request(url, options) {
    const opts = options || {};
    const method = (opts.method || "GET").toUpperCase();
    const headers = Object.assign({ Accept: "application/json" }, opts.headers || {});
    let body = opts.body;

    if (!isSafeMethod(method) && !opts.skipCsrf) {
      const csrf = await ensureCsrf();
      headers[csrf.headerName] = csrf.token;
    }

    if (body !== undefined && body !== null && !(body instanceof FormData) && !(body instanceof URLSearchParams) && typeof body !== "string") {
      headers["Content-Type"] = "application/json";
      body = JSON.stringify(body);
    }

    const res = await fetch(url, {
      method,
      credentials: "same-origin",
      cache: "no-store",
      headers,
      body: isSafeMethod(method) ? undefined : body,
      signal: opts.signal
    });

    const parsed = await parseResponseBody(res);

    if (!res.ok) {
      let message = "Request failed (" + res.status + ")";
      if (parsed && typeof parsed === "object" && parsed.message) {
        message = parsed.message;
      } else if (res.status === 401) {
        message = "Sign in is required to continue.";
      } else if (res.status === 403) {
        message = "Access denied or security token expired. Please refresh and try again.";
      } else if (res.status === 404) {
        message = "Requested record was not found.";
      }
      throw new ApiError(res.status, message, parsed);
    }

    return parsed;
  }

  function get(url, options) {
    return request(url, Object.assign({}, options, { method: "GET" }));
  }

  function post(url, body, options) {
    return request(url, Object.assign({}, options, { method: "POST", body }));
  }

  function put(url, body, options) {
    return request(url, Object.assign({}, options, { method: "PUT", body }));
  }

  function patch(url, body, options) {
    return request(url, Object.assign({}, options, { method: "PATCH", body }));
  }

  function del(url, options) {
    return request(url, Object.assign({}, options, { method: "DELETE" }));
  }

  async function login(email, password) {
    await refreshCsrf();
    const params = new URLSearchParams();
    params.set("email", String(email || "").trim());
    params.set("password", String(password || ""));
    await request("/api/login", {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: params
    });
    // Session migrated on login — fetch a fresh CSRF token immediately.
    await refreshCsrf();
    return me();
  }

  async function logout() {
    try {
      await post("/api/logout", null);
    } finally {
      clearCsrf();
    }
    try {
      await refreshCsrf();
    } catch (_) {
      // Ignore refresh failure if redirecting immediately.
    }
  }

  function me() {
    return get("/api/me");
  }

  function cities() {
    return get("/api/cities");
  }

  function roleHome(role) {
    switch (role) {
      case "ADMIN":
        return "/admin/";
      case "HOSPITAL":
        return "/hospital/";
      case "DONOR":
        return "/donor/";
      default:
        return "/";
    }
  }

  root.DonorNexaApi = Object.freeze({
    ApiError,
    refreshCsrf,
    ensureCsrf,
    clearCsrf,
    request,
    get,
    post,
    put,
    patch,
    del,
    login,
    logout,
    me,
    cities,
    roleHome
  });
})(window);

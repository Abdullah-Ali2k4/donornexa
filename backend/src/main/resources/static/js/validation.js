(function (root) {
    "use strict";

    // Single source of truth mirroring org.donornexa.backend.validation.InputPatterns.
    // Client validation gives immediate feedback; the server remains authoritative.
    const PATTERNS = Object.freeze({
        cnicInput: /^(?:[0-9]{5}-[0-9]{7}-[0-9]|[0-9]{13})$/,
        cnicCanonical: /^[0-9]{13}$/,
        mobileInput: /^03[0-9]{2}-?[0-9]{7}$/,
        mobileCanonical: /^03[0-9]{9}$/,
        email: /^[A-Za-z0-9._%+-]+@(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}$/
    });

    const MESSAGES = Object.freeze({
        cnic: "CNIC must match #####-#######-# or 13 digits",
        mobile: "Mobile must match 03XX-XXXXXXX or 03XXXXXXXXX",
        emailRequired: "Email is required",
        emailInvalid: "Email must be a valid email address"
    });

    function validateCnic(value, options) {
        const required = Boolean(options && options.required);
        if (value == null) {
            return required ? { valid: false, message: MESSAGES.cnic } : { valid: true, value: null };
        }
        const trimmed = String(value).trim();
        if (trimmed === "") {
            return required ? { valid: false, message: MESSAGES.cnic } : { valid: false, message: MESSAGES.cnic };
        }
        // Validate exact hyphen positions BEFORE stripping hyphens.
        if (!PATTERNS.cnicInput.test(trimmed)) {
            return { valid: false, message: MESSAGES.cnic };
        }
        const canonical = trimmed.replace(/-/g, "");
        if (!PATTERNS.cnicCanonical.test(canonical)) {
            return { valid: false, message: MESSAGES.cnic };
        }
        return { valid: true, value: canonical, formatted: formatCnic(canonical) };
    }

    function validateMobile(value, options) {
        const required = Boolean(options && options.required);
        if (value == null) {
            return required ? { valid: false, message: MESSAGES.mobile } : { valid: true, value: null };
        }
        const trimmed = String(value).trim();
        if (trimmed === "") {
            return { valid: false, message: MESSAGES.mobile };
        }
        // Validate exact hyphen position BEFORE stripping hyphen.
        if (!PATTERNS.mobileInput.test(trimmed)) {
            return { valid: false, message: MESSAGES.mobile };
        }
        const canonical = trimmed.replace(/-/g, "");
        if (!PATTERNS.mobileCanonical.test(canonical)) {
            return { valid: false, message: MESSAGES.mobile };
        }
        return { valid: true, value: canonical, formatted: formatMobile(canonical) };
    }

    function validateEmail(value) {
        if (value == null || String(value).trim() === "") {
            return { valid: false, message: MESSAGES.emailRequired };
        }
        const trimmed = String(value).trim();
        if (!PATTERNS.email.test(trimmed)) {
            return { valid: false, message: MESSAGES.emailInvalid };
        }
        return { valid: true, value: trimmed.toLowerCase() };
    }

    function formatCnic(canonical) {
        if (canonical == null || !PATTERNS.cnicCanonical.test(canonical)) {
            return canonical;
        }
        return canonical.slice(0, 5) + "-" + canonical.slice(5, 12) + "-" + canonical.slice(12);
    }

    function formatMobile(canonical) {
        if (canonical == null || !PATTERNS.mobileCanonical.test(canonical)) {
            return canonical;
        }
        return canonical.slice(0, 4) + "-" + canonical.slice(4);
    }

    function showFieldError(input, message) {
        if (!input) {
            return;
        }
        input.setCustomValidity(message || "");
        const errorId = input.getAttribute("data-error-target");
        const target = errorId && typeof document !== "undefined" ? document.getElementById(errorId) : null;
        if (target) {
            target.textContent = message || "";
        }
    }

    function attachFieldValidation(input, validatorFn, options) {
        if (!input || typeof input.addEventListener !== "function") {
            return;
        }
        const run = function () {
            const raw = input.value;
            if (options && options.allowEmpty && raw === "") {
                showFieldError(input, "");
                return true;
            }
            const result = validatorFn(raw, options);
            showFieldError(input, result.valid ? "" : result.message);
            return result.valid;
        };
        input.addEventListener("input", run);
        input.addEventListener("blur", run);
    }

    const api = {
        PATTERNS,
        MESSAGES,
        validateCnic,
        validateMobile,
        validateEmail,
        formatCnic,
        formatMobile,
        attachFieldValidation
    };

    if (typeof module !== "undefined" && module.exports) {
        module.exports = api;
    }
    if (root) {
        root.DonorNexaValidation = api;
    }
})(typeof window !== "undefined" ? window : globalThis);

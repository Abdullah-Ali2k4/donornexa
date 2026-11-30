(function () {
  "use strict";

  const api = window.DonorNexaApi;
  const ui = window.DonorNexaUi;
  const v = window.DonorNexaValidation;

  const MAX_PDF_BYTES = 2 * 1024 * 1024;

  function validatePasswordField(input) {
    const val = input.value || "";
    if (!val) {
      ui.setFieldError(input, "Password is required.");
      return false;
    }
    if (input.minLength > 0 && val.length < input.minLength) {
      ui.setFieldError(input, "Password must be at least " + input.minLength + " characters.");
      return false;
    }
    ui.setFieldError(input, "");
    return true;
  }

  function validateRequiredText(input, label) {
    if (!input.value.trim()) {
      ui.setFieldError(input, label + " is required.");
      return false;
    }
    ui.setFieldError(input, "");
    return true;
  }

  function validateDonorAge(dobInput) {
    const val = dobInput.value;
    if (!val) {
      ui.setFieldError(dobInput, "Date of birth is required.");
      return false;
    }
    const parts = val.split("-").map(Number);
    const dob = new Date(parts[0], parts[1] - 1, parts[2]);
    const today = new Date();
    let age = today.getFullYear() - dob.getFullYear();
    const m = today.getMonth() - dob.getMonth();
    if (m < 0 || (m === 0 && today.getDate() < dob.getDate())) {
      age -= 1;
    }
    if (age < 18 || age > 60) {
      ui.setFieldError(dobInput, "Donors must be between 18 and 60 years old.");
      return false;
    }
    ui.setFieldError(dobInput, "");
    return true;
  }

  function validateWeight(weightInput) {
    const num = Number(weightInput.value);
    if (!weightInput.value || Number.isNaN(num) || num < 50) {
      ui.setFieldError(weightInput, "Weight must be at least 50 kg.");
      return false;
    }
    ui.setFieldError(weightInput, "");
    return true;
  }

  function validatePdfFile(fileInput) {
    const file = fileInput.files && fileInput.files[0];
    if (!file) {
      ui.setFieldError(fileInput, "Hospital licence PDF is required.");
      return false;
    }
    const lowerName = (file.name || "").toLowerCase();
    if (file.type && file.type !== "application/pdf" && !lowerName.endsWith(".pdf")) {
      ui.setFieldError(fileInput, "Licence file must be a PDF document.");
      return false;
    }
    if (!lowerName.endsWith(".pdf")) {
      ui.setFieldError(fileInput, "Licence file must have a .pdf extension.");
      return false;
    }
    if (file.size > MAX_PDF_BYTES) {
      ui.setFieldError(fileInput, "Licence PDF must not exceed 2 MB.");
      return false;
    }
    ui.setFieldError(fileInput, "");
    return true;
  }

  function initLoginPage() {
    const form = document.getElementById("login-form");
    const emailInput = document.getElementById("login-email");
    const passwordInput = document.getElementById("login-password");
    const submitBtn = document.getElementById("login-submit");

    v.attachFieldValidation(emailInput, v.validateEmail);
    passwordInput.addEventListener("input", function () {
      validatePasswordField(passwordInput);
    });
    passwordInput.addEventListener("blur", function () {
      validatePasswordField(passwordInput);
    });

    const params = new URLSearchParams(window.location.search);
    if (params.get("registered") === "donor") {
      ui.showBanner("login-banner", "Donor account created. Sign in with your email and password.", "success");
    } else if (params.get("registered") === "hospital") {
      ui.showBanner(
        "login-banner",
        "Hospital registration submitted. You can sign in now to view your Pending verification status.",
        "success"
      );
    }

    api.refreshCsrf().catch(function () {
      // Handled again on submit.
    });

    form.addEventListener("submit", async function (e) {
      e.preventDefault();
      ui.clearBanner("login-banner");

      const emailRes = v.validateEmail(emailInput.value);
      ui.setFieldError(emailInput, emailRes.valid ? "" : emailRes.message);
      const passOk = validatePasswordField(passwordInput);

      if (!emailRes.valid || !passOk) {
        const firstInvalid = form.querySelector('[aria-invalid="true"]');
        if (firstInvalid) {
          firstInvalid.focus();
        }
        return;
      }

      submitBtn.disabled = true;
      submitBtn.textContent = "Signing in…";
      try {
        const account = await api.login(emailRes.value, passwordInput.value);
        window.location.href = api.roleHome(account.role);
      } catch (err) {
        ui.showBanner("login-banner", err.message || "Invalid email or password.", "error");
        submitBtn.disabled = false;
        submitBtn.textContent = "Sign in";
      }
    });
  }

  async function initRegisterPage() {
    const tabDonor = document.getElementById("tab-donor");
    const tabHospital = document.getElementById("tab-hospital");
    const panelDonor = document.getElementById("panel-donor");
    const panelHospital = document.getElementById("panel-hospital");
    const donorForm = document.getElementById("donor-register-form");
    const hospitalForm = document.getElementById("hospital-register-form");

    function selectRole(role) {
      const isHospital = role === "hospital";
      tabDonor.setAttribute("aria-selected", String(!isHospital));
      tabHospital.setAttribute("aria-selected", String(isHospital));
      panelDonor.classList.toggle("hidden", isHospital);
      panelHospital.classList.toggle("hidden", !isHospital);
      ui.clearBanner("register-banner");
    }

    tabDonor.addEventListener("click", function () {
      selectRole("donor");
    });
    tabHospital.addEventListener("click", function () {
      selectRole("hospital");
    });

    const params = new URLSearchParams(window.location.search);
    if (params.get("role") === "hospital") {
      selectRole("hospital");
    }

    // Load cities and prime CSRF token.
    try {
      const cities = await api.cities();
      ui.populateCitySelect(document.getElementById("donor-city"), cities, "Select city");
      ui.populateCitySelect(document.getElementById("hospital-city"), cities, "Select city");
      await api.refreshCsrf();
    } catch (err) {
      ui.showBanner("register-banner", err.message || "Could not load city list.", "error");
    }

    // Wire inline validation for Donor form.
    const dName = document.getElementById("donor-name");
    const dEmail = document.getElementById("donor-email");
    const dPassword = document.getElementById("donor-password");
    const dBlood = document.getElementById("donor-blood");
    const dCity = document.getElementById("donor-city");
    const dPhone = document.getElementById("donor-phone");
    const dDob = document.getElementById("donor-dob");
    const dWeight = document.getElementById("donor-weight");
    const dCnic = document.getElementById("donor-cnic");
    const dAvail = document.getElementById("donor-available");
    const dSubmit = document.getElementById("donor-register-submit");

    v.attachFieldValidation(dEmail, v.validateEmail);
    v.attachFieldValidation(dPhone, v.validateMobile, { required: true });
    v.attachFieldValidation(dCnic, v.validateCnic, { allowEmpty: true });
    dName.addEventListener("blur", function () { validateRequiredText(dName, "Full name"); });
    dPassword.addEventListener("blur", function () { validatePasswordField(dPassword); });
    dDob.addEventListener("change", function () { validateDonorAge(dDob); });
    dWeight.addEventListener("blur", function () { validateWeight(dWeight); });

    donorForm.addEventListener("submit", async function (e) {
      e.preventDefault();
      ui.clearBanner("register-banner");
      ui.clearFormErrors(donorForm);

      const checks = [
        validateRequiredText(dName, "Full name"),
        (function () {
          const r = v.validateEmail(dEmail.value);
          ui.setFieldError(dEmail, r.valid ? "" : r.message);
          return r.valid;
        })(),
        validatePasswordField(dPassword),
        validateRequiredText(dBlood, "Blood group"),
        validateRequiredText(dCity, "City"),
        (function () {
          const r = v.validateMobile(dPhone.value, { required: true });
          ui.setFieldError(dPhone, r.valid ? "" : r.message);
          return r.valid;
        })(),
        validateDonorAge(dDob),
        validateWeight(dWeight),
        (function () {
          if (!dCnic.value.trim()) {
            ui.setFieldError(dCnic, "");
            return true;
          }
          const r = v.validateCnic(dCnic.value);
          ui.setFieldError(dCnic, r.valid ? "" : r.message);
          return r.valid;
        })()
      ];

      if (checks.includes(false)) {
        const first = donorForm.querySelector('[aria-invalid="true"]');
        if (first) {
          first.focus();
        }
        return;
      }

      dSubmit.disabled = true;
      dSubmit.textContent = "Creating account…";
      try {
        await api.post("/api/donors", {
          name: dName.value.trim(),
          email: dEmail.value.trim(),
          password: dPassword.value,
          bloodGroup: dBlood.value,
          cityId: Number(dCity.value),
          phone: dPhone.value.trim(),
          dateOfBirth: dDob.value,
          weightKg: Number(dWeight.value),
          cnic: dCnic.value.trim() || null,
          available: dAvail.checked
        });
        window.location.href = "/login?registered=donor";
      } catch (err) {
        ui.applyServerFieldErrors(donorForm, err.message);
        ui.showBanner("register-banner", err.message || "Registration failed.", "error");
        dSubmit.disabled = false;
        dSubmit.textContent = "Register donor account";
      }
    });

    // Wire inline validation for Hospital form.
    const hName = document.getElementById("hospital-name");
    const hEmail = document.getElementById("hospital-email");
    const hPassword = document.getElementById("hospital-password");
    const hCity = document.getElementById("hospital-city");
    const hPhone = document.getElementById("hospital-phone");
    const hLicenceNo = document.getElementById("hospital-licence-no");
    const hFile = document.getElementById("hospital-licence-file");
    const hSubmit = document.getElementById("hospital-register-submit");

    v.attachFieldValidation(hEmail, v.validateEmail);
    v.attachFieldValidation(hPhone, v.validateMobile, { required: true });
    hName.addEventListener("blur", function () { validateRequiredText(hName, "Hospital name"); });
    hPassword.addEventListener("blur", function () { validatePasswordField(hPassword); });
    hLicenceNo.addEventListener("blur", function () { validateRequiredText(hLicenceNo, "Licence number"); });
    hFile.addEventListener("change", function () { validatePdfFile(hFile); });

    hospitalForm.addEventListener("submit", async function (e) {
      e.preventDefault();
      ui.clearBanner("register-banner");
      ui.clearFormErrors(hospitalForm);

      const checks = [
        validateRequiredText(hName, "Hospital name"),
        (function () {
          const r = v.validateEmail(hEmail.value);
          ui.setFieldError(hEmail, r.valid ? "" : r.message);
          return r.valid;
        })(),
        validatePasswordField(hPassword),
        validateRequiredText(hCity, "City"),
        (function () {
          const r = v.validateMobile(hPhone.value, { required: true });
          ui.setFieldError(hPhone, r.valid ? "" : r.message);
          return r.valid;
        })(),
        validateRequiredText(hLicenceNo, "Licence number"),
        validatePdfFile(hFile)
      ];

      if (checks.includes(false)) {
        const first = hospitalForm.querySelector('[aria-invalid="true"]');
        if (first) {
          first.focus();
        }
        return;
      }

      const formData = new FormData();
      formData.append("name", hName.value.trim());
      formData.append("email", hEmail.value.trim());
      formData.append("password", hPassword.value);
      formData.append("cityId", hCity.value);
      formData.append("phone", hPhone.value.trim());
      formData.append("licenceNo", hLicenceNo.value.trim());
      formData.append("licence", hFile.files[0]);

      hSubmit.disabled = true;
      hSubmit.textContent = "Submitting registration…";
      try {
        await api.post("/api/hospitals/register", formData);
        window.location.href = "/login?registered=hospital";
      } catch (err) {
        ui.applyServerFieldErrors(hospitalForm, err.message);
        ui.showBanner("register-banner", err.message || "Hospital registration failed.", "error");
        hSubmit.disabled = false;
        hSubmit.textContent = "Submit hospital registration";
      }
    });
  }

  document.addEventListener("DOMContentLoaded", function () {
    const page = document.body.getAttribute("data-auth-page");
    if (page === "login") {
      initLoginPage();
    } else if (page === "register") {
      initRegisterPage();
    }
  });
})();

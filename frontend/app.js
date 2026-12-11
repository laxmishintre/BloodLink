const BG = ["A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"];

let currentUser = null;
let sessionChecked = false;
let notice = "";
let editing = false;
let confirming = false;
let donorPin = null;

let searchState = {
  bloodGroup: "",
  city: "",
  locationText: "",
  userLocation: null,
  locStatus: "",
  component: "rbc",
  includeCompatible: true,
  sortBy: "match",
  donors: [],
  hasSearched: false
};

let screenerState = window.BloodScreener.defaultState();
let screenerReminderMsg = "";

const $ = (id) => document.getElementById(id);

const esc = (s) =>
  String(s ?? "").replace(/[&<>"']/g, (c) => (
    { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]
  ));

async function api(path, options = {}) {
  const res = await fetch(path, {
    credentials: "same-origin",
    headers: {
      "Content-Type": "application/json",
      ...(options.headers || {})
    },
    ...options
  });
  let data = {};
  try {
    data = await res.json();
  } catch (_) {
    data = {};
  }
  if (!res.ok) {
    const err = new Error(data.error || `Request failed (${res.status})`);
    err.status = res.status;
    err.errors = data.errors || {};
    throw err;
  }
  return data;
}

function go(page, msg) {
  notice = msg || "";
  editing = false;
  confirming = false;
  if (location.hash === "#" + page) {
    route();
  } else {
    location.hash = page;
  }
}

const field = (label, name, input) =>
  `<label class="f"><span>${label}</span>${input}<small class="fe" data-err="${name}"></small></label>`;

const bgSelect = (sel) =>
  `<select name="bloodGroup"><option value="">Select blood group</option>${BG.map(
    (g) => `<option ${g === sel ? "selected" : ""}>${g}</option>`
  ).join("")}</select>`;

const alertBox = (type, msg) =>
  msg ? `<div class="alert ${type}" role="alert">${esc(msg)}</div>` : "";

function donorForm(id, v, isNew, label) {
  const hasPin = donorPin && typeof donorPin.lat === "number";
  return `<form id="${id}" novalidate>
    <div class="alert err" data-banner hidden></div>
    ${field("Full name", "name", `<input name="name" value="${esc(v.name)}" autocomplete="name">`)}
    ${field("Email", "email", `<input name="email" type="email" value="${esc(v.email)}" ${isNew ? "" : "disabled"} autocomplete="email">`)}
    ${field("Phone number", "phone", `<input name="phone" type="tel" value="${esc(v.phone)}" autocomplete="tel">`)}
    ${isNew ? field("Password (at least 6 characters)", "password", `<input name="password" type="password" autocomplete="new-password">`) : ""}
    <div class="row">
      ${field("Blood group", "bloodGroup", bgSelect(v.bloodGroup))}
      ${field("City", "city", `<input name="city" value="${esc(v.city)}" placeholder="e.g. Bengaluru">`)}
    </div>
    ${field("Area / Neighborhood (optional)", "area", `<input name="area" value="${esc(v.area || "")}" placeholder="e.g. Indiranagar">`)}
    <div class="pin-row">
      <button type="button" class="btn s o" data-donor-geo>Pin My Location for ETA</button>
      <span class="muted" id="donor-pin-status">${hasPin ? `Pinned (${donorPin.lat.toFixed(3)}, ${donorPin.lng.toFixed(3)})` : "Optional — helps estimate travel time"}</span>
    </div>
    <label class="chk">
      <input type="checkbox" name="consent" ${v.consent ? "checked" : ""}>
      <span>I agree to show my phone number and email to people searching for donors.</span>
    </label>
    <button class="btn full">${label}</button>
  </form>`;
}

function validate(v, isNew) {
  const e = {};
  if (!v.name.trim()) e.name = "Name is required";
  if (isNew && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v.email.trim())) e.email = "Enter a valid email address";
  if (!/^[0-9+\- ]{7,15}$/.test(v.phone.trim())) e.phone = "Enter a valid phone number";
  if (isNew && v.password.length < 6) e.password = "Password must be at least 6 characters";
  if (!BG.includes(v.bloodGroup)) e.bloodGroup = "Select a blood group";
  if (!v.city.trim()) e.city = "City is required";
  return e;
}

function showErrors(f, errs, banner) {
  f.querySelectorAll("[data-err]").forEach((s) => {
    s.textContent = errs[s.dataset.err] || "";
  });
  const b = f.querySelector("[data-banner]");
  if (b) {
    b.textContent = banner || (Object.keys(errs).length ? "Please fix the highlighted fields" : "");
    b.hidden = !b.textContent;
  }
}

function wire(id, handler) {
  const f = $(id);
  if (!f) return;
  f.onsubmit = async (e) => {
    e.preventDefault();
    const btn = f.querySelector("button[type='submit'], button:not([type])");
    const v = Object.fromEntries(new FormData(f));
    v.consent = !!(f.elements.consent && f.elements.consent.checked);
    if (btn) btn.disabled = true;
    try {
      await handler(v, f);
    } finally {
      if (btn) btn.disabled = false;
    }
  };
}

function home() {
  return `<section class="hero"><div class="wrap">
    <h1>When someone needs blood, every minute counts.</h1>
    <p>BloodLink connects people who need blood with willing donors in their city. Search compatible donors with travel-time estimates, check your eligibility in 60 seconds, or register today.</p>
    <div class="hb">
      <a class="btn lg" href="#find">Find Blood Donors</a>
      <a class="btn lg o" href="#eligibility">Check Eligibility in 60s</a>
      <a class="btn lg o" href="#register">Register as Donor</a>
    </div>
  </div></section>`;
}

function register() {
  donorPin = null;
  const empty = { name: "", email: "", phone: "", bloodGroup: "", city: "", area: "", consent: false };
  return `<div class="wrap n"><div class="card">
    <h2>Register as a donor</h2>
    <p class="muted">It takes a minute. Not sure if you can donate today? <a href="#eligibility">Check eligibility in 60s</a>.</p>
    ${donorForm("reg", empty, true, "Create account")}
    <p class="sw">Already registered? <a href="#login">Log in</a></p>
  </div></div>`;
}

function wireRegister() {
  wire("reg", async (v, f) => {
    const errs = validate(v, true);
    if (Object.keys(errs).length) return showErrors(f, errs);
    const areaText = (v.area || "").trim();
    const resolved = donorPin || window.BloodCompat.resolvePlace(areaText || v.city.trim());
    try {
      await api("/api/auth/register", {
        method: "POST",
        body: JSON.stringify({
          name: v.name.trim(),
          email: v.email.trim(),
          phone: v.phone.trim(),
          password: v.password,
          bloodGroup: v.bloodGroup,
          city: v.city.trim(),
          area: areaText,
          lat: resolved ? resolved.lat : null,
          lng: resolved ? resolved.lng : null,
          consent: v.consent
        })
      });
      go("login", "Registration complete. Log in to manage your profile.");
    } catch (err) {
      showErrors(f, err.errors || {}, err.message);
    }
  });
}

function login() {
  return `<div class="wrap n"><div class="card">
    <h2>Log in</h2>
    ${alertBox("ok", notice)}
    <form id="log" novalidate>
      <div class="alert err" data-banner hidden></div>
      ${field("Email", "email", `<input name="email" type="email" autocomplete="email">`)}
      ${field("Password", "password", `<input name="password" type="password" autocomplete="current-password">`)}
      <button class="btn full">Log in</button>
    </form>
    <p class="sw">New here? <a href="#register">Register as a donor</a></p>
  </div></div>`;
}

function wireLogin() {
  wire("log", async (v, f) => {
    try {
      const data = await api("/api/auth/login", {
        method: "POST",
        body: JSON.stringify({
          email: v.email.trim(),
          password: v.password
        })
      });
      currentUser = data.donor;
      go("dashboard");
    } catch (err) {
      showErrors(f, {}, err.message || "Invalid email or password");
    }
  });
}

function find() {
  return `<div class="wrap">
    <div class="card">
      <h2>Find blood donors</h2>
      <p class="muted">Compare exact matches and medically compatible backup donors, and estimate travel time from your hospital.</p>
      <form id="srch">
        <div class="sf">
          <label class="f"><span>Blood group needed</span>
            <select name="bloodGroup" required>
              <option value="">Select blood group</option>
              ${BG.map((g) => `<option ${g === searchState.bloodGroup ? "selected" : ""}>${g}</option>`).join("")}
            </select>
          </label>
          <label class="f"><span>City (optional)</span>
            <input name="city" value="${esc(searchState.city)}" placeholder="e.g. Bengaluru">
          </label>
          <button class="btn">Search</button>
        </div>
        <div class="loc-row">
          <label class="f"><span>Hospital / Pickup Location (for ETA)</span>
            <input name="locationText" value="${esc(searchState.locationText)}" placeholder="e.g. St. John's Hospital, Indiranagar, or lat, lng">
          </label>
          <button type="button" class="btn o" data-loc-geo>Use My Current Location</button>
        </div>
        <p class="loc-status" id="loc-status">${esc(searchState.locStatus)}</p>
      </form>
    </div>
    <div id="results"></div>
  </div>`;
}

async function runDonorSearch() {
  const resultsEl = $("results");
  if (!resultsEl || !searchState.bloodGroup) return;
  const params = new URLSearchParams();
  params.set("bloodGroup", searchState.bloodGroup);
  if (searchState.city) params.set("city", searchState.city);
  params.set("includeCompatible", "true");
  params.set("component", searchState.component);
  params.set("sort", searchState.sortBy);
  if (searchState.userLocation) {
    params.set("lat", String(searchState.userLocation.lat));
    params.set("lng", String(searchState.userLocation.lng));
  }

  try {
    const data = await api(`/api/donors?${params.toString()}`);
    searchState.donors = data.donors || [];
    searchState.hasSearched = true;
    renderSearchResults();
  } catch (err) {
    resultsEl.innerHTML = `<div class="alert err" role="alert" style="margin-top:16px">${esc(err.message)}</div>`;
  }
}

function renderSearchResults() {
  const resultsEl = $("results");
  if (!resultsEl || !searchState.hasSearched) return;

  const { bloodGroup, city, component, includeCompatible, sortBy, userLocation } = searchState;
  const visualizer = window.BloodCompat.renderVisualizer({
    requiredBg: bloodGroup,
    component,
    includeCompatible,
    sortBy,
    donors: searchState.donors,
    userLocation,
    esc
  });

  const filtered = includeCompatible
    ? searchState.donors
    : searchState.donors.filter((d) => d.bloodGroup === bloodGroup);

  const out = window.BloodCompat.enrichAndSort(filtered, {
    requiredBg: bloodGroup,
    component,
    sortBy,
    userLocation
  });

  const cityLabel = city ? ` in ${esc(city)}` : "";
  const listHtml = !out.length
    ? `<div class="empty">No available ${includeCompatible ? `compatible or exact ` : ""}${esc(bloodGroup)} donors found${cityLabel}. ${!includeCompatible ? `Try switching to <strong>Include Compatible Donors</strong> above, or leave city blank.` : `Try leaving city blank to search everywhere.`}</div>`
    : `<p class="cnt">${out.length} available ${out.length === 1 ? "donor" : "donors"} shown</p>
       <div class="grid">${out.map((d) => {
         const locationLabel = d.area ? `${d.area}, ${d.city}` : d.city;
         const isBackup = d.matchType === "compatible";
         let etaHtml = `<span class="eta-tag fallback">${esc(locationLabel)}</span>`;
         if (d.etaMinutes != null) {
           etaHtml = `<span class="eta-tag">~${d.distanceKm} km · ~${d.etaMinutes} mins away${d.coordsApprox ? " (approx.)" : ""}</span>`;
         } else if (userLocation) {
           etaHtml = `<span class="eta-tag fallback">Location: ${esc(locationLabel)} (no GPS coords)</span>`;
         }
         return `<article class="dc ${isBackup ? "dc-backup" : ""}">
           <div class="bd">${esc(d.bloodGroup)}</div>
           <div class="dc-body">
             <h3>${esc(d.name)}</h3>
             <p class="muted">${esc(locationLabel)}</p>
             <div class="dc-badges">
               <span class="match-tag ${isBackup ? "compatible" : "exact"}">${isBackup ? "Compatible Backup" : "Exact Match"}</span>
               ${etaHtml}
             </div>
             ${isBackup ? `<p class="compat-why">${esc(d.compatibilityReason)}</p>` : ""}
             <div class="ct">${
               d.consent
                 ? `<a class="btn s" href="tel:${esc(d.phone)}">Call ${esc(d.phone)}</a><a class="btn s o" href="mailto:${esc(d.email)}">Email</a>`
                 : `<span class="muted">This donor has not shared contact details.</span>`
             }</div>
           </div>
         </article>`;
       }).join("")}</div>`;

  resultsEl.innerHTML = visualizer + listHtml;
}

function wireFind() {
  const f = $("srch");
  if (!f) return;

  f.onsubmit = async (e) => {
    e.preventDefault();
    searchState.bloodGroup = f.bloodGroup.value;
    searchState.city = f.city.value.trim();
    const locInput = f.locationText.value.trim();
    searchState.locationText = locInput;

    if (locInput) {
      const resolved = window.BloodCompat.resolvePlace(locInput);
      if (resolved) {
        searchState.userLocation = resolved;
        searchState.locStatus = `Distance & ETA measured from ${resolved.label}`;
      } else if (!searchState.userLocation || searchState.userLocation.label !== locInput) {
        searchState.userLocation = null;
        searchState.locStatus = `Could not resolve "${locInput}" to coordinates — try a city/area name (e.g. Indiranagar, Bengaluru) or "lat, lng".`;
      }
    } else if (!searchState.userLocation || !searchState.userLocation.fromGeo) {
      searchState.userLocation = null;
      searchState.locStatus = "";
    }

    const statusEl = $("loc-status");
    if (statusEl) statusEl.textContent = searchState.locStatus;

    const btn = f.querySelector("button:not([type]), button[type='submit']");
    if (btn) btn.disabled = true;
    try {
      await runDonorSearch();
    } finally {
      if (btn) btn.disabled = false;
    }
  };

  if (searchState.hasSearched && searchState.bloodGroup) {
    renderSearchResults();
  }
}

function dashboard(d) {
  const head = `<div class="ph"><div class="bd">${esc(d.bloodGroup)}</div><div><h2>${esc(d.name)}</h2><p class="muted">${esc(d.area ? `${d.area}, ${d.city}` : d.city)}</p></div></div>`;
  if (editing) {
    if (!donorPin && typeof d.lat === "number" && typeof d.lng === "number") {
      donorPin = { lat: d.lat, lng: d.lng };
    }
    return `<div class="wrap n"><div class="card">
      ${head}
      ${donorForm("edit", d, false, "Save changes")}
      <button class="btn o full" data-act="cancel" style="margin-top:12px">Cancel</button>
    </div></div>`;
  }

  const reminder = d.eligibilityReminder || window.BloodScreener.getLocalReminder();
  const reminderBanner = reminder && reminder.eligibleOn
    ? `<div class="alert warn">
        <strong>Eligibility reminder:</strong> Eligible to donate on <strong>${esc(window.BloodScreener.formatDate(reminder.eligibleOn))}</strong>.
        <div class="ac" style="margin-top:8px">
          <button type="button" class="btn s" data-dash-ics>Download .ics</button>
          <button type="button" class="btn s o" data-dash-clear-rem>Clear Reminder</button>
        </div>
      </div>`
    : "";

  return `<div class="wrap n">
    ${alertBox("ok", notice)}
    ${reminderBanner}
    <div class="card">
      ${head}
      <dl class="dl">
        <dt>Email</dt><dd>${esc(d.email)}</dd>
        <dt>Phone</dt><dd>${esc(d.phone)}</dd>
        <dt>Location</dt><dd>${esc(d.area ? `${d.area}, ${d.city}` : d.city)}${typeof d.lat === "number" ? ` (${d.lat.toFixed(3)}, ${d.lng.toFixed(3)})` : ""}</dd>
        <dt>Contact details</dt><dd>${d.consent ? "Shown in search results" : "Hidden from search results"}</dd>
      </dl>
      <div class="sr">
        <span class="st ${d.available ? "on" : ""}">${d.available ? "Available to donate" : "Not available"}</span>
        <button class="btn s o" data-act="toggle">${d.available ? "Mark as unavailable" : "Mark as available"}</button>
      </div>
      <div class="ac">
        <button class="btn" data-act="edit">Edit profile</button>
        <a class="btn o" href="#eligibility">Check Eligibility</a>
        <button class="btn d" data-act="del">Delete account</button>
      </div>
      ${confirming ? `<div class="cf">Delete your account permanently? This cannot be undone.
        <div class="ac">
          <button class="btn d s" data-act="delyes">Yes, delete my account</button>
          <button class="btn o s" data-act="delno">Keep my account</button>
        </div>
      </div>` : ""}
    </div>
  </div>`;
}

function wireDashboard() {
  wire("edit", async (v, f) => {
    const errs = validate(v, false);
    if (Object.keys(errs).length) return showErrors(f, errs);
    const areaText = (v.area || "").trim();
    const resolved = donorPin || window.BloodCompat.resolvePlace(areaText || v.city.trim());
    try {
      const data = await api("/api/me", {
        method: "PUT",
        body: JSON.stringify({
          name: v.name.trim(),
          phone: v.phone.trim(),
          bloodGroup: v.bloodGroup,
          city: v.city.trim(),
          area: areaText,
          lat: resolved ? resolved.lat : null,
          lng: resolved ? resolved.lng : null,
          consent: v.consent
        })
      });
      currentUser = data.donor;
      donorPin = null;
      go("dashboard", "Profile updated.");
    } catch (err) {
      showErrors(f, err.errors || {}, err.message);
    }
  });
}

function renderEligibility() {
  const app = $("app");
  app.innerHTML = window.BloodScreener.render(screenerState, {
    currentUser,
    savedReminder: window.BloodScreener.getLocalReminder(),
    reminderStatusMsg: screenerReminderMsg,
    esc
  });
}

document.addEventListener("change", (e) => {
  const dateField = e.target.closest("[data-scr-date]");
  if (!dateField) return;
  screenerState[dateField.dataset.scrDate] = dateField.value;
  renderEligibility();
});

document.addEventListener("click", async (e) => {
  const compBtn = e.target.closest("[data-compat-comp]");
  if (compBtn) {
    searchState.component = compBtn.dataset.compatComp;
    await runDonorSearch();
    return;
  }

  const modeBtn = e.target.closest("[data-compat-mode]");
  if (modeBtn) {
    searchState.includeCompatible = modeBtn.dataset.compatMode === "all";
    renderSearchResults();
    return;
  }

  const sortBtn = e.target.closest("[data-compat-sort]");
  if (sortBtn) {
    searchState.sortBy = sortBtn.dataset.compatSort;
    renderSearchResults();
    return;
  }

  const locGeoBtn = e.target.closest("[data-loc-geo]");
  if (locGeoBtn) {
    if (!navigator.geolocation) {
      searchState.locStatus = "Browser geolocation is not supported on this device.";
      const s = $("loc-status");
      if (s) s.textContent = searchState.locStatus;
      return;
    }
    locGeoBtn.disabled = true;
    const orig = locGeoBtn.textContent;
    locGeoBtn.textContent = "Locating...";
    navigator.geolocation.getCurrentPosition(
      async (pos) => {
        const lat = Math.round(pos.coords.latitude * 10000) / 10000;
        const lng = Math.round(pos.coords.longitude * 10000) / 10000;
        searchState.userLocation = { lat, lng, label: "Your Current Location", fromGeo: true };
        searchState.locationText = `${lat}, ${lng}`;
        searchState.locStatus = `Using GPS location (${lat}, ${lng})`;
        const f = $("srch");
        if (f && f.locationText) f.locationText.value = searchState.locationText;
        const s = $("loc-status");
        if (s) s.textContent = searchState.locStatus;
        locGeoBtn.disabled = false;
        locGeoBtn.textContent = orig;
        if (searchState.hasSearched) await runDonorSearch();
      },
      (err) => {
        searchState.locStatus = `Location access declined (${err.message}). Enter a hospital or area name instead.`;
        const s = $("loc-status");
        if (s) s.textContent = searchState.locStatus;
        locGeoBtn.disabled = false;
        locGeoBtn.textContent = orig;
      },
      { enableHighAccuracy: false, timeout: 8000 }
    );
    return;
  }

  const donorGeoBtn = e.target.closest("[data-donor-geo]");
  if (donorGeoBtn) {
    const status = $("donor-pin-status");
    if (!navigator.geolocation) {
      if (status) status.textContent = "Geolocation not supported in this browser.";
      return;
    }
    donorGeoBtn.disabled = true;
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        donorPin = {
          lat: Math.round(pos.coords.latitude * 10000) / 10000,
          lng: Math.round(pos.coords.longitude * 10000) / 10000
        };
        if (status) status.textContent = `Pinned (${donorPin.lat.toFixed(3)}, ${donorPin.lng.toFixed(3)})`;
        donorGeoBtn.disabled = false;
      },
      (err) => {
        if (status) status.textContent = `Could not pin GPS (${err.message})`;
        donorGeoBtn.disabled = false;
      },
      { enableHighAccuracy: false, timeout: 8000 }
    );
    return;
  }

  // Screener events
  const pickBtn = e.target.closest("[data-scr-pick]");
  if (pickBtn) {
    screenerState[pickBtn.dataset.scrPick] = pickBtn.dataset.scrVal;
    renderEligibility();
    return;
  }

  if (e.target.closest("[data-scr-next]")) {
    if (screenerState.step < 6) {
      screenerState.step += 1;
    } else {
      screenerState.done = true;
      screenerReminderMsg = "";
    }
    renderEligibility();
    return;
  }

  if (e.target.closest("[data-scr-back]")) {
    if (screenerState.step > 1) {
      screenerState.step -= 1;
      renderEligibility();
    }
    return;
  }

  if (e.target.closest("[data-scr-restart]")) {
    screenerState = window.BloodScreener.defaultState();
    screenerReminderMsg = "";
    renderEligibility();
    return;
  }

  if (e.target.closest("[data-scr-ics]")) {
    const res = window.BloodScreener.evaluate(screenerState);
    if (res.eligibleOn) {
      window.BloodScreener.downloadIcs(res.eligibleOn, res.deferrals);
    }
    return;
  }

  if (e.target.closest("[data-scr-notify]")) {
    const res = window.BloodScreener.evaluate(screenerState);
    if (!res.eligibleOn) return;
    const payload = {
      eligibleOn: res.eligibleOn,
      notify: true,
      summary: `Eligible on ${window.BloodScreener.formatDate(res.eligibleOn)}`,
      reasons: res.deferrals.map((d) => d.reason)
    };
    window.BloodScreener.saveLocalReminder(payload);
    if (currentUser) {
      try {
        const data = await api("/api/me/eligibility", {
          method: "PUT",
          body: JSON.stringify(payload)
        });
        currentUser = data.donor;
        screenerReminderMsg = `Saved to your BloodLink profile and browser for ${window.BloodScreener.formatDate(res.eligibleOn)}.`;
      } catch (err) {
        screenerReminderMsg = `Saved in this browser (${err.message}).`;
      }
    } else {
      screenerReminderMsg = `Reminder saved in this browser for ${window.BloodScreener.formatDate(res.eligibleOn)}. Log in or register to sync it to your profile.`;
    }
    renderEligibility();
    return;
  }

  if (e.target.closest("[data-scr-avail]")) {
    if (!currentUser) return go("register");
    if (!currentUser.available) {
      const data = await api("/api/me/availability", {
        method: "PATCH",
        body: JSON.stringify({ available: true })
      });
      currentUser = data.donor;
    }
    go("dashboard", "You are marked as available to donate!");
    return;
  }

  if (e.target.closest("[data-dash-ics]")) {
    const rem = currentUser?.eligibilityReminder || window.BloodScreener.getLocalReminder();
    if (rem && rem.eligibleOn) {
      window.BloodScreener.downloadIcs(rem.eligibleOn, (rem.reasons || []).map((r) => ({ reason: r })));
    }
    return;
  }

  if (e.target.closest("[data-dash-clear-rem]")) {
    window.BloodScreener.saveLocalReminder(null);
    if (currentUser && currentUser.eligibilityReminder) {
      const data = await api("/api/me/eligibility", { method: "DELETE" });
      currentUser = data.donor;
    }
    go("dashboard", "Eligibility reminder cleared.");
    return;
  }

  const el = e.target.closest("[data-act]");
  if (!el) return;
  const act = el.dataset.act;

  if (act === "logout") {
    el.disabled = true;
    try {
      await api("/api/auth/logout", { method: "POST" });
    } catch (_) {
      // Clear client session even if request fails
    } finally {
      currentUser = null;
      go("home");
    }
    return;
  }

  if (!currentUser) return go("login");

  if (act === "toggle") {
    el.disabled = true;
    try {
      const data = await api("/api/me/availability", {
        method: "PATCH",
        body: JSON.stringify({ available: !currentUser.available })
      });
      currentUser = data.donor;
      go("dashboard", currentUser.available
        ? "You are now listed as available."
        : "You are now hidden from search results.");
    } catch (err) {
      notice = err.message;
      route();
    }
  } else if (act === "edit") {
    editing = true;
    donorPin = null;
    notice = "";
    route();
  } else if (act === "cancel") {
    editing = false;
    donorPin = null;
    route();
  } else if (act === "del") {
    confirming = true;
    route();
  } else if (act === "delno") {
    confirming = false;
    route();
  } else if (act === "delyes") {
    el.disabled = true;
    try {
      await api("/api/me", { method: "DELETE" });
      currentUser = null;
      go("login", "Your account has been deleted.");
    } catch (err) {
      notice = err.message;
      route();
    }
  }
});

function renderNav(page) {
  $("nav").innerHTML =
    ["home:Home", "find:Find donors", "eligibility:Eligibility"]
      .map((s) => {
        const [p, l] = s.split(":");
        return `<a href="#${p}" class="${page === p ? "on" : ""}">${l}</a>`;
      })
      .join("") +
    (currentUser
      ? `<a href="#dashboard" class="${page === "dashboard" ? "on" : ""}">Dashboard</a><button class="l" data-act="logout">Log out</button>`
      : `<a href="#login" class="${page === "login" ? "on" : ""}">Log in</a><a class="btn s" href="#register">Register</a>`);
}

function route() {
  const page = (location.hash || "#home").slice(1);
  renderNav(page);
  const app = $("app");
  if (page === "find") {
    app.innerHTML = find();
    wireFind();
  } else if (page === "eligibility") {
    renderEligibility();
  } else if (page === "register") {
    app.innerHTML = register();
    wireRegister();
  } else if (page === "login") {
    app.innerHTML = login();
    wireLogin();
  } else if (page === "dashboard") {
    if (!currentUser) {
      notice = notice || "Log in to see your dashboard.";
      app.innerHTML = login();
      wireLogin();
    } else {
      app.innerHTML = dashboard(currentUser);
      wireDashboard();
    }
  } else {
    app.innerHTML = home();
  }
  notice = page === "login" || page === "dashboard" ? notice : "";
}

async function init() {
  if (!sessionChecked) {
    try {
      const data = await api("/api/me");
      currentUser = data.donor || null;
    } catch (_) {
      currentUser = null;
    }
    sessionChecked = true;
  }
  route();
}

window.addEventListener("hashchange", () => {
  window.scrollTo(0, 0);
  route();
});

init();

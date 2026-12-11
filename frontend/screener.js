(function (global) {
  const REMINDER_KEY = "bloodlink-eligibility-reminder";
  const TOTAL_STEPS = 6;

  function todayIso() {
    const now = new Date();
    const y = now.getFullYear();
    const m = String(now.getMonth() + 1).padStart(2, "0");
    const d = String(now.getDate()).padStart(2, "0");
    return `${y}-${m}-${d}`;
  }

  function parseIsoDate(iso) {
    if (!iso || !/^\d{4}-\d{2}-\d{2}$/.test(iso)) return null;
    const [y, m, d] = iso.split("-").map(Number);
    return new Date(y, m - 1, d);
  }

  function toIsoDate(date) {
    const y = date.getFullYear();
    const m = String(date.getMonth() + 1).padStart(2, "0");
    const d = String(date.getDate()).padStart(2, "0");
    return `${y}-${m}-${d}`;
  }

  function addDays(iso, days) {
    const dt = parseIsoDate(iso);
    if (!dt) return null;
    dt.setDate(dt.getDate() + days);
    return toIsoDate(dt);
  }

  function addMonths(iso, months) {
    const dt = parseIsoDate(iso);
    if (!dt) return null;
    const targetMonth = dt.getMonth() + months;
    const day = dt.getDate();
    dt.setDate(1);
    dt.setMonth(targetMonth);
    const maxDay = new Date(dt.getFullYear(), dt.getMonth() + 1, 0).getDate();
    dt.setDate(Math.min(day, maxDay));
    return toIsoDate(dt);
  }

  function formatDate(iso) {
    const dt = parseIsoDate(iso);
    if (!dt) return iso || "";
    return dt.toLocaleDateString(undefined, {
      weekday: "short",
      year: "numeric",
      month: "short",
      day: "numeric"
    });
  }

  function daysBetween(startIso, endIso) {
    const a = parseIsoDate(startIso);
    const b = parseIsoDate(endIso);
    if (!a || !b) return 0;
    return Math.round((b - a) / (1000 * 60 * 60 * 24));
  }

  function defaultState() {
    return {
      step: 1,
      ageWeight: "",          // "ok" | "under" | "over65"
      lastDonationType: "",   // "never" | "whole_male" | "whole_female" | "platelets"
      lastDonationDate: "",
      procedureType: "",      // "none" | "tattoo" | "dental_major" | "dental_minor"
      procedureDate: "",
      illnessStatus: "",      // "none" | "recovered" | "active"
      illnessDate: "",
      malariaTravel: "",      // "no" | "yes"
      malariaDate: "",
      majorSurgery: "",       // "no" | "yes"
      surgeryDate: "",
      done: false
    };
  }

  function evaluate(state) {
    const today = todayIso();
    const hardIneligible = [];
    const deferrals = [];

    if (state.ageWeight === "under") {
      hardIneligible.push("Donors must be at least 18 years old and weigh 45 kg or more.");
    } else if (state.ageWeight === "over65") {
      hardIneligible.push("Standard first-time/routine eligibility is 18–65 years; consult a blood bank physician.");
    }

    if (state.illnessStatus === "active") {
      hardIneligible.push("Please wait until your fever/infection has completely resolved and you finish any antibiotic course, then re-check 14 days after recovery.");
    }

    if (state.lastDonationType === "whole_male" && state.lastDonationDate) {
      const unlock = addDays(state.lastDonationDate, 90);
      if (unlock && unlock > today) {
        deferrals.push({
          label: "Whole blood recovery (90 days)",
          unlockDate: unlock,
          reason: `90-day recovery after whole blood donation on ${formatDate(state.lastDonationDate)}`
        });
      }
    } else if (state.lastDonationType === "whole_female" && state.lastDonationDate) {
      const unlock = addDays(state.lastDonationDate, 120);
      if (unlock && unlock > today) {
        deferrals.push({
          label: "Whole blood recovery (120 days)",
          unlockDate: unlock,
          reason: `120-day recovery after whole blood donation on ${formatDate(state.lastDonationDate)}`
        });
      }
    } else if (state.lastDonationType === "platelets" && state.lastDonationDate) {
      const unlock = addDays(state.lastDonationDate, 14);
      if (unlock && unlock > today) {
        deferrals.push({
          label: "Platelet apheresis interval (14 days)",
          unlockDate: unlock,
          reason: `14-day interval after platelet donation on ${formatDate(state.lastDonationDate)}`
        });
      }
    }

    if (state.procedureType === "tattoo" && state.procedureDate) {
      const unlock = addMonths(state.procedureDate, 6);
      if (unlock && unlock > today) {
        deferrals.push({
          label: "Tattoo / piercing deferral (6 months)",
          unlockDate: unlock,
          reason: `6-month safety window after tattoo or piercing on ${formatDate(state.procedureDate)}`
        });
      }
    } else if (state.procedureType === "dental_major" && state.procedureDate) {
      const unlock = addDays(state.procedureDate, 30);
      if (unlock && unlock > today) {
        deferrals.push({
          label: "Dental surgery recovery (30 days)",
          unlockDate: unlock,
          reason: `30-day recovery after dental surgery on ${formatDate(state.procedureDate)}`
        });
      }
    } else if (state.procedureType === "dental_minor" && state.procedureDate) {
      const unlock = addDays(state.procedureDate, 1);
      if (unlock && unlock > today) {
        deferrals.push({
          label: "Dental cleaning waiting period (24 hours)",
          unlockDate: unlock,
          reason: `24-hour waiting period after dental cleaning on ${formatDate(state.procedureDate)}`
        });
      }
    }

    if (state.illnessStatus === "recovered" && state.illnessDate) {
      const unlock = addDays(state.illnessDate, 14);
      if (unlock && unlock > today) {
        deferrals.push({
          label: "Antibiotics / fever recovery (14 days)",
          unlockDate: unlock,
          reason: `14 days after completing antibiotics or fever recovery on ${formatDate(state.illnessDate)}`
        });
      }
    }

    if (state.malariaTravel === "yes" && state.malariaDate) {
      const unlock = addMonths(state.malariaDate, 3);
      if (unlock && unlock > today) {
        deferrals.push({
          label: "Malaria-endemic travel deferral (3 months)",
          unlockDate: unlock,
          reason: `3-month waiting period after returning on ${formatDate(state.malariaDate)}`
        });
      }
    }

    if (state.majorSurgery === "yes" && state.surgeryDate) {
      const unlock = addMonths(state.surgeryDate, 6);
      if (unlock && unlock > today) {
        deferrals.push({
          label: "Major surgery recovery (6 months)",
          unlockDate: unlock,
          reason: `6-month recovery after major surgery on ${formatDate(state.surgeryDate)}`
        });
      }
    }

    if (hardIneligible.length) {
      return { status: "ineligible", hardIneligible, deferrals, eligibleOn: null };
    }

    if (deferrals.length) {
      deferrals.sort((a, b) => (a.unlockDate < b.unlockDate ? 1 : -1));
      const latest = deferrals[0].unlockDate;
      return {
        status: "deferred",
        hardIneligible: [],
        deferrals,
        eligibleOn: latest,
        daysRemaining: daysBetween(today, latest)
      };
    }

    return {
      status: "eligible",
      hardIneligible: [],
      deferrals: [],
      eligibleOn: today,
      daysRemaining: 0
    };
  }

  function downloadIcs(eligibleOn, deferrals) {
    const startCompact = eligibleOn.replace(/-/g, "");
    const nextDay = addDays(eligibleOn, 1) || eligibleOn;
    const endCompact = nextDay.replace(/-/g, "");
    const stamp = new Date().toISOString().replace(/[-:]/g, "").replace(/\.\d+Z$/, "Z");
    const desc = (deferrals || []).map((d) => d.reason).join("; ") || "You are eligible to donate blood today.";

    const ics = [
      "BEGIN:VCALENDAR",
      "VERSION:2.0",
      "PRODID:-//BloodLink//Eligibility Reminder//EN",
      "BEGIN:VEVENT",
      `UID:bloodlink-${startCompact}-${Date.now()}@bloodlink.local`,
      `DTSTAMP:${stamp}`,
      `DTSTART;VALUE=DATE:${startCompact}`,
      `DTEND;VALUE=DATE:${endCompact}`,
      "SUMMARY:BloodLink: Eligible to Donate Blood",
      `DESCRIPTION:${desc.replace(/\r?\n/g, " ")}`,
      "END:VEVENT",
      "END:VCALENDAR"
    ].join("\r\n");

    const blob = new Blob([ics], { type: "text/calendar;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `bloodlink-eligible-${eligibleOn}.ics`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  function getLocalReminder() {
    try {
      const raw = localStorage.getItem(REMINDER_KEY);
      return raw ? JSON.parse(raw) : null;
    } catch (_) {
      return null;
    }
  }

  function saveLocalReminder(reminder) {
    try {
      if (!reminder) {
        localStorage.removeItem(REMINDER_KEY);
      } else {
        localStorage.setItem(REMINDER_KEY, JSON.stringify(reminder));
      }
    } catch (_) {
      // Ignore storage errors in private browsing
    }
  }

  function stepCard(title, subtitle, body, canProceed, stepNum) {
    return `<div class="wrap n"><div class="card screener-card">
      <div class="screener-prog">
        <span class="eyebrow">Question ${stepNum} of ${TOTAL_STEPS}</span>
        <div class="prog-bar"><div class="prog-fill" style="width:${Math.round((stepNum / TOTAL_STEPS) * 100)}%"></div></div>
      </div>
      <h2>${title}</h2>
      <p class="muted">${subtitle}</p>
      ${body}
      <div class="screener-nav">
        ${stepNum > 1 ? `<button type="button" class="btn o" data-scr-back>Back</button>` : `<a class="btn o" href="#home">Cancel</a>`}
        <button type="button" class="btn" data-scr-next ${canProceed ? "" : "disabled"}>${stepNum === TOTAL_STEPS ? "Check My Eligibility" : "Continue"}</button>
      </div>
    </div></div>`;
  }

  function tapOption(field, value, current, label, detail) {
    const active = current === value;
    return `<button type="button" class="tap-opt ${active ? "on" : ""}" data-scr-pick="${field}" data-scr-val="${value}">
      <strong>${label}</strong>
      ${detail ? `<span>${detail}</span>` : ""}
    </button>`;
  }

  function render(state, { currentUser, savedReminder, reminderStatusMsg, esc }) {
    if (state.done) {
      const res = evaluate(state);
      if (res.status === "eligible") {
        return `<div class="wrap n"><div class="card screener-card">
          <div class="elig-badge ok">You Are Eligible Today!</div>
          <h2>Ready to save a life</h2>
          <p class="muted">Based on standard blood bank deferral guidelines, you passed all 6 pre-screening checks for today (${esc(formatDate(res.eligibleOn))}).</p>
          <ul class="check-list">
            <li>Age & weight guidelines met (18–65 yrs, ≥ 45 kg)</li>
            <li>Safe interval since any prior blood or platelet donation</li>
            <li>No active tattoo, surgical, illness, or travel deferrals</li>
          </ul>
          <div class="ac">
            ${currentUser
              ? `<button type="button" class="btn" data-scr-avail>${currentUser.available ? "Already Marked Available — View Dashboard" : "Mark Myself as Available Now"}</button>`
              : `<a class="btn" href="#register">Register as Donor</a>`}
            <button type="button" class="btn o" data-scr-restart>Check Again</button>
          </div>
        </div></div>`;
      }

      if (res.status === "deferred") {
        const activeReminder = currentUser?.eligibilityReminder || savedReminder;
        const isSaved = activeReminder && activeReminder.eligibleOn === res.eligibleOn;
        return `<div class="wrap n"><div class="card screener-card">
          <div class="elig-badge warn">Temporary Deferral</div>
          <h2>Eligible on ${esc(formatDate(res.eligibleOn))}</h2>
          <p class="muted">That is <strong>${res.daysRemaining} ${res.daysRemaining === 1 ? "day" : "days"}</strong> from today. Based on your answers, the latest waiting period ends on this date:</p>
          <ul class="defer-list">
            ${res.deferrals.map((d) => `<li>
              <strong>${esc(d.label)}</strong>
              <span>${esc(d.reason)} — unlocks <strong>${esc(formatDate(d.unlockDate))}</strong></span>
            </li>`).join("")}
          </ul>
          ${reminderStatusMsg ? `<div class="alert ok" role="alert">${esc(reminderStatusMsg)}</div>` : ""}
          <div class="ac">
            <button type="button" class="btn" data-scr-ics>Download Calendar Reminder (.ics)</button>
            <button type="button" class="btn o" data-scr-notify>${isSaved ? "Reminder Saved ✓" : "Notify Me When Eligible"}</button>
          </div>
          <div class="ac">
            <button type="button" class="btn s o" data-scr-restart>Start Over</button>
            <a class="btn s o" href="#find">Find Donors Meanwhile</a>
          </div>
        </div></div>`;
      }

      return `<div class="wrap n"><div class="card screener-card">
        <div class="elig-badge err">Not Eligible Right Now</div>
        <h2>Please wait before donating</h2>
        <ul class="defer-list">
          ${res.hardIneligible.map((msg) => `<li><span>${esc(msg)}</span></li>`).join("")}
        </ul>
        <p class="muted">Always confirm final donor eligibility directly with a licensed blood bank medical officer.</p>
        <div class="ac">
          <button type="button" class="btn" data-scr-restart>Check Again</button>
          <a class="btn o" href="#home">Back to Home</a>
        </div>
      </div></div>`;
    }

    const maxDate = todayIso();
    switch (state.step) {
      case 1: {
        const body = `<div class="tap-grid">
          ${tapOption("ageWeight", "ok", state.ageWeight, "Yes — Age 18–65 & ≥ 45 kg", "Meets standard age and minimum weight requirements")}
          ${tapOption("ageWeight", "under", state.ageWeight, "No — Under 18 or under 45 kg", "Minimum donor age is 18 and weight is 45 kg")}
          ${tapOption("ageWeight", "over65", state.ageWeight, "Over 65 years old", "Requires physician clearance at the blood center")}
        </div>`;
        return stepCard("Age & weight check", "Standard blood donation requires donors to be 18–65 years old and weigh at least 45 kg.", body, !!state.ageWeight, 1);
      }
      case 2: {
        const needsDate = state.lastDonationType && state.lastDonationType !== "never";
        const body = `<div class="tap-grid">
          ${tapOption("lastDonationType", "never", state.lastDonationType, "Never donated before", "No prior donation interval applies")}
          ${tapOption("lastDonationType", "whole_male", state.lastDonationType, "Whole blood (Male donor)", "90-day standard interval between whole blood donations")}
          ${tapOption("lastDonationType", "whole_female", state.lastDonationType, "Whole blood (Female donor)", "120-day standard interval between whole blood donations")}
          ${tapOption("lastDonationType", "platelets", state.lastDonationType, "Platelets (Apheresis)", "14-day recovery interval after platelet donation")}
        </div>
        ${needsDate ? `<label class="f" style="margin-top:14px"><span>Date of your last donation</span><input type="date" max="${maxDate}" value="${esc(state.lastDonationDate)}" data-scr-date="lastDonationDate"></label>` : ""}`;
        const ok = state.lastDonationType === "never" || (needsDate && !!state.lastDonationDate);
        return stepCard("Last blood or platelet donation", "Recovery windows protect your iron levels and ensure healthy donor recovery.", body, ok, 2);
      }
      case 3: {
        const needsDate = state.procedureType && state.procedureType !== "none";
        const body = `<div class="tap-grid">
          ${tapOption("procedureType", "none", state.procedureType, "None recently", "No tattoos, piercings, or dental procedures")}
          ${tapOption("procedureType", "tattoo", state.procedureType, "Tattoo or body piercing", "6-month deferral from procedure date")}
          ${tapOption("procedureType", "dental_major", state.procedureType, "Major dental surgery / extraction", "30-day deferral from procedure date")}
          ${tapOption("procedureType", "dental_minor", state.procedureType, "Minor dental cleaning / filling", "24-hour waiting period")}
        </div>
        ${needsDate ? `<label class="f" style="margin-top:14px"><span>Date of procedure</span><input type="date" max="${maxDate}" value="${esc(state.procedureDate)}" data-scr-date="procedureDate"></label>` : ""}`;
        const ok = state.procedureType === "none" || (needsDate && !!state.procedureDate);
        return stepCard("Tattoo, piercing, or dental care", "Select any recent procedure so we can calculate the exact clearance date.", body, ok, 3);
      }
      case 4: {
        const needsDate = state.illnessStatus === "recovered";
        const body = `<div class="tap-grid">
          ${tapOption("illnessStatus", "none", state.illnessStatus, "No recent fever or antibiotics", "Feeling completely well")}
          ${tapOption("illnessStatus", "recovered", state.illnessStatus, "Recovered & finished antibiotics", "14-day waiting period after final dose / recovery")}
          ${tapOption("illnessStatus", "active", state.illnessStatus, "Currently unwell or taking antibiotics", "Wait until fully recovered before donating")}
        </div>
        ${needsDate ? `<label class="f" style="margin-top:14px"><span>Date antibiotics / fever ended</span><input type="date" max="${maxDate}" value="${esc(state.illnessDate)}" data-scr-date="illnessDate"></label>` : ""}`;
        const ok = state.illnessStatus === "none" || state.illnessStatus === "active" || (needsDate && !!state.illnessDate);
        return stepCard("Fever, infection, or antibiotics", "Donations require 14 symptom-free days after finishing antibiotics.", body, ok, 4);
      }
      case 5: {
        const needsDate = state.malariaTravel === "yes";
        const body = `<div class="tap-grid">
          ${tapOption("malariaTravel", "no", state.malariaTravel, "No malaria-zone travel", "No recent travel deferral")}
          ${tapOption("malariaTravel", "yes", state.malariaTravel, "Yes, visited a malaria-endemic area", "3-month waiting period from return date")}
        </div>
        ${needsDate ? `<label class="f" style="margin-top:14px"><span>Date you returned</span><input type="date" max="${maxDate}" value="${esc(state.malariaDate)}" data-scr-date="malariaDate"></label>` : ""}`;
        const ok = state.malariaTravel === "no" || (needsDate && !!state.malariaDate);
        return stepCard("Recent travel check", "Have you recently traveled to a malaria-endemic region?", body, ok, 5);
      }
      case 6:
      default: {
        const needsDate = state.majorSurgery === "yes";
        const body = `<div class="tap-grid">
          ${tapOption("majorSurgery", "no", state.majorSurgery, "No major surgery", "No recent surgical deferral")}
          ${tapOption("majorSurgery", "yes", state.majorSurgery, "Yes, had major surgery", "6-month recovery deferral from surgery date")}
        </div>
        ${needsDate ? `<label class="f" style="margin-top:14px"><span>Date of surgery</span><input type="date" max="${maxDate}" value="${esc(state.surgeryDate)}" data-scr-date="surgeryDate"></label>` : ""}`;
        const ok = state.majorSurgery === "no" || (needsDate && !!state.surgeryDate);
        return stepCard("Recent major surgery", "Final check: have you undergone any major surgery in the last 6 months?", body, ok, 6);
      }
    }
  }

  global.BloodScreener = {
    defaultState,
    evaluate,
    downloadIcs,
    formatDate,
    getLocalReminder,
    saveLocalReminder,
    render
  };
})(window);

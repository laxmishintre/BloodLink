(function (global) {
  const RBC_COMPAT = {
    "O-": ["O-"],
    "O+": ["O+", "O-"],
    "A-": ["A-", "O-"],
    "A+": ["A+", "A-", "O+", "O-"],
    "B-": ["B-", "O-"],
    "B+": ["B+", "B-", "O+", "O-"],
    "AB-": ["AB-", "A-", "B-", "O-"],
    "AB+": ["AB+", "AB-", "A+", "A-", "B+", "B-", "O+", "O-"]
  };

  const PLATELET_COMPAT = {
    "O-": ["O-", "A-", "B-", "AB-"],
    "O+": ["O+", "O-", "A+", "A-", "B+", "B-", "AB+", "AB-"],
    "A-": ["A-", "AB-"],
    "A+": ["A+", "A-", "AB+", "AB-"],
    "B-": ["B-", "AB-"],
    "B+": ["B+", "B-", "AB+", "AB-"],
    "AB-": ["AB-"],
    "AB+": ["AB+", "AB-"]
  };

  const KNOWN_PLACES = {
    "bengaluru": { lat: 12.9716, lng: 77.5946, label: "Bengaluru" },
    "bangalore": { lat: 12.9716, lng: 77.5946, label: "Bengaluru" },
    "indiranagar": { lat: 12.9784, lng: 77.6408, label: "Indiranagar, Bengaluru" },
    "koramangala": { lat: 12.9352, lng: 77.6245, label: "Koramangala, Bengaluru" },
    "whitefield": { lat: 12.9698, lng: 77.7500, label: "Whitefield, Bengaluru" },
    "jayanagar": { lat: 12.9250, lng: 77.5938, label: "Jayanagar, Bengaluru" },
    "st. john's hospital": { lat: 12.9295, lng: 77.6203, label: "St. John's Hospital, Bengaluru" },
    "manipal hospital": { lat: 12.9592, lng: 77.6480, label: "Manipal Hospital, Bengaluru" },
    "mumbai": { lat: 19.0760, lng: 72.8777, label: "Mumbai" },
    "andheri west": { lat: 19.1364, lng: 72.8296, label: "Andheri West, Mumbai" },
    "bandra": { lat: 19.0596, lng: 72.8295, label: "Bandra, Mumbai" },
    "lilavati hospital": { lat: 19.0510, lng: 72.8291, label: "Lilavati Hospital, Mumbai" },
    "delhi": { lat: 28.6139, lng: 77.2090, label: "Delhi" },
    "connaught place": { lat: 28.6315, lng: 77.2167, label: "Connaught Place, Delhi" },
    "aiims delhi": { lat: 28.5672, lng: 77.2100, label: "AIIMS Delhi" },
    "mysuru": { lat: 12.2958, lng: 76.6394, label: "Mysuru" },
    "hyderabad": { lat: 17.3850, lng: 78.4867, label: "Hyderabad" },
    "chennai": { lat: 13.0827, lng: 80.2707, label: "Chennai" },
    "pune": { lat: 18.5204, lng: 73.8567, label: "Pune" },
    "kolkata": { lat: 22.5726, lng: 88.3639, label: "Kolkata" }
  };

  function getCompatibleGroups(recipientBg, component) {
    if (!recipientBg) return [];
    const table = component === "platelets" ? PLATELET_COMPAT : RBC_COMPAT;
    return table[recipientBg] || [recipientBg];
  }

  function compatibilityReason(donorBg, recipientBg, component) {
    if (!recipientBg || donorBg === recipientBg) {
      return "Exact blood group match";
    }
    if (component === "platelets") {
      if (donorBg === "AB-") return "AB- is a universal Rh-negative platelet donor";
      if (donorBg === "AB+") return `AB+ platelets carry no A/B antibodies, safe for ${recipientBg}`;
      return `${donorBg} platelets are ABO-compatible with ${recipientBg}`;
    }
    if (donorBg === "O-") return "O- is a universal red cell donor";
    if (donorBg === "O+") return `O+ red cells are compatible with Rh+ ${recipientBg} recipients`;
    return `${donorBg} red cells are compatible with ${recipientBg} recipients`;
  }

  function resolvePlace(rawInput) {
    const clean = String(rawInput || "").trim();
    if (!clean) return null;
    const coordMatch = clean.match(/^(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)$/);
    if (coordMatch) {
      const lat = parseFloat(coordMatch[1]);
      const lng = parseFloat(coordMatch[2]);
      if (lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180) {
        return { lat, lng, label: `${lat.toFixed(3)}, ${lng.toFixed(3)}`, exact: true };
      }
    }
    const lower = clean.toLowerCase();
    if (KNOWN_PLACES[lower]) {
      return { ...KNOWN_PLACES[lower], exact: true };
    }
    for (const [key, coords] of Object.entries(KNOWN_PLACES)) {
      if (lower.includes(key)) {
        return { ...coords, label: clean, exact: false };
      }
    }
    return null;
  }

  function getDonorCoords(donor) {
    if (typeof donor.lat === "number" && typeof donor.lng === "number") {
      return { lat: donor.lat, lng: donor.lng, exact: true };
    }
    const areaKey = String(donor.area || "").trim().toLowerCase();
    if (areaKey && KNOWN_PLACES[areaKey]) {
      return { ...KNOWN_PLACES[areaKey], exact: false };
    }
    const cityKey = String(donor.city || "").trim().toLowerCase();
    if (cityKey && KNOWN_PLACES[cityKey]) {
      return { ...KNOWN_PLACES[cityKey], exact: false };
    }
    return null;
  }

  function haversineKm(lat1, lng1, lat2, lng2) {
    const toRad = (deg) => (deg * Math.PI) / 180;
    const dLat = toRad(lat2 - lat1);
    const dLng = toRad(lng2 - lng1);
    const a =
      Math.sin(dLat / 2) * Math.sin(dLat / 2) +
      Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
    return 6371.0 * (2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)));
  }

  function estimateEta(straightKm, hour = new Date().getHours()) {
    const roadKm = straightKm * 1.3;
    const isPeak = (hour >= 8 && hour <= 11) || (hour >= 17 && hour <= 21);
    const avgKmh = isPeak ? 20 : 28;
    const mins = Math.max(3, Math.round((roadKm / avgKmh) * 60));
    return {
      roadKm: Math.round(roadKm * 10) / 10,
      etaMinutes: mins,
      trafficLabel: isPeak ? "peak traffic" : "normal traffic"
    };
  }

  function enrichAndSort(donors, { requiredBg, component, sortBy, userLocation }) {
    const enriched = donors.map((d) => {
      const isExact = !requiredBg || d.bloodGroup === requiredBg;
      const reason = d.compatibilityReason || compatibilityReason(d.bloodGroup, requiredBg, component);
      let distanceKm = typeof d.distanceKm === "number" ? d.distanceKm : null;
      let etaMinutes = typeof d.etaMinutes === "number" ? d.etaMinutes : null;
      let trafficLabel = "";
      let coordsApprox = false;

      if (userLocation) {
        const dc = getDonorCoords(d);
        if (dc) {
          const straightKm = haversineKm(userLocation.lat, userLocation.lng, dc.lat, dc.lng);
          const eta = estimateEta(straightKm);
          distanceKm = eta.roadKm;
          etaMinutes = eta.etaMinutes;
          trafficLabel = eta.trafficLabel;
          coordsApprox = !dc.exact;
        }
      }

      return {
        ...d,
        matchType: isExact ? "exact" : "compatible",
        compatibilityReason: reason,
        distanceKm,
        etaMinutes,
        trafficLabel,
        coordsApprox
      };
    });

    enriched.sort((a, b) => {
      if (sortBy === "eta") {
        const ea = a.etaMinutes ?? Number.MAX_SAFE_INTEGER;
        const eb = b.etaMinutes ?? Number.MAX_SAFE_INTEGER;
        if (ea !== eb) return ea - eb;
        if (a.matchType !== b.matchType) return a.matchType === "exact" ? -1 : 1;
        return a.name.localeCompare(b.name);
      }
      if (a.matchType !== b.matchType) return a.matchType === "exact" ? -1 : 1;
      const ea = a.etaMinutes ?? Number.MAX_SAFE_INTEGER;
      const eb = b.etaMinutes ?? Number.MAX_SAFE_INTEGER;
      if (ea !== eb) return ea - eb;
      return a.name.localeCompare(b.name);
    });

    return enriched;
  }

  function renderVisualizer({
    requiredBg,
    component,
    includeCompatible,
    sortBy,
    donors,
    userLocation,
    esc
  }) {
    if (!requiredBg) return "";
    const allowed = getCompatibleGroups(requiredBg, component);
    const backups = allowed.filter((g) => g !== requiredBg);
    const countsByGroup = {};
    for (const d of donors) {
      countsByGroup[d.bloodGroup] = (countsByGroup[d.bloodGroup] || 0) + 1;
    }
    const exactCount = countsByGroup[requiredBg] || 0;
    const backupCount = backups.reduce((sum, g) => sum + (countsByGroup[g] || 0), 0);

    return `<section class="card compat-panel" aria-label="Compatibility and travel visualizer">
      <div class="compat-top">
        <div>
          <span class="eyebrow">${component === "platelets" ? "Platelet Plasma Rules" : "Red Blood Cell (RBC) Rules"}</span>
          <h3>Compatibility Matrix for <strong>${esc(requiredBg)}</strong></h3>
        </div>
        <div class="pill-group" role="group" aria-label="Blood component">
          <button type="button" class="pill ${component === "rbc" ? "on" : ""}" data-compat-comp="rbc">Red Blood Cells</button>
          <button type="button" class="pill ${component === "platelets" ? "on" : ""}" data-compat-comp="platelets">Platelets</button>
        </div>
      </div>

      <div class="compat-matrix">
        <div class="compat-bucket">
          <span class="bucket-label">Exact Match (${exactCount})</span>
          <div class="group-chips">
            <span class="gchip exact">${esc(requiredBg)} <em>${exactCount}</em></span>
          </div>
        </div>
        <div class="compat-bucket">
          <span class="bucket-label">Compatible Backups (${backupCount})</span>
          <div class="group-chips">
            ${backups.length
              ? backups.map((g) => `<span class="gchip ${countsByGroup[g] ? "hit" : ""}" title="${esc(compatibilityReason(g, requiredBg, component))}">${esc(g)} <em>${countsByGroup[g] || 0}</em></span>`).join("")
              : `<span class="muted">No backup groups — ${esc(requiredBg)} requires an exact match.</span>`}
          </div>
        </div>
      </div>

      <div class="compat-controls">
        <div class="pill-group" role="group" aria-label="Compatibility filter">
          <button type="button" class="pill ${!includeCompatible ? "on" : ""}" data-compat-mode="exact">Exact Match Only</button>
          <button type="button" class="pill ${includeCompatible ? "on" : ""}" data-compat-mode="all">Include Compatible Donors</button>
        </div>
        <div class="pill-group" role="group" aria-label="Sort donors">
          <button type="button" class="pill ${sortBy === "match" ? "on" : ""}" data-compat-sort="match">Exact Match First</button>
          <button type="button" class="pill ${sortBy === "eta" ? "on" : ""}" data-compat-sort="eta">Fastest to Reach</button>
        </div>
      </div>

      ${userLocation
        ? `<p class="compat-note">Travel estimates from <strong>${esc(userLocation.label)}</strong> using Haversine road distance (1.3× urban route) and current traffic speed.</p>`
        : `<p class="compat-note">Enter a hospital/area or tap <strong>Use My Current Location</strong> above to calculate donor distances and traffic-aware ETAs.</p>`}
    </section>`;
  }

  global.BloodCompat = {
    getCompatibleGroups,
    compatibilityReason,
    resolvePlace,
    getDonorCoords,
    haversineKm,
    estimateEta,
    enrichAndSort,
    renderVisualizer
  };
})(window);

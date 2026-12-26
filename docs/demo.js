// Update this constant if your Render deployment uses a different subdomain:
const RENDER_LIVE_URL = "https://enterprise-rag-hybrid-search-1.onrender.com";

const STOPWORDS = new Set([
  "a","an","the","is","are","was","were","be","been","being","have","has","had",
  "do","does","did","will","would","shall","should","can","could","may","might",
  "to","of","in","for","on","with","at","by","from","as","into","about","like",
  "and","or","but","if","when","what","which","who","this","that","these","those",
  "how","many","much","your","our","their","its","it","they","we","you","i"
]);

const CONCEPTS = {
  security: ["api", "key", "keys", "token", "rotation", "rotate", "revoke", "incident", "soc", "escalation", "sla", "breach", "hours", "minutes"],
  benefits: ["pto", "vacation", "leave", "parental", "maternity", "paternity", "days", "holiday", "sick", "benefits", "employees"],
  hybrid: ["hybrid", "pgvector", "cosine", "similarity", "tsvector", "keyword", "search", "retrieval", "embedding", "embeddinggemma", "qwen", "groq", "chunk"],
  pricing: ["enterprise", "pro", "starter", "tier", "uptime", "sla", "pricing", "price", "monthly", "rate", "limit", "support"]
};

const CORPUS = [
  {
    doc: "Corporate Security Policy",
    format: "PDF",
    loc: "Page 4",
    heading: "Section 4.2: API Key & Credential Lifecycle",
    text: "All production API keys, service account tokens, and OAuth client secrets must be rotated every 90 days without exception. In the event of a suspected compromise, keys must be revoked immediately and rotated within 12 hours."
  },
  {
    doc: "Corporate Security Policy",
    format: "PDF",
    loc: "Page 7",
    heading: "Section 7.1: Incident Escalation SLA",
    text: "Critical (Severity-1) security incidents must be escalated to the 24/7 Security Operations Center (SOC) within 15 minutes of detection, with executive notice within 4 hours and regulatory disclosure within 72 hours."
  },
  {
    doc: "Employee Benefits Handbook",
    format: "DOCX",
    loc: "Page 2",
    heading: "Section 2.1: Annual Paid Time Off (PTO)",
    text: "Full-time employees accrue 22 days of Paid Time Off (PTO) per calendar year (27 days after 3 years of tenure), plus 10 paid public holidays and 12 paid sick days. Up to 5 unused PTO days carry over into Q1."
  },
  {
    doc: "Employee Benefits Handbook",
    format: "DOCX",
    loc: "Page 5",
    heading: "Section 3.4: Parental & Family Leave",
    text: "Primary caregivers receive 16 weeks of 100% paid parental leave following birth, adoption, or foster placement. Secondary caregivers receive 8 weeks of 100% paid leave, usable within 12 months."
  },
  {
    doc: "Cloud RAG Architecture Deck",
    format: "PPTX",
    loc: "Slide 6",
    heading: "Slide 6: Hybrid Retrieval (pgvector + TSVECTOR)",
    text: "HybridRetriever executes parallel PostgreSQL 16 pgvector HNSW cosine similarity (EmbeddingGemma embeddings) and GIN-indexed TSVECTOR full-text search (ts_rank_cd). Scores are min-max normalized to [0, 1] and fused via weighted sum (default 0.6 semantic + 0.4 keyword)."
  },
  {
    doc: "Enterprise SLA & Pricing Matrix",
    format: "XLSX",
    loc: "Sheet 1",
    heading: "Sheet: SLA Tiers & Monthly Pricing",
    text: "Pro Tier: $999/mo, 99.9% uptime SLA, 300 req/min rate limit, 4-hour support response. Enterprise Tier: $3,500/mo, 99.99% uptime SLA, 2,000 req/min rate limit, unlimited documents, and 15-minute 24/7 support response."
  }
];

let lastQuery = null;

function tokenize(text) {
  return (text || "").toLowerCase().replace(/[^a-z0-9.\-%$]+/g, " ").split(/\s+/).filter(w => w.length > 1 && !STOPWORDS.has(w));
}

function toVec(tokens) {
  const v = {};
  for (const t of tokens) {
    v[t] = (v[t] || 0) + 1;
    for (const [c, words] of Object.entries(CONCEPTS)) {
      if (words.includes(t)) v[`__${c}`] = (v[`__${c}`] || 0) + 2.2;
    }
  }
  return v;
}

function cosine(a, b) {
  let dot = 0, na = 0, nb = 0;
  for (const [k, val] of Object.entries(a)) {
    na += val * val;
    if (b[k]) dot += val * b[k];
  }
  for (const val of Object.values(b)) nb += val * val;
  return na && nb ? dot / (Math.sqrt(na) * Math.sqrt(nb)) : 0;
}

function kwScore(qTokens, text) {
  if (!qTokens.length) return 0;
  const cTokens = tokenize(text);
  const tf = {};
  for (const t of cTokens) tf[t] = (tf[t] || 0) + 1;
  const uniq = [...new Set(qTokens)];
  let s = 0;
  for (const qt of uniq) {
    const f = tf[qt] || 0;
    if (f > 0) s += (f * 2.2) / (f + 1.2);
  }
  return s / uniq.length;
}

function escapeHtml(s) {
  return (s || "").replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
}

function highlight(text, tokens) {
  let out = escapeHtml(text);
  for (const t of [...new Set(tokens)].filter(x => x.length >= 3).slice(0, 8)) {
    out = out.replace(new RegExp(`(${t.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")})`, "gi"), "<mark>$1</mark>");
  }
  return out;
}

function runSandbox(query) {
  lastQuery = query;
  const vecW = parseFloat(document.getElementById("vecSlider").value);
  const kwW = parseFloat(document.getElementById("kwSlider").value);
  const qTokens = tokenize(query);
  const qVec = toVec(qTokens);

  const scored = CORPUS.map(item => {
    const full = `${item.heading} ${item.text}`;
    return { ...item, semRaw: cosine(qVec, toVec(tokenize(full))), kwRaw: kwScore(qTokens, full) };
  });

  const maxS = Math.max(...scored.map(x => x.semRaw), 0.0001);
  const maxK = Math.max(...scored.map(x => x.kwRaw), 0.0001);
  const wSum = Math.max(vecW + kwW, 0.0001);

  const hits = scored
    .map(x => {
      const sn = x.semRaw > 0.05 ? x.semRaw / maxS : 0;
      const kn = x.kwRaw > 0.05 ? x.kwRaw / maxK : 0;
      const hybrid = ((vecW * sn) + (kwW * kn)) / wSum;
      return { ...x, sem: x.semRaw.toFixed(2), kw: Math.min(1, x.kwRaw).toFixed(2), hybrid: hybrid.toFixed(2) };
    })
    .filter(x => x.semRaw >= 0.1 || x.kwRaw >= 0.15)
    .sort((a, b) => parseFloat(b.hybrid) - parseFloat(a.hybrid))
    .slice(0, 3);

  const out = document.getElementById("sandboxOutput");
  if (!hits.length || parseFloat(hits[0].hybrid) < 0.25) {
    out.innerHTML = `
      <div class="sb-status">
        <span class="sb-tag-warn">Anti-Hallucination Guard Triggered</span>
        <span>Weights: ${vecW.toFixed(2)} Semantic + ${kwW.toFixed(2)} Keyword</span>
      </div>
      <div class="sb-answer">
        <p><strong>No grounded evidence found in the indexed documents</strong> for <em>"${escapeHtml(query)}"</em>. To prevent hallucination, the engine declines to answer out-of-scope questions.</p>
      </div>`;
    return;
  }

  const answerHtml = hits.slice(0, 2).map(h =>
    `<p><strong>${escapeHtml(h.heading)}:</strong> ${escapeHtml(h.text)} <span class="sb-cite">[${escapeHtml(h.doc)} · ${h.loc}]</span></p>`
  ).join("");

  const evHtml = hits.map(h => `
    <div class="sb-ev-card">
      <div class="sb-ev-head">
        <span>[${h.format}] ${escapeHtml(h.doc)} — ${escapeHtml(h.heading)} (${h.loc})</span>
        <span class="sb-scores">Cosine ${h.sem} · Keyword ${h.kw} · Hybrid ${h.hybrid}</span>
      </div>
      <div>${highlight(h.text, qTokens)}</div>
    </div>`).join("");

  out.innerHTML = `
    <div class="sb-status">
      <span class="sb-tag-ok">✓ Grounded Answer · ${hits.length} Verified Citations</span>
      <span>Weights: ${vecW.toFixed(2)} Semantic + ${kwW.toFixed(2)} Keyword</span>
    </div>
    <div class="sb-answer">${answerHtml}</div>
    <div class="sb-evidence-grid">${evHtml}</div>`;

  if (window.gsap && !window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
    gsap.fromTo(
      out.querySelectorAll(".sb-status, .sb-answer, .sb-ev-card"),
      { y: 12, opacity: 0 },
      { y: 0, opacity: 1, duration: 0.38, stagger: 0.06, ease: "power2.out" }
    );
  }
}

function initModernMotion() {
  if (!window.gsap || !window.ScrollTrigger) return;
  if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;

  gsap.registerPlugin(ScrollTrigger);

  // 1. Lenis Smooth Scroll synced with GSAP ScrollTrigger
  if (window.Lenis) {
    const lenis = new Lenis({ duration: 1.05, easing: t => Math.min(1, 1.001 - Math.pow(2, -10 * t)) });
    lenis.on("scroll", ScrollTrigger.update);
    gsap.ticker.add(time => lenis.raf(time * 1000));
    gsap.ticker.lagSmoothing(0);

    // Smooth anchor navigation
    document.querySelectorAll('a[href^="#"]').forEach(link => {
      link.addEventListener("click", e => {
        const target = document.querySelector(link.getAttribute("href"));
        if (target) {
          e.preventDefault();
          lenis.scrollTo(target, { offset: -64 });
        }
      });
    });
  }

  // 2. Top Reading Progress Hairline
  const progressBar = document.getElementById("scrollProgress");
  if (progressBar) {
    gsap.to(progressBar, {
      scaleX: 1,
      ease: "none",
      scrollTrigger: { trigger: document.body, start: "top top", end: "bottom bottom", scrub: 0.15 }
    });
  }

  // 3. Hero Editorial Stagger + Floating SVG Art
  gsap.from(".hero-copy > *", {
    y: 22,
    opacity: 0,
    duration: 0.72,
    stagger: 0.09,
    ease: "power3.out",
    clearProps: "transform"
  });
  gsap.from(".hero-art", {
    x: 24,
    opacity: 0,
    duration: 0.85,
    delay: 0.18,
    ease: "power3.out"
  });
  gsap.to(".hero-art svg", {
    y: -7,
    duration: 3.2,
    repeat: -1,
    yoyo: true,
    ease: "sine.inOut"
  });

  // 4. 5-Step Pipeline Choreography + Terracotta Line Draw
  gsap.from(".five-steps .step-col", {
    y: 26,
    opacity: 0,
    duration: 0.6,
    stagger: 0.08,
    ease: "power2.out",
    scrollTrigger: { trigger: ".five-steps", start: "top 82%", once: true }
  });
  gsap.from(".five-steps .step-rule", {
    scaleX: 0,
    duration: 0.65,
    stagger: 0.08,
    ease: "power2.out",
    scrollTrigger: { trigger: ".five-steps", start: "top 82%", once: true }
  });

  // 5. 3 Capability Cards + Navy Callout
  gsap.from(".three-cards .cream-card", {
    y: 28,
    opacity: 0,
    duration: 0.65,
    stagger: 0.1,
    ease: "power3.out",
    scrollTrigger: { trigger: ".three-cards", start: "top 82%", once: true }
  });

  // 6. End-to-End Flow Diagram Sequential Cascade
  gsap.from(".flow-diagram .flow-node, .flow-diagram .flow-arrow", {
    y: 18,
    opacity: 0,
    duration: 0.45,
    stagger: 0.06,
    ease: "power2.out",
    scrollTrigger: { trigger: ".flow-diagram", start: "top 84%", once: true }
  });

  // 7. Animated KPI Counters in Benchmarks Band
  document.querySelectorAll(".js-counter").forEach(el => {
    const target = parseFloat(el.dataset.target);
    const decimals = parseInt(el.dataset.decimals || "0", 10);
    const suffix = el.dataset.suffix || "";
    const obj = { val: 0 };

    ScrollTrigger.create({
      trigger: el,
      start: "top 88%",
      once: true,
      onEnter: () => {
        gsap.to(obj, {
          val: target,
          duration: 1.15,
          ease: "power2.out",
          onUpdate: () => {
            el.textContent = obj.val.toFixed(decimals) + suffix;
          }
        });
      }
    });
  });

  // 8. Footer Flow Strip Reveal
  gsap.from(".footer-flow .ff-box, .footer-flow .ff-arrow", {
    y: 14,
    opacity: 0,
    duration: 0.45,
    stagger: 0.05,
    ease: "power2.out",
    scrollTrigger: { trigger: ".footer-flow", start: "top 88%", once: true }
  });
}

document.addEventListener("DOMContentLoaded", () => {
  // Sync all Render live demo links
  document.querySelectorAll(".js-render-link").forEach(a => { a.href = RENDER_LIVE_URL; });

  // Initialize GSAP + ScrollTrigger + Lenis motion
  initModernMotion();

  // Integration code tabs with smooth transition
  document.querySelectorAll(".code-tab").forEach(btn => {
    btn.addEventListener("click", () => {
      document.querySelectorAll(".code-tab").forEach(b => b.classList.remove("active"));
      document.querySelectorAll(".code-panel").forEach(p => p.classList.remove("active"));
      btn.classList.add("active");
      const panel = document.getElementById(btn.dataset.panel);
      panel.classList.add("active");
      if (window.gsap && !window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
        gsap.fromTo(panel, { y: 10, opacity: 0 }, { y: 0, opacity: 1, duration: 0.3, ease: "power2.out" });
      }
    });
  });

  // Copy buttons
  document.querySelectorAll(".copy-btn").forEach(btn => {
    btn.addEventListener("click", async () => {
      const text = document.getElementById(btn.dataset.copy).textContent;
      await navigator.clipboard.writeText(text);
      const old = btn.textContent;
      btn.textContent = "Copied!";
      setTimeout(() => { btn.textContent = old; }, 1400);
    });
  });

  // Sandbox interactions
  document.querySelectorAll(".sample-pill").forEach(btn => {
    btn.addEventListener("click", () => {
      document.getElementById("sandboxInput").value = btn.dataset.q;
      runSandbox(btn.dataset.q);
    });
  });

  document.getElementById("sandboxForm").addEventListener("submit", e => {
    e.preventDefault();
    const q = document.getElementById("sandboxInput").value.trim();
    if (q) runSandbox(q);
  });

  const vS = document.getElementById("vecSlider");
  const kS = document.getElementById("kwSlider");
  const syncSliders = () => {
    document.getElementById("vecVal").textContent = parseFloat(vS.value).toFixed(2);
    document.getElementById("kwVal").textContent = parseFloat(kS.value).toFixed(2);
    if (lastQuery) runSandbox(lastQuery);
  };
  vS.addEventListener("input", () => { kS.value = (1 - parseFloat(vS.value)).toFixed(2); syncSliders(); });
  kS.addEventListener("input", () => { vS.value = (1 - parseFloat(kS.value)).toFixed(2); syncSliders(); });
});

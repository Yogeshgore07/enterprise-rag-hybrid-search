// Live Render Deployment URL
const RENDER_LIVE_URL = "https://enterprise-rag-hybrid-search-1.onrender.com";

// 2 Pre-Loaded Policy Documents + Grounded Sample Q&A with Exact Clause Citations
const SAMPLE_DOCS = {
  handbook: {
    title: "Northwind Enterprise Handbook",
    defaultQuestionIdx: 5,
    sections: [
      {
        heading: "5. Annual Leave & Carryover",
        clauses: [
          { id: "5.1", text: "Full-time employees accrue 22 days of paid annual leave per calendar year, increasing to 27 days after three years of continuous service." },
          { id: "5.2", text: "Up to 5 unused annual leave days may be carried over into Q1 of the following calendar year; any remaining unused balance expires on March 31." }
        ]
      },
      {
        heading: "6. Remote Work & Sick Leave",
        clauses: [
          { id: "6.1", text: "Employees may work remotely from another country for up to 30 calendar days per year with prior written approval from their manager and People Ops." },
          { id: "6.2", text: "A doctor's note is needed for a medical absence of more than two consecutive working days." }
        ]
      },
      {
        heading: "7. Parental Leave",
        clauses: [
          { id: "7.1", text: "Birth mothers receive 26 weeks of 100% paid maternity leave with full continuation of health coverage and equity vesting." },
          { id: "7.2", text: "Other parents, including fathers and adoptive parents, receive 8 weeks of paid leave, to be taken within 12 months of the birth or adoption." }
        ]
      },
      {
        heading: "8. Equipment & Home Office",
        clauses: [
          { id: "8.1", text: "The company provides one laptop and one external monitor. Laptops are refreshed every three years." },
          { id: "8.2", text: "Employees who work from home may claim up to $1,200 once upon onboarding for an ergonomic desk and chair." },
          { id: "8.3", text: "Lost or stolen company equipment must be reported to IT Security within 24 hours." }
        ]
      },
      {
        heading: "9. Learning Budget & AI Usage",
        clauses: [
          { id: "9.1", text: "Every employee receives a $2,000 annual learning budget covering technical certifications, books, and engineering conferences." },
          { id: "9.2", text: "Customer PII, source code secrets, and confidential contracts must never be pasted into unapproved public AI tools." }
        ]
      }
    ],
    questions: [
      {
        q: "How many days of annual leave do I get?",
        a: "Full-time employees accrue 22 days of paid annual leave per calendar year, increasing to 27 days after three years of continuous service.",
        clause: "5.1",
        score: "0.96 Hybrid"
      },
      {
        q: "Can I carry unused leave into next year?",
        a: "Yes—up to 5 unused annual leave days may be carried over into Q1 of the following year, with any remaining balance expiring on March 31.",
        clause: "5.2",
        score: "0.94 Hybrid"
      },
      {
        q: "Can I work from another country?",
        a: "Employees may work remotely from another country for up to 30 calendar days per year with prior written approval from their manager and People Ops.",
        clause: "6.1",
        score: "0.93 Hybrid"
      },
      {
        q: "When do I need a doctor's note?",
        a: "A doctor's note is required for any medical absence lasting more than two consecutive working days.",
        clause: "6.2",
        score: "0.95 Hybrid"
      },
      {
        q: "Can I paste customer data into public AI tools?",
        a: "No. Customer PII, source code secrets, and confidential contracts must never be pasted into unapproved public AI tools.",
        clause: "9.2",
        score: "0.94 Hybrid"
      },
      {
        q: "How much parental leave do fathers get?",
        a: "Other parents, including fathers and adoptive parents, receive 8 weeks of paid leave, to be taken within 12 months of the birth or adoption.",
        clause: "7.2",
        score: "0.97 Hybrid"
      },
      {
        q: "Does the company pay for gym memberships?",
        a: "This document does not mention gym memberships or fitness reimbursements. To prevent hallucination, the assistant declines to extrapolate beyond verified clauses.",
        clause: null,
        score: "Guard Triggered"
      }
    ]
  },

  security: {
    title: "Corporate Information Security Policy",
    defaultQuestionIdx: 1,
    sections: [
      {
        heading: "1. Data Classification & Encryption",
        clauses: [
          { id: "1.1", text: "Corporate data is classified into four tiers: Public, Internal, Confidential, and Restricted." },
          { id: "1.2", text: "All Confidential and Restricted data—including PostgreSQL vector embeddings and backups—must be encrypted at rest using AES-256-GCM and in transit using TLS 1.3." }
        ]
      },
      {
        heading: "2. Authentication & Credentials",
        clauses: [
          { id: "2.1", text: "All employees must enable phishing-resistant multi-factor authentication (MFA) via hardware security keys or authenticator apps." },
          { id: "2.2", text: "All production API keys, service account tokens, and OAuth client secrets must be rotated every 90 days without exception." },
          { id: "2.3", text: "If an API key or credential is suspected of compromise, it must be revoked immediately and rotated within 12 hours." }
        ]
      },
      {
        heading: "3. Incident Response & Escalation SLA",
        clauses: [
          { id: "3.1", text: "Critical (Severity-1) security incidents must be escalated to the 24/7 Security Operations Center (SOC) within 15 minutes and contained within 1 hour." },
          { id: "3.2", text: "High-severity incidents require containment within 4 hours, and customer-impacting breaches require regulatory disclosure within 72 hours." }
        ]
      },
      {
        heading: "4. Access Control & Audit Logging",
        clauses: [
          { id: "4.1", text: "Role-Based Access Control (RBAC) enforces least-privilege tenant isolation so ROLE_USER accounts can only query documents they ingested." },
          { id: "4.2", text: "Immutable audit logs for document ingestion, hybrid queries, and admin actions are retained for 365 days." }
        ]
      }
    ],
    questions: [
      {
        q: "What encryption standards are required for data at rest and in transit?",
        a: "Confidential and Restricted data (including PostgreSQL embeddings and backups) must be encrypted at rest with AES-256-GCM and in transit with TLS 1.3.",
        clause: "1.2",
        score: "0.98 Hybrid"
      },
      {
        q: "How often must production API keys be rotated?",
        a: "All production API keys, service account tokens, and OAuth client secrets must be rotated every 90 days without exception.",
        clause: "2.2",
        score: "0.97 Hybrid"
      },
      {
        q: "What happens if an API key is leaked or compromised?",
        a: "Suspected compromised credentials must be revoked immediately and rotated within 12 hours.",
        clause: "2.3",
        score: "0.95 Hybrid"
      },
      {
        q: "What is the escalation and containment SLA for Critical incidents?",
        a: "Critical (Severity-1) incidents must be escalated to the 24/7 SOC within 15 minutes and contained within 1 hour.",
        clause: "3.1",
        score: "0.96 Hybrid"
      },
      {
        q: "How long are query and document audit logs retained?",
        a: "Immutable audit logs for document ingestion, hybrid queries, and admin actions are retained for 365 days.",
        clause: "4.2",
        score: "0.94 Hybrid"
      },
      {
        q: "What is the policy on cryptocurrency mining on corporate laptops?",
        a: "This policy does not cover cryptocurrency mining. No matching clause crossed the relevance threshold, so the anti-hallucination guard declined to speculate.",
        clause: null,
        score: "Guard Triggered"
      }
    ]
  }
};

let activeDocKey = "handbook";

function escapeHtml(s) {
  return (s || "").replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
}

function renderDocumentViewer(docKey) {
  const doc = SAMPLE_DOCS[docKey];
  const paper = document.getElementById("paperDocumentBody");
  if (!paper) return;

  paper.innerHTML = `
    <div class="paper-doc-title">${escapeHtml(doc.title)}</div>
    ${doc.sections.map(sec => `
      <div class="paper-section">
        <h4>${escapeHtml(sec.heading)}</h4>
        ${sec.clauses.map(c => `
          <div class="paper-clause" data-clause-id="${c.id}">
            <span class="paper-clause-num">${c.id}</span>
            <span class="paper-clause-text">${escapeHtml(c.text)}</span>
          </div>
        `).join("")}
      </div>
    `).join("")}
  `;
}

function highlightClauseInPaper(clauseId, smoothScroll = true) {
  const paper = document.getElementById("paperDocumentBody");
  if (!paper) return;

  paper.querySelectorAll(".paper-clause").forEach(el => el.classList.remove("is-highlighted"));
  if (!clauseId) return;

  const target = paper.querySelector(`.paper-clause[data-clause-id="${clauseId}"]`);
  if (!target) return;

  target.classList.add("is-highlighted");

  // Scroll the paper container directly so the highlighted clause sits comfortably in view
  const topPos = target.offsetTop - paper.offsetTop - 110;
  paper.scrollTo({ top: Math.max(0, topPos), behavior: smoothScroll ? "smooth" : "auto" });

  if (window.gsap && !window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
    gsap.fromTo(
      target.querySelector(".paper-clause-text"),
      { opacity: 0.45 },
      { opacity: 1, duration: 0.45, ease: "power2.out" }
    );
  }
}

function selectQuestion(docKey, qIndex, smoothScroll = true) {
  const doc = SAMPLE_DOCS[docKey];
  const accordion = document.getElementById("questionAccordion");
  if (!accordion) return;

  accordion.querySelectorAll(".q-item").forEach((item, idx) => {
    item.classList.toggle("active", idx === qIndex);
  });

  const qObj = doc.questions[qIndex];
  highlightClauseInPaper(qObj.clause, smoothScroll);

  const activePanel = accordion.querySelector(".q-item.active .q-answer-panel");
  if (activePanel && window.gsap && !window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
    gsap.fromTo(activePanel, { y: 6, opacity: 0 }, { y: 0, opacity: 1, duration: 0.28, ease: "power2.out" });
  }
}

function loadSampleDoc(docKey, smoothScroll = false) {
  activeDocKey = docKey;
  const doc = SAMPLE_DOCS[docKey];

  document.querySelectorAll(".doc-tab-btn").forEach(btn => {
    btn.classList.toggle("active", btn.dataset.doc === docKey);
  });

  renderDocumentViewer(docKey);

  const accordion = document.getElementById("questionAccordion");
  accordion.innerHTML = doc.questions.map((item, idx) => `
    <div class="q-item" data-q-idx="${idx}">
      <button type="button" class="q-trigger">${escapeHtml(item.q)}</button>
      <div class="q-answer-panel">
        <p>${escapeHtml(item.a)}</p>
        <div class="q-clause-meta">
          ${item.clause
            ? `<span>From clause</span> <span class="clause-highlight-pill">${item.clause}</span> <span class="clause-score-tag">· ${item.score}</span>`
            : `<span class="clause-guard-pill">Anti-Hallucination Guard</span> <span class="clause-score-tag">· No matching clause</span>`}
        </div>
      </div>
    </div>
  `).join("");

  accordion.querySelectorAll(".q-trigger").forEach((btn, idx) => {
    btn.addEventListener("click", () => selectQuestion(docKey, idx, true));
  });

  selectQuestion(docKey, doc.defaultQuestionIdx, smoothScroll);
}

function initModernMotion() {
  if (!window.gsap || !window.ScrollTrigger) return;
  if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;

  gsap.registerPlugin(ScrollTrigger);

  // 1. Lenis Smooth Scroll synced with GSAP ScrollTrigger
  if (window.Lenis) {
    const lenis = new Lenis({
      duration: 1.05,
      easing: t => Math.min(1, 1.001 - Math.pow(2, -10 * t)),
      prevent: node => Boolean(node && node.closest && node.closest(".paper-viewer-shell"))
    });
    lenis.on("scroll", ScrollTrigger.update);
    gsap.ticker.add(time => lenis.raf(time * 1000));
    gsap.ticker.lagSmoothing(0);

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

  // Ensure mouse wheel & trackpad always scroll the paper document viewer directly
  const paperShell = document.querySelector(".paper-viewer-shell");
  const paperBody = document.getElementById("paperDocumentBody");
  if (paperShell && paperBody) {
    paperShell.addEventListener("wheel", e => {
      const canScroll = paperBody.scrollHeight > paperBody.clientHeight;
      if (!canScroll) return;
      e.preventDefault();
      e.stopPropagation();
      paperBody.scrollTop += e.deltaY;
    }, { passive: false });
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
    y: 22, opacity: 0, duration: 0.72, stagger: 0.09, ease: "power3.out", clearProps: "transform"
  });
  gsap.from(".hero-art", { x: 24, opacity: 0, duration: 0.85, delay: 0.18, ease: "power3.out" });
  gsap.to(".hero-art svg", { y: -7, duration: 3.2, repeat: -1, yoyo: true, ease: "sine.inOut" });

  // 4. 5-Step Pipeline Choreography + Terracotta Line Draw
  gsap.from(".five-steps .step-col", {
    y: 26, opacity: 0, duration: 0.6, stagger: 0.08, ease: "power2.out",
    scrollTrigger: { trigger: ".five-steps", start: "top 82%", once: true }
  });
  gsap.from(".five-steps .step-rule", {
    scaleX: 0, duration: 0.65, stagger: 0.08, ease: "power2.out",
    scrollTrigger: { trigger: ".five-steps", start: "top 82%", once: true }
  });

  // 5. 3 Capability Cards
  gsap.from(".three-cards .cream-card", {
    y: 28, opacity: 0, duration: 0.65, stagger: 0.1, ease: "power3.out",
    scrollTrigger: { trigger: ".three-cards", start: "top 82%", once: true }
  });

  // 6. End-to-End Flow Diagram Sequential Cascade
  gsap.from(".flow-diagram .flow-node, .flow-diagram .flow-arrow", {
    y: 18, opacity: 0, duration: 0.45, stagger: 0.06, ease: "power2.out",
    scrollTrigger: { trigger: ".flow-diagram", start: "top 84%", once: true }
  });

  // 7. Animated KPI Counters in Benchmarks Band
  document.querySelectorAll(".js-counter").forEach(el => {
    const target = parseFloat(el.dataset.target);
    const decimals = parseInt(el.dataset.decimals || "0", 10);
    const suffix = el.dataset.suffix || "";
    const obj = { val: 0 };

    ScrollTrigger.create({
      trigger: el, start: "top 88%", once: true,
      onEnter: () => {
        gsap.to(obj, {
          val: target, duration: 1.15, ease: "power2.out",
          onUpdate: () => { el.textContent = obj.val.toFixed(decimals) + suffix; }
        });
      }
    });
  });

  // 8. Footer Flow Strip Reveal
  gsap.from(".footer-flow .ff-box, .footer-flow .ff-arrow", {
    y: 14, opacity: 0, duration: 0.45, stagger: 0.05, ease: "power2.out",
    scrollTrigger: { trigger: ".footer-flow", start: "top 88%", once: true }
  });
}

document.addEventListener("DOMContentLoaded", () => {
  // Sync all Render live demo links
  document.querySelectorAll(".js-render-link").forEach(a => { a.href = RENDER_LIVE_URL; });

  // Initialize 2-doc clause highlighter
  document.querySelectorAll(".doc-tab-btn").forEach(btn => {
    btn.addEventListener("click", () => loadSampleDoc(btn.dataset.doc, false));
  });
  loadSampleDoc("handbook", false);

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
});

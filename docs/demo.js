// Enterprise Knowledge Assistant — Client-Side Interactive Hybrid RAG Demo
// Mirrors the Java 21 / Spring Boot backend pipeline:
// Multi-Format Parsing (PDF/DOCX/PPTX/XLSX) -> Section-Aware Chunking (<=400 words)
// -> Cosine Similarity + BM25/Keyword Boosting -> Citation-Verified Grounded Answers

const STOPWORDS = new Set([
  "a","an","the","is","are","was","were","be","been","being","have","has","had",
  "do","does","did","will","would","shall","should","can","could","may","might",
  "to","of","in","for","on","with","at","by","from","as","into","about","like",
  "through","after","over","between","out","against","during","without","before",
  "under","around","among","and","or","but","if","then","else","when","what",
  "which","who","whom","this","that","these","those","how","many","much","your",
  "our","their","its","it","they","we","you","i","me","my","there","here"
]);

// Synonym clusters to simulate semantic embedding similarity in the browser
const SEMANTIC_CONCEPTS = {
  credential_security: ["api", "key", "keys", "token", "tokens", "secret", "rotation", "rotate", "revoke", "credential", "password", "auth", "iam", "oauth"],
  incident_sla: ["incident", "breach", "soc", "escalate", "escalation", "alert", "p1", "severity", "compromise", "response", "minutes", "hours"],
  leave_benefits: ["pto", "vacation", "leave", "parental", "maternity", "paternity", "sick", "holiday", "days", "carryover", "benefits", "timeoff"],
  rag_architecture: ["rag", "hybrid", "pgvector", "cosine", "similarity", "tsvector", "keyword", "bm25", "embedding", "embeddinggemma", "qwen", "groq", "ollama", "chunk", "chunking", "hnsw", "reranker"],
  pricing_sla: ["sla", "uptime", "pricing", "price", "cost", "tier", "enterprise", "pro", "starter", "rate", "limit", "rpm", "support", "monthly"]
};

// Pre-loaded multi-format enterprise documents (already parsed & section-chunked <=400 words)
const INITIAL_CORPUS = [
  {
    id: "doc-sec-pdf",
    title: "Corporate Security Policy",
    filename: "Corporate_Security_Policy.pdf",
    format: "PDF",
    chunks: [
      {
        id: "sec-c1",
        page: 4,
        heading: "Section 4.2: API Key & Credential Lifecycle",
        text: "All production API keys, service account tokens, and OAuth client secrets must be rotated every 90 days without exception. Automated secret scanning runs on every pull request. In the event of a suspected compromise or leaked credential, keys must be revoked immediately and rotated within 12 hours, followed by a mandatory audit log review."
      },
      {
        id: "sec-c2",
        page: 7,
        heading: "Section 7.1: Security Incident Response & Escalation",
        text: "Critical (Severity-1) security incidents—including unauthorized production data access, active ransomware, or credential exfiltration—must be escalated to the 24/7 Security Operations Center (SOC) within 15 minutes of detection. Customer-impacting breaches require formal executive notification within 4 hours and regulatory disclosure within 72 hours under GDPR and SOC 2 Type II controls."
      },
      {
        id: "sec-c3",
        page: 11,
        heading: "Section 9.3: Data Encryption & Zero-Trust Storage",
        text: "All enterprise documents, vector embeddings, and PostgreSQL backups must be encrypted at rest using AES-256-GCM and in transit using TLS 1.3. Role-Based Access Control (RBAC) enforces strict tenant isolation so standard users (ROLE_USER) can only query documents they ingested, whereas ROLE_ADMIN has organization-wide audit visibility."
      }
    ]
  },
  {
    id: "doc-hr-docx",
    title: "Employee Benefits & Leave Handbook",
    filename: "Employee_Benefits_Handbook.docx",
    format: "DOCX",
    chunks: [
      {
        id: "hr-c1",
        page: 2,
        heading: "Section 2.1: Annual Paid Time Off (PTO)",
        text: "Full-time employees accrue 22 days of Paid Time Off (PTO) per calendar year, increasing to 27 days after 3 years of tenure. Up to 5 unused PTO days may be carried over into Q1 of the following year. In addition to PTO, employees receive 10 paid public holidays and 12 paid sick/wellness days annually."
      },
      {
        id: "hr-c2",
        page: 5,
        heading: "Section 3.4: Parental & Family Leave",
        text: "Primary caregivers are entitled to 16 weeks of 100% paid parental leave following the birth, adoption, or foster placement of a child. Secondary caregivers receive 8 weeks of 100% paid leave. Parental leave may be taken continuously or in two blocks within 12 months of the qualifying event, with full continuation of health insurance and equity vesting."
      },
      {
        id: "hr-c3",
        page: 9,
        heading: "Section 5.2: Learning & Remote Work Stipend",
        text: "Every full-time employee receives a $2,000 annual learning and certification budget (covering cloud certifications, technical conferences, and books) plus a one-time $1,200 home-office ergonomic stipend upon onboarding."
      }
    ]
  },
  {
    id: "doc-arch-pptx",
    title: "Enterprise RAG Architecture Deck",
    filename: "Cloud_RAG_Architecture.pptx",
    format: "PPTX",
    chunks: [
      {
        id: "arch-c1",
        page: 3,
        heading: "Slide 3: Multi-Format Ingestion & Section-Aware Chunking",
        text: "The ingestion pipeline natively parses PDF (Apache PDFBox 3.x), DOCX/PPTX/XLSX (Apache POI XWPF/XSLF/XSSF), CSV, and TXT files. Extracted text is segmented by a section-aware recursive splitter capped at 400 words per chunk with configurable token overlap, preserving document titles, page/slide/sheet numbers, and section headings to prevent cross-section context bleed."
      },
      {
        id: "arch-c2",
        page: 6,
        heading: "Slide 6: Hybrid Retrieval (pgvector Cosine + TSVECTOR Keyword Boost)",
        text: "Pure vector search misses exact SKUs, policy codes, and acronyms, while pure keyword search misses paraphrases. Our HybridRetriever executes parallel PostgreSQL 16 pgvector HNSW cosine similarity (using Ollama EmbeddingGemma embeddings) and GIN-indexed PostgreSQL TSVECTOR full-text search (ts_rank_cd). Raw scores are min-max normalized to [0, 1] and fused via weighted linear combination (default 0.6 semantic + 0.4 keyword)."
      },
      {
        id: "arch-c3",
        page: 9,
        heading: "Slide 9: Grounded Generation & Citation Verification",
        text: "Top-K fused chunks (optionally re-ranked with BGE cross-encoder) are injected into a strict anti-hallucination prompt for either local Ollama Qwen 2.5 or ultra-fast Groq LPU inference. The CitationVerifier validates every cited document ID, page number, and snippet excerpt before returning the response—achieving 100% citation precision and 100% hallucination suppression in benchmark tests."
      }
    ]
  },
  {
    id: "doc-sla-xlsx",
    title: "Enterprise SLA & Pricing Matrix",
    filename: "Enterprise_SLA_Pricing.xlsx",
    format: "XLSX",
    chunks: [
      {
        id: "sla-c1",
        page: 1,
        heading: "Sheet: SLA Tiers & Pricing",
        text: "Tier: Starter | Monthly Price: $299/mo | Uptime SLA: 99.5% | Rate Limit: 60 requests/min | Max Documents: 500 | Support Response: Next business day. Tier: Pro | Monthly Price: $999/mo | Uptime SLA: 99.9% | Rate Limit: 300 requests/min | Max Documents: 5,000 | Support Response: 4 hours. Tier: Enterprise | Monthly Price: $3,500/mo | Uptime SLA: 99.99% | Rate Limit: 2,000 requests/min | Max Documents: Unlimited | Support Response: 15 minutes (24/7 dedicated TAM)."
      },
      {
        id: "sla-c2",
        page: 2,
        heading: "Sheet: SLA Credit Schedule",
        text: "If monthly uptime falls below the contracted SLA threshold, customers automatically receive service credits: 10% credit for uptime between 99.9% and 99.99% (Enterprise), 25% credit for uptime between 99.0% and 99.9%, and 50% credit for uptime below 99.0%."
      }
    ]
  }
];

let corpus = structuredClone(INITIAL_CORPUS);
let lastQuery = null;

// --- Tokenizer & Hybrid Scoring Engine ---
function tokenize(text) {
  return (text || "")
    .toLowerCase()
    .replace(/[^a-z0-9.\-%$]+/g, " ")
    .split(/\s+/)
    .filter(w => w.length > 1 && !STOPWORDS.has(w));
}

function buildSemanticVector(tokens) {
  const vec = {};
  for (const t of tokens) {
    vec[t] = (vec[t] || 0) + 1;
    // Map to latent semantic concept dimensions (simulates dense EmbeddingGemma semantics)
    for (const [concept, words] of Object.entries(SEMANTIC_CONCEPTS)) {
      if (words.includes(t)) {
        const key = `__concept_${concept}`;
        vec[key] = (vec[key] || 0) + 2.2;
      }
    }
  }
  return vec;
}

function cosineSimilarity(vecA, vecB) {
  let dot = 0, normA = 0, normB = 0;
  for (const [k, v] of Object.entries(vecA)) {
    normA += v * v;
    if (vecB[k]) dot += v * vecB[k];
  }
  for (const v of Object.values(vecB)) normB += v * v;
  if (normA === 0 || normB === 0) return 0;
  return dot / (Math.sqrt(normA) * Math.sqrt(normB));
}

function bm25KeywordScore(queryTokens, chunkText) {
  if (queryTokens.length === 0) return 0;
  const lower = chunkText.toLowerCase();
  const chunkTokens = tokenize(chunkText);
  const tf = {};
  for (const t of chunkTokens) tf[t] = (tf[t] || 0) + 1;

  let score = 0;
  const uniqueQ = [...new Set(queryTokens)];
  for (const qt of uniqueQ) {
    const freq = tf[qt] || 0;
    if (freq > 0) {
      // BM25-style TF saturation
      score += (freq * 2.2) / (freq + 1.2);
    } else if (lower.includes(qt) && qt.length >= 4) {
      score += 0.45;
    }
  }
  return score / uniqueQ.length;
}

function getAllChunks(scopeDocId) {
  const list = [];
  for (const doc of corpus) {
    if (scopeDocId && scopeDocId !== "ALL" && doc.id !== scopeDocId) continue;
    doc.chunks.forEach((ch, idx) => {
      list.push({
        ...ch,
        chunkIndex: idx + 1,
        docId: doc.id,
        docTitle: doc.title,
        filename: doc.filename,
        format: doc.format,
        wordCount: ch.text.trim().split(/\s+/).length
      });
    });
  }
  return list;
}

function runHybridSearch(query, scopeDocId, vecWeight, kwWeight, topK) {
  const t0 = performance.now();
  const queryTokens = tokenize(query);
  const qVec = buildSemanticVector(queryTokens);
  const candidates = getAllChunks(scopeDocId);

  const scored = candidates.map(ch => {
    const full = `${ch.heading} ${ch.text}`;
    const cVec = buildSemanticVector(tokenize(full));
    const semRaw = cosineSimilarity(qVec, cVec);
    const kwRaw = bm25KeywordScore(queryTokens, full);
    return { ...ch, semRaw, kwRaw };
  });

  // Min-max normalization matching HybridRetriever.java
  const maxSem = Math.max(...scored.map(s => s.semRaw), 0.0001);
  const maxKw = Math.max(...scored.map(s => s.kwRaw), 0.0001);
  const weightSum = Math.max(vecWeight + kwWeight, 0.0001);

  const fused = scored
    .map(s => {
      const semNorm = s.semRaw > 0.04 ? s.semRaw / maxSem : 0;
      const kwNorm = s.kwRaw > 0.02 ? s.kwRaw / maxKw : 0;
      const hybridScore = ((vecWeight * semNorm) + (kwWeight * kwNorm)) / weightSum;
      return {
        ...s,
        semScore: Number(s.semRaw.toFixed(3)),
        kwScore: Number(Math.min(1, s.kwRaw).toFixed(3)),
        hybridScore: Number(hybridScore.toFixed(3))
      };
    })
    .filter(s => s.semRaw >= 0.08 || s.kwRaw >= 0.12)
    .sort((a, b) => b.hybridScore - a.hybridScore)
    .slice(0, topK);

  const latencyMs = Math.max(1.2, performance.now() - t0 + 1.1).toFixed(2);
  return { results: fused, queryTokens, latencyMs };
}

function synthesizeGroundedAnswer(query, results) {
  if (!results || results.length === 0 || results[0].hybridScore < 0.22) {
    return {
      grounded: false,
      html: `<p><strong>Insufficient grounded evidence in the indexed corpus.</strong></p>
             <p>To prevent hallucination, the Enterprise Knowledge Assistant only answers using verified retrieved chunks. No policy or architecture section in the active scope covers <em>"${escapeHtml(query)}"</em>.</p>`
    };
  }

  const top = results.slice(0, Math.min(2, results.length));
  const paragraphs = top.map(ch => {
    const pageLabel = ch.format === "PPTX" ? `Slide ${ch.page}` : ch.format === "XLSX" ? `Sheet ${ch.page}` : `Page ${ch.page}`;
    const cite = `<span class="cite-inline">[Doc: ${escapeHtml(ch.docTitle)}, ${pageLabel}, Chunk #${ch.chunkIndex}]</span>`;
    return `<p><strong>${escapeHtml(ch.heading)}:</strong> ${escapeHtml(ch.text)} ${cite}</p>`;
  });

  return {
    grounded: true,
    html: paragraphs.join("")
  };
}

function highlightTerms(text, tokens) {
  let safe = escapeHtml(text);
  const unique = [...new Set(tokens)].filter(t => t.length >= 3).slice(0, 10);
  for (const term of unique) {
    const re = new RegExp(`(${term.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")})`, "gi");
    safe = safe.replace(re, "<mark>$1</mark>");
  }
  return safe;
}

function escapeHtml(str) {
  return (str || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

// --- Client-Side Section-Aware Chunker (<=400 words) for Uploaded Files ---
function chunkUploadedText(text, maxWords = 400) {
  const lines = text.split(/\r?\n/);
  const headingRe = /^(?:#{1,6}\s+.+|(?:Section|Chapter|Article)\s+[\dIVX]+.*|[A-Z][A-Z0-9\s&/,-]{4,60}:?)$/;
  const sections = [];
  let currentHeading = "General Section";
  let buffer = [];

  for (const line of lines) {
    const trimmed = line.trim();
    if (trimmed && trimmed.length <= 90 && headingRe.test(trimmed)) {
      if (buffer.join("\n").trim()) {
        sections.push({ heading: currentHeading, body: buffer.join("\n").trim() });
        buffer = [];
      }
      currentHeading = trimmed.replace(/^#+\s*/, "").replace(/:$/, "");
    } else {
      buffer.push(line);
    }
  }
  if (buffer.join("\n").trim()) {
    sections.push({ heading: currentHeading, body: buffer.join("\n").trim() });
  }

  const chunks = [];
  let page = 1;
  for (const sec of sections) {
    const words = sec.body.split(/\s+/);
    for (let i = 0; i < words.length; i += maxWords) {
      const slice = words.slice(i, i + maxWords).join(" ").trim();
      if (slice) {
        chunks.push({
          id: `up-${Date.now()}-${chunks.length}`,
          page: page++,
          heading: sec.heading,
          text: slice
        });
      }
    }
  }
  return chunks;
}

// --- UI Rendering ---
function renderCorpusUI() {
  const docList = document.getElementById("docList");
  const scopeSelect = document.getElementById("scopeSelect");
  const chunkFilter = document.getElementById("chunkFilterDoc");
  const totalChunks = corpus.reduce((acc, d) => acc + d.chunks.length, 0);

  document.getElementById("corpusSummary").textContent = `${corpus.length} docs · ${totalChunks} chunks`;

  docList.innerHTML = corpus.map(doc => `
    <div class="doc-item" data-doc-id="${doc.id}" title="${escapeHtml(doc.filename)} (${doc.chunks.length} section chunks)">
      <span class="doc-item-name">${escapeHtml(doc.title)}</span>
      <span class="fmt-badge fmt-${doc.format}">${doc.format}</span>
    </div>
  `).join("");

  const options = `<option value="ALL">All Indexed Documents (${corpus.length})</option>` +
    corpus.map(d => `<option value="${d.id}">${escapeHtml(d.title)} (${d.format})</option>`).join("");

  const prevScope = scopeSelect.value || "ALL";
  scopeSelect.innerHTML = options;
  scopeSelect.value = prevScope;

  const prevChunkFilter = chunkFilter.value || "ALL";
  chunkFilter.innerHTML = options;
  chunkFilter.value = prevChunkFilter;

  docList.querySelectorAll(".doc-item").forEach(el => {
    el.addEventListener("click", () => {
      scopeSelect.value = el.dataset.docId;
      if (lastQuery) executeQuery(lastQuery, true);
    });
  });

  renderChunkInspector();
}

function renderChunkInspector() {
  const filterDoc = document.getElementById("chunkFilterDoc").value;
  const grid = document.getElementById("chunkGrid");
  const chunks = getAllChunks(filterDoc);

  grid.innerHTML = chunks.map(ch => `
    <article class="chunk-card">
      <div class="chunk-card-meta">
        <span><span class="fmt-badge fmt-${ch.format}">${ch.format}</span> ${escapeHtml(ch.docTitle)}</span>
        <span>Page ${ch.page} · ${ch.wordCount} words</span>
      </div>
      <h4>${escapeHtml(ch.heading)}</h4>
      <p>${escapeHtml(ch.text)}</p>
    </article>
  `).join("");
}

function animatePipeline() {
  const steps = document.querySelectorAll(".pipe-step");
  steps.forEach(s => s.classList.remove("done"));
  steps.forEach((step, idx) => {
    setTimeout(() => step.classList.add("done"), idx * 80);
  });
}

function executeQuery(query, replaceLast = false) {
  lastQuery = query;
  const scope = document.getElementById("scopeSelect").value;
  const vecW = parseFloat(document.getElementById("vecWeight").value);
  const kwW = parseFloat(document.getElementById("kwWeight").value);
  const topK = parseInt(document.getElementById("topKRange").value, 10);

  animatePipeline();

  const { results, queryTokens, latencyMs } = runHybridSearch(query, scope, vecW, kwW, topK);
  const answer = synthesizeGroundedAnswer(query, results);

  const container = document.getElementById("messagesContainer");
  if (replaceLast && container.children.length >= 2) {
    container.lastElementChild.remove();
  } else {
    const userEl = document.createElement("div");
    userEl.className = "msg-user";
    userEl.textContent = query;
    container.appendChild(userEl);
  }

  const evidenceHtml = results.length === 0
    ? `<div class="evidence-card"><div class="evidence-snippet">No chunks crossed the hybrid relevance threshold.</div></div>`
    : results.map(ch => {
        const loc = ch.format === "PPTX" ? `Slide ${ch.page}` : ch.format === "XLSX" ? `Sheet ${ch.page}` : `Page ${ch.page}`;
        return `
          <div class="evidence-card">
            <div class="evidence-head">
              <div class="evidence-source">
                <span class="fmt-badge fmt-${ch.format}">${ch.format}</span>
                <span>${escapeHtml(ch.docTitle)} · ${escapeHtml(ch.heading)} (${loc})</span>
              </div>
              <div class="score-pills">
                <span class="score-pill">Cosine: ${ch.semScore}</span>
                <span class="score-pill">Keyword: ${ch.kwScore}</span>
                <span class="score-pill hybrid">Hybrid: ${ch.hybridScore}</span>
              </div>
            </div>
            <div class="evidence-snippet">${highlightTerms(ch.text, queryTokens)}</div>
          </div>
        `;
      }).join("");

  const assistantEl = document.createElement("div");
  assistantEl.className = "msg-assistant";
  assistantEl.innerHTML = `
    <div class="msg-meta">
      <span class="${answer.grounded ? "badge-grounded" : "badge-guard"}">
        ${answer.grounded ? "✓ Grounded Answer · Citations Verified" : "⚠ Anti-Hallucination Guard Triggered"}
      </span>
      <span>Weights: ${vecW.toFixed(2)} Semantic + ${kwW.toFixed(2)} Keyword · ${results.length} chunks · ${latencyMs} ms</span>
    </div>
    <div class="answer-body">${answer.html}</div>
    <div class="evidence-title">Retrieved Evidence & Hybrid Score Breakdown</div>
    <div class="evidence-list">${evidenceHtml}</div>
  `;

  container.appendChild(assistantEl);
  const scroller = document.getElementById("chatScroll");
  scroller.scrollTop = scroller.scrollHeight;
}

// --- Wire Up Events ---
document.addEventListener("DOMContentLoaded", () => {
  renderCorpusUI();

  // Tab navigation
  document.querySelectorAll(".nav-btn").forEach(btn => {
    btn.addEventListener("click", () => {
      document.querySelectorAll(".nav-btn").forEach(b => b.classList.remove("active"));
      document.querySelectorAll(".tab-panel").forEach(p => p.classList.remove("active"));
      btn.classList.add("active");
      document.getElementById(`tab-${btn.dataset.tab}`).classList.add("active");
    });
  });

  // Form submission
  document.getElementById("queryForm").addEventListener("submit", e => {
    e.preventDefault();
    const input = document.getElementById("queryInput");
    const q = input.value.trim();
    if (!q) return;
    executeQuery(q, false);
    input.value = "";
  });

  // Sample query buttons
  document.querySelectorAll(".sample-btn").forEach(btn => {
    btn.addEventListener("click", () => {
      executeQuery(btn.dataset.q, false);
    });
  });

  // Sliders live re-ranking
  const vecSlider = document.getElementById("vecWeight");
  const kwSlider = document.getElementById("kwWeight");
  const topKSlider = document.getElementById("topKRange");

  const onTuneChange = () => {
    document.getElementById("vecWeightVal").textContent = parseFloat(vecSlider.value).toFixed(2);
    document.getElementById("kwWeightVal").textContent = parseFloat(kwSlider.value).toFixed(2);
    document.getElementById("topKVal").textContent = topKSlider.value;
    if (lastQuery) executeQuery(lastQuery, true);
  };

  vecSlider.addEventListener("input", () => {
    kwSlider.value = (1 - parseFloat(vecSlider.value)).toFixed(2);
    onTuneChange();
  });
  kwSlider.addEventListener("input", () => {
    vecSlider.value = (1 - parseFloat(kwSlider.value)).toFixed(2);
    onTuneChange();
  });
  topKSlider.addEventListener("input", onTuneChange);
  document.getElementById("scopeSelect").addEventListener("change", () => {
    if (lastQuery) executeQuery(lastQuery, true);
  });
  document.getElementById("chunkFilterDoc").addEventListener("change", renderChunkInspector);

  // Client-side file ingestion (.txt / .md / .csv)
  document.getElementById("localFileInput").addEventListener("change", async e => {
    const file = e.target.files?.[0];
    if (!file) return;
    const text = await file.text();
    const ext = file.name.split(".").pop().toUpperCase();
    const chunks = chunkUploadedText(text, 400);
    if (chunks.length === 0) return;

    const newDoc = {
      id: `doc-upload-${Date.now()}`,
      title: file.name.replace(/\.[^.]+$/, ""),
      filename: file.name,
      format: ext,
      chunks
    };
    corpus.unshift(newDoc);
    renderCorpusUI();
    document.getElementById("scopeSelect").value = newDoc.id;
    e.target.value = "";
  });
});

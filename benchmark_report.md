# Enterprise RAG V2 — Evaluation & Adversarial Benchmark Report

- **Test Suites (`35 / 35` JUnit tests passing):**
  - `RagPipelineV2BenchmarkTest` — 38 adversarial queries across 8 enterprise docs (31 chunks) + 30 conflict controls + PDFBox layout heading test
  - `PairedCitationAgreementTest` & `QueryCenteredSnippetTest` (PR #1) — 132 paired citation provenance vs. factual agreement cases + 250-char prefix characterization
  - `QueryCenteredProductionSnippetTest` — 50 late-chunk snippet visibility tests (raw CSV & parser-shaped)
  - `RagPipelineBenchmarkTest` — V1 4-doc baseline regression & 50-iteration latency distribution
  - `SpringAiSplitConfigTest` — Split Groq chat + Gemini embedding bean wiring verification
- **Downloadable PDF Report:** [`docs/Enterprise_RAG_Benchmark_Report.pdf`](docs/Enterprise_RAG_Benchmark_Report.pdf)

---

## 1. V2 Adversarial Ablation Results (8 Docs · 31 Chunks · 38 Queries)

Dataset: `src/test/resources/testdata/benchmark_dataset_v2.json`

| Benchmark Category | Queries | Baseline (No Section Prior / Prefix) | V2 (`RRF` + `section_type` Prior + Raw-Score Gate) |
| :--- | :---: | :---: | :---: |
| **Exact Code Lookups** (`SEC-402`, `RFC-402`, `POL-910`, `RUN-77`, `AI-204`) | 10 | 10 / 10 (`100.0%`) | **10 / 10 (`100.0%`)** |
| **Decoy Traps (Changelog / Footnote / TOC vs. Governing Clause)** | 8 | **1 / 8 (`12.5%`)** | **8 / 8 (`100.0%`)** |
| **Paraphrased / Low-Lexical-Overlap Queries** | 8 | 8 / 8 (`100.0%`) | **8 / 8 (`100.0%`)** |
| **Multi-Section / Multi-Hop Recall @ 5** | 6 | — | **6 / 6 (`100.0%`)** |
| **Out-of-Scope Abstention** (Raw-score gate on RRF) | 6 | 3 / 6 (`50.0%` naive RRF cutoff) | **6 / 6 (`100.0%`)** |
| **Overall MRR (26 single-doc queries)** | 26 | **0.8846** | **1.0000** |

---

## 2. Citation Integrity, Snippet Visibility & Conflict Detection

- **Paired Provenance vs. Factual Agreement (`PairedCitationAgreementTest`, 132 cases):** Separately scores `sourceIntegrity`, `explicitBinding`, `questionMatch`, and `agreement` (`SUPPORTED` / `CONTRADICTED` / `MISSING` / `CONFLICT` / `UNPARSED`).
- **Query-Centered Snippet Visibility (`QueryCenteredProductionSnippetTest`):**
  - Raw CSV rows past 250-char padding: `9 / 25` (prefix) → **`25 / 25 (100%)`** (query-centered)
  - Parser-shaped rows past 250-char padding: `3 / 25` (prefix) → **`25 / 25 (100%)`** (query-centered)
- **Full-Chunk `documentId`-Scoped Conflict Detection (`ConflictDetectionService`):**
  - Hidden cross-chunk conflicts past 250-char snippet prefix: **`20 / 20` caught (`100%`)**
  - Same-title / different-`documentId` scope-isolation controls: **`10 / 10` isolated (`0%` false positives)**
- **PDFBox Structural Heading Detection (`PdfDocumentParser`):** Verified 18pt bold visual headings tagged as `# Heading` and classified into `GOVERNING_CLAUSE` vs. `CHANGELOG` without Markdown syntax.

---

## 3. In-Process CI Pipeline Speed (50 Iterations)

- **Average Latency:** `0.88–1.10 ms` (Min: `0 ms`, P50: `1 ms`, P95/P99/Max: `2 ms`)
- **Transparency Note:** JUnit suites run deterministically offline (`MockEmbeddingService` / `MockLlmService` + in-memory scoring) so every commit is verified with zero API flakiness. Live production HTTP latency (testable via `benchmark_rag.py`) is governed by LLM inference (~400–900 ms on Groq LPU or ~1.5–4.0 s on local Ollama `qwen2.5:7b`).

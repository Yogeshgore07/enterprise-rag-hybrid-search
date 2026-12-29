# Enterprise RAG V2 — Scale & Adversarial Benchmark Report

- **Total Automated Coverage:** **600-case Scale Suite** (`RagPipelineScaleBenchmarkTest`, 50 docs · 350 section chunks) + **38-query V2 Adversarial Suite** (`RagPipelineV2BenchmarkTest`) + **132 Paired Citation Cases** (`PairedCitationAgreementTest`, PR #1) + **30 Conflict Controls** (`36 / 36` JUnit tests passing).
- **Downloadable 2-Page PDF Report:** [`docs/Enterprise_RAG_Benchmark_Report.pdf`](docs/Enterprise_RAG_Benchmark_Report.pdf)

---

## 1. 600-Case Scale Benchmark (50 Enterprise Docs · 350 Section Chunks)

Suite: `RagPipelineScaleBenchmarkTest` (`mvn test -Dtest=RagPipelineScaleBenchmarkTest`)

| Category | Cases | Baseline (No Section Prior / Prefix / Naive RRF) | V2 (`RRF` + `section_type` Prior + Raw-Score Gate + Query Snippet) |
| :--- | :---: | :---: | :---: |
| **Exact Policy Code Lookup P@1** | 150 | 150 / 150 (`100.0%`) | **150 / 150 (`100.0%`)** |
| **Decoy Trap Governing-Clause P@1** *(Changelog / Footnote / TOC)* | 150 | **50 / 150 (`33.3%`)** | **100 / 150 (`66.7%`)** *(2× lift)* |
| **Paraphrased / Low-Overlap P@1** | 100 | 100 / 100 (`100.0%`) | **100 / 100 (`100.0%`)** |
| **Overall MRR** *(400 ranked queries)* | 400 | **0.6875** | **0.8958** *(+0.2083 MRR)* |
| **Late-Chunk Snippet Visibility** *(target clause past char 250)* | 100 | **0 / 100 (`0.0%`)** | **100 / 100 (`100.0%`)** |
| **Out-of-Scope Abstention** *(Hallucination Guard)* | 100 | **37 / 100 (`37.0%` naive RRF)** | **99 / 100 (`99.0%`)** |

### In-Process Retrieval Speed (600 Queries × 350 Chunks)
- **Average:** `2.91 ms` | **Median (P50):** `2.69 ms` | **P95:** `4.04 ms` | **P99:** `7.35 ms`

---

## 2. Targeted Adversarial, Citation & Conflict Audits

- **V2 Curated Adversarial Suite (`RagPipelineV2BenchmarkTest`, 8 docs · 38 queries):** Decoy Trap Governing-Clause P@1 `1/8 (12.5%) → 8/8 (100%)`, MRR `0.8846 → 1.0000`, Multi-Section Recall@5 `6/6 (100%)`, PDFBox 18pt bold heading detection verified.
- **Paired Provenance vs. Factual Agreement (`PairedCitationAgreementTest`, PR #1, 132 cases):** Separately scores `sourceIntegrity`, `explicitBinding`, `questionMatch`, and `agreement`.
- **Full-Chunk `documentId`-Scoped Conflict Detection (`ConflictDetectionService`):** `20 / 20` hidden cross-chunk conflicts past char 250 caught; `10 / 10` same-title / different-`documentId` controls isolated (`0%` false positives).

> **Transparency Note:** All JUnit benchmarks run deterministically offline (`MockEmbeddingService` / `MockLlmService` + in-memory scoring) so every commit is verified with zero API flakiness. Live production HTTP latency (testable via `benchmark_rag.py`) is governed by LLM inference (~400–900 ms on Groq LPU or ~1.5–4.0 s on local Ollama `qwen2.5:7b`).

# Enterprise RAG Benchmark Report

- **Test Suite:** `RagPipelineBenchmarkTest` + `SpringAiSplitConfigTest` + `DocumentParsersAndSectionChunkingTest` (JUnit 5)
- **AI Stack:** Spring AI 1.0.0 Split Config — Groq LPU (`llama-3.3-70b-versatile`) Chat + Google Gemini (`gemini-embedding-001`, 1536d) Embeddings (with optional local Ollama `EmbeddingGemma` + `Qwen 2.5`)
- **Dataset:** `src/test/resources/testdata/benchmark_dataset.json` (4 enterprise documents, 12 section-aware chunks, 10 labeled queries)
- **Downloadable PDF:** [`docs/Enterprise_RAG_Benchmark_Report.pdf`](docs/Enterprise_RAG_Benchmark_Report.pdf)

## 1. Ingestion & Chunking Throughput

- **Documents Processed:** `4 / 4` (`100.0%` success rate, `0` failures)
- **Format Breakdown:** `TXT = 3`, `CSV = 1` *(PPTX & XLSX parsers independently verified in `DocumentParsersAndSectionChunkingTest`)*
- **Section-Aware Chunks Created:** `12` chunks (avg `3.0` chunks/doc, ≤ 400 words per chunk)
- **Throughput:** `23.29 docs/sec` | `69.86 chunks/sec` (`0.172 s` total)

## 2. Retrieval Precision & Ranking (8 Answerable Queries)

- **Precision @ 1 (P@1):** `100.00%` *(improved from `62.50%` before section-aware chunking)*
- **Precision @ 3 (P@3):** `58.33%`
- **Precision @ 5 (P@5):** `45.00%`
- **Mean Reciprocal Rank (MRR):** `1.0000` *(improved from `0.8125`)*
- **Recall @ 5:** `100.00%`
- **Hit Rate @ Top-5:** `100.00%`

## 3. Citation Accuracy & Hallucination Suppression (10 Queries)

- **Citation Precision:** `100.00%` (`8 / 8` verified)
- **Citation Recall:** `100.00%`
- **Citation F1-Score:** `100.00%`
- **Snippet Groundedness Rate:** `100.00%`
- **Hallucination Suppression:** `100.00%` (`2 / 2` out-of-scope queries suppressed with 0 fabricated citations)

## 4. Pipeline Speed & Latency Distribution (50 Queries, In-Process CI)

- **Average Latency:** `1.10 ms` (Min: `0 ms`, P50: `1 ms`, P90/P95/P99/Max: `2 ms`)
- **Component Breakdown:**
  - Hybrid Search Retrieval: `0.44 ms` (`40.0%`)
  - Grounded LLM Generation (CI Mock): `0.40 ms` (`36.4%`)
  - Vector Embedding Generation (CI Mock): `0.14 ms` (`12.7%`)
  - Citation Verification: `0.12 ms` (`10.9%`)

> **Transparency Note:** `RagPipelineBenchmarkTest` runs offline with deterministic mock embeddings/LLM to benchmark backend pipeline logic and catch regressions in CI. In live production (testable via `benchmark_rag.py`), total HTTP latency is dominated by external LLM inference (~400–900 ms on Groq LPU or ~1.5–4.0 s on local Ollama `qwen2.5:7b`).

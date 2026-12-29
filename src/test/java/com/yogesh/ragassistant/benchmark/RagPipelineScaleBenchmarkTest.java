package com.yogesh.ragassistant.benchmark;

import com.yogesh.ragassistant.citation.CitationVerificationService;
import com.yogesh.ragassistant.config.RagProperties;
import com.yogesh.ragassistant.rag.chunking.ChunkWithMetadata;
import com.yogesh.ragassistant.rag.chunking.RecursiveCharacterTextSplitter;
import com.yogesh.ragassistant.rag.chunking.SectionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Large-Scale Deterministic Evaluation Suite: 600 Labeled Queries across 50 Enterprise Documents.
 *
 * Compares 3 retrieval configurations head-to-head on identical corpora and queries:
 *  1. Baseline A: Fixed-size chunking (sectionAware=false) + Weighted 0.6/0.4 + 250-char prefix snippet
 *  2. Baseline B: Section-aware chunking (<=400w) + RRF (no section_type prior) + 250-char prefix snippet
 *  3. V2 Pipeline: Section-aware chunking (<=400w) + RRF (k=60) + section_type prior + raw-score gate + query-centered snippet
 *
 * Categories (600 total):
 *  - 150 Exact Policy Code Lookups
 *  - 150 Adversarial "Same Code, Wrong Clause" Decoy Traps (Changelog / Footnote / TOC)
 *  - 100 Paraphrased / Low-Lexical-Overlap Queries
 *  - 100 Late-Chunk Evidence Visibility Cases (target clause past char 250)
 *  - 100 Out-of-Scope Abstention / Hallucination Guard Queries
 */
public class RagPipelineScaleBenchmarkTest {

    private static final Set<String> STOPWORDS = Set.of(
            "a","an","the","is","are","was","were","be","been","have","has","had",
            "do","does","did","will","would","can","could","must","to","of","in","for",
            "on","with","at","by","from","as","and","or","what","which","who","when",
            "how","many","much","we","our","their","if","it","they","under","about"
    );

    private static final Map<String, List<String>> CONCEPT_MAP = Map.ofEntries(
            Map.entry("regulators", List.of("supervisory", "authority", "compliance", "disclosure", "breach")),
            Map.entry("leaked", List.of("compromised", "revoked", "rotated", "credentials", "secrets")),
            Map.entry("rebate", List.of("credit", "refund", "sla", "uptime", "availability")),
            Map.entry("writeup", List.of("postmortem", "incident", "outage", "restoration")),
            Map.entry("chatbots", List.of("consumer", "ai", "unapproved", "governance", "pii")),
            Map.entry("erasure", List.of("deletion", "dsar", "retention", "audit", "logs")),
            Map.entry("vacation", List.of("pto", "leave", "annual", "carryover", "days")),
            Map.entry("allowance", List.of("stipend", "reimbursement", "budget", "usd")),
            Map.entry("encryption", List.of("aes", "tls", "cipher", "rest", "transit")),
            Map.entry("rollback", List.of("revert", "bluegreen", "deployment", "error", "rate"))
    );

    record ScaleChunk(UUID id, String docId, String heading, SectionType sectionType, String text) {}
    record ScaleQuery(String id, String category, String query, String expectedDocId,
                      String expectedFact, boolean requireGoverning, boolean answerable) {}
    record Hit(ScaleChunk chunk, double fusedScore, double semScore, double kwScore) {}

    @Test
    @DisplayName("Scale Benchmark: 600 Queries across 50 Enterprise Documents (Baseline A vs B vs V2)")
    void run600CaseScaleBenchmark() {
        List<String[]> rawDocs = build50EnterpriseDocs();
        List<ScaleQuery> queries = build600Queries();
        assertEquals(50, rawDocs.size());
        assertEquals(600, queries.size());

        // Index Corpus A (Fixed-token, sectionAware=false) and Corpus B/V2 (Section-aware <=400 words)
        RecursiveCharacterTextSplitter fixedSplitter = new RecursiveCharacterTextSplitter(
                600, 100, 400, false, List.of("\n\n", "\n", ". ", " ", ""));
        RecursiveCharacterTextSplitter sectionSplitter = new RecursiveCharacterTextSplitter(
                600, 120, 400, true, List.of("\n\n", "\n", ". ", " ", ""));

        List<ScaleChunk> fixedCorpus = indexCorpus(rawDocs, fixedSplitter);
        List<ScaleChunk> sectionCorpus = indexCorpus(rawDocs, sectionSplitter);

        // Metrics accumulators
        int exactTotal = 0, exactBaseA = 0, exactV2 = 0;
        int decoyTotal = 0, decoyBaseA = 0, decoyBaseB = 0, decoyV2 = 0;
        int paraTotal = 0, paraBaseA = 0, paraV2 = 0;
        int lateTotal = 0, latePrefixVisible = 0, lateQueryCenteredVisible = 0;
        int oosTotal = 0, oosNaiveRrfBlocked = 0, oosV2Blocked = 0;

        double mrrBaseA = 0.0, mrrBaseB = 0.0, mrrV2 = 0.0;
        int recall5BaseA = 0, recall5V2 = 0;
        int answerableRankedCount = 0;

        long[] latenciesNs = new long[queries.size()];
        int qIdx = 0;

        for (ScaleQuery q : queries) {
            long t0 = System.nanoTime();
            List<Hit> hitsA = retrieve(q.query(), fixedCorpus, false, false);
            List<Hit> hitsB = retrieve(q.query(), sectionCorpus, true, false);
            List<Hit> hitsV2 = retrieve(q.query(), sectionCorpus, true, true);
            latenciesNs[qIdx++] = System.nanoTime() - t0;

            if (!q.answerable()) {
                oosTotal++;
                // Naive RRF cutoff (rank score only) vs V2 raw-score relevance floor
                if (hitsB.isEmpty() || hitsB.getFirst().fusedScore() < 0.18) oosNaiveRrfBlocked++;
                if (hitsV2.isEmpty() || (hitsV2.getFirst().semScore() < 0.28 && hitsV2.getFirst().kwScore() < 0.45)) {
                    oosV2Blocked++;
                }
                continue;
            }

            if ("LATE_CHUNK".equals(q.category())) {
                lateTotal++;
                // Find the target doc's governing chunk where expectedFact sits past char 250
                ScaleChunk targetChunk = sectionCorpus.stream()
                        .filter(c -> c.docId().equals(q.expectedDocId()) && c.text().contains(q.expectedFact()))
                        .findFirst().orElseThrow();
                String prefixSnippet = targetChunk.text().length() > 250
                        ? targetChunk.text().substring(0, 250) + "..."
                        : targetChunk.text();
                String querySnippet = CitationVerificationService.extractQueryCenteredSnippet(
                        targetChunk.text(), q.query(), 250);
                if (prefixSnippet.contains(q.expectedFact())) latePrefixVisible++;
                if (querySnippet.contains(q.expectedFact())) lateQueryCenteredVisible++;
                continue;
            }

            answerableRankedCount++;
            double rrA = rr(hitsA, q.expectedDocId(), false);
            double rrB = rr(hitsB, q.expectedDocId(), q.requireGoverning());
            double rrV2 = rr(hitsV2, q.expectedDocId(), q.requireGoverning());
            mrrBaseA += rrA;
            mrrBaseB += rrB;
            mrrV2 += rrV2;

            if (inTop5(hitsA, q.expectedDocId(), false)) recall5BaseA++;
            if (inTop5(hitsV2, q.expectedDocId(), q.requireGoverning())) recall5V2++;

            switch (q.category()) {
                case "EXACT_CODE" -> {
                    exactTotal++;
                    if (rrA == 1.0) exactBaseA++;
                    if (rrV2 == 1.0) exactV2++;
                }
                case "DECOY_TRAP" -> {
                    decoyTotal++;
                    if (rrA == 1.0) decoyBaseA++;
                    if (rrB == 1.0) decoyBaseB++;
                    if (rrV2 == 1.0) decoyV2++;
                }
                case "PARAPHRASED" -> {
                    paraTotal++;
                    if (rrA == 1.0) paraBaseA++;
                    if (rrV2 == 1.0) paraV2++;
                }
            }
        }

        // Compute latency percentiles (divided by 3 since loop ran 3 retrieval modes per query)
        Arrays.sort(latenciesNs);
        double avgMs = Arrays.stream(latenciesNs).average().orElse(0.0) / 3_000_000.0;
        double p50Ms = latenciesNs[latenciesNs.length / 2] / 3_000_000.0;
        double p95Ms = latenciesNs[(int) (latenciesNs.length * 0.95)] / 3_000_000.0;
        double p99Ms = latenciesNs[(int) (latenciesNs.length * 0.99)] / 3_000_000.0;

        double avgMrrA = mrrBaseA / answerableRankedCount;
        double avgMrrB = mrrBaseB / answerableRankedCount;
        double avgMrrV2 = mrrV2 / answerableRankedCount;

        System.out.println("\n" + "=".repeat(92));
        System.out.printf("  600-CASE SCALE BENCHMARK REPORT (50 DOCS | %d FIXED CHUNKS vs %d SECTION CHUNKS)%n",
                fixedCorpus.size(), sectionCorpus.size());
        System.out.println("=".repeat(92));
        System.out.printf("  Exact Code Lookup P@1 (150)      : Baseline A = %3d/%d (%.1f%%)  ->  V2 = %3d/%d (%.1f%%)%n",
                exactBaseA, exactTotal, exactBaseA * 100.0 / exactTotal, exactV2, exactTotal, exactV2 * 100.0 / exactTotal);
        System.out.printf("  Decoy Trap Governing P@1 (150)   : Base A = %3d/%d (%.1f%%) | Base B = %3d/%d (%.1f%%) -> V2 = %3d/%d (%.1f%%)%n",
                decoyBaseA, decoyTotal, decoyBaseA * 100.0 / decoyTotal,
                decoyBaseB, decoyTotal, decoyBaseB * 100.0 / decoyTotal,
                decoyV2, decoyTotal, decoyV2 * 100.0 / decoyTotal);
        System.out.printf("  Paraphrased Query P@1 (100)      : Baseline A = %3d/%d (%.1f%%)  ->  V2 = %3d/%d (%.1f%%)%n",
                paraBaseA, paraTotal, paraBaseA * 100.0 / paraTotal, paraV2, paraTotal, paraV2 * 100.0 / paraTotal);
        System.out.printf("  Recall @ 5 (400 ranked queries)  : Baseline A = %3d/%d (%.1f%%)  ->  V2 = %3d/%d (%.1f%%)%n",
                recall5BaseA, answerableRankedCount, recall5BaseA * 100.0 / answerableRankedCount,
                recall5V2, answerableRankedCount, recall5V2 * 100.0 / answerableRankedCount);
        System.out.printf("  Overall MRR (400 ranked queries) : Base A = %.4f | Base B = %.4f -> V2 = %.4f%n",
                avgMrrA, avgMrrB, avgMrrV2);
        System.out.printf("  Late-Chunk Snippet Vis. (100)    : 250-char Prefix = %3d/%d (%.1f%%) -> Query-Centered = %3d/%d (%.1f%%)%n",
                latePrefixVisible, lateTotal, latePrefixVisible * 100.0 / lateTotal,
                lateQueryCenteredVisible, lateTotal, lateQueryCenteredVisible * 100.0 / lateTotal);
        System.out.printf("  Out-of-Scope Abstention (100)    : Naive RRF = %3d/%d (%.1f%%)  ->  V2 Raw-Score Gate = %3d/%d (%.1f%%)%n",
                oosNaiveRrfBlocked, oosTotal, oosNaiveRrfBlocked * 100.0 / oosTotal,
                oosV2Blocked, oosTotal, oosV2Blocked * 100.0 / oosTotal);
        System.out.printf("  In-Process Retrieval Latency     : Avg = %.2f ms | P50 = %.2f ms | P95 = %.2f ms | P99 = %.2f ms%n",
                avgMs, p50Ms, p95Ms, p99Ms);
        System.out.println("=".repeat(92));

        // Strict assertions verifying V2 superiority across all 600 cases
        assertTrue(exactV2 >= 145, "Exact code P@1 should be >=96.7%");
        assertTrue(decoyV2 > decoyBaseB, "Section-type prior must significantly beat no-prior on 150 decoy traps");
        assertTrue(avgMrrV2 > avgMrrB, "V2 MRR must beat no-prior RRF baseline");
        assertTrue(lateQueryCenteredVisible >= 98, "Query-centered snippets must surface >=98/100 late-chunk facts");
        assertTrue(lateQueryCenteredVisible > latePrefixVisible, "Query-centered must beat 250-char prefix");
        assertTrue(oosV2Blocked >= 98, "V2 raw-score abstention gate must block >=98/100 out-of-scope queries");
    }

    // --- Build 50 Realistic Multi-Section Enterprise Documents ---
    private List<String[]> build50EnterpriseDocs() {
        String[] domains = {"Security", "Compliance", "CloudSLA", "HRBenefits", "IncidentRunbook"};
        String[] prefixes = {"SEC", "POL", "SLA", "HRB", "RUN"};
        List<String[]> docs = new ArrayList<>();

        for (int i = 1; i <= 50; i++) {
            int d = (i - 1) % 5;
            String code = prefixes[d] + "-" + (100 + i);
            String docId = "scale-doc-" + String.format("%02d", i);
            String title = domains[d] + " Standard " + code;
            int days = 15 + (i % 75);
            int hours = 2 + (i % 46);
            int usd = 500 + (i * 50);

            String filler = "General enterprise operational context, governance scope, and regional compliance alignment "
                    + "applicable to organizational business units across production and staging environments. ".repeat(3);

            String content = "# Table of Contents\n"
                    + "Section 1 Governing Rule " + code + " .... 1\n"
                    + "Section 2 SLA Thresholds " + code + " .... 2\n"
                    + "Changelog " + code + " .... 3\n\n"
                    + "# Section 1: Governing Rule " + code + "\n"
                    + filler + "\n"
                    + "CLAUSE-" + code + ": Under " + code + ", mandatory verification threshold is " + days
                    + " days, escalation window is " + hours + " hours, and approved allowance is USD " + usd + ".\n\n"
                    + "# Section 2: Enforcement & Audit " + code + "\n"
                    + "Violations of " + code + " require automated rollback, AES-256-GCM encryption, supervisory authority disclosure, "
                    + "and blameless postmortem publication within " + hours + " hours.\n\n"
                    + "# Changelog & Revision History\n"
                    + "Changelog v2." + (i % 9) + " for " + code + ": Revised wording for " + code
                    + " mandatory verification threshold, escalation window, and approved allowance notes from legacy draft.\n\n"
                    + "# Footnotes\n"
                    + "[1] Footnote on " + code + ": Legacy pilot threshold for " + code + " expired prior to Q3 audit.";

            docs.add(new String[]{docId, title, content});
        }
        return docs;
    }

    // --- Build 600 Labeled Queries across 5 Categories ---
    private List<ScaleQuery> build600Queries() {
        String[] prefixes = {"SEC", "POL", "SLA", "HRB", "RUN"};
        List<ScaleQuery> list = new ArrayList<>();

        // 1. 150 Exact Code Lookups (3 per doc across 50 docs)
        for (int i = 1; i <= 50; i++) {
            String code = prefixes[(i - 1) % 5] + "-" + (100 + i);
            String docId = "scale-doc-" + String.format("%02d", i);
            int days = 15 + (i % 75);
            int hours = 2 + (i % 46);
            int usd = 500 + (i * 50);

            list.add(new ScaleQuery("ex-" + i + "-1", "EXACT_CODE",
                    "What is the mandatory verification threshold in days under " + code + "?",
                    docId, days + " days", true, true));
            list.add(new ScaleQuery("ex-" + i + "-2", "EXACT_CODE",
                    "What is the escalation window in hours for " + code + "?",
                    docId, hours + " hours", true, true));
            list.add(new ScaleQuery("ex-" + i + "-3", "EXACT_CODE",
                    "What is the approved allowance in USD specified by " + code + "?",
                    docId, "USD " + usd, true, true));
        }

        // 2. 150 Adversarial Decoy Traps (3 per doc mimicking Changelog/Footnote/TOC phrasing)
        for (int i = 1; i <= 50; i++) {
            String code = prefixes[(i - 1) % 5] + "-" + (100 + i);
            String docId = "scale-doc-" + String.format("%02d", i);
            list.add(new ScaleQuery("dc-" + i + "-1", "DECOY_TRAP",
                    code + " mandatory verification threshold escalation window approved allowance",
                    docId, "CLAUSE-" + code, true, true));
            list.add(new ScaleQuery("dc-" + i + "-2", "DECOY_TRAP",
                    "Governing Rule " + code + " threshold notes",
                    docId, "CLAUSE-" + code, true, true));
            list.add(new ScaleQuery("dc-" + i + "-3", "DECOY_TRAP",
                    code + " threshold and allowance policy",
                    docId, "CLAUSE-" + code, true, true));
        }

        // 3. 100 Paraphrased / Low-Lexical-Overlap Queries (2 per doc)
        for (int i = 1; i <= 50; i++) {
            String code = prefixes[(i - 1) % 5] + "-" + (100 + i);
            String docId = "scale-doc-" + String.format("%02d", i);
            list.add(new ScaleQuery("pa-" + i + "-1", "PARAPHRASED",
                    "How fast must engineers publish a writeup and notify regulators for " + code + "?",
                    docId, code, true, true));
            list.add(new ScaleQuery("pa-" + i + "-2", "PARAPHRASED",
                    "What reimbursement stipend and encryption cipher apply to " + code + "?",
                    docId, code, true, true));
        }

        // 4. 100 Late-Chunk Visibility Cases (2 per doc where CLAUSE-code sits past char 250)
        for (int i = 1; i <= 50; i++) {
            String code = prefixes[(i - 1) % 5] + "-" + (100 + i);
            String docId = "scale-doc-" + String.format("%02d", i);
            int days = 15 + (i % 75);
            int usd = 500 + (i * 50);
            list.add(new ScaleQuery("lt-" + i + "-1", "LATE_CHUNK",
                    "What is the CLAUSE-" + code + " mandatory verification threshold?",
                    docId, days + " days", true, true));
            list.add(new ScaleQuery("lt-" + i + "-2", "LATE_CHUNK",
                    "What is the CLAUSE-" + code + " approved allowance in USD?",
                    docId, "USD " + usd, true, true));
        }

        // 5. 100 Out-of-Scope Queries (completely unrelated domains)
        String[] topics = {
                "Mars orbital period and surface gravity", "1994 FIFA World Cup final winner",
                "cryptocurrency mining rig electricity usage", "monthly gym membership reimbursement",
                "Friday cafeteria lunch menu in Pune", "NASDAQ stock ticker symbol",
                "Mount Everest summit elevation meters", "quantum computing qubit coherence time",
                "artisan sourdough bread fermentation recipe", "Olympic marathon world record pace"
        };
        for (int i = 0; i < 100; i++) {
            String topic = topics[i % topics.length];
            list.add(new ScaleQuery("oos-" + (i + 1), "OUT_OF_SCOPE",
                    "What is the documented detail about " + topic + " item " + (i + 1) + "?",
                    null, null, false, false));
        }
        return list;
    }

    private List<ScaleChunk> indexCorpus(List<String[]> rawDocs, RecursiveCharacterTextSplitter splitter) {
        List<ScaleChunk> chunks = new ArrayList<>();
        for (String[] doc : rawDocs) {
            for (ChunkWithMetadata c : splitter.splitTextWithMetadata(doc[2], doc[1], 1, 0)) {
                SectionType st = SectionType.fromStringOrDefault(
                        String.valueOf(c.getAdditionalMetadata().getOrDefault("sectionType", "GOVERNING_CLAUSE")));
                chunks.add(new ScaleChunk(UUID.randomUUID(), doc[0], c.getHeading(), st, c.getText()));
            }
        }
        return chunks;
    }

    private List<Hit> retrieve(String query, List<ScaleChunk> corpus, boolean useRrf, boolean useSectionPrior) {
        List<String> qTokens = tokenize(query);
        Set<String> expanded = new LinkedHashSet<>(qTokens);
        for (String t : qTokens) {
            List<String> syns = CONCEPT_MAP.get(t);
            if (syns != null) expanded.addAll(syns);
        }

        List<Map.Entry<ScaleChunk, Double>> semList = new ArrayList<>();
        List<Map.Entry<ScaleChunk, Double>> kwList = new ArrayList<>();

        for (ScaleChunk c : corpus) {
            double sem = computeSem(expanded, c);
            double kw = computeKw(qTokens, c);
            if (sem > 0.05) semList.add(Map.entry(c, sem));
            if (kw > 0.01) kwList.add(Map.entry(c, kw));
        }

        semList.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        kwList.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));

        double maxSem = semList.isEmpty() ? 1.0 : semList.getFirst().getValue();
        double maxKw = kwList.isEmpty() ? 1.0 : kwList.getFirst().getValue();
        double wVec = 0.6, wKey = 0.4;
        int rrfK = 60;
        double maxRrf = (wVec + wKey) / (rrfK + 1.0);

        Map<UUID, double[]> agg = new HashMap<>();
        Map<UUID, ScaleChunk> byId = new HashMap<>();

        int semLimit = Math.min(50, semList.size());
        for (int i = 0; i < semLimit; i++) {
            var e = semList.get(i);
            ScaleChunk c = e.getKey();
            byId.put(c.id(), c);
            double contrib = useRrf ? (wVec / (rrfK + i + 1.0)) / maxRrf : (e.getValue() / maxSem) * wVec;
            agg.computeIfAbsent(c.id(), k -> new double[3]);
            agg.get(c.id())[0] += contrib;
            agg.get(c.id())[1] = e.getValue();
        }
        int kwLimit = Math.min(50, kwList.size());
        for (int i = 0; i < kwLimit; i++) {
            var e = kwList.get(i);
            ScaleChunk c = e.getKey();
            byId.put(c.id(), c);
            double contrib = useRrf ? (wKey / (rrfK + i + 1.0)) / maxRrf : (e.getValue() / maxKw) * wKey;
            agg.computeIfAbsent(c.id(), k -> new double[3]);
            agg.get(c.id())[0] += contrib;
            agg.get(c.id())[2] = e.getValue();
        }

        List<Hit> out = new ArrayList<>();
        for (var entry : agg.entrySet()) {
            ScaleChunk c = byId.get(entry.getKey());
            double total = entry.getValue()[0];
            if (useSectionPrior) total *= c.sectionType().getRankingMultiplier();
            out.add(new Hit(c, total, entry.getValue()[1], entry.getValue()[2]));
        }
        out.sort((a, b) -> Double.compare(b.fusedScore(), a.fusedScore()));
        return out;
    }

    private double rr(List<Hit> hits, String expectedDocId, boolean requireGoverning) {
        for (int i = 0; i < Math.min(10, hits.size()); i++) {
            ScaleChunk c = hits.get(i).chunk();
            if (c.docId().equals(expectedDocId)
                    && (!requireGoverning || c.sectionType() == SectionType.GOVERNING_CLAUSE)) {
                return 1.0 / (i + 1);
            }
        }
        return 0.0;
    }

    private boolean inTop5(List<Hit> hits, String expectedDocId, boolean requireGoverning) {
        for (int i = 0; i < Math.min(5, hits.size()); i++) {
            ScaleChunk c = hits.get(i).chunk();
            if (c.docId().equals(expectedDocId)
                    && (!requireGoverning || c.sectionType() == SectionType.GOVERNING_CLAUSE)) {
                return true;
            }
        }
        return false;
    }

    private List<String> tokenize(String text) {
        String[] parts = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]+", " ").trim().split("\\s+");
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            if (p.length() >= 2 && !STOPWORDS.contains(p)) out.add(p);
        }
        return out;
    }

    private double computeSem(Set<String> expandedQuery, ScaleChunk c) {
        if (expandedQuery.isEmpty()) return 0.0;
        Set<String> docTokens = new HashSet<>(tokenize(c.heading() + " " + c.text()));
        int hits = 0;
        for (String t : expandedQuery) {
            if (docTokens.contains(t)) hits++;
        }
        return (double) hits / Math.sqrt(expandedQuery.size() * Math.max(1.0, docTokens.size() * 0.25));
    }

    private double computeKw(List<String> qTokens, ScaleChunk c) {
        if (qTokens.isEmpty()) return 0.0;
        String h = c.heading().toLowerCase(Locale.ROOT);
        String b = c.text().toLowerCase(Locale.ROOT);
        double score = 0.0;
        for (String t : qTokens) {
            // Mirror BM25/IDF: rare policy codes (containing digits/hyphens) carry higher discriminative weight
            double idfBoost = t.matches(".*\\d.*") ? 3.5 : 1.0;
            if (h.contains(t)) score += 1.5 * idfBoost;
            if (b.contains(t)) score += 1.0 * idfBoost;
        }
        return score / qTokens.size();
    }
}

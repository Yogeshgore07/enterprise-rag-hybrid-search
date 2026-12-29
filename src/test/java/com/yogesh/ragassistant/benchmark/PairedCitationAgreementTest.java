package com.yogesh.ragassistant.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yogesh.ragassistant.citation.CitationVerificationService;
import com.yogesh.ragassistant.dto.response.CitationResponse;
import com.yogesh.ragassistant.retriever.RetrievedChunk;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;

/** Controlled answer-level audit, not a live LLM or end-to-end retrieval benchmark. */
public class PairedCitationAgreementTest {
    private static final String TITLE = "Employee Benefits and Leave Policy";
    private static final UUID DOC = UUID.nameUUIDFromBytes("doc-hr-03".getBytes(StandardCharsets.UTF_8));
    private static final CitationVerificationService SERVICE = new CitationVerificationService();
    private static final Pattern CLAIM = Pattern.compile("^([^:]+): ([0-9]+) days, USD ([0-9]+)$");
    private static final Pattern ROW = Pattern.compile("^([^,]+),([0-9]+),([0-9]+),[^,]+,[0-9]+$");
    private static final Pattern PARSED = Pattern.compile("^Role: ([^,]+), Annual_PTO_Days: ([0-9]+), Remote_Stipend_USD: ([0-9]+), Health_Tier: [^,]+, Parental_Leave_Weeks: [0-9]+$");
    private static final List<String> GOLD = List.of(
            "Software Engineer,25,1200,Platinum,16",
            "Engineering Manager,28,1500,Platinum,18",
            "Product Manager,25,1200,Gold,16",
            "Data Scientist,25,1200,Platinum,16",
            "Sales Executive,20,800,Silver,12");
    record Facts(String role, String days, String usd) {
        String answer() { return role + ": " + days + " days, USD " + usd; }
    }
    enum Agreement { SUPPORTED, CONTRADICTED, MISSING, CONFLICT, UNPARSED }
    record Outcome(boolean sourceIntegrity, boolean explicitBinding, boolean questionMatch, Agreement agreement) {
        boolean eligible() {
            return sourceIntegrity && explicitBinding && questionMatch && agreement == Agreement.SUPPORTED;
        }
    }

    @BeforeAll
    static void pinFixture() throws Exception {
        try (InputStream is = PairedCitationAgreementTest.class.getResourceAsStream("/testdata/benchmark_dataset.json")) {
            assertNotNull(is);
            var dataset = new ObjectMapper().readTree(is);
            List<String> rows = new ArrayList<>();
            for (var doc : dataset.path("documents")) {
                if (doc.path("id").asText().equals("doc-hr-03")) {
                    assertEquals(TITLE, doc.path("title").asText());
                    rows.addAll(doc.path("content").asText().lines().skip(1).toList());
                }
            }
            assertEquals(GOLD, rows, "Fixture changed; review labels instead of silently regenerating them");
        }
    }

    private static Facts gold(String row) {
        String[] f = row.split(",",-1);
        return new Facts(f[0], f[1], f[2]);
    }
    private static Facts parse(Pattern pattern, String text) {
        var m = pattern.matcher(text == null ? "" : text);
        return m.matches() ? new Facts(m.group(1),m.group(2),m.group(3)) : null;
    }
    private static RetrievedChunk chunk(String text, int idx, String snippet) {
        return RetrievedChunk.builder()
                .documentTitle(TITLE).documentId(DOC)
                .chunkId(UUID.nameUUIDFromBytes(("hr-"+idx).getBytes(StandardCharsets.UTF_8)))
                .pageNumber(1).chunkIndex(idx).chunkText(text).snippet(snippet)
                .hybridScore(1.0).build();
    }
    private static String marker(int index) { return "[" + TITLE + ", Page: 1, Chunk: " + index + "]"; }

    // Content integrity is deliberately separate from factual agreement and explicit binding.
    // Recognize exact excerpts and the service's documented 250-character prefix;
    // this is not a general span/offset verifier.
    private static boolean integrity(List<CitationResponse> citations, List<RetrievedChunk> retrieved) {
        return !citations.isEmpty() && citations.stream().allMatch(c ->
                retrieved.stream().anyMatch(r -> Objects.equals(r.getChunkId(),c.getChunkId())
                        && Objects.equals(r.getDocumentId(),c.getDocumentId())
                        && Objects.equals(r.getDocumentTitle(),c.getDocumentTitle())
                        && Objects.equals(r.getPageNumber(),c.getPageNumber())
                        && Objects.equals(r.getChunkIndex(),c.getChunkIndex())
                        && faithfulSnippet(r.getChunkText(),c.getSnippet())));
    }
    private static boolean faithfulSnippet(String source, String snippet) {
        if (source == null || snippet == null) return false;
        String t = source.trim();
        return source.equals(snippet) || t.equals(snippet)
                || (t.length() > 250 && (t.substring(0,250)+"...").equals(snippet));
    }
    private static boolean binding(String answer, List<CitationResponse> citations) {
        return !citations.isEmpty() && citations.stream().allMatch(c -> answer.contains(
                "[" + c.getDocumentTitle() + ", Page: " + c.getPageNumber() + ", Chunk: " + c.getChunkIndex() + "]"));
    }
    private static Agreement agreement(String claim, List<CitationResponse> citations) {
        Facts f = parse(CLAIM,claim);
        if (f == null) return Agreement.UNPARSED;
        Set<Facts> forRole = new HashSet<>();
        for (CitationResponse c : citations) {
            if (c.getSnippet() == null) continue;
            for (String line : c.getSnippet().lines().toList()) {
                Facts row = parse(ROW,line);
                if (row == null) row = parse(PARSED,line);
                if (row != null && row.role().equals(f.role())) forRole.add(row);
            }
        }
        if (forRole.isEmpty()) return Agreement.MISSING;
        if (forRole.size() > 1) return Agreement.CONFLICT;
        return forRole.contains(f) ? Agreement.SUPPORTED : Agreement.CONTRADICTED;
    }
    private static Outcome score(String target, String claim, String answer, List<RetrievedChunk> retrieved) {
        List<CitationResponse> citations = SERVICE.verifyAndBuildCitations(answer,retrieved);
        Facts f = parse(CLAIM,claim);
        return new Outcome(integrity(citations,retrieved), binding(answer,citations),
                f != null && target.equals(f.role()), agreement(claim,citations));
    }
    private static Outcome test(String label, String target, String claim, String answer,
                                List<RetrievedChunk> retrieved, Outcome expected) {
        Outcome measured = score(target,claim,answer,retrieved);
        System.out.printf(Locale.ROOT,"PAIR|%s|%s|%s|%s|%s|%s|%s|%s%n",label,measured.sourceIntegrity(),
                measured.explicitBinding(),measured.questionMatch(),measured.agreement(),measured.eligible(),target,claim);
        assertEquals(expected,measured,label + " " + claim);
        return measured;
    }
    @Test
    void fullPairedGrid() {
        int positives=0, negatives=0;
        for (int i=0;i<GOLD.size();i++) {
            Facts g=gold(GOLD.get(i)); var evidence=chunk(GOLD.get(i),i+1,null);
            for (String days : List.of("20","25","28")) for (String usd : List.of("800","1200","1500")) {
                String claim=new Facts(g.role(),days,usd).answer();
                boolean d=days.equals(g.days()), s=usd.equals(g.usd());
                boolean ok=d && s;
                String label=ok?"exact":d?"stipend_only":s?"pto_only":"both_fields";
                Outcome out=test(label,g.role(),claim,claim+" "+marker(i+1),List.of(evidence),
                        new Outcome(true,true,true,ok?Agreement.SUPPORTED:Agreement.CONTRADICTED));
                if (out.eligible()) positives++; else negatives++;
            }
        }
        assertEquals(5,positives); assertEquals(40,negatives);
    }

    @Test
    void wrongRoleEvidenceAndWrongQuestionEvenWithSameNumbers() {
        for(int i=0;i<GOLD.size();i++) for(int j=0;j<GOLD.size();j++) {
            if(i==j) continue;
            Facts target=gold(GOLD.get(i)), other=gold(GOLD.get(j));
            var evidence=chunk(GOLD.get(j),j+1,null);
            test("wrong_evidence_role",target.role(),target.answer(),target.answer()+" "+marker(j+1),List.of(evidence),
                    new Outcome(true,true,true,Agreement.MISSING));
            test("wrong_question_role",target.role(),other.answer(),other.answer()+" "+marker(j+1),List.of(evidence),
                    new Outcome(true,true,false,Agreement.SUPPORTED));
        }
    }

    @Test
    void missingEvidenceAndBindingControls() {
        for(int i=0;i<GOLD.size();i++) {
            Facts g=gold(GOLD.get(i)); int index=i+1; String claim=g.answer();
            var exact=chunk(GOLD.get(i),index,null);
            test("no_retrieval",g.role(),claim,claim+" "+marker(index),List.of(),
                    new Outcome(false,false,true,Agreement.MISSING));
            String[] parts=GOLD.get(i).split(",");
            var partial=chunk(g.role()+","+g.days()+",,"+parts[3]+","+parts[4],index,null);
            test("missing_stipend",g.role(),claim,claim+" "+marker(index),List.of(partial),
                    new Outcome(true,true,true,Agreement.MISSING));
            test("missing_marker",g.role(),claim,claim,List.of(exact),
                    new Outcome(true,false,true,Agreement.SUPPORTED));
            test("wrong_marker",g.role(),claim,claim+" "+marker(index+10),List.of(exact),
                    new Outcome(true,false,true,Agreement.SUPPORTED));
            String rendered="Role: "+parts[0]+", Annual_PTO_Days: "+parts[1]+", Remote_Stipend_USD: "+parts[2]+", Health_Tier: "+parts[3]+", Parental_Leave_Weeks: "+parts[4];
            test("parser_shaped_row",g.role(),claim,claim+" "+marker(index),List.of(chunk(rendered,index,null)),
                    new Outcome(true,true,true,Agreement.SUPPORTED));
            String altered=g.role()+","+g.days()+",9999,"+parts[3]+","+parts[4];
            String alteredClaim=new Facts(g.role(),g.days(),"9999").answer();
            test("mismatched_snippet",g.role(),alteredClaim,alteredClaim+" "+marker(index),List.of(chunk(GOLD.get(i),index,altered)),
                    new Outcome(false,true,true,Agreement.SUPPORTED));
            var second=chunk(altered,index+100,null);
            test("conflicting_rows",g.role(),claim,claim+" "+marker(index)+" "+marker(index+100),List.of(exact,second),
                    new Outcome(true,true,true,Agreement.CONFLICT));
        }
    }

    @Test
    void sameChunkContentDifferentEvidenceVisibility() {
        // Use the canonical formatting emitted by CsvDocumentParser, with all five original rows.
        // The fixture is constructed at the citation boundary, not a full parser/retriever run.
        List<String> rendered = GOLD.stream().map(row -> {
            String[] p = row.split(",");
            return "Role: "+p[0]+", Annual_PTO_Days: "+p[1]+", Remote_Stipend_USD: "+p[2]+", Health_Tier: "+p[3]+", Parental_Leave_Weeks: "+p[4];
        }).toList();
        for (int i=0;i<GOLD.size();i++) {
            Facts f=gold(GOLD.get(i));
            List<String> first = new ArrayList<>(rendered);
            String needed=first.remove(i);
            first.addFirst(needed);
            List<String> last=new ArrayList<>(first);
            last.removeFirst(); last.addLast(needed);
            String a=String.join("\n",first), b=String.join("\n",last);
            assertTrue(a.substring(0,250).contains(needed));
            assertFalse(b.substring(0,250).contains(needed));
            String claim=f.answer(), answer=claim+" "+marker(1);
            test("evidence_early",f.role(),claim,answer,List.of(chunk(a,1,null)),
                    new Outcome(true,true,true,Agreement.SUPPORTED));
            test("evidence_late",f.role(),claim,answer,List.of(chunk(b,1,null)),
                    new Outcome(true,true,true,Agreement.MISSING));
        }
    }

    @Test
    void unparsedAndAbstentionControls() {
        Facts g=gold(GOLD.get(0)); var evidence=chunk(GOLD.get(0),1,null);
        String free="For a software engineer, the annual leave is twenty-five days and the remote stipend is twelve hundred dollars.";
        test("free_text_review",g.role(),free,free+" "+marker(1),List.of(evidence),
                new Outcome(true,true,false,Agreement.UNPARSED));
        String refrain="I cannot answer this question based on the provided documents";
        test("explicit_abstention",g.role(),refrain,refrain,List.of(evidence),
                new Outcome(false,false,false,Agreement.UNPARSED));
    }
}

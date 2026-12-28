package com.yogesh.ragassistant.benchmark;

import com.yogesh.ragassistant.citation.CitationVerificationService;
import com.yogesh.ragassistant.retriever.RetrievedChunk;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Characterization and test-only span selection, not a production semantic verifier. */
class QueryCenteredSnippetTest {
    private static final String TITLE="Employee Benefits and Leave Policy";
    private static final List<String> ROWS=List.of(
        "Software Engineer,25,1200,Platinum,16",
        "Engineering Manager,28,1500,Platinum,18",
        "Product Manager,25,1200,Gold,16",
        "Data Scientist,25,1200,Platinum,16",
        "Sales Executive,20,800,Silver,12");
    private static final CitationVerificationService SERVICE=new CitationVerificationService();

    // Same expression as HybridRetriever.createSnippet at reviewed commit; not invoking retrieval.
    static String prefix(String text) {
        String t=text.trim();
        return t.length()<=250?t:t.substring(0,250)+"...";
    }

    // Candidate only: known exact query role, not inferred from answer or free-text.
    // Abstain if multiple distinct matching rows or if source span exceeds the budget.
    static Optional<String> selected(String text,String queryRole) {
        var spans=text.lines().filter(line -> line.startsWith(queryRole+",")
                || line.startsWith("Role: "+queryRole+",")).distinct().toList();
        return spans.size()==1 && spans.getFirst().length()<=250
            && (spans.getFirst().matches("[^,]+,[0-9]+,[0-9]+,[^,]+,[0-9]+")
                || spans.getFirst().matches("Role: [^,]+, Annual_PTO_Days: [0-9]+, Remote_Stipend_USD: [0-9]+, Health_Tier: [^,]+, Parental_Leave_Weeks: [0-9]+"))
            ? Optional.of(spans.getFirst()):Optional.empty();
    }
    static String nativeSnippet(String text,String supplied) {
        var chunk=RetrievedChunk.builder().documentTitle(TITLE).documentId(UUID.nameUUIDFromBytes(TITLE.getBytes(StandardCharsets.UTF_8)))
            .chunkId(UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8))).chunkIndex(1).pageNumber(1).chunkText(text)
            .snippet(supplied).hybridScore(1.0).build();
        var out=SERVICE.verifyAndBuildCitations("["+TITLE+", Page: 1, Chunk: 1]",List.of(chunk));
        assertEquals(1,out.size());
        return out.getFirst().getSnippet();
    }
    @Test void suppliedPrefixPassesThroughButExplicitCandidateShowsFullRow() {
        int base=0, candidate=0, total=0;
        for(String row:ROWS) {
            String role=row.split(",")[0];
            for(int padding:List.of(0,100,225,250,400)) {
                String text=(padding==0?"":"x".repeat(padding)+"\n")+String.join("\n",ROWS);
                String baseline=nativeSnippet(text,prefix(text));
                assertEquals(prefix(text),baseline);
                assertEquals(prefix(text),nativeSnippet(text,null));
                boolean baselineVisible=baseline.lines().anyMatch(row::equals);
                if(baselineVisible) base++;
                String exact=selected(text,role).orElseThrow();
                assertEquals(row,exact);
                assertTrue(text.contains(exact));
                assertEquals(exact,nativeSnippet(text,exact));
                candidate++;total++;
                System.out.printf("SPAN|%s|%d|%s|true%n",role,padding,baselineVisible);
            }
        }
        assertEquals(25,total);
        assertEquals(25,candidate);
        assertEquals(9,base, "Characterization of the pinned prefix behavior");
        System.out.printf("TOTAL|%d|%d|%d%n",base,candidate,total);
    }
    @Test void parserShapedRowsRemainAccessibleBeyondPrefix() {
        var rendered=ROWS.stream().map(row -> {
            String[] p=row.split(",");
            return "Role: "+p[0]+", Annual_PTO_Days: "+p[1]+", Remote_Stipend_USD: "+p[2]
                +", Health_Tier: "+p[3]+", Parental_Leave_Weeks: "+p[4];
        }).toList();
        int baselineCount=0, selectedCount=0;
        for(int i=0;i<ROWS.size();i++) {
            String role=ROWS.get(i).split(",")[0], expected=rendered.get(i);
            for(int padding:List.of(0,100,225,250,400)) {
                String text=(padding==0?"":"x".repeat(padding)+"\n")+String.join("\n",rendered);
                String baseline=nativeSnippet(text,prefix(text));
                assertEquals(prefix(text),baseline);
                assertEquals(prefix(text),nativeSnippet(text,null));
                if(baseline.lines().anyMatch(expected::equals)) baselineCount++;
                String chosen=selected(text,role).orElseThrow();
                assertEquals(expected,chosen);
                assertTrue(text.lines().anyMatch(chosen::equals));
                assertEquals(chosen,nativeSnippet(text,chosen));
                selectedCount++;
            }
        }
        assertEquals(25,selectedCount);
        assertEquals(3,baselineCount, "Characterization of the pinned prefix behavior");
        System.out.printf("PARSER_SPANS|%d|%d|25%n",baselineCount,selectedCount);
    }
    @Test void missingConflictOversizeAndWrongRoleRequireReview() {
        String row=ROWS.get(1), role=row.split(",")[0];
        assertTrue(selected(ROWS.get(2),role).isEmpty());
        assertTrue(selected(row+"\n"+row.replace("1500","1200"),role).isEmpty());
        assertTrue(selected(role+",28,1500,"+"x".repeat(250)+",18",role).isEmpty());
        assertEquals(row,selected(row+"\n"+row,role).orElseThrow());
        assertTrue(selected(row,"Manager").isEmpty());
        // A partial matching row cannot silently disappear behind a complete row.
        assertTrue(selected(row+"\n"+role+",28,,Platinum,18",role).isEmpty());
        String parser="Role: "+role+", Annual_PTO_Days: 28, Remote_Stipend_USD: 1500, Health_Tier: Platinum, Parental_Leave_Weeks: 18";
        assertEquals(parser,selected(parser,role).orElseThrow());
        assertTrue(selected(parser+"\n"+parser.replace("1500","1200"),role).isEmpty());
        assertTrue(selected(parser+"\nRole: "+role+", Annual_PTO_Days: 28",role).isEmpty());
    }
}

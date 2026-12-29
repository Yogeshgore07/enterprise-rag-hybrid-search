package com.yogesh.ragassistant.citation;

import com.yogesh.ragassistant.retriever.RetrievedChunk;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Performs full-chunk conflict detection pinned strictly by documentId (not documentTitle).
 * Inspects complete chunkText rather than truncated 250-character snippets so competing rows
 * or contradictory numeric clauses located deeper in retrieved chunks are reliably flagged.
 */
@Service
public class ConflictDetectionService {

    private static final Pattern CSV_ROW_PATTERN = Pattern.compile(
            "^([^,]+),([0-9]+),([0-9]+),([^,]+),([0-9]+)$"
    );
    private static final Pattern PARSER_ROW_PATTERN = Pattern.compile(
            "^Role:\\s*([^,]+),\\s*Annual_PTO_Days:\\s*([0-9]+),\\s*Remote_Stipend_USD:\\s*([0-9]+),\\s*Health_Tier:\\s*([^,]+),\\s*Parental_Leave_Weeks:\\s*([0-9]+)$"
    );

    public record ConflictReport(
            boolean hasConflict,
            List<String> distinctClaimsForSubject,
            int inScopeChunksScanned,
            int outOfScopeChunksIgnored
    ) {}

    /**
     * Scans complete chunkText of all retrieved chunks belonging to {@code requiredDocumentId}
     * for conflicting structured facts regarding {@code subjectName} (e.g. a role or entity).
     * Chunks from other documentIds—even if they share the exact same documentTitle—are ignored.
     */
    public ConflictReport detectStructuredConflicts(UUID requiredDocumentId,
                                                    String subjectName,
                                                    List<RetrievedChunk> retrievedChunks) {
        if (requiredDocumentId == null || subjectName == null || subjectName.isBlank()
                || retrievedChunks == null || retrievedChunks.isEmpty()) {
            return new ConflictReport(false, List.of(), 0, 0);
        }

        String targetSubject = subjectName.trim().toLowerCase(Locale.ROOT);
        Set<String> normalizedSignatures = new LinkedHashSet<>();
        int inScope = 0;
        int outOfScope = 0;

        for (RetrievedChunk chunk : retrievedChunks) {
            if (!Objects.equals(requiredDocumentId, chunk.getDocumentId())) {
                outOfScope++;
                continue;
            }
            inScope++;
            String fullText = chunk.getChunkText();
            if (fullText == null || fullText.isBlank()) continue;

            for (String rawLine : fullText.split("\\r?\\n")) {
                String line = rawLine.trim();
                if (line.isEmpty()) continue;

                String sig = extractSubjectSignature(line, targetSubject);
                if (sig != null) {
                    normalizedSignatures.add(sig);
                }
            }
        }

        List<String> claims = List.copyOf(normalizedSignatures);
        return new ConflictReport(claims.size() > 1, claims, inScope, outOfScope);
    }

    private String extractSubjectSignature(String line, String targetSubjectLower) {
        Matcher m = CSV_ROW_PATTERN.matcher(line);
        if (m.matches() && m.group(1).trim().toLowerCase(Locale.ROOT).equals(targetSubjectLower)) {
            return m.group(1).trim() + "|PTO=" + m.group(2) + "|USD=" + m.group(3)
                    + "|Tier=" + m.group(4).trim() + "|Parental=" + m.group(5);
        }
        Matcher p = PARSER_ROW_PATTERN.matcher(line);
        if (p.matches() && p.group(1).trim().toLowerCase(Locale.ROOT).equals(targetSubjectLower)) {
            return p.group(1).trim() + "|PTO=" + p.group(2) + "|USD=" + p.group(3)
                    + "|Tier=" + p.group(4).trim() + "|Parental=" + p.group(5);
        }
        return null;
    }
}

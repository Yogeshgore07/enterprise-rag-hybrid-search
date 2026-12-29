package com.yogesh.ragassistant.rag.chunking;

import com.yogesh.ragassistant.config.RagProperties;
import com.yogesh.ragassistant.util.TokenUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Production Section-Aware Recursive Text Splitter.
 *
 * Segments documents along structural section headings (Markdown headings, numbered clauses,
 * Section/Chapter headers, Slide/Sheet headers, and ALL-CAPS policy headings) and recursively
 * splits oversized sections along semantic boundaries (paragraphs, sentences, words) while
 * enforcing both max-word (default: 400 words) and max-token limits with configurable overlap.
 */
@Component
@Slf4j
public class RecursiveCharacterTextSplitter {

    private static final Pattern HEADING_LINE_PATTERN = Pattern.compile(
            "^(?:#{1,6}\\s+.+|" +
            "(?:Chapter|Section|Article|Clause|Part)\\s+[\\dIVX]+(?:\\.[\\d]+)*[\\s:.-]*.*|" +
            "\\d+(?:\\.\\d+){0,3}\\.?\\s+[A-Z][^\\n]{2,80}|" +
            "[A-Z][A-Z0-9\\s&/,-]{4,60}:?)$"
    );

    private static final Pattern HEADING_PATTERN = Pattern.compile(
            "^(#{1,6}\\s+.*|[A-Z0-9\\s]{4,}:?|Chapter\\s+\\d+.*|Section\\s+\\d+.*)$",
            Pattern.MULTILINE
    );

    private final int chunkSize;
    private final int chunkOverlap;
    private final int maxWords;
    private final boolean sectionAware;
    private final List<String> separators;

    public RecursiveCharacterTextSplitter() {
        this(500, 50, 400, true, List.of("\n\n", "\n", ". ", "? ", "! ", "; ", " ", ""));
    }

    @Autowired
    public RecursiveCharacterTextSplitter(RagProperties ragProperties) {
        RagProperties.Chunking chunkConfig = ragProperties.getChunking();
        this.chunkSize = chunkConfig.getChunkSize();
        this.chunkOverlap = chunkConfig.getChunkOverlap();
        this.maxWords = chunkConfig.getMaxWords() > 0 ? chunkConfig.getMaxWords() : 400;
        this.sectionAware = chunkConfig.isSectionAware();
        this.separators = chunkConfig.getSeparators() != null && !chunkConfig.getSeparators().isEmpty()
                ? chunkConfig.getSeparators()
                : List.of("\n\n", "\n", ". ", "? ", "! ", "; ", " ", "");
    }

    public RecursiveCharacterTextSplitter(int chunkSize, int chunkOverlap, List<String> separators) {
        this(chunkSize, chunkOverlap, 400, true, separators);
    }

    public RecursiveCharacterTextSplitter(int chunkSize, int chunkOverlap, int maxWords, boolean sectionAware, List<String> separators) {
        this.chunkSize = chunkSize;
        this.chunkOverlap = chunkOverlap;
        this.maxWords = maxWords > 0 ? maxWords : 400;
        this.sectionAware = sectionAware;
        this.separators = separators != null ? separators : List.of("\n\n", "\n", ". ", "? ", "! ", "; ", " ", "");
    }

    /**
     * Splits text into section-aware, metadata-enriched chunks (up to maxWords words / chunkSize tokens).
     */
    public List<ChunkWithMetadata> splitTextWithMetadata(String text, String documentTitle, int pageNumber, int startingChunkIndex) {
        if (text == null || text.isBlank()) {
            return List.of();
        }

        List<SectionBlock> sections = sectionAware
                ? splitIntoSections(text)
                : List.of(new SectionBlock(extractFirstHeading(text), text));

        List<ChunkWithMetadata> result = new ArrayList<>();
        int chunkIdx = startingChunkIndex;

        for (SectionBlock section : sections) {
            String sectionHeading = (section.heading() != null && !section.heading().isBlank())
                    ? section.heading()
                    : "General";

            List<String> rawChunks = splitText(section.content());

            for (String rawChunk : rawChunks) {
                String trimmed = rawChunk.trim();
                if (trimmed.isEmpty()) continue;

                int tokens = TokenUtils.estimateTokenCount(trimmed);
                int words = countWords(trimmed);
                SectionType sectionType = SectionType.classify(sectionHeading, trimmed);

                ChunkWithMetadata chunk = ChunkWithMetadata.builder()
                        .chunkIndex(chunkIdx++)
                        .pageNumber(pageNumber)
                        .documentTitle(documentTitle)
                        .heading(sectionHeading)
                        .text(trimmed)
                        .tokenCount(tokens)
                        .additionalMetadata(Map.of(
                                "wordCount", words,
                                "sectionAware", sectionAware,
                                "sectionType", sectionType.name(),
                                "classifierVersion", SectionType.CLASSIFIER_VERSION
                        ))
                        .build();

                result.add(chunk);
            }
        }

        return result;
    }

    /**
     * Core recursive splitting logic respecting both maxWords and chunkSize (tokens).
     */
    public List<String> splitText(String text) {
        return splitTextRecursively(text, separators);
    }

    /**
     * Segments raw document text into logical sections based on detected headings
     * so chunks do not bleed across unrelated policy sections.
     */
    List<SectionBlock> splitIntoSections(String text) {
        List<SectionBlock> sections = new ArrayList<>();
        String[] lines = text.split("\\r?\\n");

        String currentHeading = null;
        StringBuilder currentBody = new StringBuilder();

        for (String line : lines) {
            String trimmedLine = line.trim();
            if (isSectionHeading(trimmedLine)) {
                if (!currentBody.toString().isBlank()) {
                    sections.add(new SectionBlock(currentHeading, currentBody.toString().trim()));
                    currentBody.setLength(0);
                }
                currentHeading = cleanHeading(trimmedLine);
                currentBody.append(trimmedLine).append("\n");
            } else {
                currentBody.append(line).append("\n");
            }
        }

        if (!currentBody.toString().isBlank()) {
            sections.add(new SectionBlock(currentHeading, currentBody.toString().trim()));
        }

        return sections;
    }

    private boolean isSectionHeading(String trimmedLine) {
        if (trimmedLine.isEmpty() || trimmedLine.length() > 100) {
            return false;
        }
        // Avoid treating table rows or bullet items as headings
        if (trimmedLine.startsWith("-") || trimmedLine.startsWith("*") || trimmedLine.startsWith("[")) {
            return false;
        }
        return HEADING_LINE_PATTERN.matcher(trimmedLine).matches();
    }

    private String cleanHeading(String rawHeading) {
        return rawHeading.replaceAll("^#+\\s*", "").replaceAll(":$", "").trim();
    }

    private boolean exceedsLimit(String text) {
        return TokenUtils.estimateTokenCount(text) > chunkSize || countWords(text) > maxWords;
    }

    public static int countWords(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return text.trim().split("\\s+").length;
    }

    private List<String> splitTextRecursively(String text, List<String> availableSeparators) {
        List<String> finalChunks = new ArrayList<>();

        if (!exceedsLimit(text)) {
            if (!text.trim().isEmpty()) {
                finalChunks.add(text.trim());
            }
            return finalChunks;
        }

        // Find appropriate separator
        String chosenSeparator = "";
        List<String> nextSeparators = List.of();

        for (int i = 0; i < availableSeparators.size(); i++) {
            String sep = availableSeparators.get(i);
            if (sep.isEmpty() || text.contains(sep)) {
                chosenSeparator = sep;
                nextSeparators = availableSeparators.subList(i + 1, availableSeparators.size());
                break;
            }
        }

        List<String> splits = splitOnSeparator(text, chosenSeparator);
        List<String> goodSplits = new ArrayList<>();

        for (String split : splits) {
            if (!exceedsLimit(split)) {
                goodSplits.add(split);
            } else if (!nextSeparators.isEmpty()) {
                List<String> subChunks = splitTextRecursively(split, nextSeparators);
                goodSplits.addAll(subChunks);
            } else {
                goodSplits.addAll(hardCharacterSplit(split, chunkSize));
            }
        }

        return mergeSplits(goodSplits, chosenSeparator);
    }

    private List<String> splitOnSeparator(String text, String separator) {
        if (separator.isEmpty()) {
            List<String> chars = new ArrayList<>(text.length());
            for (char c : text.toCharArray()) {
                chars.add(String.valueOf(c));
            }
            return chars;
        }
        return List.of(text.split(Pattern.quote(separator)));
    }

    private List<String> mergeSplits(List<String> splits, String separator) {
        List<String> mergedChunks = new ArrayList<>();
        List<String> currentChunkParts = new ArrayList<>();
        int currentTokens = 0;
        int currentWords = 0;
        int wordOverlapLimit = Math.max(10, Math.min(maxWords / 5, chunkOverlap));

        for (String piece : splits) {
            if (piece.isBlank()) continue;
            int pieceTokens = TokenUtils.estimateTokenCount(piece);
            int pieceWords = countWords(piece);

            String candidateText = currentChunkParts.isEmpty()
                    ? piece
                    : String.join(separator, currentChunkParts) + separator + piece;

            if ((currentTokens + pieceTokens > chunkSize || countWords(candidateText) > maxWords)
                    && !currentChunkParts.isEmpty()) {
                String doc = String.join(separator, currentChunkParts).trim();
                if (!doc.isEmpty()) {
                    mergedChunks.add(doc);
                }

                // Handle overlap: retain trailing parts within token, word overlap, and maxWords limits
                while (!currentChunkParts.isEmpty()
                        && (currentTokens > chunkOverlap
                        || currentWords > wordOverlapLimit
                        || countWords(String.join(separator, currentChunkParts) + separator + piece) > maxWords)) {
                    String removed = currentChunkParts.remove(0);
                    currentTokens -= TokenUtils.estimateTokenCount(removed);
                    currentWords -= countWords(removed);
                }
            }

            currentChunkParts.add(piece);
            currentTokens += pieceTokens;
            currentWords += pieceWords;
        }

        if (!currentChunkParts.isEmpty()) {
            String doc = String.join(separator, currentChunkParts).trim();
            if (!doc.isEmpty()) {
                mergedChunks.add(doc);
            }
        }

        return mergedChunks;
    }

    private List<String> hardCharacterSplit(String text, int maxTokens) {
        int maxChars = TokenUtils.tokensToCharCount(maxTokens);
        List<String> chunks = new ArrayList<>();
        int start = 0;
        int step = Math.max(1, maxChars - TokenUtils.tokensToCharCount(chunkOverlap));

        while (start < text.length()) {
            int end = Math.min(start + maxChars, text.length());
            chunks.add(text.substring(start, end));
            start += step;
        }
        return chunks;
    }

    private String extractFirstHeading(String text) {
        if (text == null) return null;
        Matcher matcher = HEADING_PATTERN.matcher(text);
        if (matcher.find()) {
            return cleanHeading(matcher.group());
        }
        return null;
    }

    record SectionBlock(String heading, String content) {}
}

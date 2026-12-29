package com.yogesh.ragassistant.rag.chunking;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Classifies document chunks into structural section types on ingestion and reindexing
 * so non-normative sections (changelogs, footnotes, table of contents) cannot outrank
 * governing policy clauses when they reference the same exact policy codes.
 */
public enum SectionType {

    GOVERNING_CLAUSE(1.00),
    APPENDIX(0.85),
    FOOTNOTE(0.55),
    CHANGELOG(0.45),
    TOC(0.35);

    public static final String CLASSIFIER_VERSION = "v2.0";

    private static final Pattern CHANGELOG_PATTERN = Pattern.compile(
            "\\b(change\\s*log|revision\\s+history|version\\s+history|document\\s+history|release\\s+notes|amendment\\s+log)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TOC_PATTERN = Pattern.compile(
            "\\b(table\\s+of\\s+contents|contents)\\b|\\.{4,}\\s*\\d+",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern FOOTNOTE_PATTERN = Pattern.compile(
            "\\b(footnotes?|endnotes?|references|explanatory\\s+notes?)\\b|^\\s*(\\*|†|‡|\\[\\d+\\])\\s+",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE
    );
    private static final Pattern APPENDIX_PATTERN = Pattern.compile(
            "\\b(appendix|annex|exhibit|glossary)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private final double rankingMultiplier;

    SectionType(double rankingMultiplier) {
        this.rankingMultiplier = rankingMultiplier;
    }

    public double getRankingMultiplier() {
        return rankingMultiplier;
    }

    public static SectionType classify(String heading, String text) {
        String h = heading != null ? heading.trim() : "";
        String sample = text != null ? text.substring(0, Math.min(text.length(), 220)) : "";

        if (CHANGELOG_PATTERN.matcher(h).find() || CHANGELOG_PATTERN.matcher(sample).find()) {
            return CHANGELOG;
        }
        if (TOC_PATTERN.matcher(h).find() || TOC_PATTERN.matcher(sample).find()) {
            return TOC;
        }
        if (FOOTNOTE_PATTERN.matcher(h).find() || FOOTNOTE_PATTERN.matcher(sample).find()) {
            return FOOTNOTE;
        }
        if (APPENDIX_PATTERN.matcher(h).find()) {
            return APPENDIX;
        }
        return GOVERNING_CLAUSE;
    }

    public static SectionType fromStringOrDefault(String value) {
        if (value == null || value.isBlank()) {
            return GOVERNING_CLAUSE;
        }
        try {
            return SectionType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return GOVERNING_CLAUSE;
        }
    }
}

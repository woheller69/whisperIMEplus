package com.whisperonnx.asr;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PunctuationPostProcessor {
    private static final Pattern NEWLINE_PATTERN = Pattern.compile(
            "[ \\t]*\\b(?:new\\s+line|newline)\\b[,.!?;:]*[ \\t]*",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern QUESTION_MARK_PATTERN = Pattern.compile(
            "[,.;:!?\\s]*\\bquestion\\s+mark\\b[,.;:!?]*",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern EXCLAMATION_PATTERN = Pattern.compile(
            "[,.;:!?\\s]*\\bexclamation\\s+(?:mark|point)\\b[,.;:!?]*",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SEMICOLON_PATTERN = Pattern.compile(
            "[,.;:!?\\s]*\\bsemicolon\\b[,.;:!?]*",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern COMMA_PATTERN = Pattern.compile(
            "[,.;:!?\\s]*\\bcomma\\b[,.;:!?]*",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SPACE_AFTER_PUNCT_PATTERN = Pattern.compile(
            "([,;?!])([^\\s\\n\"')\\]])"
    );

    private static final Pattern CAPITALIZE_AFTER_PATTERN = Pattern.compile(
            "([?!\\n][ \\t\"']*)([a-z])"
    );

    private static final Pattern MULTI_SPACE_PATTERN = Pattern.compile("[ \\t]{2,}");

    public static String apply(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }

        String result = text;
        result = NEWLINE_PATTERN.matcher(result).replaceAll("\n");
        result = QUESTION_MARK_PATTERN.matcher(result).replaceAll("?");
        result = EXCLAMATION_PATTERN.matcher(result).replaceAll("!");
        result = SEMICOLON_PATTERN.matcher(result).replaceAll(";");
        result = COMMA_PATTERN.matcher(result).replaceAll(",");

        result = SPACE_AFTER_PUNCT_PATTERN.matcher(result).replaceAll("$1 $2");
        result = MULTI_SPACE_PATTERN.matcher(result).replaceAll(" ");
        result = result.replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n[ \\t]+", "\n");

        Matcher capMatcher = CAPITALIZE_AFTER_PATTERN.matcher(result);
        StringBuffer sb = new StringBuffer();
        while (capMatcher.find()) {
            capMatcher.appendReplacement(sb, Matcher.quoteReplacement(capMatcher.group(1) + capMatcher.group(2).toUpperCase()));
        }
        capMatcher.appendTail(sb);
        result = sb.toString();

        return result.replaceAll("^[ \\t]+|[ \\t]+$", "");
    }
}

package com.nullxoid.android.edge;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** The 512-token model configuration reserves 128 for output and space for chat template tokens.
 * Use a conservative UTF-8 byte budget without truncating the current message or a code point. */
final class PrivatePrompt {
    static final int MAX_BYTES = 320;
    final String text;
    final boolean omittedHistory;

    private PrivatePrompt(String text, boolean omittedHistory) {
        this.text = text;
        this.omittedHistory = omittedHistory;
    }

    static int bytes(String value) {
        byte[] encoded = value.getBytes(StandardCharsets.UTF_8);
        int count = encoded.length;
        java.util.Arrays.fill(encoded, (byte) 0);
        return count;
    }

    // Rows are ordered oldest first. The current user message is the last row.
    static PrivatePrompt build(List<String> roles, List<String> bodies, int total) {
        int last = bodies.size() - 1;
        if (last < 0 || roles.size() != bodies.size() || !"user".equals(roles.get(last))) {
            throw new IllegalArgumentException("Missing sent message");
        }
        String current = bodies.get(last);
        if (current.trim().isEmpty() || current.length() > 280 || bytes(current) > 280) {
            throw new IllegalArgumentException("Message exceeds the prompt budget");
        }
        if (last == 0) return new PrivatePrompt(current, total > 1);
        String prompt = "User: " + current + "\nAssistant:";
        int included = 1;
        boolean partial = false;
        int remaining = MAX_BYTES - bytes(prompt);
        for (int i = last - 1; i >= 0; i--) {
            String body = bodies.get(i);
            String label = "assistant".equals(roles.get(i)) ? "Assistant: " : "User: ";
            int bodyBudget = remaining - label.length() - 1;
            if (bodyBudget < 8) break;
            if (body.length() > bodyBudget || bytes(body) > bodyBudget) {
                int start = body.length();
                int left = bodyBudget - 3;
                while (start > 0) {
                    int cp = body.codePointBefore(start);
                    int width = cp <= 0x7F ? 1 : cp <= 0x7FF ? 2 : cp <= 0xFFFF ? 3 : 4;
                    if (width > left) break;
                    left -= width;
                    start -= Character.charCount(cp);
                }
                body = "…" + body.substring(start);
                partial = true;
            }
            String line = label + body + "\n";
            int length = bytes(line);
            remaining -= length;
            prompt = line + prompt;
            included++;
            if (partial) break;
        }
        return new PrivatePrompt(included == 1 ? current : prompt, partial || included < total);
    }
}

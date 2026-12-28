package ir.farsivoice;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Folds tinyasr events into the text of one dictation. */
final class Transcript {
    private final StringBuilder committed = new StringBuilder();
    private final StringBuilder partial = new StringBuilder();

    void apply(String events) throws JSONException {
        JSONArray a = new JSONArray(events);
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.getJSONObject(i);
            switch (e.getString("type")) {
                case "replace":
                    committed.setLength(0);
                    // fall through
                case "commit":
                    append(committed, e.getJSONArray("words"));
                    partial.setLength(0);
                    break;
                case "partial":
                    partial.setLength(0);
                    partial.append(committed);
                    append(partial, e.getJSONArray("open"));
                    append(partial, e.getJSONArray("tail"));
                    break;
                default:
                    break;
            }
        }
    }

    private static void append(StringBuilder to, JSONArray words) throws JSONException {
        for (int i = 0; i < words.length(); i++) {
            JSONObject w = words.getJSONObject(i);
            String text = w.getString("text");
            boolean space = to.length() > 0 && !w.optBoolean("join")
                    && !Character.isWhitespace(to.charAt(to.length() - 1));
            if (space) to.append(' ');
            to.append(text);
        }
    }

    String text() {
        return partial.length() > 0 ? partial.toString() : committed.toString();
    }
}

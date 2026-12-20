package ru.miacomsoft.sonar_gui.backend;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/**
 * Модель issue SonarQube.
 * Копия ru.miacomsoft.sonar.Issue без каких-либо изменений
 * (все импорты локализованы в backend-пакете).
 *
 * ДОБАВЛЕНО:
 *   - lastStatus      — последний статус (из changelog, fallback = status)
 *   - lastStatusDate  — дата установки последнего статуса (ISO)
 *   - lastTagsDate    — дата последнего изменения тегов (ISO)
 *   - lastCommentDate — дата последнего комментария (ISO)
 */
public class Issue {

    public static class Impact {
        public String softwareQuality;
        public String severity;

        public Impact() {}
        public Impact(String softwareQuality, String severity) {
            this.softwareQuality = softwareQuality;
            this.severity = severity;
        }
    }

    public static class TextRange {
        public int startLine;
        public int endLine;
        public int startOffset;
        public int endOffset;
    }

    public static class Comment {
        public String key;
        public String login;
        public String htmlText;
        public String markdown;
        public String createdAt;
    }

    public String key;
    public String rule;
    public String ruleName;
    public String severity;
    public String impactSeverity;
    public String component;
    public int line;
    public String message;
    public String status;
    public String resolution;
    public String issueStatus;
    public String effort;
    public String type;
    public String author;
    public String creationDate;
    public String updateDate;
    public int flowsCount;
    public List<String> tags = new ArrayList<>();
    public List<String> transitions = new ArrayList<>();
    public List<Impact> impacts = new ArrayList<>();
    public List<Comment> comments = new ArrayList<>();
    public TextRange textRange;

    public List<String> snippet = new ArrayList<>();

    // ==== НОВЫЕ ПОЛЯ ====
    public String lastStatus      = "";
    public String lastStatusDate  = "";
    public String lastTagsDate    = "";
    public String lastCommentDate = "";

    public static Issue from(JSONObject o, String projectKey) {
        Issue i = new Issue();
        i.key = o.optString("key");
        i.rule = o.optString("rule");
        i.severity = o.optString("severity");
        i.component = o.optString("component");
        if (projectKey != null && i.component.startsWith(projectKey + ":")) {
            i.component = i.component.substring(projectKey.length() + 1);
        }
        i.line = o.optInt("line", -1);
        i.message = o.optString("message");
        i.status = o.optString("status");
        i.resolution = o.optString("resolution");
        i.issueStatus = o.optString("issueStatus");
        i.effort = o.optString("effort");
        i.type = o.optString("type");
        i.author = o.optString("author");
        i.creationDate = o.optString("creationDate");
        i.updateDate = o.optString("updateDate");

        JSONObject tr = o.optJSONObject("textRange");
        if (tr != null) {
            i.textRange = new TextRange();
            i.textRange.startLine = tr.optInt("startLine");
            i.textRange.endLine = tr.optInt("endLine");
            i.textRange.startOffset = tr.optInt("startOffset");
            i.textRange.endOffset = tr.optInt("endOffset");
        }

        JSONArray impacts = o.optJSONArray("impacts");
        if (impacts != null) {
            for (int k = 0; k < impacts.length(); k++) {
                JSONObject im = impacts.getJSONObject(k);
                i.impacts.add(new Impact(
                        im.optString("softwareQuality", ""),
                        im.optString("severity", "")
                ));
            }
        }
        if (!i.impacts.isEmpty()) i.impactSeverity = i.impacts.get(0).severity;

        JSONArray commentsArr = o.optJSONArray("comments");
        if (commentsArr != null) {
            for (int c = 0; c < commentsArr.length(); c++) {
                JSONObject co = commentsArr.getJSONObject(c);
                Comment cm = new Comment();
                cm.key = co.optString("key");
                cm.login = co.optString("login");
                cm.htmlText = co.optString("htmlText");
                cm.markdown = co.optString("markdown");
                cm.createdAt = co.optString("createdAt");
                i.comments.add(cm);
            }
        }

        JSONArray flows = o.optJSONArray("flows");
        if (flows != null) i.flowsCount = flows.length();

        JSONArray tags = o.optJSONArray("tags");
        if (tags != null) {
            for (int t = 0; t < tags.length(); t++) i.tags.add(tags.getString(t));
        }
        JSONArray trans = o.optJSONArray("transitions");
        if (trans != null) {
            for (int t = 0; t < trans.length(); t++) i.transitions.add(trans.getString(t));
        }

        // ==== РАСЧЁТ ДАТЫ ПОСЛЕДНЕГО КОММЕНТАРИЯ ====
        i.lastCommentDate = computeLastCommentDate(i.comments);

        // По умолчанию: последний статус = текущий
        i.lastStatus = i.status != null ? i.status : "";
        i.lastStatusDate = i.updateDate != null ? i.updateDate : "";
        i.lastTagsDate   = i.updateDate != null ? i.updateDate : "";

        return i;
    }

    /**
     * Применяет changelog к issue: вычисляет даты последнего изменения статуса
     * и тегов, а также последний статус.
     */
    public void applyChangelog(JSONArray changelog) {
        if (changelog == null) return;

        String bestStatusDate = "";
        String bestStatus     = "";
        String bestTagsDate   = "";

        for (int i = 0; i < changelog.length(); i++) {
            JSONObject entry = changelog.optJSONObject(i);
            if (entry == null) continue;
            String date = entry.optString("creationDate", "");
            JSONArray diffs = entry.optJSONArray("diffs");
            if (diffs == null) continue;

            for (int j = 0; j < diffs.length(); j++) {
                JSONObject d = diffs.optJSONObject(j);
                if (d == null) continue;
                String key = d.optString("key", "");
                String newVal = d.optString("newValue", "");

                if ("status".equalsIgnoreCase(key) || "issueStatus".equalsIgnoreCase(key)) {
                    if (date.compareTo(bestStatusDate) > 0) {
                        bestStatusDate = date;
                        if (newVal != null && !newVal.isBlank()) {
                            bestStatus = newVal;
                        }
                    }
                } else if ("tags".equalsIgnoreCase(key)) {
                    if (date.compareTo(bestTagsDate) > 0) {
                        bestTagsDate = date;
                    }
                }
            }
        }

        if (!bestStatusDate.isEmpty()) {
            this.lastStatusDate = bestStatusDate;
            if (!bestStatus.isEmpty()) this.lastStatus = bestStatus;
        }
        if (!bestTagsDate.isEmpty()) {
            this.lastTagsDate = bestTagsDate;
        }
    }

    private static String computeLastCommentDate(List<Comment> comments) {
        if (comments == null || comments.isEmpty()) return "";
        String max = "";
        for (Comment c : comments) {
            if (c.createdAt != null && c.createdAt.compareTo(max) > 0) {
                max = c.createdAt;
            }
        }
        return max;
    }

    /**
     * Форматирует ISO-дату в "dd.MM.yyyy HH:mm:ss".
     * Если строка пустая/невалидная — возвращает её как есть (или "").
     */
    public static String formatDate(String iso) {
        if (iso == null || iso.isBlank()) return "";
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ");
            SimpleDateFormat out = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");
            out.setTimeZone(TimeZone.getDefault());
            Date d = in.parse(iso);
            return d != null ? out.format(d) : iso;
        } catch (Exception e) {
            try {
                SimpleDateFormat in2 = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ");
                SimpleDateFormat out = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");
                out.setTimeZone(TimeZone.getDefault());
                Date d = in2.parse(iso);
                return d != null ? out.format(d) : iso;
            } catch (Exception e2) {
                return iso;
            }
        }
    }

    public boolean matches(String sev, String qual) {
        boolean sevAll = sev == null || sev.isEmpty() || "ALL".equals(sev);
        boolean qualAll = qual == null || qual.isEmpty() || "ALL".equals(qual);
        if (sevAll && qualAll) return true;

        if (impacts.isEmpty()) {
            if (!sevAll && severity != null && !severity.isEmpty() && !severity.equals(sev)) return false;
            return true;
        }

        for (Impact im : impacts) {
            boolean sOk = sevAll || sev.equals(im.severity);
            boolean qOk = qualAll || qual.equals(im.softwareQuality);
            if (sOk && qOk) return true;
        }
        return false;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        o.put("key", key);
        o.put("rule", rule);
        o.put("ruleName", ruleName != null ? ruleName : "");
        o.put("severity", severity != null ? severity : "");
        o.put("impactSeverity", impactSeverity != null ? impactSeverity : "");
        o.put("component", component);
        o.put("line", line);
        o.put("message", message);
        o.put("status", status != null ? status : "");
        o.put("resolution", resolution != null ? resolution : "");
        o.put("issueStatus", issueStatus != null ? issueStatus : "");
        o.put("effort", effort != null ? effort : "");
        o.put("type", type != null ? type : "");
        o.put("author", author != null ? author : "");
        o.put("creationDate", creationDate != null ? creationDate : "");
        o.put("updateDate", updateDate != null ? updateDate : "");
        o.put("flowsCount", flowsCount);
        o.put("tags", new JSONArray(tags));
        o.put("transitions", new JSONArray(transitions));

        // ==== НОВЫЕ ПОЛЯ В JSON ====
        o.put("lastStatus", lastStatus != null ? lastStatus : "");
        o.put("lastStatusDate", lastStatusDate != null ? lastStatusDate : "");
        o.put("lastTagsDate", lastTagsDate != null ? lastTagsDate : "");
        o.put("lastCommentDate", lastCommentDate != null ? lastCommentDate : "");

        JSONArray commentsArr = new JSONArray();
        for (Comment cm : comments) {
            JSONObject co = new JSONObject();
            co.put("key", cm.key);
            co.put("login", cm.login);
            co.put("htmlText", cm.htmlText);
            co.put("markdown", cm.markdown);
            co.put("createdAt", cm.createdAt);
            commentsArr.put(co);
        }
        o.put("comments", commentsArr);

        JSONArray impactsArr = new JSONArray();
        for (Impact im : impacts) {
            JSONObject imo = new JSONObject();
            imo.put("softwareQuality", im.softwareQuality);
            imo.put("severity", im.severity);
            impactsArr.put(imo);
        }
        o.put("impacts", impactsArr);
        return o;
    }

    public String url(String host, String projectKey) {
        return url("https", host, projectKey);
    }

    public String url(String scheme, String host, String projectKey) {
        return scheme + "://" + host + "/project/issues?id=" + projectKey
                + "&issues=" + key + "&open=" + key;
    }

    @Override
    public String toString() {
        return String.format("%-40s %-12s %s", component + ":" + line, rule, message);
    }
}
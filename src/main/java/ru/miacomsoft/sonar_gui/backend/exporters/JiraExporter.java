package ru.miacomsoft.sonar_gui.backend.exporters;

import ru.miacomsoft.sonar_gui.backend.Issue;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class JiraExporter {

    public static String exportSingle(Issue issue, String projectName, String host) {
        String link = "https://" + host + "/project/issues?id="
                + urlEnc(projectName) + "&open=" + urlEnc(issue.key);
        String sourceLink = "https://" + host + "/code?id="
                + urlEnc(projectName) + "&selected="
                + urlEnc(projectName + ":" + issue.component);
        String tagsStr = (issue.tags == null || issue.tags.isEmpty())
                ? "нет" : String.join(", ", issue.tags);
        String lastComment = getLastComment(issue);

        String lastStatus = (issue.lastStatus != null && !issue.lastStatus.isBlank())
                ? issue.lastStatus : (issue.status == null ? "" : issue.status);
        String lastStatusDate = Issue.formatDate(issue.lastStatusDate);
        String lastCommentDate = Issue.formatDate(issue.lastCommentDate);
        String lastTagsDate = Issue.formatDate(issue.lastTagsDate);

        StringBuilder sb = new StringBuilder();
        sb.append("h4. ").append(issue.key).append("\n");
        sb.append("*Ссылка на ошибку:* [Открыть|").append(link).append("]\n");
        sb.append("*Ссылка на исходник:* [Открыть|").append(sourceLink).append("]\n");
        sb.append("*Правило:* ").append(issue.rule).append("\n");
        sb.append("*Файл:* ").append(issue.component).append(":").append(issue.line).append("\n");
        sb.append("*Теги:* ").append(tagsStr).append("\n");
        sb.append("*Сообщение:* ").append(issue.message).append("\n");

        sb.append("*Последний статус:* ").append(lastStatus);
        if (!lastStatusDate.isEmpty()) sb.append(" (").append(lastStatusDate).append(")");
        sb.append("\n");

        sb.append("*Дата последнего комментария:* ")
                .append(lastCommentDate.isEmpty() ? "нет" : lastCommentDate).append("\n");
        sb.append("*Дата последнего изменения тегов:* ")
                .append(lastTagsDate.isEmpty() ? "нет" : lastTagsDate).append("\n");

        sb.append("*Последний комментарий:* ").append(lastComment).append("\n");
        sb.append("{code}\n").append("// Код доступен по ссылке на исходник\n").append("{code}\n\n");
        return sb.toString();
    }

    private static String getLastComment(Issue issue) {
        if (issue.comments == null || issue.comments.isEmpty()) return "нет";
        Issue.Comment latest = null;
        for (Issue.Comment c : issue.comments) {
            if (latest == null || String.valueOf(c.createdAt)
                    .compareTo(String.valueOf(latest.createdAt)) > 0) {
                latest = c;
            }
        }
        if (latest == null) return "нет";
        if (latest.markdown != null && !latest.markdown.isEmpty()) return latest.markdown;
        return latest.htmlText != null ? latest.htmlText : "нет";
    }

    private static String urlEnc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }
}
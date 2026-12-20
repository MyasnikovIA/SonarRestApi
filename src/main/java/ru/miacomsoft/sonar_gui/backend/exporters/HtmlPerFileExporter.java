package ru.miacomsoft.sonar_gui.backend.exporters;

import ru.miacomsoft.sonar_gui.backend.Issue;
import ru.miacomsoft.sonar_gui.backend.TeamMapping;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class HtmlPerFileExporter {

    public static final String MANIFEST_NAME = "!files.csv";

    @FunctionalInterface
    public interface ProgressCallback {
        void onProgress(int current, int total, String message);
    }

    private HtmlPerFileExporter() {}

    public static int writeZip(Path target,
                               Map<String, List<Issue>> issuesByFile,
                               Map<String, List<String>> issueSnippets,
                               String projectName, String host,
                               boolean useTeams, TeamMapping mapping) throws IOException {
        return writeZip(target, issuesByFile, issueSnippets, projectName, host,
                useTeams, mapping, null);
    }

    public static int writeZip(Path target,
                               Map<String, List<Issue>> issuesByFile,
                               Map<String, List<String>> issueSnippets,
                               String projectName, String host,
                               boolean useTeams, TeamMapping mapping,
                               Map<String, String> fullSources) throws IOException {
        try (OutputStream fos = new BufferedOutputStream(Files.newOutputStream(target));
             ZipOutputStream zos = new ZipOutputStream(fos, StandardCharsets.UTF_8)) {
            zos.setLevel(6);
            int written = 0;
            StringBuilder manifest = new StringBuilder(1024);
            manifest.append(projectName != null ? projectName : "").append('\n');

            for (Map.Entry<String, List<Issue>> e : issuesByFile.entrySet()) {
                String fileName = e.getKey();
                List<Issue> issues = e.getValue();
                String fullSource = (fullSources != null) ? fullSources.get(fileName) : null;

                String html = formatHtmlFile(issues, issueSnippets, projectName, host, fileName, fullSource);
                String entryName = makeEntryName(fileName, useTeams, mapping);

                zos.putNextEntry(new ZipEntry(entryName));
                zos.write(html.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                written++;

                String sonarLink = buildSonarLink(projectName, host, fileName, issues);
                manifest.append(fileName).append(';')
                        .append(entryName).append(';')
                        .append(sonarLink).append('\n');
            }

            zos.putNextEntry(new ZipEntry(MANIFEST_NAME));
            zos.write(manifest.toString().getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            return written;
        }
    }

    public static int writeDirectory(Path targetDir,
                                     Map<String, List<Issue>> issuesByFile,
                                     Map<String, List<String>> issueSnippets,
                                     String projectName, String host,
                                     boolean useTeams, TeamMapping mapping,
                                     ProgressCallback progress) throws IOException {
        return writeDirectory(targetDir, issuesByFile, issueSnippets, projectName, host,
                useTeams, mapping, progress, null);
    }

    public static int writeDirectory(Path targetDir,
                                     Map<String, List<Issue>> issuesByFile,
                                     Map<String, List<String>> issueSnippets,
                                     String projectName, String host,
                                     boolean useTeams, TeamMapping mapping,
                                     ProgressCallback progress,
                                     Map<String, String> fullSources) throws IOException {
        Files.createDirectories(targetDir);
        int total = issuesByFile.size();
        int current = 0;
        StringBuilder manifest = new StringBuilder(1024);
        manifest.append(projectName != null ? projectName : "").append('\n');

        for (Map.Entry<String, List<Issue>> e : issuesByFile.entrySet()) {
            current++;
            String fileName = e.getKey();
            List<Issue> issues = e.getValue();
            String fullSource = (fullSources != null) ? fullSources.get(fileName) : null;

            String html = formatHtmlFile(issues, issueSnippets, projectName, host, fileName, fullSource);
            String entryName = makeEntryName(fileName, useTeams, mapping);
            Path filePath = targetDir.resolve(entryName);

            try {
                Files.writeString(filePath, html, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                throw new IOException("Не удалось сохранить файл " + entryName + ": " + ex.getMessage(), ex);
            }

            String sonarLink = buildSonarLink(projectName, host, fileName, issues);
            manifest.append(fileName).append(';')
                    .append(entryName).append(';')
                    .append(sonarLink).append('\n');

            if (progress != null) {
                progress.onProgress(current, total, "Сохранение HTML: " + current + "/" + total);
            }
        }

        Files.writeString(targetDir.resolve(MANIFEST_NAME), manifest.toString(), StandardCharsets.UTF_8);
        return current;
    }

    private static String buildSonarLink(String projectName, String host,
                                         String fileName, List<Issue> issues) {
        String base = "https://" + host + "/project/issues?id=" + urlEnc(projectName);
        if (issues != null && !issues.isEmpty()) {
            Issue first = issues.get(0);
            if (first != null && first.key != null && !first.key.isEmpty()) {
                return base + "&open=" + urlEnc(first.key);
            }
        }
        return base + "&files=" + urlEnc(fileName);
    }

    private static String makeEntryName(String component, boolean useTeams, TeamMapping mapping) {
        String cleanPath = component;
        if (cleanPath.contains(":")) cleanPath = cleanPath.substring(cleanPath.indexOf(':') + 1);
        // Сохраняем кириллицу и другие буквы Unicode.
        String safePath = cleanPath.replaceAll("[\\\\/]", "_")
                .replaceAll("[^\\p{L}\\p{N}._-]", "_");
        if (safePath.isEmpty()) safePath = "unknown";
        if (safePath.length() > 100) safePath = safePath.substring(safePath.length() - 100);

        if (useTeams && mapping != null) {
            TeamMapping.FileInfo info = mapping.findInfo(component);
            if (info != null && !info.isEmpty()) {
                StringBuilder prefix = new StringBuilder();
                if (info.hasTeam()) prefix.append("(").append(sanitize(info.team)).append(")");
                if (info.hasComponent()) prefix.append("[").append(sanitize(info.component)).append("]");
                prefix.append("_");
                String result = prefix + safePath + ".html";
                if (result.length() > 150) {
                    result = result.substring(0, 145) + ".html";
                }
                return result;
            }
        }
        return safePath + ".html";
    }

    private static String sanitize(String s) {
        if (s == null || s.isEmpty()) return "unknown";
        // Сохраняем кириллицу: \p{L} — любая буква, \p{N} — цифра.
        String out = s.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        return out.isEmpty() ? "unknown" : out;
    }

    public static String formatHtmlFile(List<Issue> issues,
                                        Map<String, List<String>> issueSnippets,
                                        String projectName, String host, String fileName) {
        return formatHtmlFile(issues, issueSnippets, projectName, host, fileName, null);
    }

    public static String formatHtmlFile(List<Issue> issues,
                                        Map<String, List<String>> issueSnippets,
                                        String projectName, String host, String fileName,
                                        String fullSource) {
        String now = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss").format(new Date());
        StringBuilder html = new StringBuilder(4096);

        html.append("<!DOCTYPE html>\n<html lang=\"ru\">\n<head>\n<meta charset=\"UTF-8\">\n");
        html.append("<title>Отчет: ").append(escapeHtml(projectName)).append(" - ")
                .append(escapeHtml(fileName)).append("</title>\n");
        html.append("<style>\n");
        html.append("body{font-family:system-ui,sans-serif;max-width:1000px;margin:0 auto;padding:20px;background:#fafbfc;color:#172b4d;}\n");
        html.append("h1,h2{color:#0052cc;}\n");
        html.append(".issue{border:1px solid #dfe1e6;border-radius:4px;background:#fff;padding:16px;margin-bottom:16px;}\n");
        html.append("details{margin-top:12px;border:1px solid #dfe1e6;border-radius:4px;background:#f4f5f7;}\n");
        html.append("summary{cursor:pointer;padding:8px 12px;font-weight:600;}\n");
        html.append("pre{margin:0;padding:12px;background:#fff;overflow-x:auto;font-family:monospace;font-size:13px;white-space:pre-wrap;}\n");
        html.append("mark.sonar-issue-mark{background-color:rgba(248,81,73,0.25);border-bottom:2px solid #f85149;}\n");
        html.append("</style>\n</head>\n<body>\n");
        html.append("<h1>Проект: ").append(escapeHtml(projectName)).append("</h1>\n");
        html.append("<h2>Файл: ").append(escapeHtml(fileName)).append("</h2>\n");
        html.append("<p><em>Сгенерировано: ").append(now)
                .append(" &middot; Всего issues: ").append(issues.size()).append("</em></p>\n<hr/>\n");

        for (Issue it : issues) {
            String link = "https://" + host + "/project/issues?id=" + urlEnc(projectName)
                    + "&open=" + urlEnc(it.key);
            String fullComponentKey = projectName + ":" + it.component;
            String sourceLink = "https://" + host + "/code?id=" + urlEnc(projectName)
                    + "&selected=" + urlEnc(fullComponentKey);
            String ruleName = (it.ruleName != null && !it.ruleName.isEmpty())
                    ? " — " + it.ruleName : "";
            String tagsStr = (it.tags == null || it.tags.isEmpty())
                    ? "нет" : String.join(", ", it.tags);
            String lastComment = getLastComment(it);

            String lastStatus = (it.lastStatus != null && !it.lastStatus.isBlank())
                    ? it.lastStatus : (it.status == null ? "" : it.status);
            String lastStatusDate = Issue.formatDate(it.lastStatusDate);
            String lastCommentDate = Issue.formatDate(it.lastCommentDate);
            String lastTagsDate = Issue.formatDate(it.lastTagsDate);

            html.append("<div class=\"issue\">\n");
            html.append("<p><strong>Идентификатор ошибки:</strong> ").append(escapeHtml(it.key));
            if (it.line > 0) html.append(" (Строка: ").append(it.line).append(")");
            html.append("</p>\n");
            html.append("<p><strong>Ссылка на ошибку:</strong> <a href=\"").append(escapeHtml(link))
                    .append("\" target=\"_blank\">").append(escapeHtml(link)).append("</a></p>\n");
            html.append("<p><strong>Ссылка на исходник:</strong> <a href=\"")
                    .append(escapeHtml(sourceLink)).append("\" target=\"_blank\">")
                    .append(escapeHtml(fullComponentKey)).append("</a></p>\n");
            html.append("<p><strong>Правило:</strong> ").append(escapeHtml(it.rule))
                    .append(escapeHtml(ruleName)).append("</p>\n");
            html.append("<p><strong>Теги:</strong> ").append(escapeHtml(tagsStr)).append("</p>\n");
            html.append("<p><strong>Сообщение:</strong> ").append(escapeHtml(it.message)).append("</p>\n");

            html.append("<p><strong>Последний статус:</strong> ").append(escapeHtml(lastStatus));
            if (!lastStatusDate.isEmpty())
                html.append(" (").append(escapeHtml(lastStatusDate)).append(")");
            html.append("</p>\n");

            html.append("<p><strong>Дата последнего комментария:</strong> ")
                    .append(escapeHtml(lastCommentDate.isEmpty() ? "нет" : lastCommentDate))
                    .append("</p>\n");
            html.append("<p><strong>Дата последнего изменения тегов:</strong> ")
                    .append(escapeHtml(lastTagsDate.isEmpty() ? "нет" : lastTagsDate))
                    .append("</p>\n");

            html.append("<p><strong>Последний комментарий:</strong> ")
                    .append(escapeHtml(lastComment)).append("</p>\n");

            List<String> snippet = (issueSnippets != null) ? issueSnippets.get(it.key) : null;
            if (snippet != null && !snippet.isEmpty()) {
                html.append("<details>\n<summary>Показать фрагмент кода</summary>\n<pre><code>");
                for (int i = 0; i < snippet.size(); i++) {
                    if (i > 0) html.append('\n');
                    html.append(renderSnippetLine(snippet.get(i)));
                }
                html.append("</code></pre>\n</details>\n");
            }
            html.append("</div>\n");
        }

        // Полный исходник файла в свёрнутом блоке (для отчёта 5)
        if (fullSource != null && !fullSource.isEmpty()) {
            html.append("<div class=\"issue\" style=\"background:#f4f5f7;\">\n");
            html.append("<details>\n<summary>Показать полный исходный код файла</summary>\n<pre><code>");
            html.append(escapeHtml(fullSource));
            html.append("</code></pre>\n</details>\n");
            html.append("</div>\n");
        }

        html.append("</body>\n</html>\n");
        return html.toString();
    }

    private static String renderSnippetLine(String line) {
        if (line == null) return "";
        String result = escapeHtml(line)
                .replace("§HL_START§", "<mark class=\"sonar-issue-mark\">")
                .replace("§HL_END§", "</mark>");
        return result.replace("<mark class=\"sonar-issue-mark\"></mark>", "");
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

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String urlEnc(String s) {
        try { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
        catch (Exception e) { return s; }
    }
}
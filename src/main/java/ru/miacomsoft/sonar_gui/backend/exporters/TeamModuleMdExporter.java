package ru.miacomsoft.sonar_gui.backend.exporters;

import ru.miacomsoft.sonar_gui.backend.Issue;
import ru.miacomsoft.sonar_gui.backend.SonarIssuesApi;
import ru.miacomsoft.sonar_gui.backend.TeamMapping;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class TeamModuleMdExporter {

    @FunctionalInterface
    public interface ProgressCallback {
        void onProgress(int current, int total, String message);
    }

    public static int writeZip(Path zipPath, Map<String, List<Issue>> issuesByFile,
                               SonarIssuesApi api, String project, String host,
                               TeamMapping mapping) throws Exception {
        int count = 0;
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipPath))) {
            for (Map.Entry<String, List<Issue>> entry : issuesByFile.entrySet()) {
                String file = entry.getKey();
                List<Issue> issues = entry.getValue();

                String fullSource = "";
                try { fullSource = api.fetchFullSource(project + ":" + file); }
                catch (Exception ignored) {}

                String md = buildMd(file, issues, fullSource, project, host);

                String finalName = buildSafeFileName(file, mapping);
                zos.putNextEntry(new ZipEntry(finalName));
                zos.write(md.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                count++;
            }
        }
        return count;
    }

    public static int writeDirectory(Path targetDir, Map<String, List<Issue>> issuesByFile,
                                     SonarIssuesApi api, String project, String host,
                                     TeamMapping mapping, ProgressCallback progress) throws Exception {
        Files.createDirectories(targetDir);
        int total = issuesByFile.size();
        int current = 0;

        for (Map.Entry<String, List<Issue>> entry : issuesByFile.entrySet()) {
            current++;
            String file = entry.getKey();
            List<Issue> issues = entry.getValue();

            String fullSource = "";
            try { fullSource = api.fetchFullSource(project + ":" + file); }
            catch (Exception ignored) {}

            String md = buildMd(file, issues, fullSource, project, host);
            String finalName = buildSafeFileName(file, mapping);
            Path filePath = targetDir.resolve(finalName);

            try {
                Files.writeString(filePath, md, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IOException("Не удалось сохранить файл " + finalName + ": " + e.getMessage(), e);
            }

            if (progress != null) {
                progress.onProgress(current, total, "Сохранение MD: " + current + "/" + total);
            }
        }
        return current;
    }

    private static String buildSafeFileName(String file, TeamMapping mapping) {
        String safeName = makeFileName(file);
        String prefix = "";
        if (mapping != null) {
            TeamMapping.FileInfo info = mapping.findInfo(file);
            if (info != null && !info.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                if (info.hasTeam()) sb.append("(").append(strictSanitize(info.team)).append(")");
                if (info.hasComponent()) sb.append("[").append(strictSanitize(info.component)).append("]");
                if (sb.length() > 0) prefix = sb.append("_").toString();
            }
        }

        String finalName = prefix + safeName + ".md";
        if (finalName.length() > 150) {
            finalName = finalName.substring(0, 146) + ".md";
        }
        return finalName;
    }

    private static String buildMd(String file, List<Issue> issues, String fullSource,
                                  String project, String host) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(file).append("\n\n");
        sb.append("Всего issues: ").append(issues.size()).append("\n\n");

        for (Issue it : issues) {
            String issueLink = "https://" + host + "/project/issues?id=" + urlEnc(project)
                    + "&open=" + urlEnc(it.key);
            String sourceLink = "https://" + host + "/code?id=" + urlEnc(project)
                    + "&selected=" + urlEnc(project + ":" + it.component);
            String tagsStr = (it.tags == null || it.tags.isEmpty()) ? "нет" : String.join(", ", it.tags);
            String lastComment = getLastComment(it);

            String lastStatus = (it.lastStatus != null && !it.lastStatus.isBlank())
                    ? it.lastStatus : (it.status == null ? "" : it.status);
            String lastStatusDate = Issue.formatDate(it.lastStatusDate);
            String lastCommentDate = Issue.formatDate(it.lastCommentDate);
            String lastTagsDate = Issue.formatDate(it.lastTagsDate);

            sb.append("## ").append(it.key);
            if (it.line > 0) sb.append(" · L").append(it.line);
            sb.append("\n\n");
            sb.append("- **Ссылка на ошибку:** ").append(issueLink).append("\n");
            sb.append("- **Ссылка на исходник:** ").append(sourceLink).append("\n");
            sb.append("- **Правило:** ").append(it.rule);
            if (it.ruleName != null && !it.ruleName.isEmpty())
                sb.append(" — ").append(it.ruleName);
            sb.append("\n");
            sb.append("- **Severity:** ").append(
                    it.impactSeverity != null && !it.impactSeverity.isEmpty()
                            ? it.impactSeverity : it.severity).append("\n");
            sb.append("- **Status:** ").append(it.status).append("\n");
            sb.append("- **Теги:** ").append(tagsStr).append("\n");
            sb.append("- **Сообщение:** ").append(it.message).append("\n");

            sb.append("- **Последний статус:** ").append(lastStatus);
            if (!lastStatusDate.isEmpty()) sb.append(" (").append(lastStatusDate).append(")");
            sb.append("\n");

            sb.append("- **Дата последнего комментария:** ")
                    .append(lastCommentDate.isEmpty() ? "нет" : lastCommentDate).append("\n");
            sb.append("- **Дата последнего изменения тегов:** ")
                    .append(lastTagsDate.isEmpty() ? "нет" : lastTagsDate).append("\n");

            sb.append("- **Последний комментарий:** ").append(lastComment).append("\n\n");
        }

        if (fullSource != null && !fullSource.isEmpty()) {
            sb.append("## Полный листинг\n\n```\n").append(fullSource).append("\n```\n");
        }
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

    private static String makeFileName(String path) {
        String clean = path;
        if (clean.contains(":")) clean = clean.substring(clean.indexOf(':') + 1);
        String safe = clean.replaceAll("[\\\\/]", "_").replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.length() > 100) {
            safe = safe.substring(safe.length() - 100);
        }
        return safe.isEmpty() ? "unknown" : safe;
    }

    private static String strictSanitize(String s) {
        if (s == null || s.isEmpty()) return "unknown";
        // Сохраняем кириллицу и любые буквы/цифры Unicode.
        String out = s.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        return out.isEmpty() ? "unknown" : out;
    }

    private static String urlEnc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8); }
        catch (Exception e) { return s == null ? "" : s; }
    }
}
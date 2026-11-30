package ru.miacomsoft.sonar_gui.common.dialogs;

import org.json.JSONArray;
import org.json.JSONObject;
import ru.miacomsoft.sonar_gui.backend.Issue;
import ru.miacomsoft.sonar_gui.backend.SonarIssuesApi;
import ru.miacomsoft.sonar_gui.common.GuiContext;
import ru.miacomsoft.sonar_gui.common.GuiStyle;
import ru.miacomsoft.sonar_gui.common.UiHelpers;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

public class IssueHistoryDialog extends JDialog {

    private final GuiContext ctx;
    private final String issueKey;
    private final JTextArea historyArea = new JTextArea();
    private final JButton saveBtn;

    public IssueHistoryDialog(GuiContext ctx, String issueKey) {
        super((Frame) null, "История изменений: " + issueKey, true);
        this.ctx = ctx;
        this.issueKey = issueKey;

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(800, 600);
        setLocationRelativeTo(getOwner());

        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(GuiStyle.BG);
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        setContentPane(root);

        JLabel header = new JLabel("История изменений по ошибке " + issueKey);
        header.setForeground(GuiStyle.ACCENT);
        header.setFont(GuiStyle.FONT_TITLE);
        root.add(header, BorderLayout.NORTH);

        historyArea.setEditable(false);
        historyArea.setFont(GuiStyle.FONT_MONO);
        historyArea.setBackground(GuiStyle.BG2);
        historyArea.setForeground(GuiStyle.TEXT);
        historyArea.setText("Загрузка истории...");

        JScrollPane scroll = new JScrollPane(historyArea);
        scroll.setBorder(BorderFactory.createLineBorder(GuiStyle.BORDER));
        root.add(scroll, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footer.setOpaque(false);

        saveBtn = UiHelpers.primaryButton("💾 Сохранить в файл");
        saveBtn.setEnabled(false);
        saveBtn.addActionListener(e -> saveToFile());
        footer.add(saveBtn);

        JButton closeBtn = UiHelpers.secondaryButton("Закрыть");
        closeBtn.addActionListener(e -> dispose());
        footer.add(closeBtn);

        root.add(footer, BorderLayout.SOUTH);

        loadHistory();
    }

    private void loadHistory() {
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                SonarIssuesApi api = ctx.state().newApi(ctx.getProject());

                // 1. Загружаем историю изменений (логи)
                JSONArray changelog = api.fetchChangelog(issueKey);

                // 2. Загружаем саму ошибку, чтобы достать комментарии
                Issue issue = api.fetchIssue(issueKey);

                return formatHistory(changelog, issue);
            }

            @Override protected void done() {
                try {
                    String result = get();
                    historyArea.setText(result);
                    historyArea.setCaretPosition(0);
                    saveBtn.setEnabled(true);
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    historyArea.setText("Ошибка загрузки истории:\n" + cause.getMessage());
                }
            }
        }.execute();
    }

    private String formatHistory(JSONArray changelog, Issue issue) {
        if ((changelog == null || changelog.length() == 0) &&
                (issue == null || issue.comments.isEmpty())) {
            return "История изменений пуста.";
        }

        // 1. Собираем все события в один список
        List<JSONObject> entries = new ArrayList<>();

        // Добавляем изменения из changelog
        if (changelog != null) {
            for (int i = 0; i < changelog.length(); i++) {
                entries.add(changelog.getJSONObject(i));
            }
        }

        // Добавляем комментарии как синтетические события changelog
        if (issue != null && issue.comments != null) {
            for (Issue.Comment c : issue.comments) {
                JSONObject commentEntry = new JSONObject();
                commentEntry.put("creationDate", c.createdAt);
                commentEntry.put("userName", c.login != null ? c.login : "Неизвестно");

                JSONArray diffs = new JSONArray();
                JSONObject diff = new JSONObject();
                diff.put("key", "comment");
                diff.put("oldValue", "");
                diff.put("newValue", c.markdown != null && !c.markdown.isEmpty() ? c.markdown : c.htmlText);
                diffs.put(diff);

                commentEntry.put("diffs", diffs);
                entries.add(commentEntry);
            }
        }

        // 2. Сортируем по дате в обратном порядке (сначала новые)
        entries.sort((o1, o2) -> {
            String d1 = o1.optString("creationDate");
            String d2 = o2.optString("creationDate");
            return d2.compareTo(d1);
        });

        // 3. Формируем текстовый вывод
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat inputFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ");
        SimpleDateFormat outputFormat = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");
        outputFormat.setTimeZone(TimeZone.getDefault());

        for (JSONObject entry : entries) {
            String dateStr = entry.optString("creationDate");
            String formattedDate = dateStr;
            try {
                Date date = inputFormat.parse(dateStr);
                if (date != null) formattedDate = outputFormat.format(date);
            } catch (Exception ignored) {}

            String user = entry.optString("userName", entry.optString("user", "Неизвестно"));

            sb.append("[").append(formattedDate).append("] ").append(user).append("\n");

            JSONArray diffs = entry.optJSONArray("diffs");
            if (diffs != null) {
                for (int j = 0; j < diffs.length(); j++) {
                    JSONObject diff = diffs.getJSONObject(j);
                    String key = diff.optString("key");
                    String oldVal = diff.optString("oldValue", "").trim();
                    String newVal = diff.optString("newValue", "").trim();

                    switch (key) {
                        case "status" -> sb.append("  • Статус: ").append(oldVal).append(" -> ").append(newVal).append("\n");
                        case "issueStatus" -> sb.append("  • Статус MQR: ").append(oldVal).append(" -> ").append(newVal).append("\n");
                        case "tags" -> sb.append("  • Теги: ").append(oldVal.isEmpty() ? "(нет)" : oldVal).append(" -> ").append(newVal.isEmpty() ? "(нет)" : newVal).append("\n");
                        case "assignee" -> sb.append("  • Исполнитель: ").append(oldVal).append(" -> ").append(newVal).append("\n");
                        case "resolution" -> sb.append("  • Резолюция: ").append(oldVal.isEmpty() ? "(нет)" : oldVal).append(" -> ").append(newVal.isEmpty() ? "(нет)" : newVal).append("\n");
                        case "severity" -> sb.append("  • Критичность: ").append(oldVal).append(" -> ").append(newVal).append("\n");
                        case "comment" -> {
                            // Если oldVal пустой, значит это новый комментарий
                            if (oldVal.isEmpty()) {
                                sb.append("  • Добавлен комментарий:\n    ").append(newVal.replace("\n", "\n    ")).append("\n");
                            } else {
                                sb.append("  • Изменен комментарий:\n    [Было]: ").append(oldVal.replace("\n", "\n             ")).append("\n    [Стало]: ").append(newVal.replace("\n", "\n              ")).append("\n");
                            }
                        }
                        default -> {
                            if (!newVal.isEmpty()) {
                                sb.append("  • ").append(key).append(": ").append(oldVal.isEmpty() ? "" : oldVal + " -> ").append(newVal).append("\n");
                            }
                        }
                    }
                }
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private void saveToFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Сохранить историю в файл");
        chooser.setSelectedFile(new File("history_" + issueKey + ".txt"));

        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File file = chooser.getSelectedFile();
            try {
                Files.writeString(file.toPath(), historyArea.getText(), StandardCharsets.UTF_8);
                UiHelpers.showToast(this, "История успешно сохранена", false);
            } catch (Exception ex) {
                UiHelpers.showError(this, "Ошибка сохранения: " + ex.getMessage());
            }
        }
    }
}
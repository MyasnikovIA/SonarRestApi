package ru.miacomsoft.sonar_gui.tabs.perfile.dialogs;

import org.json.JSONArray;
import org.json.JSONObject;
import ru.miacomsoft.sonar_gui.backend.ollama.OllamaResponse;
import ru.miacomsoft.sonar_gui.common.GuiContext;
import ru.miacomsoft.sonar_gui.common.GuiStyle;
import ru.miacomsoft.sonar_gui.common.UiHelpers;
import ru.miacomsoft.sonar_gui.common.dialogs.IssueHistoryDialog;
import ru.miacomsoft.sonar_gui.common.services.AiResolveService;
import ru.miacomsoft.sonar_gui.common.services.IssueService;
import ru.miacomsoft.sonar_gui.common.services.MarkService;
import ru.miacomsoft.sonar_gui.common.services.SetTagsService;
import ru.miacomsoft.sonar_gui.common.services.SnippetService;
import ru.miacomsoft.sonar_gui.common.services.TagsService;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class PerFileIssueDialog extends JDialog {

    private static final String[] STATUS_LABELS = {
            "Принять (accept)",
            "Ложно (falsepositive)",
            "Подтвердить (confirm)",
            "Исправлено (resolve)",
            "Не исправлять (wontfix)"
    };

    private final GuiContext ctx;
    private final IssueService.IssueDto issue;
    private final Runnable onDone;
    private final AiResolveService aiService;

    private final JTextArea snippetArea = new JTextArea();
    private final JComboBox<String> statusCombo;
    private final JTextArea commentArea = new JTextArea(4, 40);

    private final JList<String> selectedList = new JList<>();
    private final DefaultListModel<String> selectedListModel = new DefaultListModel<>();
    private final JTextField selectedSearchField = UiHelpers.darkField("");

    private final JList<String> availableList = new JList<>();
    private final DefaultListModel<String> availableListModel = new DefaultListModel<>();
    private final JTextField availableSearchField = UiHelpers.darkField("");

    private final JTextField newTagField = UiHelpers.darkField("");

    private final Set<String> selectedTags = new LinkedHashSet<>();
    private final List<String> availableTags = new ArrayList<>();
    private final JButton applyBtn;
    private final JButton aiBtn;

    public PerFileIssueDialog(GuiContext ctx, IssueService.IssueDto issue, Runnable onDone) {
        super((Frame) null, "Детали ошибки", true);
        this.ctx = ctx;
        this.issue = issue;
        this.onDone = onDone;
        this.aiService = new AiResolveService(ctx);

        selectedTags.addAll(issue.tags());

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(960, 800);
        setLocationRelativeTo(getOwner());

        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(GuiStyle.BG);
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        setContentPane(root);

        // HEADER
        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setOpaque(false);

        JLabel msgLbl = new JLabel(UiHelpers.wrapHtml(issue.message()));
        msgLbl.setForeground(GuiStyle.TEXT);
        msgLbl.setFont(GuiStyle.FONT_TITLE);
        header.add(msgLbl);

        JLabel meta = new JLabel(UiHelpers.wrapHtml(
                issue.rule() + " · " + issue.component() + ":" + issue.line()
                        + " · " + issue.severity() + " · status=" + issue.status()));
        meta.setForeground(GuiStyle.TEXT_DIM);
        meta.setFont(GuiStyle.FONT_MONO);
        header.add(Box.createVerticalStrut(4));
        header.add(meta);

        root.add(header, BorderLayout.NORTH);

        // CENTER
        JPanel center = new JPanel(new BorderLayout(10, 10));
        center.setOpaque(false);

        snippetArea.setEditable(false);
        snippetArea.setFont(GuiStyle.FONT_MONO);
        snippetArea.setBackground(GuiStyle.BG2);
        snippetArea.setForeground(GuiStyle.TEXT);
        JScrollPane snippetScroll = new JScrollPane(snippetArea);
        snippetScroll.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(GuiStyle.BORDER),
                "Код", 0, 0, GuiStyle.FONT_BOLD, GuiStyle.TEXT_DIM));
        snippetScroll.setPreferredSize(new Dimension(0, 200));
        center.add(snippetScroll, BorderLayout.NORTH);

        JPanel fields = new JPanel();
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        fields.setOpaque(false);

        // СТАТУС
        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        statusRow.setOpaque(false);
        statusRow.add(UiHelpers.dimLabel("Статус перехода:"));
        statusCombo = UiHelpers.darkCombo(STATUS_LABELS, mapStatusToLabel(issue.status()));
        statusCombo.setPreferredSize(new Dimension(250, 26));
        statusRow.add(statusCombo);
        fields.add(statusRow);
        fields.add(Box.createVerticalStrut(4));

        // КНОПКИ ДЕЙСТВИЙ
        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actionRow.setOpaque(false);

        aiBtn = UiHelpers.secondaryButton("🤖 Получить резолюцию ИИ");
        aiBtn.addActionListener(e -> runAiResolve());
        actionRow.add(aiBtn);

        JButton genPromptBtn = UiHelpers.secondaryButton("📋 Сгенерировать промпт");
        genPromptBtn.setToolTipText("Скопировать готовый промпт с полным кодом файла в буфер обмена");
        genPromptBtn.addActionListener(e -> generatePromptToClipboard(genPromptBtn));
        actionRow.add(genPromptBtn);

        JButton historyBtn = UiHelpers.secondaryButton("🕒 История изменений");
        historyBtn.addActionListener(e -> new IssueHistoryDialog(ctx, issue.key()).setVisible(true));
        actionRow.add(historyBtn);

        fields.add(actionRow);
        fields.add(Box.createVerticalStrut(8));

        // КОММЕНТАРИЙ
        fields.add(UiHelpers.dimLabel("Комментарий:"));
        commentArea.setFont(GuiStyle.FONT_MONO);
        commentArea.setBackground(GuiStyle.BG2);
        commentArea.setForeground(GuiStyle.TEXT);
        commentArea.setLineWrap(true);
        commentArea.setWrapStyleWord(true);
        JScrollPane commentScroll = new JScrollPane(commentArea);
        commentScroll.setBorder(BorderFactory.createLineBorder(GuiStyle.BORDER));
        commentScroll.setPreferredSize(new Dimension(0, 80));
        fields.add(commentScroll);

        fields.add(Box.createVerticalStrut(8));

        // ================= БЛОК ТЕГОВ =================
        JPanel tagsContainer = new JPanel(new BorderLayout(0, 4));
        tagsContainer.setOpaque(false);
        tagsContainer.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(GuiStyle.BORDER),
                "Управление тегами", 0, 0, GuiStyle.FONT_BOLD, GuiStyle.TEXT_DIM));

        JPanel listsPanel = new JPanel(new GridLayout(1, 3, 10, 0));
        listsPanel.setOpaque(false);
        listsPanel.setPreferredSize(new Dimension(0, 220));

        // 1. Левая панель (Выбранные)
        JPanel leftPanel = new JPanel(new BorderLayout(0, 4));
        leftPanel.setOpaque(false);
        selectedSearchField.setToolTipText("Поиск среди выбранных");
        leftPanel.add(selectedSearchField, BorderLayout.NORTH);

        selectedList.setModel(selectedListModel);
        selectedList.setBackground(GuiStyle.BG2);
        selectedList.setForeground(GuiStyle.ACCENT);
        selectedList.setFont(GuiStyle.FONT_MONO);
        JScrollPane leftScroll = new JScrollPane(selectedList);
        leftScroll.setBorder(BorderFactory.createLineBorder(GuiStyle.BORDER));
        leftScroll.getViewport().setBackground(GuiStyle.BG2);
        leftPanel.add(leftScroll, BorderLayout.CENTER);
        listsPanel.add(leftPanel);

        // 2. Центральная панель (Кнопки)
        JPanel middlePanel = new JPanel(new GridBagLayout());
        middlePanel.setOpaque(false);
        GridBagConstraints gbcMid = new GridBagConstraints();
        gbcMid.gridx = 0; gbcMid.gridy = 0;
        gbcMid.insets = new Insets(4, 0, 4, 0);

        JButton btnAdd = UiHelpers.primaryButton("<<");
        btnAdd.setToolTipText("Добавить выбранные теги");
        btnAdd.addActionListener(e -> moveToSelected());
        middlePanel.add(btnAdd, gbcMid);

        gbcMid.gridy = 1;
        JButton btnRemove = UiHelpers.dangerButton(">>");
        btnRemove.setToolTipText("Убрать выбранные теги");
        btnRemove.addActionListener(e -> moveToAvailable());
        middlePanel.add(btnRemove, gbcMid);

        listsPanel.add(middlePanel);

        // 3. Правая панель (Доступные)
        JPanel rightPanel = new JPanel(new BorderLayout(0, 4));
        rightPanel.setOpaque(false);
        availableSearchField.setToolTipText("Поиск среди доступных");
        rightPanel.add(availableSearchField, BorderLayout.NORTH);

        availableList.setModel(availableListModel);
        availableList.setBackground(GuiStyle.BG2);
        availableList.setForeground(GuiStyle.TEXT);
        availableList.setFont(GuiStyle.FONT_MONO);
        JScrollPane rightScroll = new JScrollPane(availableList);
        rightScroll.setBorder(BorderFactory.createLineBorder(GuiStyle.BORDER));
        rightScroll.getViewport().setBackground(GuiStyle.BG2);
        rightPanel.add(rightScroll, BorderLayout.CENTER);

        // Добавление кастомного тега
        JPanel addTagPanel = new JPanel(new BorderLayout(4, 0));
        addTagPanel.setOpaque(false);
        newTagField.setToolTipText("Новый тег (через запятую)");
        JButton addTagBtn = UiHelpers.secondaryButton("➕ Добавить новый");
        addTagBtn.addActionListener(e -> addCustomTags());
        addTagPanel.add(newTagField, BorderLayout.CENTER);
        addTagPanel.add(addTagBtn, BorderLayout.EAST);
        rightPanel.add(addTagPanel, BorderLayout.SOUTH);

        listsPanel.add(rightPanel);

        tagsContainer.add(listsPanel, BorderLayout.CENTER);
        fields.add(tagsContainer);
        // ================= КОНЕЦ БЛОКА ТЕГОВ =================

        center.add(fields, BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        // FOOTER
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footer.setOpaque(false);

        if (issue.isProcessed()) {
            JButton reopenBtn = UiHelpers.dangerButton("Reopen");
            reopenBtn.addActionListener(e -> doReopen());
            footer.add(reopenBtn);
        }

        JButton cancelBtn = UiHelpers.secondaryButton("Отмена");
        cancelBtn.addActionListener(e -> dispose());
        footer.add(cancelBtn);

        applyBtn = UiHelpers.primaryButton("Применить");
        applyBtn.addActionListener(e -> doApply());
        footer.add(applyBtn);

        root.add(footer, BorderLayout.SOUTH);

        // Слушатели для фильтров
        DocumentListener searchListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e)  { updateLists(); }
            public void removeUpdate(DocumentEvent e)  { updateLists(); }
            public void changedUpdate(DocumentEvent e) { updateLists(); }
        };
        selectedSearchField.getDocument().addDocumentListener(searchListener);
        availableSearchField.getDocument().addDocumentListener(searchListener);

        loadSnippetAndTags();
    }

    private void loadSnippetAndTags() {
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                SnippetService ss = new SnippetService(ctx);
                SnippetService.SnippetResult sr = ss.fetchSnippet(ctx.getProject(), issue.key());
                List<String> tags = new TagsService(ctx).fetchTags(ctx.getProject());
                return new Object[]{sr, tags};
            }
            @Override protected void done() {
                try {
                    Object[] r = get();
                    SnippetService.SnippetResult sr = (SnippetService.SnippetResult) r[0];
                    @SuppressWarnings("unchecked")
                    List<String> tags = (List<String>) r[1];

                    snippetArea.setText(sr.snippet().isEmpty()
                            ? "(фрагмент кода недоступен)"
                            : String.join("\n", sr.snippet()));
                    snippetArea.setCaretPosition(0);

                    // НОВОЕ: Загрузка последнего комментария
                    JSONArray comments = sr.issue().optJSONArray("comments");
                    if (comments != null && comments.length() > 0) {
                        JSONObject latest = null;
                        String maxDate = "";
                        for (int i = 0; i < comments.length(); i++) {
                            JSONObject c = comments.getJSONObject(i);
                            String date = c.optString("createdAt", "");
                            if (latest == null || date.compareTo(maxDate) > 0) {
                                latest = c;
                                maxDate = date;
                            }
                        }
                        if (latest != null) {
                            String text = latest.optString("markdown", "");
                            if (text.isEmpty()) {
                                text = latest.optString("htmlText", "");
                                // Простая очистка от HTML-тегов, если markdown отсутствует
                                text = text.replaceAll("<[^>]+>", "");
                            }
                            commentArea.setText(text);
                        }
                    }

                    availableTags.clear();
                    availableTags.addAll(tags);
                    for (String t : issue.tags()) {
                        if (!availableTags.contains(t)) availableTags.add(t);
                    }
                    updateLists();
                } catch (Exception e) {
                    snippetArea.setText("(ошибка: " + e.getMessage() + ")");
                }
            }
        }.execute();
    }

    private void addCustomTags() {
        String text = newTagField.getText().trim();
        if (text.isEmpty()) return;
        for (String t : text.split("[,;\\s]+")) {
            String clean = t.trim();
            if (!clean.isEmpty()) {
                if (!availableTags.contains(clean)) availableTags.add(clean);
                selectedTags.add(clean);
            }
        }
        newTagField.setText("");
        updateLists();
    }

    private void moveToSelected() {
        List<String> toMove = availableList.getSelectedValuesList();
        if (toMove.isEmpty()) return;
        selectedTags.addAll(toMove);
        updateLists();
    }

    private void moveToAvailable() {
        List<String> toMove = selectedList.getSelectedValuesList();
        if (toMove.isEmpty()) return;
        selectedTags.removeAll(toMove);
        updateLists();
    }

    private void updateLists() {
        String selFilter = selectedSearchField.getText().trim().toLowerCase();
        String availFilter = availableSearchField.getText().trim().toLowerCase();

        selectedListModel.clear();
        for (String t : selectedTags) {
            if (selFilter.isEmpty() || t.toLowerCase().contains(selFilter)) {
                selectedListModel.addElement(t);
            }
        }

        availableListModel.clear();
        for (String t : availableTags) {
            if (!selectedTags.contains(t) && (availFilter.isEmpty() || t.toLowerCase().contains(availFilter))) {
                availableListModel.addElement(t);
            }
        }
    }

    private void generatePromptToClipboard(JButton btn) {
        String status = getSelectedStatus();
        String statusLabel = status;

        btn.setEnabled(false);
        String originalText = btn.getText();
        btn.setText("⏳ Генерация...");

        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                String prompt = aiService.buildPrompt("status-comment", issue.key(), status, statusLabel);
                if (prompt == null) prompt = "";

                String fullSource = "";
                try {
                    fullSource = ctx.state().newApi(ctx.getProject()).fetchFullSource(ctx.getProject() + ":" + issue.component());
                } catch (Exception ignored) {}

                if (fullSource != null && !fullSource.isEmpty()) {
                    if (!prompt.contains(fullSource.trim())) {
                        prompt += "\n\n### Полный исходный код файла для контекста:\n```\n" + fullSource + "\n```\n";
                    }
                }
                return prompt;
            }

            @Override protected void done() {
                btn.setEnabled(true);
                btn.setText(originalText);
                try {
                    String prompt = get();
                    if (prompt == null || prompt.isBlank()) {
                        UiHelpers.showError(PerFileIssueDialog.this, "Не удалось сгенерировать промпт.");
                        return;
                    }
                    Toolkit.getDefaultToolkit().getSystemClipboard()
                            .setContents(new StringSelection(prompt), null);

                    UiHelpers.showToast(PerFileIssueDialog.this, "Промпт скопирован в буфер обмена", false);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    UiHelpers.showError(PerFileIssueDialog.this, "Ошибка при генерации: " + cause.getMessage());
                }
            }
        }.execute();
    }

    private void runAiResolve() {
        if (!ctx.ollamaConfig().isConfigured()) {
            UiHelpers.showError(this, "Ollama не настроена. Меню «Файл → Настройки Ollama».");
            return;
        }

        String status = getSelectedStatus();
        String statusLabel = status;

        aiBtn.setEnabled(false);
        aiBtn.setText("⏳ ИИ работает…");

        new SwingWorker<AiResolveService.ResolveResult, Void>() {
            @Override protected AiResolveService.ResolveResult doInBackground() throws Exception {
                return aiService.ask("status-comment", issue.key(), status, statusLabel);
            }
            @Override protected void done() {
                aiBtn.setEnabled(true);
                aiBtn.setText("🤖 Получить резолюцию ИИ");
                try {
                    AiResolveService.ResolveResult r = get();
                    OllamaResponse p = r.parsed();
                    if (p.status != null && !p.status.isBlank())
                        statusCombo.setSelectedItem(mapStatusToLabel(p.status));
                    if (p.comment != null) commentArea.setText(p.comment);

                    if (p.tags != null && !p.tags.isEmpty()) {
                        for (String t : p.tags) {
                            if (!availableTags.contains(t)) availableTags.add(t);
                            selectedTags.add(t);
                        }
                        if (p.tags.contains("require-fix")) selectedTags.remove("not-require-fix");
                        if (p.tags.contains("not-require-fix")) selectedTags.remove("require-fix");
                        updateLists();
                    }
                    UiHelpers.showToast(PerFileIssueDialog.this, "Резолюция ИИ получена", false);
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    UiHelpers.showError(PerFileIssueDialog.this, "Ошибка ИИ: " + cause.getMessage());
                }
            }
        }.execute();
    }

    private void doApply() {
        String status = getSelectedStatus();
        String comment = commentArea.getText();
        String[] tags = selectedTags.toArray(new String[0]);
        boolean tagsChanged = !sameTags(issue.tags(), selectedTags);

        applyBtn.setEnabled(false);
        applyBtn.setText("Применение…");

        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                new MarkService(ctx).markOne(ctx.getProject(), issue.key(), status, comment);
                if (tagsChanged)
                    new SetTagsService(ctx).setTags(ctx.getProject(), issue.key(), tags);
                return null;
            }
            @Override protected void done() {
                applyBtn.setEnabled(true);
                applyBtn.setText("Применить");
                try {
                    get();
                    UiHelpers.showToast(PerFileIssueDialog.this, "Применено", false);
                    dispose();
                    if (onDone != null) onDone.run();
                } catch (Exception e) {
                    UiHelpers.showError(PerFileIssueDialog.this, "Ошибка: " + e.getMessage());
                }
            }
        }.execute();
    }

    private void doReopen() {
        if (!UiHelpers.confirm(this, "Reopen этот issue?")) return;
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                String transition = "CONFIRMED".equals(issue.status()) ? "unconfirm" : "reopen";
                new MarkService(ctx).markOne(ctx.getProject(), issue.key(), transition, "");
                return null;
            }
            @Override protected void done() {
                try {
                    get();
                    UiHelpers.showToast(PerFileIssueDialog.this, "Reopen OK", false);
                    dispose();
                    if (onDone != null) onDone.run();
                } catch (Exception e) {
                    UiHelpers.showError(PerFileIssueDialog.this, "Ошибка reopen: " + e.getMessage());
                }
            }
        }.execute();
    }

    private String getSelectedStatus() {
        String selected = (String) statusCombo.getSelectedItem();
        if (selected == null) return "accept";
        int start = selected.indexOf("(");
        int end = selected.indexOf(")");
        if (start >= 0 && end > start) {
            return selected.substring(start + 1, end).trim();
        }
        return selected;
    }

    private static String mapStatusToLabel(String sonar) {
        if (sonar == null) return STATUS_LABELS[0];
        return switch (sonar.toUpperCase()) {
            case "ACCEPTED"       -> STATUS_LABELS[0];
            case "FALSE_POSITIVE" -> STATUS_LABELS[1];
            case "CONFIRMED"      -> STATUS_LABELS[2];
            case "FIXED", "RESOLVED" -> STATUS_LABELS[3];
            case "WONTFIX"        -> STATUS_LABELS[4];
            default               -> STATUS_LABELS[0];
        };
    }

    private static boolean sameTags(List<String> a, Set<String> b) {
        if (a == null) a = List.of();
        if (a.size() != b.size()) return false;
        return a.stream().allMatch(b::contains);
    }
}
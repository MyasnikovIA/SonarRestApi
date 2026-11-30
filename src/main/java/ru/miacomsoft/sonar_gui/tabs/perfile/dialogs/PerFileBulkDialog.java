package ru.miacomsoft.sonar_gui.tabs.perfile.dialogs;

import ru.miacomsoft.sonar_gui.backend.ollama.OllamaClient;
import ru.miacomsoft.sonar_gui.backend.ollama.OllamaResponse;
import ru.miacomsoft.sonar_gui.common.GuiContext;
import ru.miacomsoft.sonar_gui.common.GuiStyle;
import ru.miacomsoft.sonar_gui.common.UiHelpers;
import ru.miacomsoft.sonar_gui.common.services.AiResolveService;
import ru.miacomsoft.sonar_gui.common.services.IssueService;
import ru.miacomsoft.sonar_gui.common.services.MarkService;
import ru.miacomsoft.sonar_gui.common.services.PromptService;
import ru.miacomsoft.sonar_gui.common.services.SetTagsService;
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

public class PerFileBulkDialog extends JDialog {

    private static final String[] STATUS_LABELS = {
            "Принять (accept)",
            "Ложно (falsepositive)",
            "Подтвердить (confirm)",
            "Исправлено (resolve)",
            "Не исправлять (wontfix)"
    };

    private final GuiContext ctx;
    private final List<IssueService.IssueDto> issues;
    private final Runnable onDone;
    private final AiResolveService aiService;

    private final JComboBox<String> statusCombo;
    private final JTextArea commentArea = new JTextArea(4, 40);

    // Компоненты для работы с тегами (две панели)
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

    public PerFileBulkDialog(GuiContext ctx, List<IssueService.IssueDto> issues, Runnable onDone) {
        super((Frame) null, "Массовое действие", true);
        this.ctx = ctx;
        this.issues = issues;
        this.onDone = onDone;
        this.aiService = new AiResolveService(ctx);

        // Берем теги из первой ошибки как базовые
        if (!issues.isEmpty()) selectedTags.addAll(issues.get(0).tags());

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(800, 750);
        setLocationRelativeTo(getOwner());

        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(GuiStyle.BG);
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        setContentPane(root);

        JLabel header = new JLabel("Выбрано ошибок: " + issues.size());
        header.setForeground(GuiStyle.ACCENT);
        header.setFont(GuiStyle.FONT_TITLE);
        root.add(header, BorderLayout.NORTH);

        JPanel center = new JPanel();
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));
        center.setOpaque(false);

        // СТАТУС
        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        statusRow.setOpaque(false);
        statusRow.add(UiHelpers.dimLabel("Статус перехода:"));
        statusCombo = UiHelpers.darkCombo(STATUS_LABELS, STATUS_LABELS[0]);
        statusCombo.setPreferredSize(new Dimension(250, 26));
        statusRow.add(statusCombo);
        center.add(statusRow);
        center.add(Box.createVerticalStrut(4));

        // КНОПКИ ДЕЙСТВИЙ
        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actionRow.setOpaque(false);

        aiBtn = UiHelpers.secondaryButton("🤖 Получить резолюцию ИИ");
        aiBtn.addActionListener(e -> runAiResolve());
        actionRow.add(aiBtn);

        JButton genPromptBtn = UiHelpers.secondaryButton("📋 Сгенерировать промпт");
        genPromptBtn.setToolTipText("Скопировать промпт с фрагментами всех выбранных ошибок");
        genPromptBtn.addActionListener(e -> generatePromptToClipboard(genPromptBtn));
        actionRow.add(genPromptBtn);

        center.add(actionRow);
        center.add(Box.createVerticalStrut(8));

        // КОММЕНТАРИЙ
        center.add(UiHelpers.dimLabel("Комментарий:"));
        commentArea.setFont(GuiStyle.FONT_MONO);
        commentArea.setBackground(GuiStyle.BG2);
        commentArea.setForeground(GuiStyle.TEXT);
        commentArea.setLineWrap(true);
        commentArea.setWrapStyleWord(true);
        JScrollPane commentScroll = new JScrollPane(commentArea);
        commentScroll.setBorder(BorderFactory.createLineBorder(GuiStyle.BORDER));
        commentScroll.setPreferredSize(new Dimension(0, 80));
        center.add(commentScroll);

        center.add(Box.createVerticalStrut(8));

        // ================= БЛОК ТЕГОВ =================
        JPanel tagsContainer = new JPanel(new BorderLayout(0, 4));
        tagsContainer.setOpaque(false);
        tagsContainer.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(GuiStyle.BORDER),
                "Управление тегами", 0, 0, GuiStyle.FONT_BOLD, GuiStyle.TEXT_DIM));

        JPanel listsPanel = new JPanel(new GridLayout(1, 3, 10, 0));
        listsPanel.setOpaque(false);
        listsPanel.setPreferredSize(new Dimension(0, 200));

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

        JPanel addTagPanel = new JPanel(new BorderLayout(4, 0));
        addTagPanel.setOpaque(false);
        newTagField.setToolTipText("Новый тег (через запятую)");
        JButton addTagBtn = UiHelpers.secondaryButton("➕ Добавить");
        addTagBtn.addActionListener(e -> addCustomTags());
        addTagPanel.add(newTagField, BorderLayout.CENTER);
        addTagPanel.add(addTagBtn, BorderLayout.EAST);
        rightPanel.add(addTagPanel, BorderLayout.SOUTH);

        listsPanel.add(rightPanel);

        tagsContainer.add(listsPanel, BorderLayout.CENTER);
        center.add(tagsContainer);
        // ================= КОНЕЦ БЛОКА ТЕГОВ =================

        root.add(center, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footer.setOpaque(false);
        JButton cancelBtn = UiHelpers.secondaryButton("Отмена");
        cancelBtn.addActionListener(e -> dispose());
        footer.add(cancelBtn);

        applyBtn = UiHelpers.primaryButton("Применить ко всем");
        applyBtn.addActionListener(e -> doApply());
        footer.add(applyBtn);
        root.add(footer, BorderLayout.SOUTH);

        DocumentListener searchListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e)  { updateLists(); }
            public void removeUpdate(DocumentEvent e)  { updateLists(); }
            public void changedUpdate(DocumentEvent e) { updateLists(); }
        };
        selectedSearchField.getDocument().addDocumentListener(searchListener);
        availableSearchField.getDocument().addDocumentListener(searchListener);

        loadAvailableTags();
    }

    private void loadAvailableTags() {
        new SwingWorker<List<String>, Void>() {
            @Override protected List<String> doInBackground() throws Exception {
                return new TagsService(ctx).fetchTags(ctx.getProject());
            }
            @Override protected void done() {
                try {
                    List<String> tags = get();
                    availableTags.clear();
                    availableTags.addAll(tags);
                    for (String t : selectedTags) {
                        if (!availableTags.contains(t)) availableTags.add(t);
                    }
                    updateLists();
                } catch (Exception ignored) {}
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

        // Собираем ключи всех выбранных ошибок
        StringBuilder keysSb = new StringBuilder();
        for (IssueService.IssueDto it : issues) {
            if (keysSb.length() > 0) keysSb.append(",");
            keysSb.append(it.key());
        }
        String keysCsv = keysSb.toString();

        aiBtn.setEnabled(false);
        aiBtn.setText("⏳ ИИ работает…");

        new SwingWorker<OllamaResponse, Void>() {
            @Override protected OllamaResponse doInBackground() throws Exception {
                // 1. Генерируем промпт для группы ключей
                PromptService ps = new PromptService(ctx);
                String prompt = ps.buildForKeys(ctx.getProject(), "bulk-status-comment", keysCsv, status, statusLabel);

                // 2. Отправляем в Ollama
                OllamaClient client = new OllamaClient(ctx.ollamaConfig());
                String raw = client.chat(prompt);

                // 3. Парсим
                return OllamaResponse.parse(raw);
            }

            @Override protected void done() {
                aiBtn.setEnabled(true);
                aiBtn.setText("🤖 Получить резолюцию ИИ");
                try {
                    OllamaResponse p = get();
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
                    UiHelpers.showToast(PerFileBulkDialog.this, "Резолюция ИИ получена", false);
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    UiHelpers.showError(PerFileBulkDialog.this, "Ошибка ИИ: " + cause.getMessage());
                }
            }
        }.execute();
    }

    private void generatePromptToClipboard(JButton btn) {
        String status = getSelectedStatus();
        String statusLabel = status;

        StringBuilder keysSb = new StringBuilder();
        for (IssueService.IssueDto it : issues) {
            if (keysSb.length() > 0) keysSb.append(",");
            keysSb.append(it.key());
        }
        String keysCsv = keysSb.toString();

        btn.setEnabled(false);
        String originalText = btn.getText();
        btn.setText("⏳ Генерация...");

        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                // 1. Базовый промпт для группы
                PromptService ps = new PromptService(ctx);
                String prompt = ps.buildForKeys(ctx.getProject(), "bulk-status-comment", keysCsv, status, statusLabel);
                if (prompt == null) prompt = "";

                // 2. Добавляем фрагменты кода для каждой ошибки
                StringBuilder snippetsSb = new StringBuilder("\n\n### Фрагменты кода для контекста:\n");
                boolean hasSnippets = false;
                for (IssueService.IssueDto it : issues) {
                    try {
                        List<String> snippet = ctx.state().newApi(ctx.getProject()).fetchSnippet(it.key());
                        if (snippet != null && !snippet.isEmpty()) {
                            hasSnippets = true;
                            snippetsSb.append("\n**Ошибка ").append(it.key()).append("** (").append(it.component()).append(":").append(it.line()).append("):\n");
                            snippetsSb.append("```\n");
                            for (String line : snippet) {
                                snippetsSb.append(line.replace("§HL_START§", ">>> ").replace("§HL_END§", " <<<")).append("\n");
                            }
                            snippetsSb.append("```\n");
                        }
                    } catch (Exception ignored) {}
                }

                if (hasSnippets) {
                    prompt += snippetsSb.toString();
                }
                return prompt;
            }

            @Override protected void done() {
                btn.setEnabled(true);
                btn.setText(originalText);
                try {
                    String prompt = get();
                    Toolkit.getDefaultToolkit().getSystemClipboard()
                            .setContents(new StringSelection(prompt), null);
                    UiHelpers.showToast(PerFileBulkDialog.this, "Промпт скопирован в буфер", false);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    UiHelpers.showError(PerFileBulkDialog.this, "Ошибка при генерации: " + cause.getMessage());
                }
            }
        }.execute();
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

    private void doApply() {
        String status = getSelectedStatus();
        String comment = commentArea.getText();
        String[] tags = selectedTags.toArray(new String[0]);

        applyBtn.setEnabled(false);
        applyBtn.setText("Применение…");

        new SwingWorker<int[], Void>() {
            @Override protected int[] doInBackground() {
                int ok = 0, fail = 0;
                MarkService markService = new MarkService(ctx);
                SetTagsService setTags = new SetTagsService(ctx);
                for (IssueService.IssueDto it : issues) {
                    try {
                        markService.markOne(ctx.getProject(), it.key(), status, comment);
                        if (!sameTags(it.tags(), selectedTags)) {
                            setTags.setTags(ctx.getProject(), it.key(), tags);
                        }
                        ok++;
                    } catch (Exception e) {
                        fail++;
                    }
                }
                return new int[]{ok, fail};
            }
            @Override protected void done() {
                applyBtn.setEnabled(true);
                applyBtn.setText("Применить ко всем");
                try {
                    int[] r = get();
                    UiHelpers.showToast(PerFileBulkDialog.this,
                            "Применено: " + r[0] + ", ошибок: " + r[1], r[1] > 0);
                    dispose();
                    if (onDone != null) onDone.run();
                } catch (Exception e) {
                    UiHelpers.showError(PerFileBulkDialog.this, "Ошибка: " + e.getMessage());
                }
            }
        }.execute();
    }

    private static boolean sameTags(List<String> a, Set<String> b) {
        if (a == null) a = List.of();
        if (a.size() != b.size()) return false;
        return a.stream().allMatch(b::contains);
    }
}
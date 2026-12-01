package ru.miacomsoft.sonar_gui.tabs.perfile.dialogs;

import ru.miacomsoft.sonar_gui.backend.ollama.OllamaClient;
import ru.miacomsoft.sonar_gui.backend.ollama.OllamaResponse;
import ru.miacomsoft.sonar_gui.common.GuiContext;
import ru.miacomsoft.sonar_gui.common.GuiStyle;
import ru.miacomsoft.sonar_gui.common.UiHelpers;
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
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class PerFileMassAiDialog extends JDialog {

    private enum State { IDLE, LOADING, ASKING_AI, WAITING_USER, APPLYING, PAUSED, ERROR, DONE }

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

    private int currentIndex = 0;
    private State currentState = State.IDLE;
    private boolean isFinished = false;
    private boolean forceStop = false;

    private SwingWorker<?, ?> activeWorker = null;
    private Runnable lastFailedAction = null;

    // --- UI Компоненты ---
    private final JLabel progressLabel = new JLabel("0 / 0");
    private final JProgressBar progressBar;
    private final JCheckBox autoModeCheckbox = new JCheckBox("Автоматический режим");
    private final JCheckBox pauseCheckbox = new JCheckBox("Пауза");

    private final JLabel issueMessageLabel = new JLabel("Ожидание...");
    private final JLabel issueMetaLabel = new JLabel(" ");
    private final JTextArea snippetArea = new JTextArea();

    private final JComboBox<String> statusCombo;
    private final JTextArea commentArea = new JTextArea(4, 40);

    private final JList<String> selectedList = new JList<>();
    private final DefaultListModel<String> selectedListModel = new DefaultListModel<>();
    private final JTextField selectedSearchField = UiHelpers.darkField("");

    private final JList<String> availableList = new JList<>();
    private final DefaultListModel<String> availableListModel = new DefaultListModel<>();
    private final JTextField availableSearchField = UiHelpers.darkField("");

    private final Set<String> selectedTags = new LinkedHashSet<>();
    private final List<String> availableTags = new ArrayList<>();

    private final JButton applyNextBtn;
    private final JButton retryBtn;
    private final JLabel globalStatusLabel;

    public PerFileMassAiDialog(GuiContext ctx, List<IssueService.IssueDto> issues, Runnable onDone) {
        super((Frame) null, "Массовая ИИ обработка", true);
        this.ctx = ctx;
        this.issues = issues;
        this.onDone = onDone;
        this.aiService = new AiResolveService(ctx);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                stopProcess();
            }
        });

        setSize(1000, 850);
        setLocationRelativeTo(getOwner());

        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(GuiStyle.BG);
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        setContentPane(root);

        // ================= TOP PANEL (Управление) =================
        JPanel topPanel = new JPanel(new BorderLayout(5, 5));
        topPanel.setBackground(GuiStyle.BG2);
        topPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(GuiStyle.BORDER),
                BorderFactory.createEmptyBorder(8, 8, 8, 8)
        ));

        JPanel topRow1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        topRow1.setOpaque(false);

        progressBar = new JProgressBar(0, issues.size());
        progressBar.setStringPainted(true);
        progressBar.setPreferredSize(new Dimension(300, 24));
        topRow1.add(new JLabel("Прогресс:"));
        topRow1.add(progressBar);
        topRow1.add(progressLabel);

        autoModeCheckbox.setOpaque(false);
        autoModeCheckbox.setForeground(GuiStyle.ACCENT);
        autoModeCheckbox.setFont(GuiStyle.FONT_BOLD);
        topRow1.add(autoModeCheckbox);

        pauseCheckbox.setOpaque(false);
        pauseCheckbox.setForeground(GuiStyle.WARN);
        pauseCheckbox.setFont(GuiStyle.FONT_BOLD);
        pauseCheckbox.addActionListener(e -> {
            if (!pauseCheckbox.isSelected() && currentState == State.PAUSED) {
                loadNextIssue();
            }
        });
        topRow1.add(pauseCheckbox);

        globalStatusLabel = new JLabel("Готов к запуску");
        globalStatusLabel.setForeground(GuiStyle.TEXT_DIM);
        topRow1.add(globalStatusLabel);

        topPanel.add(topRow1, BorderLayout.NORTH);

        JPanel topRow2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        topRow2.setOpaque(false);

        retryBtn = UiHelpers.secondaryButton("🔄 Повторить действие");
        retryBtn.setVisible(false);
        retryBtn.addActionListener(e -> {
            if (lastFailedAction != null) {
                retryBtn.setVisible(false);
                globalStatusLabel.setText("Повтор...");
                lastFailedAction.run();
            }
        });
        topRow2.add(retryBtn);

        topPanel.add(topRow2, BorderLayout.SOUTH);

        root.add(topPanel, BorderLayout.NORTH);

        // ================= CENTER PANEL (Детали ошибки) =================
        JPanel center = new JPanel(new BorderLayout(10, 10));
        center.setOpaque(false);

        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setOpaque(false);

        issueMessageLabel.setForeground(GuiStyle.TEXT);
        issueMessageLabel.setFont(GuiStyle.FONT_TITLE);
        header.add(issueMessageLabel);

        issueMetaLabel.setForeground(GuiStyle.TEXT_DIM);
        issueMetaLabel.setFont(GuiStyle.FONT_MONO);
        header.add(Box.createVerticalStrut(4));
        header.add(issueMetaLabel);
        center.add(header, BorderLayout.NORTH);

        JPanel fields = new JPanel();
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        fields.setOpaque(false);

        snippetArea.setEditable(false);
        snippetArea.setFont(GuiStyle.FONT_MONO);
        snippetArea.setBackground(GuiStyle.BG2);
        snippetArea.setForeground(GuiStyle.TEXT);
        JScrollPane snippetScroll = new JScrollPane(snippetArea);
        snippetScroll.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(GuiStyle.BORDER),
                "Код", 0, 0, GuiStyle.FONT_BOLD, GuiStyle.TEXT_DIM));
        snippetScroll.setPreferredSize(new Dimension(0, 150));
        fields.add(snippetScroll);
        fields.add(Box.createVerticalStrut(8));

        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        statusRow.setOpaque(false);
        statusRow.add(UiHelpers.dimLabel("Статус:"));
        statusCombo = UiHelpers.darkCombo(STATUS_LABELS, STATUS_LABELS[0]);
        statusCombo.setPreferredSize(new Dimension(250, 26));
        statusRow.add(statusCombo);
        fields.add(statusRow);
        fields.add(Box.createVerticalStrut(8));

        fields.add(UiHelpers.dimLabel("Комментарий ИИ:"));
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

        JPanel tagsContainer = new JPanel(new BorderLayout(0, 4));
        tagsContainer.setOpaque(false);
        tagsContainer.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(GuiStyle.BORDER),
                "Теги", 0, 0, GuiStyle.FONT_BOLD, GuiStyle.TEXT_DIM));

        JPanel listsPanel = new JPanel(new GridLayout(1, 3, 10, 0));
        listsPanel.setOpaque(false);
        listsPanel.setPreferredSize(new Dimension(0, 150));

        JPanel leftPanel = new JPanel(new BorderLayout(0, 4));
        leftPanel.setOpaque(false);
        leftPanel.add(selectedSearchField, BorderLayout.NORTH);
        selectedList.setModel(selectedListModel);
        selectedList.setBackground(GuiStyle.BG2);
        selectedList.setForeground(GuiStyle.ACCENT);
        JScrollPane leftScroll = new JScrollPane(selectedList);
        leftScroll.setBorder(BorderFactory.createLineBorder(GuiStyle.BORDER));
        leftPanel.add(leftScroll, BorderLayout.CENTER);
        listsPanel.add(leftPanel);

        JPanel middlePanel = new JPanel(new GridBagLayout());
        middlePanel.setOpaque(false);
        GridBagConstraints gbcMid = new GridBagConstraints();
        gbcMid.gridx = 0; gbcMid.gridy = 0; gbcMid.insets = new Insets(4, 0, 4, 0);
        JButton btnAdd = UiHelpers.primaryButton("<<"); btnAdd.addActionListener(e -> moveToSelected());
        middlePanel.add(btnAdd, gbcMid);
        gbcMid.gridy = 1;
        JButton btnRemove = UiHelpers.dangerButton(">>"); btnRemove.addActionListener(e -> moveToAvailable());
        middlePanel.add(btnRemove, gbcMid);
        listsPanel.add(middlePanel);

        JPanel rightPanel = new JPanel(new BorderLayout(0, 4));
        rightPanel.setOpaque(false);
        rightPanel.add(availableSearchField, BorderLayout.NORTH);
        availableList.setModel(availableListModel);
        availableList.setBackground(GuiStyle.BG2);
        availableList.setForeground(GuiStyle.TEXT);
        JScrollPane rightScroll = new JScrollPane(availableList);
        rightScroll.setBorder(BorderFactory.createLineBorder(GuiStyle.BORDER));
        rightPanel.add(rightScroll, BorderLayout.CENTER);
        listsPanel.add(rightPanel);

        tagsContainer.add(listsPanel, BorderLayout.CENTER);
        fields.add(tagsContainer);

        center.add(fields, BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        // ================= FOOTER =================
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);

        JPanel footerLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        footerLeft.setOpaque(false);

        JButton stopBtn = UiHelpers.dangerButton("⏹ Остановить процесс");
        stopBtn.addActionListener(e -> stopProcess());
        footerLeft.add(stopBtn);

        footer.add(footerLeft, BorderLayout.WEST);

        JPanel footerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footerRight.setOpaque(false);

        applyNextBtn = UiHelpers.primaryButton("Применить и перейти к следующей");
        applyNextBtn.setEnabled(false);
        applyNextBtn.addActionListener(e -> {
            if (isFinished) {
                dispose();
            } else {
                applyCurrentAndNext();
            }
        });
        footerRight.add(applyNextBtn);

        footer.add(footerRight, BorderLayout.EAST);

        root.add(footer, BorderLayout.SOUTH);

        DocumentListener searchListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e)  { updateLists(); }
            public void removeUpdate(DocumentEvent e)  { updateLists(); }
            public void changedUpdate(DocumentEvent e) { updateLists(); }
        };
        selectedSearchField.getDocument().addDocumentListener(searchListener);
        availableSearchField.getDocument().addDocumentListener(searchListener);

        SwingUtilities.invokeLater(this::loadNextIssue);
    }

    private void stopProcess() {
        if (isFinished) {
            dispose();
            return;
        }
        if (!UiHelpers.confirm(this, "Вы уверены, что хотите прервать массовую обработку?\nТекущая ошибка не будет сохранена.")) {
            return;
        }

        forceStop = true;
        currentState = State.DONE;

        if (activeWorker != null && !activeWorker.isDone()) {
            activeWorker.cancel(true);
        }

        dispose();
        if (onDone != null) onDone.run();
    }

    private void updateState(State state, String message) {
        this.currentState = state;
        globalStatusLabel.setText(message);
        progressBar.setValue(currentIndex);
        progressLabel.setText(currentIndex + " / " + issues.size());
    }

    private void loadNextIssue() {
        if (forceStop) return;

        if (currentIndex >= issues.size()) {
            isFinished = true;
            updateState(State.DONE, "Все ошибки успешно обработаны!");

            autoModeCheckbox.setEnabled(false);
            pauseCheckbox.setEnabled(false);
            retryBtn.setVisible(false);

            applyNextBtn.setText("Закрыть");
            applyNextBtn.setEnabled(true);
            applyNextBtn.setBackground(GuiStyle.OK);

            UiHelpers.showToast(this, "Массовая обработка завершена", false);
            if (onDone != null) onDone.run();
            return;
        }

        IssueService.IssueDto issue = issues.get(currentIndex);
        updateState(State.LOADING, "Загрузка данных для " + issue.key() + "...");

        applyNextBtn.setEnabled(false);
        commentArea.setText("");
        statusCombo.setSelectedItem(STATUS_LABELS[0]);
        selectedTags.clear();
        selectedTags.addAll(issue.tags());
        snippetArea.setText("Загрузка...");

        activeWorker = new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                if (isCancelled() || forceStop) return null;
                SnippetService ss = new SnippetService(ctx);
                SnippetService.SnippetResult sr = ss.fetchSnippet(ctx.getProject(), issue.key());
                List<String> tags = new TagsService(ctx).fetchTags(ctx.getProject());
                return new Object[]{sr, tags};
            }
            @Override protected void done() {
                if (isCancelled() || forceStop) return;
                try {
                    Object[] r = get();
                    if (r == null) return;

                    SnippetService.SnippetResult sr = (SnippetService.SnippetResult) r[0];
                    @SuppressWarnings("unchecked")
                    List<String> tags = (List<String>) r[1];

                    issueMessageLabel.setText(UiHelpers.wrapHtml(issue.message()));
                    issueMetaLabel.setText(issue.rule() + " · " + issue.component() + ":" + issue.line() + " · " + issue.severity() + " · " + issue.key());

                    snippetArea.setText(sr.snippet().isEmpty() ? "(код недоступен)" : String.join("\n", sr.snippet()));
                    snippetArea.setCaretPosition(0);

                    availableTags.clear();
                    availableTags.addAll(tags);
                    for (String t : issue.tags()) {
                        if (!availableTags.contains(t)) availableTags.add(t);
                    }
                    updateLists();

                    askAi();
                } catch (Exception e) {
                    if (!forceStop && !isCancelled()) {
                        handleError("Ошибка загрузки данных: " + e.getMessage(), () -> loadNextIssue());
                    }
                }
            }
        };
        activeWorker.execute();
    }

    private void askAi() {
        if (forceStop) return;

        updateState(State.ASKING_AI, "Запрос к Ollama для " + issues.get(currentIndex).key() + "...");
        applyNextBtn.setEnabled(false);

        IssueService.IssueDto issue = issues.get(currentIndex);
        String status = getSelectedStatus();

        activeWorker = new SwingWorker<OllamaResponse, Void>() {
            @Override protected OllamaResponse doInBackground() throws Exception {
                if (isCancelled() || forceStop) return null;

                // 1. Генерируем базовый промпт
                String prompt = aiService.buildPrompt("status-comment", issue.key(), status, status);
                if (prompt == null) prompt = "";

                // 2. Принудительно скачиваем полный исходный код файла
                String fullSource = "";
                try {
                    fullSource = ctx.state().newApi(ctx.getProject()).fetchFullSource(ctx.getProject() + ":" + issue.component());
                } catch (Exception ignored) {}

                // 3. Добавляем исходник в конец
                if (fullSource != null && !fullSource.isEmpty()) {
                    if (!prompt.contains(fullSource.trim())) {
                        prompt += "\n\n### Полный исходный код файла для контекста:\n```\n" + fullSource + "\n```\n";
                    }
                }

                // 4. ЦИКЛ ПОВТОРНЫХ ПОПЫТОК ПРИ ЛИМИТАХ
                int maxRetries = 5;
                for (int attempt = 1; attempt <= maxRetries; attempt++) {
                    if (isCancelled() || forceStop) return null;

                    try {
                        OllamaClient client = new OllamaClient(ctx.ollamaConfig());
                        String raw = client.chat(prompt);
                        return OllamaResponse.parse(raw);
                    } catch (Exception e) {
                        String msg = e.getMessage();
                        // Проверяем на ошибку 500 или лимит
                        if (msg != null && (msg.contains("usage limit reached") || msg.contains("HTTP 500"))) {
                            if (attempt == maxRetries) {
                                throw new Exception("Достигнут лимит повторных попыток. Ошибка: " + msg);
                            }

                            final int currentAttempt = attempt;
                            SwingUtilities.invokeLater(() ->
                                    updateState(PerFileMassAiDialog.State.ASKING_AI,
                                            "Лимит ИИ достигнут. Ждем 20 сек (попытка " + currentAttempt + "/" + maxRetries + ")...")
                            );

                            // Ждем 20 секунд
                            Thread.sleep(20000);
                        } else {
                            // Если ошибка другая (например, нет сети), бросаем дальше
                            throw e;
                        }
                    }
                }
                return null;
            }

            @Override protected void done() {
                if (isCancelled() || forceStop) return;
                try {
                    OllamaResponse p = get();
                    if (p == null) return;

                    if (p.status != null && !p.status.isBlank()) {
                        statusCombo.setSelectedItem(mapStatusToLabel(p.status));
                    }
                    if (p.comment != null) {
                        commentArea.setText(p.comment);
                    }
                    if (p.tags != null && !p.tags.isEmpty()) {
                        for (String t : p.tags) {
                            if (!availableTags.contains(t)) availableTags.add(t);
                            selectedTags.add(t);
                        }
                        if (p.tags.contains("require-fix")) selectedTags.remove("not-require-fix");
                        if (p.tags.contains("not-require-fix")) selectedTags.remove("require-fix");
                        updateLists();
                    }

                    updateState(PerFileMassAiDialog.State.WAITING_USER, "Ответ получен. Ожидание подтверждения...");

                    if (autoModeCheckbox.isSelected()) {
                        applyCurrentAndNext();
                    } else {
                        applyNextBtn.setEnabled(true);
                    }
                } catch (Exception e) {
                    if (!forceStop && !isCancelled()) {
                        Throwable cause = e.getCause() != null ? e.getCause() : e;
                        handleError("Ошибка ИИ: " + cause.getMessage(), () -> askAi());
                    }
                }
            }
        };
        activeWorker.execute();
    }

    private void applyCurrentAndNext() {
        if (forceStop) return;

        applyNextBtn.setEnabled(false);
        updateState(State.APPLYING, "Применение изменений...");

        IssueService.IssueDto issue = issues.get(currentIndex);
        String status = getSelectedStatus();
        String comment = commentArea.getText();
        String[] tags = selectedTags.toArray(new String[0]);
        boolean tagsChanged = !sameTags(issue.tags(), selectedTags);

        activeWorker = new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                if (isCancelled() || forceStop) return null;
                new MarkService(ctx).markOne(ctx.getProject(), issue.key(), status, comment);
                if (tagsChanged) {
                    new SetTagsService(ctx).setTags(ctx.getProject(), issue.key(), tags);
                }
                return null;
            }
            @Override protected void done() {
                if (isCancelled() || forceStop) return;
                try {
                    get();
                    currentIndex++;

                    if (pauseCheckbox.isSelected()) {
                        updateState(PerFileMassAiDialog.State.PAUSED, "Пауза. Снимите галочку для продолжения.");
                    } else {
                        loadNextIssue();
                    }
                } catch (Exception e) {
                    if (!forceStop && !isCancelled()) {
                        Throwable cause = e.getCause() != null ? e.getCause() : e;
                        handleError("Ошибка применения: " + cause.getMessage(), () -> applyCurrentAndNext());
                    }
                }
            }
        };
        activeWorker.execute();
    }

    private void handleError(String errorMsg, Runnable retryAction) {
        updateState(State.ERROR, "Ошибка: " + errorMsg);
        this.lastFailedAction = retryAction;
        retryBtn.setVisible(true);
        applyNextBtn.setEnabled(false);
        UiHelpers.showError(this, errorMsg + "\n\nНажмите 'Повторить действие' для возобновления.");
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

    private static boolean sameTags(List<String> a, Set<String> b) {
        if (a == null) a = List.of();
        if (a.size() != b.size()) return false;
        return a.stream().allMatch(b::contains);
    }
}
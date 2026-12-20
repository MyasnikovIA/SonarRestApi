package ru.miacomsoft.sonar_gui.tabs.perfile;

import ru.miacomsoft.sonar_gui.common.GuiContext;
import ru.miacomsoft.sonar_gui.common.GuiStyle;
import ru.miacomsoft.sonar_gui.common.Reloadable;
import ru.miacomsoft.sonar_gui.common.UiHelpers;
import ru.miacomsoft.sonar_gui.common.services.IssueService;
import ru.miacomsoft.sonar_gui.common.services.MarkService;
import ru.miacomsoft.sonar_gui.tabs.perfile.dialogs.PerFileBulkDialog;
import ru.miacomsoft.sonar_gui.tabs.perfile.dialogs.PerFileIssueDialog;
import ru.miacomsoft.sonar_gui.tabs.perfile.dialogs.PerFileMassAiDialog;
import ru.miacomsoft.sonar_gui.tabs.perfile.dialogs.PerFilePromptDialog;
import ru.miacomsoft.sonar_gui.tabs.perfile.dialogs.PerFileTagsDialog;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

public class PerFilePanel extends JPanel implements Reloadable {

    private static final int PAGE_SIZE = 3000;

    private final GuiContext ctx;

    private final JCheckBox masterCheckbox;
    private final JCheckBox pageCheckbox;
    private final JCheckBox hideProcessedCheckbox;

    // Перенесённые контролы sev/qual
    private final JComboBox<String> sevCombo;
    private final JComboBox<String> qualCombo;

    // Поля фильтрации
    private final JTextField ruleFilterField = UiHelpers.darkField("");
    private final JTextField msgFilterField = UiHelpers.darkField("");
    private final JComboBox<String> statusFilterCombo = UiHelpers.darkCombo(
            new String[]{"ALL", "OPEN", "CONFIRMED", "ACCEPTED", "FALSE_POSITIVE", "FIXED", "WONTFIX"}, "ALL");

    private final JButton bulkButton;
    private final JButton massAiBtn; // Кнопка массовой ИИ обработки
    private final JPanel cardsContainer;
    private final JLabel headerLabel;
    private final JButton prevBtn;
    private final JButton nextBtn;
    private final JLabel pageLabel;

    private int page = 1;
    private int total = 0;
    private int totalPages = 1;
    private List<PerFileCard> cards = new ArrayList<>();
    private boolean isAllSelected = false;

    private List<IssueService.IssueDto> allSelectedIssues = null;
    private SwingWorker<List<IssueService.IssueDto>, Void> allSelectWorker = null;

    public PerFilePanel(GuiContext ctx) {
        this.ctx = ctx;
        setLayout(new BorderLayout());
        setBackground(GuiStyle.BG);

        // ---------- TOP ----------
        JPanel topBar = new JPanel();
        topBar.setLayout(new BoxLayout(topBar, BoxLayout.Y_AXIS));
        topBar.setBackground(GuiStyle.BG2);
        topBar.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        // --- Строка 1: Заголовок и чекбоксы выделения ---
        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        row1.setOpaque(false);

        pageCheckbox = new JCheckBox("Выделить страницу");
        pageCheckbox.setOpaque(false);
        pageCheckbox.setForeground(GuiStyle.TEXT);
        pageCheckbox.setToolTipText("Выделить все записи на текущей странице (с учетом фильтров)");
        pageCheckbox.addActionListener(e -> {
            boolean sel = pageCheckbox.isSelected();
            for (PerFileCard c : cards) {
                if (c.isVisible()) {
                    c.setAllSelected(sel);
                }
            }
            updateBulkButton();
        });

        masterCheckbox = new JCheckBox("Выделить всё (глобально)");
        masterCheckbox.setOpaque(false);
        masterCheckbox.setForeground(GuiStyle.TEXT);
        masterCheckbox.setToolTipText("Выделить ВСЕ записи на всех страницах (может занять время)");
        masterCheckbox.addActionListener(e -> {
            isAllSelected = masterCheckbox.isSelected();

            pageCheckbox.setEnabled(!isAllSelected);
            if (isAllSelected) pageCheckbox.setSelected(false);

            for (PerFileCard c : cards) c.setGlobalSelectAll(isAllSelected);

            if (isAllSelected) {
                triggerAllSelectFetch();
            } else {
                cancelAllSelectFetch();
                allSelectedIssues = null;
                updateBulkButton();
            }
        });

        row1.add(masterCheckbox);
        row1.add(pageCheckbox);

        headerLabel = new JLabel("Per-File");
        headerLabel.setForeground(GuiStyle.ACCENT);
        headerLabel.setFont(GuiStyle.FONT_TITLE);
        row1.add(headerLabel);

        // --- Перенесённые контролы SEV и QUAL ---
        row1.add(UiHelpers.dimLabel("sev:"));
        sevCombo = UiHelpers.darkCombo(
                new String[]{"ALL", "BLOCKER", "HIGH", "MEDIUM", "LOW", "INFO"},
                ctx.getSeverity());
        sevCombo.setPreferredSize(new Dimension(120, 26));
        sevCombo.addActionListener(e -> {
            Object v = sevCombo.getSelectedItem();
            ctx.setSeverity(v == null ? "ALL" : v.toString());
        });
        row1.add(sevCombo);

        row1.add(UiHelpers.dimLabel("qual:"));
        qualCombo = UiHelpers.darkCombo(
                new String[]{"ALL", "MAINTAINABILITY", "RELIABILITY", "SECURITY", "SECURITY_HOTSPOT"},
                ctx.getQuality());
        qualCombo.setPreferredSize(new Dimension(180, 26));
        qualCombo.addActionListener(e -> {
            Object v = qualCombo.getSelectedItem();
            ctx.setQuality(v == null ? "ALL" : v.toString());
        });
        row1.add(qualCombo);

        topBar.add(row1);
        topBar.add(Box.createVerticalStrut(8));

        // --- Строка 2: Фильтры и кнопки ---
        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        row2.setOpaque(false);

        row2.add(UiHelpers.dimLabel("Правило:"));
        ruleFilterField.setPreferredSize(new Dimension(120, 26));
        ruleFilterField.setToolTipText("Фильтр по правилу (rule)...");
        row2.add(ruleFilterField);

        row2.add(UiHelpers.dimLabel("Сообщение:"));
        msgFilterField.setPreferredSize(new Dimension(160, 26));
        msgFilterField.setToolTipText("Фильтр по тексту сообщения...");
        row2.add(msgFilterField);

        row2.add(UiHelpers.dimLabel("Статус:"));
        statusFilterCombo.setPreferredSize(new Dimension(130, 26));
        statusFilterCombo.setToolTipText("Фильтр по статусу");
        row2.add(statusFilterCombo);

        hideProcessedCheckbox = new JCheckBox("Скрыть обработанные");
        hideProcessedCheckbox.setOpaque(false);
        hideProcessedCheckbox.setForeground(GuiStyle.TEXT);
        hideProcessedCheckbox.setSelected(ctx.isHideProcessed());
        hideProcessedCheckbox.addActionListener(e -> {
            ctx.setHideProcessed(hideProcessedCheckbox.isSelected());
            reload();
        });
        row2.add(hideProcessedCheckbox);

        bulkButton = UiHelpers.secondaryButton("Действия (0)");
        bulkButton.setVisible(false);
        bulkButton.addActionListener(e -> openBulkDialog());
        row2.add(bulkButton);

        // НОВАЯ КНОПКА: Массовая ИИ-обработка
        massAiBtn = UiHelpers.primaryButton("🤖 ИИ Обработка (0)");
        massAiBtn.setVisible(false);
        massAiBtn.addActionListener(e -> openMassAiDialog());
        row2.add(massAiBtn);

        topBar.add(row2);
        add(topBar, BorderLayout.NORTH);

        // ---------- CARDS ----------
        cardsContainer = new JPanel();
        cardsContainer.setLayout(new BoxLayout(cardsContainer, BoxLayout.Y_AXIS));
        cardsContainer.setBackground(GuiStyle.BG);
        cardsContainer.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JScrollPane scroll = new JScrollPane(cardsContainer);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(GuiStyle.BG);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);

        // ---------- PAGINATION ----------
        JPanel pageBar = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 6));
        pageBar.setBackground(GuiStyle.BG2);
        pageBar.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, GuiStyle.BORDER));

        prevBtn = UiHelpers.secondaryButton("← Назад");
        prevBtn.addActionListener(e -> { if (page > 1) { page--; reload(); } });
        pageBar.add(prevBtn);

        pageLabel = UiHelpers.dimLabel("Стр. 1 из 1");
        pageBar.add(pageLabel);

        nextBtn = UiHelpers.secondaryButton("Вперед →");
        nextBtn.addActionListener(e -> { if (page < totalPages) { page++; reload(); } });
        pageBar.add(nextBtn);

        add(pageBar, BorderLayout.SOUTH);

        // Слушатели для полей фильтрации
        DocumentListener filterListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e)  { applyFilters(); }
            public void removeUpdate(DocumentEvent e)  { applyFilters(); }
            public void changedUpdate(DocumentEvent e) { applyFilters(); }
        };
        ruleFilterField.getDocument().addDocumentListener(filterListener);
        msgFilterField.getDocument().addDocumentListener(filterListener);
        statusFilterCombo.addActionListener(e -> applyFilters());

        ctx.onProjectChanged(c -> { page = 1; reload(); });
        ctx.onFiltersChanged(c -> { page = 1; reload(); });

        reload();
    }

    @Override
    public void reload() {
        masterCheckbox.setSelected(false);
        pageCheckbox.setSelected(false);
        pageCheckbox.setEnabled(true);
        isAllSelected = false;
        cancelAllSelectFetch();
        allSelectedIssues = null;

        if (!ctx.hasProject()) {
            cardsContainer.removeAll();
            cardsContainer.add(emptyLabel("Выберите проект в верхней панели"));
            cardsContainer.revalidate();
            cardsContainer.repaint();
            updateBulkButton();
            return;
        }

        cardsContainer.removeAll();
        cardsContainer.add(emptyLabel("Загрузка…"));
        cardsContainer.revalidate();
        cardsContainer.repaint();

        new PerFileLoader(ctx, page, PAGE_SIZE, this::onLoaded, this::onError).execute();
    }

    private void onLoaded(IssueService.PerFilePage result) {
        this.total = result.total();
        this.totalPages = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        this.cards = new ArrayList<>();

        cardsContainer.removeAll();

        if (result.files().isEmpty()) {
            cardsContainer.add(emptyLabel("Нет замечаний по фильтру"));
        } else {
            for (IssueService.FileGroup group : result.files()) {
                PerFileCard card = new PerFileCard(group, new PerFileCard.Delegate() {
                    @Override public void onSelectionChanged() {
                        if (pageCheckbox.isSelected()) {
                            pageCheckbox.setSelected(false);
                        }
                        updateBulkButton();
                    }
                    @Override public void onIssueDoubleClick(IssueService.IssueDto issue) {
                        openIssueDialog(issue);
                    }
                    @Override public void onIssueContextMenu(MouseEvent e,
                                                             IssueService.IssueDto issue,
                                                             List<IssueService.IssueDto> selected) {
                        showContextMenu(e, issue, selected);
                    }
                });
                cards.add(card);
                cardsContainer.add(card);
                cardsContainer.add(Box.createVerticalStrut(10));
            }
        }

        cardsContainer.revalidate();
        cardsContainer.repaint();

        headerLabel.setText("Per-File · " + ctx.getProject()
                + " · " + ctx.getSeverity() + "/" + ctx.getQuality()
                + " · Всего: " + total);

        pageLabel.setText("Стр. " + page + " из " + totalPages);
        prevBtn.setEnabled(page > 1);
        nextBtn.setEnabled(page < totalPages);

        applyFilters();
        updateBulkButton();
    }

    private void onError(Throwable t) {
        cardsContainer.removeAll();
        cardsContainer.add(emptyLabel("Ошибка: " + t.getMessage()));
        cardsContainer.revalidate();
        cardsContainer.repaint();
        updateBulkButton();
    }

    private void triggerAllSelectFetch() {
        if (allSelectWorker != null && !allSelectWorker.isDone()) {
            allSelectWorker.cancel(true);
        }
        allSelectedIssues = null;
        updateBulkButton();

        Object selectedStatusObj = statusFilterCombo.getSelectedItem();
        final String statusParam = (selectedStatusObj == null) ? "ALL" : selectedStatusObj.toString();

        allSelectWorker = new SwingWorker<>() {
            @Override protected List<IssueService.IssueDto> doInBackground() throws Exception {
                IssueService service = new IssueService(ctx);
                List<IssueService.IssueDto> all = service.fetchAllIssues(
                        ctx.getProject(), ctx.getSeverity(), ctx.getQuality(),
                        ctx.isHideProcessed(), statusParam, null);
                return all;
            }

            @Override protected void done() {
                if (isCancelled() || !isAllSelected) return;
                try {
                    allSelectedIssues = get();
                    applyFilters();
                    updateBulkButton();
                } catch (Exception e) {
                    UiHelpers.showToast(PerFilePanel.this, "Ошибка подсчёта: " + e.getMessage(), true);
                    massAiBtn.setText("Ошибка подсчёта");
                    massAiBtn.setEnabled(false);
                }
            }
        };
        allSelectWorker.execute();
    }

    private void cancelAllSelectFetch() {
        if (allSelectWorker != null) {
            allSelectWorker.cancel(true);
            allSelectWorker = null;
        }
    }

    private List<IssueService.IssueDto> collectSelected() {
        if (isAllSelected) {
            if (allSelectedIssues == null) return new ArrayList<>();

            String r = ruleFilterField.getText().trim().toLowerCase();
            String m = msgFilterField.getText().trim().toLowerCase();
            String s = (String) statusFilterCombo.getSelectedItem();
            if (s == null) s = "ALL";

            List<IssueService.IssueDto> filtered = new ArrayList<>();
            for (IssueService.IssueDto it : allSelectedIssues) {
                if (!r.isEmpty() && !it.rule().toLowerCase().contains(r)) continue;
                if (!m.isEmpty() && !it.message().toLowerCase().contains(m)) continue;
                if (!"ALL".equalsIgnoreCase(s) && !s.equalsIgnoreCase(it.status())) continue;
                filtered.add(it);
            }
            return filtered;
        }

        List<IssueService.IssueDto> out = new ArrayList<>();
        for (PerFileCard c : cards) {
            if (c.isVisible()) {
                out.addAll(c.getSelectedIssues());
            }
        }
        return out;
    }

    private void updateBulkButton() {
        if (isAllSelected) {
            if (allSelectWorker != null && !allSelectWorker.isDone()) {
                bulkButton.setVisible(true);
                bulkButton.setText("Подсчёт записей...");
                bulkButton.setEnabled(false);

                massAiBtn.setVisible(false);
            } else if (allSelectedIssues != null) {
                int count = collectSelected().size();

                bulkButton.setVisible(count > 0);
                bulkButton.setText("Действия (" + count + ")");
                bulkButton.setEnabled(true);

                massAiBtn.setVisible(count > 0);
                massAiBtn.setText("🤖 ИИ Обработка (" + count + ")");
                massAiBtn.setEnabled(true);
            } else {
                bulkButton.setVisible(true);
                bulkButton.setText("Подсчёт записей...");
                bulkButton.setEnabled(false);

                massAiBtn.setVisible(false);
            }
        } else {
            int n = collectSelected().size();

            bulkButton.setVisible(n > 0);
            bulkButton.setEnabled(true);
            bulkButton.setText("Действия (" + n + ")");

            massAiBtn.setVisible(n > 0);
            massAiBtn.setEnabled(true);
            massAiBtn.setText("🤖 ИИ Обработка (" + n + ")");
        }
    }

    private void applyFilters() {
        String r = ruleFilterField.getText().trim();
        String m = msgFilterField.getText().trim();
        String s = (String) statusFilterCombo.getSelectedItem();
        boolean hideProc = hideProcessedCheckbox.isSelected();

        for (PerFileCard card : cards) {
            card.applyFilter(r, m, s, hideProc);
        }

        cardsContainer.revalidate();
        cardsContainer.repaint();
        updateBulkButton();
    }

    private void openIssueDialog(IssueService.IssueDto issue) {
        new PerFileIssueDialog(ctx, issue, this::reload).setVisible(true);
    }

    private void openBulkDialog() {
        List<IssueService.IssueDto> sel = collectSelected();
        if (sel.isEmpty()) {
            UiHelpers.showToast(this, "Нет данных для обработки", true);
            return;
        }
        new PerFileBulkDialog(ctx, sel, this::reload).setVisible(true);
    }

    private void openMassAiDialog() {
        List<IssueService.IssueDto> sel = collectSelected();
        if (sel.isEmpty()) {
            UiHelpers.showToast(this, "Нет данных для обработки", true);
            return;
        }
        new PerFileMassAiDialog(ctx, sel, this::reload).setVisible(true);
    }

    private void showContextMenu(MouseEvent e, IssueService.IssueDto issue,
                                 List<IssueService.IssueDto> selected) {
        JPopupMenu menu = new JPopupMenu();
        menu.setBackground(GuiStyle.BG2);
        menu.setBorder(BorderFactory.createLineBorder(GuiStyle.BORDER, 1));

        menu.add(menuItem("📝 Сгенерировать промпт",
                () -> new PerFilePromptDialog(ctx, issue).setVisible(true)));
        menu.add(menuItem("Посмотреть детали", () -> openIssueDialog(issue)));
        menu.add(menuItem("🏷️ Редактировать теги",
                () -> new PerFileTagsDialog(ctx, selected, this::reload).setVisible(true)));

        menu.addSeparator();

        menu.add(menuItem("Выделить всё на странице", () -> {
            pageCheckbox.setSelected(true);
            for (PerFileCard c : cards) {
                if (c.isVisible()) c.setAllSelected(true);
            }
            updateBulkButton();
        }));
        menu.add(menuItem("Снять выделение", () -> {
            pageCheckbox.setSelected(false);
            masterCheckbox.setSelected(false);
            isAllSelected = false;
            for (PerFileCard c : cards) {
                c.setAllSelected(false);
                c.setGlobalSelectAll(false);
            }
            cancelAllSelectFetch();
            allSelectedIssues = null;
            updateBulkButton();
        }));

        boolean hasUnmarked = selected.stream().anyMatch(i -> !i.isProcessed());
        boolean hasMarked   = selected.stream().anyMatch(IssueService.IssueDto::isProcessed);

        if (hasUnmarked) {
            menu.addSeparator();
            menu.add(menuItem("Добавить комментарий (" + selected.size() + ")",
                    () -> new PerFileBulkDialog(ctx, selected, this::reload).setVisible(true)));
            menu.add(menuItem("🤖 Массовая ИИ обработка (" + selected.size() + ")",
                    () -> new PerFileMassAiDialog(ctx, selected, this::reload).setVisible(true)));
        }
        if (hasMarked) {
            menu.addSeparator();
            menu.add(menuItem("Отменить комментарий (Reopen) (" + selected.size() + ")",
                    () -> reopenSelected(selected)));
        }

        menu.show(e.getComponent(), e.getX(), e.getY());
    }

    private void reopenSelected(List<IssueService.IssueDto> selected) {
        List<IssueService.IssueDto> reopenable = selected.stream()
                .filter(IssueService.IssueDto::isProcessed)
                .toList();
        if (reopenable.isEmpty()) return;
        if (!UiHelpers.confirm(this, "Reopen " + reopenable.size() + " issues?")) return;

        new SwingWorker<int[], Void>() {
            @Override protected int[] doInBackground() {
                int ok = 0, fail = 0;
                MarkService markService = new MarkService(ctx);
                for (IssueService.IssueDto it : reopenable) {
                    try {
                        String transition = "CONFIRMED".equals(it.status())
                                ? "unconfirm" : "reopen";
                        markService.markOne(ctx.getProject(), it.key(), transition, "");
                        ok++;
                    } catch (Exception ex) {
                        fail++;
                    }
                }
                return new int[]{ok, fail};
            }
            @Override protected void done() {
                try {
                    int[] r = get();
                    UiHelpers.showToast(PerFilePanel.this,
                            "Reopen: OK " + r[0] + ", ошибок " + r[1], r[1] > 0);
                    reload();
                } catch (Exception ignored) {}
            }
        }.execute();
    }

    private JLabel emptyLabel(String text) {
        JLabel l = new JLabel(UiHelpers.wrapHtml(text), SwingConstants.CENTER);
        l.setForeground(GuiStyle.TEXT_DIM);
        l.setFont(GuiStyle.FONT_TITLE);
        l.setAlignmentX(Component.CENTER_ALIGNMENT);
        return l;
    }

    private JMenuItem menuItem(String text, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.setBackground(GuiStyle.BG2);
        item.setForeground(GuiStyle.TEXT);
        item.setFont(GuiStyle.FONT_BASE);
        item.addActionListener(e -> action.run());
        return item;
    }
}
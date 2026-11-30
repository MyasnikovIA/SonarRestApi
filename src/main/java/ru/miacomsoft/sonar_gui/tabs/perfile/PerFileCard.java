package ru.miacomsoft.sonar_gui.tabs.perfile;

import ru.miacomsoft.sonar_gui.common.GuiStyle;
import ru.miacomsoft.sonar_gui.common.UiHelpers;
import ru.miacomsoft.sonar_gui.common.services.IssueService;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

public class PerFileCard extends JPanel {

    public interface Delegate {
        void onSelectionChanged();
        void onIssueDoubleClick(IssueService.IssueDto issue);
        void onIssueContextMenu(MouseEvent e, IssueService.IssueDto issue,
                                List<IssueService.IssueDto> selected);
    }

    private static final int ROW_HEIGHT = 24;
    private static final int CARD_HEADER_HEIGHT = 30;
    private static final int CARD_BORDERS = 4;

    private final String fileName;
    private final List<PerFileRowModel> rows = new ArrayList<>();
    private final Delegate delegate;

    private final JCheckBox fileCheckbox;
    private final JTable table;
    private final PerFileTableModel tableModel;
    private final TableRowSorter<PerFileTableModel> sorter;
    private JScrollPane scrollPane;
    private boolean globalAll = false;

    public PerFileCard(IssueService.FileGroup group, Delegate delegate) {
        this.fileName = group.file();
        this.delegate = delegate;
        for (IssueService.IssueDto dto : group.issues()) {
            rows.add(new PerFileRowModel(dto));
        }

        setLayout(new BorderLayout());
        setBackground(GuiStyle.BG2);
        setBorder(BorderFactory.createLineBorder(GuiStyle.BORDER, 1));

        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        header.setBackground(GuiStyle.BG3);

        fileCheckbox = new JCheckBox();
        fileCheckbox.setOpaque(false);
        fileCheckbox.addActionListener(e -> {
            if (globalAll) return;
            setAllSelected(fileCheckbox.isSelected());
            if (delegate != null) delegate.onSelectionChanged();
        });
        header.add(fileCheckbox);

        JLabel lbl = new JLabel("📁 " + fileName + " — " + rows.size());
        lbl.setForeground(GuiStyle.TEXT);
        lbl.setFont(GuiStyle.FONT_BOLD);
        header.add(lbl);

        add(header, BorderLayout.NORTH);

        tableModel = new PerFileTableModel(rows);
        table = new JTable(tableModel);
        sorter = new TableRowSorter<>(tableModel);
        table.setRowSorter(sorter);

        table.setBackground(GuiStyle.BG2);
        table.setForeground(GuiStyle.TEXT);
        table.setFont(GuiStyle.FONT_MONO);
        table.setGridColor(GuiStyle.BORDER);
        table.setRowHeight(ROW_HEIGHT);
        table.getTableHeader().setBackground(GuiStyle.BG3);
        table.getTableHeader().setForeground(GuiStyle.TEXT_DIM);
        table.getTableHeader().setFont(GuiStyle.FONT_BOLD);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);

        int[] widths = {30, 60, 220, 90};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            table.getColumnModel().getColumn(i).setMaxWidth(widths[i]);
        }

        // Прокрутка колесиком мыши
        table.addMouseWheelListener(e -> {
            Container parent = SwingUtilities.getAncestorOfClass(JScrollPane.class, table);
            if (parent instanceof JScrollPane) {
                Container outerParent = SwingUtilities.getAncestorOfClass(JScrollPane.class, parent);
                if (outerParent instanceof JScrollPane) {
                    JScrollBar bar = ((JScrollPane) outerParent).getVerticalScrollBar();
                    int amount = e.getUnitsToScroll() * bar.getUnitIncrement();
                    bar.setValue(bar.getValue() + amount);
                }
            }
        });

        // 0: Checkbox
        table.getColumnModel().getColumn(0).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v,
                                                                     boolean sel, boolean focus, int row, int col) {
                JCheckBox cb = new JCheckBox();
                cb.setOpaque(true);
                cb.setBackground(sel ? GuiStyle.ACCENT2 : GuiStyle.BG2);
                cb.setSelected(v != null && (Boolean) v);
                return cb;
            }
        });

        // 1: Line (L)
        table.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v,
                                                                     boolean sel, boolean focus, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, focus, row, col);
                c.setBackground(sel ? GuiStyle.ACCENT2 : GuiStyle.BG2);
                c.setForeground(GuiStyle.TEXT);
                return c;
            }
        });

        // 2: Rule
        table.getColumnModel().getColumn(2).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v,
                                                                     boolean sel, boolean focus, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, focus, row, col);
                c.setBackground(sel ? GuiStyle.ACCENT2 : GuiStyle.BG2);
                c.setForeground(GuiStyle.TEXT);
                return c;
            }
        });

        // 3: Severity
        table.getColumnModel().getColumn(3).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v,
                                                                     boolean sel, boolean focus, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, focus, row, col);
                c.setBackground(sel ? GuiStyle.ACCENT2 : GuiStyle.BG2);
                if (v != null) c.setForeground(GuiStyle.severityColor(v.toString()));
                else c.setForeground(GuiStyle.TEXT);
                return c;
            }
        });

        // 4: Message
        table.getColumnModel().getColumn(4).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v,
                                                                     boolean sel, boolean focus, int row, int col) {
                String msg = v == null ? "" : v.toString();
                int modelRow = table.convertRowIndexToModel(row);
                IssueService.IssueDto dto = rows.get(modelRow).issue;
                String prefix = "";
                if (dto.isProcessed()) {
                    prefix = "<span style='color:#3fb950;font-weight:bold;'>["
                            + UiHelpers.escHtml(dto.status()) + "]</span> ";
                }
                setText("<html>" + prefix + UiHelpers.escHtml(msg) + "</html>");
                setBackground(sel ? GuiStyle.ACCENT2 : GuiStyle.BG2);
                setForeground(GuiStyle.TEXT);
                return this;
            }
        });

        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int viewRow = table.rowAtPoint(e.getPoint());
                if (viewRow < 0) return;
                int row = table.convertRowIndexToModel(viewRow);

                if (e.getClickCount() == 1 && SwingUtilities.isLeftMouseButton(e) && !globalAll) {
                    PerFileRowModel r = rows.get(row);
                    r.selected = !r.selected;
                    tableModel.fireTableCellUpdated(row, 0);
                    syncHeaderCheckbox();
                    if (delegate != null) delegate.onSelectionChanged();
                    return;
                }
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    if (delegate != null) delegate.onIssueDoubleClick(rows.get(row).issue);
                }
            }
            @Override public void mousePressed(MouseEvent e) { handlePopup(e); }
            @Override public void mouseReleased(MouseEvent e) { handlePopup(e); }
        });

        scrollPane = new JScrollPane(table);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.getViewport().setBackground(GuiStyle.BG2);
        scrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        add(scrollPane, BorderLayout.CENTER);

        updateCardHeight();
    }

    private void updateCardHeight() {
        int visibleRows = table.getRowCount();
        if (visibleRows == 0) return;

        int tableHeaderH = table.getTableHeader().getPreferredSize().height;
        if (tableHeaderH <= 0) tableHeaderH = 25;

        int contentH = visibleRows * ROW_HEIGHT + 2;
        int scrollH = tableHeaderH + contentH;
        int cardH = CARD_HEADER_HEIGHT + scrollH + CARD_BORDERS;

        scrollPane.setPreferredSize(new Dimension(0, scrollH));
        scrollPane.setMaximumSize(new Dimension(Integer.MAX_VALUE, scrollH));
        scrollPane.setMinimumSize(new Dimension(0, scrollH));

        setPreferredSize(new Dimension(0, cardH));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, cardH));

        revalidate();
        repaint();
    }

    // ДОБАВЛЕН ПАРАМЕТР hideProcessed
    public boolean applyFilter(String ruleText, String msgText, String statusText, boolean hideProcessed) {
        String r = ruleText == null ? "" : ruleText.trim().toLowerCase();
        String m = msgText == null ? "" : msgText.trim().toLowerCase();
        String s = statusText == null ? "ALL" : statusText.trim();

        sorter.setRowFilter(new javax.swing.RowFilter<PerFileTableModel, Integer>() {
            @Override
            public boolean include(Entry<? extends PerFileTableModel, ? extends Integer> entry) {
                PerFileRowModel row = rows.get(entry.getIdentifier());
                IssueService.IssueDto it = row.issue;

                // НОВОЕ: Клиентская фильтрация обработанных
                if (hideProcessed && it.isProcessed()) return false;

                if (!r.isEmpty() && !it.rule().toLowerCase().contains(r)) return false;
                if (!m.isEmpty() && !it.message().toLowerCase().contains(m)) return false;

                if (!"ALL".equalsIgnoreCase(s)) {
                    if (!s.equalsIgnoreCase(it.status())) return false;
                }
                return true;
            }
        });

        boolean hasVisible = sorter.getViewRowCount() > 0;
        setVisible(hasVisible);

        if (hasVisible) {
            updateCardHeight();
        }

        return hasVisible;
    }

    public void setGlobalSelectAll(boolean global) {
        this.globalAll = global;

        for (PerFileRowModel r : rows) r.selected = false;
        fileCheckbox.setSelected(false);
        fileCheckbox.setVisible(!global);

        TableColumn col = table.getColumnModel().getColumn(0);
        if (global) {
            col.setMinWidth(0);
            col.setMaxWidth(0);
            col.setPreferredWidth(0);
        } else {
            col.setMinWidth(30);
            col.setMaxWidth(30);
            col.setPreferredWidth(30);
        }
        tableModel.fireTableDataChanged();
    }

    public boolean isGlobalSelectAll() { return globalAll; }

    private void handlePopup(MouseEvent e) {
        if (!e.isPopupTrigger()) return;
        int viewRow = table.rowAtPoint(e.getPoint());
        if (viewRow < 0) return;
        int modelRow = table.convertRowIndexToModel(viewRow);

        table.setRowSelectionInterval(viewRow, viewRow);
        List<IssueService.IssueDto> selected = getSelectedIssues();
        if (selected.isEmpty()) selected = List.of(rows.get(modelRow).issue);
        if (delegate != null) delegate.onIssueContextMenu(e, rows.get(modelRow).issue, selected);
    }

    public List<IssueService.IssueDto> getSelectedIssues() {
        List<IssueService.IssueDto> out = new ArrayList<>();
        for (int i = 0; i < table.getRowCount(); i++) {
            int modelRow = table.convertRowIndexToModel(i);
            PerFileRowModel r = rows.get(modelRow);
            if (globalAll || r.selected) {
                out.add(r.issue);
            }
        }
        return out;
    }

    public List<IssueService.IssueDto> getAllIssues() {
        List<IssueService.IssueDto> out = new ArrayList<>();
        for (PerFileRowModel r : rows) out.add(r.issue);
        return out;
    }

    public void setAllSelected(boolean sel) {
        for (int i = 0; i < table.getRowCount(); i++) {
            int modelRow = table.convertRowIndexToModel(i);
            rows.get(modelRow).selected = sel;
        }
        tableModel.fireTableDataChanged();
        fileCheckbox.setSelected(sel);
    }

    public void syncHeaderCheckbox() {
        boolean all = table.getRowCount() > 0;
        for (int i = 0; i < table.getRowCount(); i++) {
            int modelRow = table.convertRowIndexToModel(i);
            if (!rows.get(modelRow).selected) { all = false; break; }
        }
        fileCheckbox.setSelected(all);
    }

    public String getFileName() { return fileName; }

    private static class PerFileTableModel extends AbstractTableModel {
        private static final String[] COLS = {"", "L", "rule", "sev", "message"};
        private final List<PerFileRowModel> rows;

        PerFileTableModel(List<PerFileRowModel> rows) { this.rows = rows; }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }

        @Override public Object getValueAt(int row, int col) {
            PerFileRowModel r = rows.get(row);
            return switch (col) {
                case 0 -> r.selected;
                case 1 -> r.issue.line();
                case 2 -> r.issue.rule();
                case 3 -> r.issue.severity();
                case 4 -> r.issue.message();
                default -> "";
            };
        }

        @Override public boolean isCellEditable(int r, int c) { return c == 0; }
        @Override public void setValueAt(Object v, int r, int c) {
            if (c == 0) { rows.get(r).selected = (Boolean) v; fireTableCellUpdated(r, c); }
        }
        @Override public Class<?> getColumnClass(int c) {
            return c == 0 ? Boolean.class : String.class;
        }
    }
}
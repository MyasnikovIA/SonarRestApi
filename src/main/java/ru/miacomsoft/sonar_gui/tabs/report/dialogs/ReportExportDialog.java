package ru.miacomsoft.sonar_gui.tabs.report.dialogs;

import ru.miacomsoft.sonar_gui.common.GuiContext;
import ru.miacomsoft.sonar_gui.common.GuiStyle;
import ru.miacomsoft.sonar_gui.common.UiHelpers;
import ru.miacomsoft.sonar_gui.tabs.report.ReportExportService;
import ru.miacomsoft.sonar_gui.tabs.report.ReportExportType;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.prefs.Preferences;

public class ReportExportDialog extends JDialog {

    private static final Preferences PREFS = Preferences.userNodeForPackage(ReportExportDialog.class);
    private static final String LAST_DIR_KEY = "last_report_dir";

    private final GuiContext ctx;
    private final ReportExportType type;
    private final List<String> keysCsv;
    private final ReportExportService.BaseFilter filter;

    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private final JLabel statusLbl = UiHelpers.dimLabel("Инициализация…");
    private final JLabel counterLbl = UiHelpers.dimLabel("0 / 0");
    private final JLabel stageLbl = UiHelpers.dimLabel("—");
    private final JLabel timeLbl = UiHelpers.dimLabel("Время: 00:00");
    private final JButton cancelBtn;

    private volatile ReportExportService service;
    private volatile boolean cancelled = false;
    private Path targetDirectory = null;
    private Path targetFilePath = null;
    private SwingWorker<Void, Void> worker;

    private long startTimeMs;
    private Timer uiTimer;

    // Существующий конструктор
    public ReportExportDialog(GuiContext ctx, ReportExportType type,
                              List<String> keysCsv, ReportExportService.BaseFilter filter) {
        this(ctx, type, keysCsv, filter, null);
    }

    // НОВЫЙ КОНСТРУКТОР с поддержкой targetDir
    public ReportExportDialog(GuiContext ctx, ReportExportType type,
                              List<String> keysCsv, ReportExportService.BaseFilter filter,
                              Path targetDir) {
        super((Frame) null, "Экспорт: " + type.title, true);
        this.ctx = ctx;
        this.type = type;
        this.keysCsv = keysCsv;
        this.filter = filter;
        this.targetDirectory = targetDir;

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(640, 260);
        setLocationRelativeTo(getOwner());

        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(GuiStyle.BG);
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        setContentPane(root);

        JPanel info = new JPanel(new BorderLayout(0, 6));
        info.setOpaque(false);

        JPanel metaTop = new JPanel(new BorderLayout());
        metaTop.setOpaque(false);
        metaTop.add(statusLbl, BorderLayout.WEST);
        metaTop.add(stageLbl, BorderLayout.EAST);
        info.add(metaTop, BorderLayout.NORTH);

        progressBar.setBackground(GuiStyle.BG3);
        progressBar.setForeground(GuiStyle.ACCENT);
        progressBar.setStringPainted(false);
        info.add(progressBar, BorderLayout.CENTER);

        JPanel metaBottom = new JPanel(new BorderLayout());
        metaBottom.setOpaque(false);
        metaBottom.add(counterLbl, BorderLayout.WEST);

        JPanel rightMeta = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightMeta.setOpaque(false);
        rightMeta.add(timeLbl);
        rightMeta.add(UiHelpers.dimLabel("формат: " + type.title));
        metaBottom.add(rightMeta, BorderLayout.EAST);

        info.add(metaBottom, BorderLayout.SOUTH);
        root.add(info, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footer.setOpaque(false);
        cancelBtn = UiHelpers.dangerButton("Остановить");
        cancelBtn.addActionListener(e -> {
            cancelled = true;
            cancelBtn.setEnabled(false);
            cancelBtn.setText("Остановка…");
            if (service != null) service.setCancelled(true);
            if (worker != null) worker.cancel(true);
            if (uiTimer != null) uiTimer.stop();
        });
        footer.add(cancelBtn);
        root.add(footer, BorderLayout.SOUTH);

        startExport();
    }

    private boolean isMultiFile() {
        return type == ReportExportType.HTML_FILES ||
                type == ReportExportType.HTML_FILES_TEAMS ||
                type == ReportExportType.TEAM_HTML ||
                type == ReportExportType.QUAL_TEAM_HTML ||
                type == ReportExportType.LLM_MD_ZIP ||
                type == ReportExportType.TEAM_MODULE_ZIP ||
                type == ReportExportType.QUAL_TEAM_PROJECT_HTML;
    }

    private String suggestedFileName() {
        String project = ctx.getProject();
        String safe = (project == null ? "report" : project)
                .replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.isEmpty()) safe = "report";
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        return safe + "_" + stamp + "." + type.ext;
    }

    private void startExport() {
        if (isMultiFile()) {
            if (targetDirectory == null) {
                JFileChooser chooser = new JFileChooser();
                chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                chooser.setDialogTitle("Выберите каталог для сохранения отчета");

                String lastDir = PREFS.get(LAST_DIR_KEY, System.getProperty("user.home"));
                File lastDirFile = new File(lastDir);
                if (lastDirFile.exists() && lastDirFile.isDirectory()) {
                    chooser.setCurrentDirectory(lastDirFile);
                }

                if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
                    dispose();
                    return;
                }
                targetDirectory = chooser.getSelectedFile().toPath();
                PREFS.put(LAST_DIR_KEY, targetDirectory.toAbsolutePath().toString());
            }
        } else {
            // Single-file report: ask before start (unless already provided)
            if (type == ReportExportType.MULTI_PROJECT_SUMMARY
                    && filter != null
                    && filter.outputFilePath != null
                    && !filter.outputFilePath.isBlank()) {
                targetFilePath = Path.of(filter.outputFilePath);
            } else if (targetFilePath == null) {
                JFileChooser chooser = new JFileChooser();
                chooser.setDialogTitle("Куда сохранить отчёт?");
                String ext = type.ext;
                if (ext != null && !ext.isBlank()) {
                    chooser.setFileFilter(new FileNameExtensionFilter(
                            type.title + " (*." + ext + ")", ext));
                }
                String lastDir = PREFS.get(LAST_DIR_KEY, System.getProperty("user.home"));
                File lastDirFile = new File(lastDir);
                if (lastDirFile.exists() && lastDirFile.isDirectory()) {
                    chooser.setCurrentDirectory(lastDirFile);
                }
                chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), suggestedFileName()));

                if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
                    dispose();
                    return;
                }
                File sel = chooser.getSelectedFile();
                String path = sel.getAbsolutePath();
                if (ext != null && !ext.isBlank()
                        && !path.toLowerCase().endsWith("." + ext.toLowerCase())) {
                    path += "." + ext;
                }
                targetFilePath = Path.of(path);
                if (sel.getParentFile() != null) {
                    PREFS.put(LAST_DIR_KEY, sel.getParentFile().getAbsolutePath());
                }
            }
        }

        if (targetDirectory != null) {
            statusLbl.setText("Каталог: " + targetDirectory.getFileName());
        } else if (targetFilePath != null) {
            statusLbl.setText("Файл: " + targetFilePath.getFileName());
        }

        final Path finalTargetDir = targetDirectory;

        startTimeMs = System.currentTimeMillis();
        uiTimer = new Timer(500, e -> {
            long elapsed = System.currentTimeMillis() - startTimeMs;
            timeLbl.setText("Время: " + formatElapsed(elapsed));
        });
        uiTimer.start();

        worker = new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() {
                service = new ReportExportService(ctx, new ReportExportService.ProgressListener() {
                    @Override public void onProgress(int current, int total, String stage, String message) {
                        if (isCancelled()) return;
                        SwingUtilities.invokeLater(() -> updateProgress(current, total, stage, message));
                    }
                    @Override public void onDone(Path file, String suggestedName) {
                        if (isCancelled()) return;
                        SwingUtilities.invokeLater(() -> onExportComplete(file, suggestedName, finalTargetDir != null));
                    }
                    @Override public void onError(Throwable t) {
                        if (isCancelled()) return;
                        SwingUtilities.invokeLater(() -> onExportError(t));
                    }
                });
                service.export(type, keysCsv, filter, finalTargetDir);
                return null;
            }
        };
        worker.execute();
    }

    private void updateProgress(int current, int total, String stage, String message) {
        if (cancelled) return;
        if (message != null) statusLbl.setText(message);
        if (stage != null) stageLbl.setText("этап: " + stage);
        if (total > 0) {
            progressBar.setIndeterminate(false);
            progressBar.setValue((int) Math.min(100, (current * 100L) / total));
            counterLbl.setText(current + " / " + total);
        } else {
            progressBar.setIndeterminate(true);
            counterLbl.setText(String.valueOf(current));
        }
    }

    private void onExportComplete(Path resultPath, String suggestedName, boolean isDir) {
        if (uiTimer != null) uiTimer.stop();
        if (cancelled) {
            dispose();
            return;
        }

        long elapsed = System.currentTimeMillis() - startTimeMs;
        timeLbl.setText("Время: " + formatElapsed(elapsed));
        progressBar.setIndeterminate(false);
        progressBar.setValue(100);

        if (isDir) {
            statusLbl.setText("Готово. Отчет сохранен в каталог.");
            String msg = "Отчет успешно построен!\nКаталог: " + resultPath.toAbsolutePath()
                    + "\nЗатраченное время: " + formatElapsed(elapsed);
            UiHelpers.showToast(this, "Отчет построен за " + formatElapsed(elapsed), false);
            JOptionPane.showMessageDialog(this, msg, "Готово", JOptionPane.INFORMATION_MESSAGE);
            dispose();
            return;
        }

        // MULTI_PROJECT_SUMMARY уже записан по пути, выбранному пользователем
        if (type == ReportExportType.MULTI_PROJECT_SUMMARY
                && filter != null
                && filter.outputFilePath != null
                && !filter.outputFilePath.isBlank()) {
            statusLbl.setText("Готово. Отчет сохранен.");
            String msg = "Отчет успешно построен!\nФайл: " + resultPath.toAbsolutePath()
                    + "\nЗатраченное время: " + formatElapsed(elapsed);
            UiHelpers.showToast(this, "Отчет построен за " + formatElapsed(elapsed), false);
            JOptionPane.showMessageDialog(this, msg, "Готово", JOptionPane.INFORMATION_MESSAGE);
            dispose();
            return;
        }

        // Single-file: copy temp resultPath to chosen targetFilePath
        if (targetFilePath != null) {
            try {
                Path parent = targetFilePath.toAbsolutePath().getParent();
                if (parent != null) Files.createDirectories(parent);
                Files.copy(resultPath, targetFilePath, StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(resultPath);
                statusLbl.setText("Готово. Отчет сохранен.");
                String msg = "Отчет успешно построен!\nФайл: " + targetFilePath.toAbsolutePath()
                        + "\nЗатраченное время: " + formatElapsed(elapsed);
                UiHelpers.showToast(this, "Отчет построен за " + formatElapsed(elapsed), false);
                JOptionPane.showMessageDialog(this, msg, "Готово", JOptionPane.INFORMATION_MESSAGE);
                dispose();
                return;
            } catch (Exception e) {
                UiHelpers.showError(this, "Ошибка сохранения: " + e.getMessage());
                return;
            }
        }

        // Fallback: если по какой-то причине targetFilePath не задан
        statusLbl.setText("Готово. Выбор места сохранения…");
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Куда сохранить отчёт?");
        chooser.setSelectedFile(new File(suggestedName));
        int r = chooser.showSaveDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) {
            try { Files.deleteIfExists(resultPath); } catch (Exception ignored) {}
            dispose();
            return;
        }
        Path target = chooser.getSelectedFile().toPath();
        try {
            Files.copy(resultPath, target, StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(resultPath);
            String msg = "Отчет успешно построен!\nФайл: " + target.toAbsolutePath()
                    + "\nЗатраченное время: " + formatElapsed(elapsed);
            UiHelpers.showToast(this, "Отчет построен за " + formatElapsed(elapsed), false);
            JOptionPane.showMessageDialog(this, msg, "Готово", JOptionPane.INFORMATION_MESSAGE);
            dispose();
        } catch (Exception e) {
            UiHelpers.showError(this, "Ошибка сохранения: " + e.getMessage());
        }
    }

    private void onExportError(Throwable t) {
        if (uiTimer != null) uiTimer.stop();
        if (cancelled) { dispose(); return; }
        progressBar.setIndeterminate(false);
        statusLbl.setText("Ошибка: " + t.getMessage());
        statusLbl.setForeground(GuiStyle.ERR);
        UiHelpers.showError(this, "Ошибка экспорта: " + t.getMessage());
    }

    private String formatElapsed(long ms) {
        long seconds = ms / 1000;
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        if (h > 0) {
            return String.format("%02d:%02d:%02d", h, m, s);
        } else {
            return String.format("%02d:%02d", m, s);
        }
    }
}
package com.cardpricer.gui.panel.files;

import com.cardpricer.gui.panel.files.FileDownloads.Download;
import com.cardpricer.util.AppTheme;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.io.File;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** The CSV imports saved on this machine, with the category filter and status line shown above the tabs. */
public final class LocalFilesTab extends JPanel {

    private static final String[] CATEGORIES = {
            "All Files",
            "Trades",
            "Set Pricer",
            "Inventory",
            "Combined Files"
    };

    private final transient Supplier<Component> owner;
    private final transient BackgroundOpener opener;
    private final transient BiConsumer<List<Download>, File> download;
    private final transient BiConsumer<JTable, DefaultTableModel> delete;

    private final JPanel filterBar;
    private JTable fileTable;
    private DefaultTableModel tableModel;
    private JComboBox<String> categoryCombo;
    private JLabel statusLabel;
    private long fileListGeneration;

    public LocalFilesTab(Supplier<Component> owner, BackgroundOpener opener, BiConsumer<List<Download>, File> download,
                         BiConsumer<JTable, DefaultTableModel> delete) {
        this.owner = owner; this.opener = opener; this.download = download; this.delete = delete;
        setLayout(new BorderLayout(10, 10));
        filterBar = createFilterBar();
        add(createTablePanel(), BorderLayout.CENTER);
        add(createBottomPanel(), BorderLayout.SOUTH);
    }

    /** Places the category filter and status line in the screen's header. */
    public void addHeaderTo(JPanel header) {
        header.add(filterBar, BorderLayout.CENTER);
        header.add(statusLabel, BorderLayout.SOUTH);
    }

    public void reportDownloaded(int count) {
        statusLabel.setText(String.format(java.util.Locale.ROOT, "Downloaded %d file(s)", count));
    }

    /** Drops the result of any listing still running. */
    public void discardPending() { fileListGeneration++; }

    private JPanel createFilterBar() {
        JPanel filterPanel = AppTheme.surface(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 10, 0), 16);

        JLabel filterLabel = new JLabel("Category:");
        categoryCombo = new JComboBox<>(CATEGORIES);
        categoryCombo.setPreferredSize(new Dimension(180, Math.max(32, categoryCombo.getPreferredSize().height)));
        categoryCombo.addActionListener(e -> refresh());

        JButton refreshButton = new JButton("Refresh");


        refreshButton.addActionListener(e -> refresh());

        filterPanel.add(filterLabel);
        filterPanel.add(categoryCombo);
        filterPanel.add(refreshButton);

        // Status line, placed below the filter by the panel.
        statusLabel = new JLabel("Ready");
        statusLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        return filterPanel;
    }

    private JPanel createTablePanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));

        // Table columns: Filename, Type, Size, Date Modified
        String[] columns = {"Filename", "Type", "Size", "Date Modified", "Path"};
        tableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false; // All cells non-editable
            }
        };

        fileTable = new com.cardpricer.gui.EmptyStateTable(tableModel, "A home for your CSV imports", "Trade, pricing, and inventory CSV exports appear here.");
        fileTable.setFont(fileTable.getFont().deriveFont(14f));
        AppTheme.styleTable(fileTable);
        fileTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);

        // Column widths
        fileTable.getColumnModel().getColumn(0).setPreferredWidth(300); // Filename
        fileTable.getColumnModel().getColumn(1).setPreferredWidth(100); // Type
        fileTable.getColumnModel().getColumn(2).setPreferredWidth(80);  // Size
        fileTable.getColumnModel().getColumn(3).setPreferredWidth(150); // Date
        fileTable.getColumnModel().getColumn(4).setPreferredWidth(250); // Path

        // Enable table sorting — newest first, numeric size/amount comparators
        TableRowSorter<DefaultTableModel> fileSorter = new TableRowSorter<>(tableModel);
        fileSorter.setComparator(2, FileSupport::compareSizeStrings); // Size — numeric
        fileSorter.setSortKeys(List.of(new RowSorter.SortKey(3, SortOrder.DESCENDING))); // newest first
        fileTable.setRowSorter(fileSorter);

        JScrollPane scrollPane = new com.cardpricer.gui.ResponsiveTableScroll(fileTable, 200, 90, 80, 140, 180);
        scrollPane.setColumnHeaderView(fileTable.getTableHeader()); scrollPane.setBorder(AppTheme.cardBorder(0));

        panel.add(scrollPane, BorderLayout.CENTER);

        return panel;
    }

    private JPanel createBottomPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));

        // Left: Info
        JLabel infoLabel = new JLabel("Select files to download or delete.");
        infoLabel.setToolTipText("Select files, then choose Download Selected to save them to a folder.");
        infoLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        panel.add(infoLabel, BorderLayout.CENTER);

        // Right: Action buttons
        JPanel buttonPanel = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.RIGHT, 10, 5));

        JButton downloadButton = new JButton("Download Selected");


        downloadButton.addActionListener(e -> downloadSelected());

        JButton openFolderButton = new JButton("Open in File Explorer");


        openFolderButton.addActionListener(e -> openSelectedFolder());

        JButton deleteButton = AppTheme.dangerButton("Delete Selected");

        deleteButton.addActionListener(e -> delete.accept(fileTable, tableModel));

        buttonPanel.add(openFolderButton);
        buttonPanel.add(CopyPathButton.create(owner.get(), fileTable,
                row -> (String) tableModel.getValueAt(row, 4), statusLabel));
        buttonPanel.add(downloadButton);
        buttonPanel.add(deleteButton);

        panel.add(buttonPanel, BorderLayout.EAST);

        return panel;
    }

    public void refresh() {
        long generation=++fileListGeneration;
        tableModel.setRowCount(0);
        statusLabel.setText("Loading files…");
        final String selectedCategory = (String) categoryCombo.getSelectedItem();

        new SwingWorker<List<Object[]>, Void>() {
            @Override
            protected List<Object[]> doInBackground() throws Exception {
                List<File> files = new ArrayList<>();
                if ("All Files".equals(selectedCategory)) {
                    files.addAll(getFilesFromDirectory(com.cardpricer.util.AppDataDirectory.tradesPath()));
                    files.addAll(getFilesFromDirectory(com.cardpricer.util.AppDataDirectory.pricesPath()));
                    files.addAll(getFilesFromDirectory(com.cardpricer.util.AppDataDirectory.combinedFilesPath()));
                    files.addAll(getFilesFromDirectory(com.cardpricer.util.AppDataDirectory.inventoryPath()));
                } else if ("Trades".equals(selectedCategory)) {
                    files.addAll(getFilesFromDirectory(com.cardpricer.util.AppDataDirectory.tradesPath()));
                } else if ("Set Pricer".equals(selectedCategory)) {
                    files.addAll(getFilesFromDirectory(com.cardpricer.util.AppDataDirectory.pricesPath()));
                } else if ("Inventory".equals(selectedCategory)) {
                    files.addAll(getFilesFromDirectory(com.cardpricer.util.AppDataDirectory.inventoryPath()));
                } else if ("Combined Files".equals(selectedCategory)) {
                    files.addAll(getFilesFromDirectory(com.cardpricer.util.AppDataDirectory.combinedFilesPath()));
                }
                SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                var deleted=FileSupport.deletionService("").deletedFileNames();
                Path trades=com.cardpricer.util.AppDataDirectory.trades().toPath().toAbsolutePath().normalize();
                List<Object[]> rows = new ArrayList<>();
                for (File file : files) {
                    if(trades.equals(file.toPath().toAbsolutePath().normalize().getParent())
                            && deleted.contains(file.getName().toLowerCase(java.util.Locale.ROOT))) continue;
                    if (file.isFile()) {
                        rows.add(new Object[]{
                                file.getName(), "CSV",
                                FileSupport.formatFileSize(file.length()),
                                dateFormat.format(new Date(file.lastModified())),
                                file.getAbsolutePath()
                        });
                    }
                }
                return rows;
            }
            @Override
            protected void done() {
                if(generation!=fileListGeneration) return;
                try {
                    List<Object[]> rows = get();
                    for (Object[] row : rows) tableModel.addRow(row);
                    statusLabel.setText(String.format(java.util.Locale.ROOT, "Found %d file(s)", rows.size()));
                } catch (InterruptedException | ExecutionException | RuntimeException ex) {
                    statusLabel.setText("Failed to load files");
                }
            }
        }.execute();
    }

    private List<File> getFilesFromDirectory(String dirPath) {
        List<File> files = new ArrayList<>();
        File dir = new File(dirPath);

        if (dir.exists() && dir.isDirectory()) {
            File[] fileArray = dir.listFiles(FileSupport::isCsvImport);
            if (fileArray != null) {
                files.addAll(Arrays.asList(fileArray));
            }
        }

        return files;
    }

    private void downloadSelected() {
        int[] selectedRows = fileTable.getSelectedRows();

        if (selectedRows.length == 0) {
            JOptionPane.showMessageDialog(owner.get(),
                    "Please select files to download",
                    "No Selection",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Choose destination folder
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Choose Download Location");

        int result = chooser.showSaveDialog(owner.get());
        if (result != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File destinationDir = chooser.getSelectedFile();
        List<Download> downloads = new ArrayList<>();
        for (int selectedRow : selectedRows) {
            int modelRow = fileTable.convertRowIndexToModel(selectedRow);
            downloads.add(new Download(Path.of((String) tableModel.getValueAt(modelRow, 4)),
                    destinationDir.toPath().resolve((String) tableModel.getValueAt(modelRow, 0))));
        }
        download.accept(downloads, destinationDir);
    }

    private void openSelectedFolder() {
        int selectedRow = fileTable.getSelectedRow();

        if (selectedRow < 0) {
            JOptionPane.showMessageDialog(owner.get(),
                    "Please select a file",
                    "No Selection",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        String filePath = (String) tableModel.getValueAt(fileTable.convertRowIndexToModel(selectedRow), 4);
        File file = new File(filePath);
        File parentDir = file.getParentFile();

        opener.open("Failed to open folder: ", () -> {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(parentDir);
            } else {
                // Fallback for systems without Desktop support
                String os = System.getProperty("os.name").toLowerCase();
                if (os.contains("win")) {
                    Runtime.getRuntime().exec("explorer " + parentDir.getAbsolutePath());
                } else if (os.contains("mac")) {
                    Runtime.getRuntime().exec("open " + parentDir.getAbsolutePath());
                } else {
                    Runtime.getRuntime().exec("xdg-open " + parentDir.getAbsolutePath());
                }
            }
            return () -> statusLabel.setText("Opened folder: " + parentDir.getName());
        });
    }
}

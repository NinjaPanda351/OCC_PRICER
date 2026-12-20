package com.cardpricer.gui.panel.files;

import com.cardpricer.service.AppSettings;
import com.cardpricer.util.AppTheme;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.io.File;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** The CSV imports in the shared network folder. */
public final class SharedFilesTab extends JPanel {

    private final transient Supplier<Component> owner;
    private final transient BackgroundOpener opener;
    private final transient BiConsumer<JTable, DefaultTableModel> delete;
    private final Runnable copiedToLocal;

    private JTable sharedTable;
    private DefaultTableModel sharedTableModel;
    private JLabel sharedStatusLabel;
    private long sharedFileListGeneration;

    public SharedFilesTab(Supplier<Component> owner, BackgroundOpener opener, BiConsumer<JTable, DefaultTableModel> delete,
                          Runnable copiedToLocal) {
        this.owner = owner; this.opener = opener; this.delete = delete; this.copiedToLocal = copiedToLocal;
        build();
    }

    /** Drops the result of any listing still running. */
    public void discardPending() { sharedFileListGeneration++; }

    private void build() {
        setLayout(new BorderLayout(10, 10));

        // Header
        JPanel header = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 10, 6));
        sharedStatusLabel = new JLabel("Configure a shared folder in Preferences → Network");
        sharedStatusLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        JButton refreshBtn = new JButton("Refresh");

        refreshBtn.addActionListener(e -> refresh());
        header.add(sharedStatusLabel);
        header.add(refreshBtn);

        // Table
        String[] cols = {"Filename", "Type", "Size", "Date Modified", "Path"};
        sharedTableModel = new DefaultTableModel(cols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        sharedTable = new com.cardpricer.gui.EmptyStateTable(sharedTableModel, "Your shared files will appear here", "Configure a shared folder in Preferences to connect this workspace.");
        sharedTable.setFont(sharedTable.getFont().deriveFont(14f));
        AppTheme.styleTable(sharedTable);
        sharedTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        TableRowSorter<DefaultTableModel> sharedSorter = new TableRowSorter<>(sharedTableModel);
        sharedSorter.setComparator(2, FileSupport::compareSizeStrings); // Size — numeric
        sharedSorter.setSortKeys(List.of(new RowSorter.SortKey(3, SortOrder.DESCENDING))); // newest first
        sharedTable.setRowSorter(sharedSorter);
        sharedTable.getColumnModel().getColumn(0).setPreferredWidth(300);
        sharedTable.getColumnModel().getColumn(1).setPreferredWidth(80);
        sharedTable.getColumnModel().getColumn(2).setPreferredWidth(80);
        sharedTable.getColumnModel().getColumn(3).setPreferredWidth(150);
        sharedTable.getColumnModel().getColumn(4).setPreferredWidth(250);

        JScrollPane scroll = new com.cardpricer.gui.ResponsiveTableScroll(sharedTable, 200, 90, 80, 140, 180);
        scroll.setColumnHeaderView(sharedTable.getTableHeader()); scroll.setBorder(AppTheme.cardBorder(0));

        // Buttons
        JPanel btnPanel = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.RIGHT, 10, 5));
        JButton openBtn = new JButton("Open");


        openBtn.addActionListener(e -> openSharedFile());

        JButton copyBtn = new JButton("Copy to Local");


        copyBtn.addActionListener(e -> copySharedToLocal());

        btnPanel.add(openBtn);
        btnPanel.add(CopyPathButton.create(owner.get(), sharedTable,
                row -> (String) sharedTableModel.getValueAt(row, 4), sharedStatusLabel));
        btnPanel.add(copyBtn);
        JButton deleteShared=AppTheme.dangerButton("Delete Selected");
        deleteShared.addActionListener(e->delete.accept(sharedTable,sharedTableModel));
        btnPanel.add(deleteShared);

        add(header, BorderLayout.NORTH);
        add(scroll,  BorderLayout.CENTER);
        add(btnPanel, BorderLayout.SOUTH);
    }

    public void refresh() {
        long generation=++sharedFileListGeneration;
        sharedTableModel.setRowCount(0);
        String path = AppSettings.sharedTradesFolder();
        if (path == null || path.isBlank()) {
            sharedStatusLabel.setText("No shared folder configured — go to Preferences → Network");
            return;
        }
        sharedStatusLabel.setText("Connecting to shared folder...");

        // Run all network I/O off the EDT — File.exists()/listFiles() on a UNC path can
        // block for 30+ seconds when the host is on a different network segment.
        new SwingWorker<List<Object[]>, Void>() {
            @Override
            protected List<Object[]> doInBackground() throws Exception {
                File dir = new File(path);
                if (!dir.exists() || !dir.isDirectory()) return null;
                var deletions=FileSupport.deletionService(path);deletions.sync();
                var deleted=deletions.deletedFileNames();
                SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                File[] files = dir.listFiles(FileSupport::isCsvImport);
                List<Object[]> rows = new ArrayList<>();
                if (files != null) {
                    for (File f : files) {
                        if(deleted.contains(f.getName().toLowerCase(java.util.Locale.ROOT))) continue;
                        rows.add(new Object[]{
                                f.getName(),
                                "CSV",
                                FileSupport.formatFileSize(f.length()),
                                fmt.format(new Date(f.lastModified())),
                                f.getAbsolutePath()
                        });
                    }
                }
                return rows;
            }
            @Override
            protected void done() {
                if(generation!=sharedFileListGeneration) return;
                List<Object[]> rows;
                try { rows = get(); } catch (Exception ex) { rows = null; }
                if (rows == null) {
                    sharedStatusLabel.setText("Shared folder not accessible: " + path);
                    return;
                }
                for (Object[] row : rows) sharedTableModel.addRow(row);
                sharedStatusLabel.setText("Shared folder: " + path + "  (" + rows.size() + " file(s))");
            }
        }.execute();
    }

    private void openSharedFile() {
        int row = sharedTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(owner.get(), "Please select a file.", "No Selection", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String filePath = (String) sharedTableModel.getValueAt(sharedTable.convertRowIndexToModel(row), 4);
        opener.open("Failed to open file: ", () -> {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(new File(filePath));
            }
            return () -> {};
        });
    }

    private void copySharedToLocal() {
        int row = sharedTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(owner.get(), "Please select a file.", "No Selection", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int modelRow = sharedTable.convertRowIndexToModel(row);
        String srcPath = (String) sharedTableModel.getValueAt(modelRow, 4);
        String filename = (String) sharedTableModel.getValueAt(modelRow, 0);
        String shared=AppSettings.sharedTradesFolder();
        new SwingWorker<Void,Void>() {
            protected Void doInBackground() throws Exception {
                FileSupport.deletionService(shared).copyToLocal(Path.of(srcPath));return null;
            }
            protected void done() {
                try {
                    get();JOptionPane.showMessageDialog(owner.get(),"Copied to local folder: "+filename,"Copy Complete",JOptionPane.INFORMATION_MESSAGE);
                    copiedToLocal.run();
                } catch(Exception failure) { JOptionPane.showMessageDialog(owner.get(),FileSupport.errorMessage(failure),"Could not copy file",JOptionPane.ERROR_MESSAGE); }
            }
        }.execute();
    }
}

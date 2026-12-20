package com.cardpricer.gui.panel;

import com.cardpricer.gui.BackgroundOperation;
import com.cardpricer.gui.HelpButton;
import com.cardpricer.gui.ShortcutHelpDialog;
import com.cardpricer.gui.panel.files.BackgroundOpener;
import com.cardpricer.gui.panel.files.FileDownloads;
import com.cardpricer.gui.panel.files.FileSupport;
import com.cardpricer.gui.panel.files.HistoryTab;
import com.cardpricer.gui.panel.files.LocalFilesTab;
import com.cardpricer.gui.panel.files.SharedFilesTab;
import com.cardpricer.model.TradeRecord;
import com.cardpricer.util.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Panel for browsing, downloading, printing, and deleting generated data files.
 * Contains three tabs: Local Files, Shared Files (configured via Preferences), and
 * History (trade receipts with preview and print/PDF support).
 */
public final class FileManagerPanel extends JPanel implements ManagedPanel {

    private static final String   HELP_TITLE = "File Manager — Help";
    private static final String[] HELP_COLS  = {"Tab / Feature", "Description"};
    private static final String[][] HELP_ROWS = {
        {"--- Tabs", ""},
        {"Local Files",     "CSV imports saved by this app on this machine"},
        {"Shared Files",    "CSV imports in the shared network folder (set in Preferences)"},
        {"History",         "Browse and preview past trade receipts"},
        {"--- Local / Shared", ""},
        {"Filter",          "Narrow the file list by category"},
        {"Refresh",         "Reload the file list from disk"},
        {"Open",            "Open the file with your default application"},
        {"Copy to Local",   "Copy a shared file into local storage"},
        {"Copy file path",  "Copy full CSV paths; History copies the selected trade's CSV import"},
        {"Delete",          "Remove selected trades and their files everywhere; other exports are deleted locally"},
        {"--- History", ""},
        {"Search",          "Search all trade history by customer, date, or receipt text"},
        {"Load 100 more",   "Show older trades; totals include all matching trades"},
        {"Print",           "Send the selected trade receipt to a printer"},
        {"Save PDF",        "Export the selected trade receipt as a PDF"},
        {"Open receipt",    "Open the receipt .txt file in your text editor"},
        {"Show folder",     "Reveal the receipt's folder"},
        {"Find in receipt", "Highlight and jump between matches inside the selected receipt (Ctrl+F)"},
    };

    private static final DateTimeFormatter DELETE_DATE_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JTabbedPane tabs;
    private final BackgroundOpener opener = new BackgroundOpener(() -> this);
    private final LocalFilesTab local;
    private final SharedFilesTab shared;
    private final HistoryTab history;
    private final FileDownloads downloads;
    private boolean deletionPending;
    BackgroundOperation.Runner background=BackgroundOperation::run;
    private java.util.function.Consumer<com.cardpricer.model.TradeDraft> tradeEditor;

    /** Constructs the File Manager panel and loads the local file list immediately. */
    public FileManagerPanel() {
        setLayout(new BorderLayout(15, 15));
        setBorder(new EmptyBorder(16, 20, 14, 20));

        downloads = new FileDownloads(() -> this, () -> background, this::reportDownloaded);
        local = new LocalFilesTab(() -> this, opener, this::downloadTo, this::deleteFiles);
        add(createTopPanel(), BorderLayout.NORTH);
        shared = new SharedFilesTab(() -> this, opener, this::deleteFiles, local::refresh);
        history = new HistoryTab(historyHost());

        tabs = new JTabbedPane();
        tabs.addTab("Local Files",  local);
        tabs.addTab("Shared Files", shared);
        tabs.addTab("History",      history);

        tabs.addChangeListener(e -> {
            int idx = tabs.getSelectedIndex();
            if (idx == 1) shared.refresh();
            if (idx == 2) history.refresh();
        });
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED)!=0
                    && isShowing() && tabs.getSelectedIndex()==2) history.refresh();
        });
        add(tabs, BorderLayout.CENTER);

        // Load local files on startup
        local.refresh();
    }

    private JPanel createTopPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));

        JPanel titlePanel = AppTheme.panelHeader("Files & history",
                "Browse CSV imports and trade history");

        JButton helpBtn = HelpButton.create();
        helpBtn.setToolTipText("How to use this screen");
        helpBtn.addActionListener(e ->
                ShortcutHelpDialog.show(SwingUtilities.getWindowAncestor(this),
                        HELP_TITLE, HELP_COLS, HELP_ROWS));

        JPanel titleRow = new JPanel(new BorderLayout(10, 0));
        titleRow.add(titlePanel, BorderLayout.CENTER);
        JPanel headerActions = AppTheme.transparent(new com.cardpricer.gui.WrapLayout(FlowLayout.RIGHT, 0, 0));
        headerActions.add(helpBtn);
        titleRow.add(headerActions, BorderLayout.EAST);

        panel.add(titleRow, BorderLayout.NORTH);

        local.addHeaderTo(panel);

        return panel;
    }

    /** Allows the dashboard history action to open the requested tab directly. */
    public void showHistory() { if (tabs.getSelectedIndex()==2) history.refresh(); else tabs.setSelectedIndex(2); }

    public void setTradeEditor(java.util.function.Consumer<com.cardpricer.model.TradeDraft> editor) { tradeEditor=editor; }

    @Override public void addNotify() {
        super.addNotify();
        history.activate();
    }
    @Override public void removeNotify() {
        history.deactivate();
        super.removeNotify();
    }

    private HistoryTab.Host historyHost() {
        return new HistoryTab.Host() {
            @Override public java.util.function.Supplier<Component> owner() { return () -> FileManagerPanel.this; }
            @Override public boolean isHistoryVisible() { return isShowing() && tabs.getSelectedIndex()==2; }
            @Override public boolean isDeletionPending() { return deletionPending; }
            @Override public BackgroundOpener opener() { return opener; }
            @Override public BackgroundOperation.Runner backgroundRunner() { return background; }
            @Override public java.util.function.Consumer<com.cardpricer.model.TradeDraft> tradeEditor() { return tradeEditor; }
            @Override public void requestTradeDeletion(TradeRecord record) { deleteHistoryTrade(record); }
        };
    }

    private void reportDownloaded(int count) { local.reportDownloaded(count); }

    /** Checks for existing targets and copies off the EDT, asking about existing files in between. */
    void downloadTo(List<FileDownloads.Download> files, File destinationDir) {
        downloads.downloadTo(files, destinationDir);
    }

    /** A running deletion or file open must finish and report on this panel before it can be discarded. */
    @Override public boolean isSafeToUnload() { return !deletionPending && !opener.isPending(); }

    private void deleteFiles(JTable table,DefaultTableModel model) {
        if(deletionPending || history.isInventorySavePending()) return;
        List<Path> paths=new ArrayList<>();
        for(int row:table.getSelectedRows()) paths.add(Path.of((String)model.getValueAt(table.convertRowIndexToModel(row),4)).toAbsolutePath().normalize());
        if(paths.isEmpty()) {
            JOptionPane.showMessageDialog(this,"Please select files to delete","No Selection",JOptionPane.WARNING_MESSAGE);return;
        }
        String shared=PreferencesPanel.getSharedTradesFolder();
        Path local=com.cardpricer.util.AppDataDirectory.trades().toPath().toAbsolutePath().normalize();
        Path sharedRoot=shared==null || shared.isBlank() ? null : Path.of(shared).toAbsolutePath().normalize();
        boolean includesTrades=paths.stream().anyMatch(p->local.equals(p.getParent()) || (sharedRoot!=null && sharedRoot.equals(p.getParent())));
        String message="Delete "+paths.size()+" selected file(s)?\n\n"+(includesTrades
                ? "Selected trades, all their revisions, and their CSV/receipt files will be removed from History, this computer, and the shared folder.\nOther computers remove their copies when they sync. Offline deletions will be retried.\nOther selected exports are deleted locally.\n\n"
                : "")+"This cannot be undone.";
        if(JOptionPane.showConfirmDialog(this,message,"Confirm Delete",JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE)!=JOptionPane.YES_OPTION) return;
        beginDeletion();
        new SwingWorker<String,Void>() {
            protected String doInBackground() throws Exception {
                var service=FileSupport.deletionService(shared);
                int deleted=0,pending=0;List<String> failures=new ArrayList<>();
                for(Path path:paths) try {
                    Path parent=path.getParent();
                    if(local.equals(parent) || (sharedRoot!=null && sharedRoot.equals(parent))) pending+=service.deleteFile(path).pending();
                    else Files.deleteIfExists(path);
                    deleted++;
                } catch(Exception failure) { failures.add(path.getFileName()+": "+FileSupport.errorMessage(failure)); }
                return "Deleted: "+deleted+" selection(s)."+(pending>0 ? " Cleanup or shared sync is pending; the app will retry." : "")
                        +(failures.isEmpty() ? "" : "\n\nCould not delete:\n"+String.join("\n",failures));
            }
            protected void done() { finishDeletion(this); }
        }.execute();
    }

    private void deleteHistoryTrade(TradeRecord record) {
        if(record==null || deletionPending || history.isInventorySavePending()) return;
        String message="Delete the trade for "+record.customerName+" ("+record.date.format(DELETE_DATE_FMT)+")?\n\n"
                +"This removes all revisions and CSV/receipt files from History, this computer, and the shared folder.\n"
                +"Other computers remove their copies when they sync. Offline deletions will be retried.\n\nThis cannot be undone.";
        if(JOptionPane.showConfirmDialog(this,message,"Delete trade everywhere",JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE)!=JOptionPane.YES_OPTION) return;
        String shared=PreferencesPanel.getSharedTradesFolder();
        beginDeletion();
        new SwingWorker<String,Void>() {
            protected String doInBackground() throws Exception {
                var result=FileSupport.deletionService(shared).delete(record);
                return result.pending()==0 ? "Trade deleted." : "Trade deleted. Cleanup or shared sync is pending; the app will retry.";
            }
            protected void done() { finishDeletion(this); }
        }.execute();
    }

    private void beginDeletion() {
        deletionPending=true;
        local.discardPending();shared.discardPending();
        history.suspendForDeletion();
    }

    private void finishDeletion(SwingWorker<String,Void> worker) {
        deletionPending=false;
        history.forgetResults();
        try { JOptionPane.showMessageDialog(this,worker.get(),"Delete complete",JOptionPane.INFORMATION_MESSAGE); }
        catch(Exception failure) { JOptionPane.showMessageDialog(this,FileSupport.errorMessage(failure),"Could not delete",JOptionPane.ERROR_MESSAGE); }
        local.refresh();
        if(tabs.getSelectedIndex()==1) shared.refresh();
        history.refresh();
        com.cardpricer.service.InventoryStatusSyncService.requestSync();
    }
}

package com.cardpricer.gui.panel.files;

import com.cardpricer.model.TradeRecord;
import com.cardpricer.service.AppSettings;
import com.cardpricer.service.TradeHistoryService;
import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Edits a saved trade and shows its revisions. */
final class TradeRecordActions {

    private final Component owner;
    private final Supplier<Consumer<com.cardpricer.model.TradeDraft>> editor;
    private final JButton editButton;
    private final JButton revisionButton;
    private final Runnable reloadPreview;
    private final Runnable refreshHistory;

    TradeRecordActions(Component owner, Supplier<Consumer<com.cardpricer.model.TradeDraft>> editor, JButton editButton,
                       JButton revisionButton, Runnable reloadPreview, Runnable refreshHistory) {
        this.owner = owner; this.editor = editor; this.editButton = editButton; this.revisionButton = revisionButton;
        this.reloadPreview = reloadPreview; this.refreshHistory = refreshHistory;
    }

    void edit(TradeRecord record, String cachedReceipt) {
        if (record==null) return;
        if (record.tradeId==null) { editLegacyReceipt(record,cachedReceipt); return; }
        editButton.setEnabled(false);
        new SwingWorker<com.cardpricer.model.TradeDraft,Void>() {
            protected com.cardpricer.model.TradeDraft doInBackground() throws Exception {
                return TradeHistoryService.openForEditing(record,com.cardpricer.util.AppDataDirectory.tradesPath(),AppSettings.sharedTradesFolder());
            }
            protected void done() {
                reloadPreview.run();
                try {
                    var draft=get();
                    var tradeEditor=editor.get();
                    if (tradeEditor==null) throw new IllegalStateException("The trade editor is unavailable");
                    tradeEditor.accept(draft);
                } catch (Exception failure) {
                    JOptionPane.showMessageDialog(owner,FileSupport.errorMessage(failure),"Could not open trade",JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void editLegacyReceipt(TradeRecord record, String body) {
        if(body==null) return;
        JTextArea text=new JTextArea(body,24,70);
        text.setFont(new Font("Monospaced",Font.PLAIN,13));
        JPanel editor=new JPanel(new BorderLayout(8,8));
        editor.add(new JLabel("Older receipt: edit its text below. The original is backed up; POS exports are not recalculated."),BorderLayout.NORTH);
        editor.add(new JScrollPane(text),BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(owner,editor,"Edit saved receipt",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return;
        String content=text.getText();
        new SwingWorker<Void,Void>() {
            protected Void doInBackground() throws Exception {
                TradeHistoryService.saveLegacyReceipt(record,content,com.cardpricer.util.AppDataDirectory.tradesPath());return null;
            }
            protected void done() {
                try { get();refreshHistory.run(); }
                catch (Exception failure) { JOptionPane.showMessageDialog(owner,FileSupport.errorMessage(failure),"Could not save receipt",JOptionPane.ERROR_MESSAGE); }
            }
        }.execute();
    }

    void showRevisionHistory(TradeRecord record) {
        if (record==null || record.tradeId==null) return;
        revisionButton.setEnabled(false);
        new SwingWorker<String,Void>() {
            protected String doInBackground() throws Exception {
                String shared=AppSettings.sharedTradesFolder();
                var repo=TradeHistoryService.repository(com.cardpricer.util.AppDataDirectory.tradesPath());
                if (!shared.isBlank()) TradeHistoryService.openForEditing(record,com.cardpricer.util.AppDataDirectory.tradesPath(),shared);
                return com.cardpricer.service.SharedTradeService.revisionHistory(repo,shared.isBlank() ? null : Path.of(shared),record.tradeId);
            }
            protected void done() {
                reloadPreview.run();
                try {
                    JTextArea text=new JTextArea(get(),24,85);
                    text.setEditable(false);text.setCaretPosition(0);
                    text.setLineWrap(true);text.setWrapStyleWord(true);
                    JOptionPane.showMessageDialog(owner,new JScrollPane(text),"Trade revision history",JOptionPane.PLAIN_MESSAGE);
                } catch (Exception failure) {
                    JOptionPane.showMessageDialog(owner,FileSupport.errorMessage(failure),"Could not load revision history",JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }
}

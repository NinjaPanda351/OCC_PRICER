package com.cardpricer.gui.panel.files;

import com.cardpricer.gui.BackgroundOperation;
import javax.swing.*;
import java.awt.Component;
import java.io.IOException;
import java.util.function.Supplier;

/** Opens files and folders off the EDT, one at a time. */
public final class BackgroundOpener {

    // Keeps the logger name these messages had before the code moved out of the panel.
    private static final System.Logger LOG = System.getLogger("com.cardpricer.gui.panel.FileManagerPanel");

    private final Supplier<Component> owner;
    private boolean openPending;

    public BackgroundOpener(Supplier<Component> owner) { this.owner = owner; }

    /** True until the running open has reported back. */
    public boolean isPending() { return openPending; }

    /**
     * Runs a file-opening action off the EDT: a network path can block for a long time when its host is unreachable.
     * The action returns what to show on the EDT afterwards. Further opens are ignored until it finishes.
     */
    void open(String failurePrefix, BackgroundOperation.IoTask<Runnable> action) {
        if (openPending) return;
        openPending=true;
        boolean started=BackgroundOperation.start(owner.get(), action,
                followUp -> { openPending=false; followUp.run(); },
                failure -> {
                    openPending=false;
                    if (failure instanceof IOException)
                        JOptionPane.showMessageDialog(owner.get(), failurePrefix + failure.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                    // Other messages can carry file paths, and trade file names can hold customer names.
                    else LOG.log(System.Logger.Level.WARNING, "Could not open a file: " + failure.getClass().getName());
                });
        if (!started) openPending=false;
    }
}

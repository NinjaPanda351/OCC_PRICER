package com.cardpricer.gui.panel.trade;

import com.cardpricer.gui.ShortcutHelpDialog;
import com.cardpricer.util.VintageUtil;

import java.awt.Window;

/** The vintage set code reference, shown through the shared {@link ShortcutHelpDialog}. */
public final class VintageReferenceDialog {
    private VintageReferenceDialog() {}

    public static void show(Window owner) {
        ShortcutHelpDialog.show(owner,
                "Vintage Set Reference  —  Codes & Name Shortcuts",
                VintageUtil.REF_COLUMNS, VintageUtil.REF_ROWS);
    }
}

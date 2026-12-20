package com.cardpricer.gui;

import com.cardpricer.util.AppTheme;

import javax.swing.JButton;

/** The same labelled, filled Help button on every screen. */
public final class HelpButton {
    private HelpButton() {}

    public static JButton create() {
        JButton b = AppTheme.primaryButton("Help");
        b.setIcon(new AppIcon(AppIcon.Kind.HELP, 17));
        b.setIconTextGap(6);
        return b;
    }
}

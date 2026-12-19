import javax.swing.*;
import javax.swing.plaf.nimbus.NimbusLookAndFeel;
import java.awt.*;
import java.util.prefs.Preferences;

/** Dark (default) and light colour schemes, shared by the side panel and the map overlays. */
final class Theme {
    private static final Preferences PREFS = Preferences.userNodeForPackage(Theme.class);
    private static boolean dark = !"light".equals(PREFS.get("theme", "dark"));

    private Theme() {}

    static boolean isDark() { return dark; }

    static void setDark(boolean value) {
        dark = value;
        PREFS.put("theme", value ? "dark" : "light");
        install();
    }

    /** Installs Nimbus (the one built-in look and feel that can be recoloured) with the current palette. */
    static void install() {
        String[] keys = {"control", "info", "nimbusBase", "nimbusBlueGrey", "nimbusLightBackground", "text",
                "nimbusSelectionBackground", "nimbusSelectedText", "nimbusFocus", "nimbusDisabledText",
                "menuText", "textForeground", "textBackground"};
        for (String k : keys) UIManager.put(k, null); // drop overrides left from the other theme
        if (dark) {
            UIManager.put("control", new Color(0x2B, 0x2D, 0x33));
            UIManager.put("info", new Color(0x2B, 0x2D, 0x33));
            UIManager.put("nimbusBase", new Color(0x3C, 0x40, 0x49));
            UIManager.put("nimbusBlueGrey", new Color(0x3F, 0x43, 0x4C));
            UIManager.put("nimbusLightBackground", new Color(0x1E, 0x20, 0x25));
            UIManager.put("text", new Color(0xE6, 0xE6, 0xEB));
            UIManager.put("nimbusSelectionBackground", new Color(0x8E, 0x2A, 0x40));
            UIManager.put("nimbusSelectedText", Color.WHITE);
            UIManager.put("nimbusFocus", new Color(0xC8, 0x5A, 0x72));
            UIManager.put("nimbusDisabledText", new Color(0x82, 0x84, 0x8C));
        } else {
            UIManager.put("nimbusSelectionBackground", new Color(0x7B, 0x1E, 0x2F));
            UIManager.put("nimbusFocus", new Color(0xB0, 0x4A, 0x60));
        }
        try {
            UIManager.setLookAndFeel(new NimbusLookAndFeel());
        } catch (UnsupportedLookAndFeelException e) {
            // keep whatever look and feel is active
        }
    }

    // ---- side panel
    static Color panelBg()   { return dark ? new Color(0x18, 0x19, 0x1D) : new Color(0xF4, 0xF4, 0xF6); }
    static Color cardBg()    { return dark ? new Color(0x24, 0x26, 0x2C) : Color.WHITE; }
    static Color cardBorder(){ return dark ? new Color(0x3A, 0x3C, 0x44) : new Color(0xE0, 0xE0, 0xE6); }
    static Color header()    { return dark ? new Color(0x5C, 0x16, 0x24) : new Color(0x7B, 0x1E, 0x2F); }
    static Color muted()     { return dark ? new Color(0x9A, 0x9C, 0xA6) : new Color(0x6B, 0x6B, 0x76); }
    static Color accent()    { return dark ? new Color(0xF0, 0x96, 0xAA) : new Color(0x7B, 0x1E, 0x2F); }
    static Color start()     { return new Color(34, 170, 80); }
    static Color end()       { return new Color(220, 50, 50); }
    static Color warn()      { return dark ? new Color(0xF5, 0xA6, 0x23) : new Color(0xD9, 0x77, 0x06); }

    // ---- map overlays
    static Color mapBg()     { return dark ? new Color(0x12, 0x12, 0x14) : new Color(0xE1, 0xE1, 0xE5); }
    static Color marker()    { return dark ? new Color(0xCE, 0x46, 0x60) : new Color(0x80, 0x00, 0x00); }
    static Color pillBg(boolean strong) {
        return dark ? new Color(0x20, 0x22, 0x28, strong ? 245 : 222) : new Color(255, 255, 255, strong ? 250 : 225);
    }
    static Color pillText()  { return dark ? new Color(0xEB, 0xEC, 0xF0) : new Color(50, 50, 55); }
    static Color pillLabel(Color accent) { return dark ? accent.brighter() : accent.darker(); }
    static Color buttonBg()  { return dark ? new Color(0x2A, 0x2C, 0x33, 240) : new Color(255, 255, 255, 240); }
    static Color buttonText(){ return dark ? new Color(0xE6, 0xE6, 0xEB) : new Color(60, 60, 66); }

    static String hex(Color c) { return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue()); }
}

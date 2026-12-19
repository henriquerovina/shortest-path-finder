import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.io.IOException;

/** UWL Campus Navigator: pick where you are and where you're going; the app finds the shortest walk. */
public class CampusNavigator extends JFrame implements MapPanel.Host {
    private static final String GRAPH_FILE = "campus_graph.txt";
    private static final String PLACEHOLDER = "Choose a building...";

    private final CampusGraph graph;
    private final MapPanel map;
    private final JComboBox<Object> fromBox = new JComboBox<>();
    private final JComboBox<Object> toBox = new JComboBox<>();
    private final JLabel result = new JLabel();
    private final JLabel statusLabel = new JLabel(" ");
    private final JPanel editTools = new JPanel();
    private final DefaultListModel<String> pendingModel = new DefaultListModel<>();
    private final JList<String> pendingList = new JList<>(pendingModel);
    private boolean refreshing = false;
    private boolean dirty = false;

    CampusNavigator(CampusGraph graph) {
        super("UWL Campus Navigator");
        this.graph = graph;
        this.map = new MapPanel(graph, this);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                if (confirmDiscard()) dispose();
            }
        });

        setLayout(new BorderLayout());
        add(buildSidePanel(), BorderLayout.WEST);
        add(map, BorderLayout.CENTER);

        getRootPane().registerKeyboardAction(e -> map.deselect(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> saveGraph(),
                KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);

        ItemListener onChange = e -> {
            if (!refreshing && e.getStateChange() == ItemEvent.SELECTED) updateRoute(true);
        };
        fromBox.addItemListener(onChange);
        toBox.addItemListener(onChange);

        refreshBuildingLists();
        applyTheme();
        status("Loaded " + graph.buildings().size() + " buildings and " + graph.pending.size()
                + " to place from <b>" + CampusGraph.locate(GRAPH_FILE).getAbsolutePath() + "</b>");
        setSize(1560, 900);
        setMinimumSize(new Dimension(1000, 640));
        setLocationRelativeTo(null);
        setExtendedState(JFrame.MAXIMIZED_BOTH); // start filling the user's screen
    }

    // ------------------------------------------------------------------- UI

    private final java.util.List<Runnable> themers = new java.util.ArrayList<>();

    /** A white rounded card with a thin border. */
    private static class Card extends JPanel {
        Card(LayoutManager layout) {
            super(layout);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Theme.cardBg());
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
            g2.setColor(Theme.cardBorder());
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
            g2.dispose();
            super.paintComponent(g);
        }

        @Override public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    /** A small filled circle used as the start / destination marker next to the lists. */
    private static class Dot extends JComponent {
        private final Color color;
        private final String letter;

        Dot(Color color, String letter) {
            this.color = color;
            this.letter = letter;
            setPreferredSize(new Dimension(22, 22));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillOval(1, 1, 20, 20);
            g2.setColor(Color.WHITE);
            g2.setFont(getFont().deriveFont(Font.BOLD, 12f));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(letter, 11 - fm.stringWidth(letter) / 2, 11 + (fm.getAscent() - fm.getDescent()) / 2);
            g2.dispose();
        }
    }

    private JLabel sectionLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(Font.BOLD, 11f));
        themers.add(() -> l.setForeground(Theme.muted()));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(BorderFactory.createEmptyBorder(14, 2, 6, 0));
        return l;
    }

    private JPanel buildSidePanel() {
        JPanel root = new JPanel(new BorderLayout());
        root.setPreferredSize(new Dimension(360, 0));
        themers.add(() -> root.setBackground(Theme.panelBg()));

        // header band
        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        themers.add(() -> header.setBackground(Theme.header()));
        header.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JLabel title = new JLabel("UWL Campus Navigator");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
        title.setForeground(Color.WHITE);
        JLabel subtitle = new JLabel("Shortest walk between campus buildings");
        subtitle.setFont(subtitle.getFont().deriveFont(12f));
        subtitle.setForeground(new Color(255, 255, 255, 200));
        header.add(title);
        header.add(Box.createVerticalStrut(2));
        header.add(subtitle);
        root.add(header, BorderLayout.NORTH);

        // scrolling body
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        themers.add(() -> body.setBackground(Theme.panelBg()));
        body.setBorder(BorderFactory.createEmptyBorder(4, 14, 14, 14));

        body.add(sectionLabel("PLAN YOUR WALK"));
        Card plan = new Card(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 0, 3, 8);
        c.gridx = 0; c.gridy = 0; c.anchor = GridBagConstraints.CENTER;
        plan.add(new Dot(Theme.start(), "A"), c);
        c.gridy = 1;
        plan.add(new Dot(Theme.end(), "B"), c);
        c.gridx = 1; c.gridy = 0; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
        // long building names must not widen the panel: let the lists stretch to the card instead
        for (JComboBox<Object> box : java.util.List.of(fromBox, toBox)) {
            box.setPrototypeDisplayValue("Prairie Springs Sci");
            box.setPreferredSize(new Dimension(150, 28));
            box.setMinimumSize(new Dimension(80, 28));
        }
        fromBox.setToolTipText("Where you are");
        plan.add(fromBox, c);
        c.gridy = 1;
        toBox.setToolTipText("Where you want to go");
        plan.add(toBox, c);
        JButton swap = new JButton("\u21C5");
        swap.setToolTipText("Swap start and destination");
        swap.setFont(swap.getFont().deriveFont(Font.BOLD, 16f));
        swap.setMargin(new Insets(2, 6, 2, 6));
        swap.setFocusable(false);
        swap.addActionListener(e -> swapSelection());
        c.gridx = 2; c.gridy = 0; c.gridheight = 2; c.weightx = 0; c.fill = GridBagConstraints.VERTICAL;
        c.insets = new Insets(3, 0, 3, 0);
        plan.add(swap, c);
        body.add(plan);

        body.add(sectionLabel("YOUR ROUTE"));
        Card resultCard = new Card(new BorderLayout());
        result.setVerticalAlignment(SwingConstants.TOP);
        result.setMinimumSize(new Dimension(10, 10));
        resultCard.add(result, BorderLayout.CENTER);
        body.add(resultCard);

        body.add(sectionLabel("OPTIONS"));
        Card options = new Card(new GridLayout(0, 1, 0, 2));
        options.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        JCheckBox shortcuts = new JCheckBox("Allow cutting through buildings");
        shortcuts.setOpaque(false);
        shortcuts.setToolTipText("Sidewalks are always preferred. Turn this on to let routes pass through buildings when it is shorter.");
        shortcuts.addActionListener(e -> {
            graph.allowShortcuts = shortcuts.isSelected();
            map.repaint();
            updateRoute(false);
        });
        JCheckBox network = new JCheckBox("Show walkway network");
        network.setOpaque(false);
        network.addActionListener(e -> map.setShowNetwork(network.isSelected()));
        JCheckBox light = new JCheckBox("Light theme");
        light.setOpaque(false);
        light.setSelected(!Theme.isDark());
        light.addActionListener(e -> {
            Theme.setDark(!light.isSelected());
            applyTheme();
        });
        options.add(shortcuts);
        options.add(network);
        options.add(light);
        body.add(options);

        body.add(sectionLabel("MAP EDITOR"));
        JToggleButton edit = new JToggleButton("Edit walkways and buildings");
        edit.setAlignmentX(Component.LEFT_ALIGNMENT);
        edit.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        edit.setFocusable(false);
        edit.addActionListener(e -> {
            map.setEditMode(edit.isSelected());
            editTools.setVisible(edit.isSelected());
            status(edit.isSelected() ? "Edit mode on." : "Edit mode off.");
        });
        body.add(edit);
        body.add(Box.createVerticalStrut(8));

        editTools.setLayout(new BoxLayout(editTools, BoxLayout.Y_AXIS));
        editTools.setOpaque(false);
        editTools.setAlignmentX(Component.LEFT_ALIGNMENT);
        Card toolsCard = new Card(new BorderLayout());
        JPanel tools = new JPanel();
        tools.setLayout(new BoxLayout(tools, BoxLayout.Y_AXIS));
        tools.setOpaque(false);
        JLabel toPlace = new JLabel("Buildings to place (pick one, then click the map)");
        toPlace.setFont(toPlace.getFont().deriveFont(11f));
        themers.add(() -> toPlace.setForeground(Theme.muted()));
        toPlace.setAlignmentX(Component.LEFT_ALIGNMENT);
        tools.add(toPlace);
        tools.add(Box.createVerticalStrut(4));
        pendingList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pendingList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !refreshing) map.setPlacing(pendingList.getSelectedValue());
        });
        JScrollPane pendingScroll = new JScrollPane(pendingList);
        pendingScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        pendingScroll.setPreferredSize(new Dimension(250, 130));
        pendingScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 130));
        tools.add(pendingScroll);
        tools.add(Box.createVerticalStrut(8));

        JButton addName = new JButton("Add building name...");
        addName.addActionListener(e -> addBuildingName());
        JButton remove = new JButton("Remove a building...");
        remove.addActionListener(e -> removeBuilding());
        JButton rename = new JButton("Rename selected building...");
        rename.addActionListener(e -> renameSelectedBuilding());
        JButton autoConnect = new JButton("Auto-connect entrances");
        autoConnect.addActionListener(e -> autoConnectEntrances());
        JButton calibrate = new JButton("Set map scale...");
        calibrate.addActionListener(e -> map.startCalibration());
        JButton save = new JButton("Save  (Ctrl+S)");
        save.addActionListener(e -> saveGraph());
        for (JButton b : new JButton[]{addName, remove, rename, autoConnect, calibrate, save}) {
            b.setAlignmentX(Component.LEFT_ALIGNMENT);
            b.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
            b.setFocusable(false);
            tools.add(b);
            tools.add(Box.createVerticalStrut(4));
        }
        toolsCard.add(tools, BorderLayout.CENTER);
        editTools.add(toolsCard);
        editTools.setVisible(false);
        body.add(editTools);
        body.add(Box.createVerticalGlue());

        JScrollPane scroll = new JScrollPane(body, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        themers.add(() -> scroll.getViewport().setBackground(Theme.panelBg()));
        root.add(scroll, BorderLayout.CENTER);

        // status bar
        JPanel bar = new JPanel(new BorderLayout());
        themers.add(() -> {
            bar.setBackground(Theme.cardBg());
            bar.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.cardBorder()),
                    BorderFactory.createEmptyBorder(8, 14, 8, 14)));
            statusLabel.setForeground(Theme.muted());
        });
        statusLabel.setFont(statusLabel.getFont().deriveFont(11f));
        bar.add(statusLabel, BorderLayout.CENTER);
        root.add(bar, BorderLayout.SOUTH);
        return root;
    }

    // ---------------------------------------------------------- route logic

    private Building chosen(JComboBox<Object> box) {
        return box.getSelectedItem() instanceof Building ? (Building) box.getSelectedItem() : null;
    }

    private void refreshBuildingLists() {
        Building keepFrom = chosen(fromBox), keepTo = chosen(toBox);
        refreshing = true;
        for (JComboBox<Object> box : java.util.List.of(fromBox, toBox)) {
            DefaultComboBoxModel<Object> model = new DefaultComboBoxModel<>();
            model.addElement(PLACEHOLDER);
            for (Building b : graph.buildings()) model.addElement(b);
            box.setModel(model);
        }
        String keepPending = pendingList.getSelectedValue();
        pendingModel.clear();
        for (String name : graph.pending) pendingModel.addElement(name);
        if (keepPending != null && pendingModel.contains(keepPending)) pendingList.setSelectedValue(keepPending, true);
        fromBox.setSelectedItem(graph.buildings().contains(keepFrom) ? keepFrom : PLACEHOLDER);
        toBox.setSelectedItem(graph.buildings().contains(keepTo) ? keepTo : PLACEHOLDER);
        refreshing = false;
    }

    private void swapSelection() {
        Object a = fromBox.getSelectedItem(), b = toBox.getSelectedItem();
        refreshing = true;
        fromBox.setSelectedItem(b);
        toBox.setSelectedItem(a);
        refreshing = false;
        updateRoute(true);
    }

    private void updateRoute(boolean animate) {
        Building a = chosen(fromBox), b = chosen(toBox);
        map.setSelection(a, b);
        if (a == null || b == null) {
            map.setRoute(null, false);
            showHint("Pick where you are and where you want to go, or click two buildings on the map.");
        } else if (a == b) {
            map.setRoute(null, false);
            showHint("You're already at <b>" + a.name + "</b>.");
        } else {
            CampusGraph.Route r = graph.route(a, b);
            map.setRoute(r, animate);
            if (r == null) {
                showHint("<b>No walkable route</b> from " + a.name + " to " + b.name
                        + ".<br>Use the map editor to connect them.");
            } else {
                double m = graph.meters(r.pixels);
                String approx = graph.calibrated ? "" : "~";
                show(String.format("<span style='font-size:26px;color:" + Theme.hex(Theme.accent()) + "'><b>%s%d min</b></span>"
                                + "<br><span style='color:" + Theme.hex(Theme.muted()) + "'>%s%d m &nbsp;\u00B7&nbsp; %s%d ft</span>"
                                + "<br><br><span style='color:" + Theme.hex(Theme.start()) + "'><b>A</b></span> &nbsp;%s"
                                + "<br><span style='color:" + Theme.hex(Theme.end()) + "'><b>B</b></span> &nbsp;%s%s%s",
                        approx, graph.walkMinutes(r.pixels), approx, Math.round(m), approx, Math.round(m * 3.28084),
                        doorLabel(r.start()), doorLabel(r.end()), shortcutNote(r),
                        graph.calibrated ? "" : "<br><br><span style='color:" + Theme.hex(Theme.muted()) + "'><i>Map scale not calibrated yet, distances are rough.</i></span>"));
            }
        }
    }

    /** Names the buildings a route cuts through, or "" when it stays on sidewalks. */
    private static String shortcutNote(CampusGraph.Route r) {
        java.util.List<String> through = new java.util.ArrayList<>();
        for (int i = 1; i + 1 < r.path.size(); i++) {
            Node n = r.path.get(i);
            if (!n.isEntrance()) continue;
            for (Edge e : n.adjacencies) {
                if (e.indoor && (e.target == r.path.get(i - 1) || e.target == r.path.get(i + 1))) {
                    through.add(n.building.name);
                    break;
                }
            }
        }
        return through.isEmpty() ? "" : "<br><br><span style='color:" + Theme.hex(Theme.warn()) + "'>Cuts through: " + String.join(", ", through) + "</span>";
    }

    /** "Centennial Hall (entrance 2 of 3)", or just the building name when it has one entrance. */
    private static String doorLabel(Node n) {
        Building b = n.building;
        if (b == null) return n.name;
        int count = b.entrances.size();
        return count == 1 ? b.name : b.name + " (entrance " + (b.entrances.indexOf(n) + 1) + " of " + count + ")";
    }

    private void show(String html) {
        result.setText("<html><div style='width:240px'>" + html + "</div></html>");
    }

    private void showHint(String html) {
        show("<span style='color:" + Theme.hex(Theme.muted()) + "'>" + html + "</span>");
    }

    /** Re-applies the colours after the theme changed (and once at start-up). */
    private void applyTheme() {
        SwingUtilities.updateComponentTreeUI(this);
        for (Runnable r : themers) r.run();
        map.repaint();
        updateRoute(false);
        repaint();
    }

    private void markDirty(boolean value) {
        dirty = value;
        setTitle(value ? "UWL Campus Navigator \u2014 unsaved changes" : "UWL Campus Navigator");
    }

    // ------------------------------------------------- MapPanel.Host methods

    @Override public void buildingClicked(Building b) {
        // first click sets the start; each later click sets the destination (a third click starts over)
        if (chosen(fromBox) == null || chosen(toBox) != null) {
            refreshing = true;
            fromBox.setSelectedItem(b);
            toBox.setSelectedItem(PLACEHOLDER);
            refreshing = false;
            updateRoute(false);
        } else {
            toBox.setSelectedItem(b); // triggers updateRoute(true)
        }
    }

    @Override public void placementDone() {
        refreshing = true;
        pendingList.clearSelection();
        refreshing = false;
    }

    @Override public void structureChanged() {
        markDirty(true);
        refreshBuildingLists();
        updateRoute(false);
    }

    @Override public void geometryChanged() {
        markDirty(true);
        updateRoute(false);
    }

    @Override public void status(String message) {
        statusLabel.setText("<html><div style='width:285px'>" + message + "</div></html>");
    }

    // ------------------------------------------------------------- editing

    private void addBuildingName() {
        String name = JOptionPane.showInputDialog(this, "Name of the building to add to the list:");
        if (name == null) return;
        if (graph.addPending(name)) {
            structureChanged();
            status("Added <b>" + name.trim() + "</b> to the list. Pick it there, then click the map.");
        } else {
            status("That name is empty or already exists.");
        }
    }

    private void autoConnectEntrances() {
        int n = graph.autoConnectEntrances();
        if (n == 0) {
            status("Every entrance already has a walkway.");
            return;
        }
        structureChanged();
        status("Linked <b>" + n + "</b> entrance(s) to their nearest waypoint. Check the map and fix any odd links by hand.");
    }

    private void removeBuilding() {
        JComboBox<String> names = new JComboBox<>(graph.allNames().toArray(new String[0]));
        int answer = JOptionPane.showConfirmDialog(this, new Object[]{"Remove which building?", names},
                "Remove building", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        String name = (String) names.getSelectedItem();
        if (answer != JOptionPane.OK_OPTION || name == null) return;
        Building placed = graph.findBuilding(name);
        if (placed != null) {
            int sure = JOptionPane.showConfirmDialog(this, "\"" + name + "\" is placed on the map with "
                    + placed.entrances.size() + " entrance(s). Remove it from the map too?",
                    "Remove building", JOptionPane.YES_NO_OPTION);
            if (sure != JOptionPane.YES_OPTION) return;
        }
        graph.removeByName(name);
        structureChanged();
        status("Removed <b>" + name + "</b>.");
    }

    private void renameSelectedBuilding() {
        Building b = map.selectedBuilding();
        if (b == null) {
            status("Select one of the building's entrances first (click it).");
            return;
        }
        String name = JOptionPane.showInputDialog(this, "New name for \"" + b.name + "\":", b.name);
        if (name == null) return;
        if (graph.renameBuilding(b, name)) {
            structureChanged();
            status("Renamed to " + b.name + ".");
        } else {
            status("That name is empty or already used.");
        }
    }

    private void saveGraph() {
        File file = CampusGraph.locate(GRAPH_FILE);
        try {
            graph.save(file);
            markDirty(false);
            status("Saved " + file.getPath());
        } catch (IOException ex) {
            status("Save failed: " + ex.getMessage());
        }
    }

    private boolean confirmDiscard() {
        if (!dirty) return true;
        int answer = JOptionPane.showConfirmDialog(this, "Save your changes to the walkway data first?",
                "Unsaved changes", JOptionPane.YES_NO_CANCEL_OPTION);
        if (answer == JOptionPane.CANCEL_OPTION || answer == JOptionPane.CLOSED_OPTION) return false;
        if (answer == JOptionPane.YES_OPTION) saveGraph();
        return true;
    }

    // ----------------------------------------------------------------- main

    private static CampusGraph loadGraph() {
        File file = CampusGraph.locate(GRAPH_FILE);
        try {
            return CampusGraph.load(file);
        } catch (IOException e) {
            System.err.println("Could not read " + file + ": " + e.getMessage());
            return new CampusGraph();
        }
    }

    public static void main(String[] args) {
        Theme.install();
        SwingUtilities.invokeLater(() -> new CampusNavigator(loadGraph()).setVisible(true));
    }
}
